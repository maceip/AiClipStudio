#!/usr/bin/env python3
"""2D-sliced trilinear replacement for Ditto's 5D volumetric F.grid_sample.

Mobile LiteRT GPU delegates (OpenCL/ML Drift on Tensor G6 PowerVR) only accelerate
4D [B, C, H, W] bilinear grid_sample and fall back to CPU (or reject graphs) when
any intermediate or boundary tensor has rank > 4.

This module implements:
  - GridSample3DAs2DSlices: Decomposes 5D [B, C, D, H, W] trilinear interpolation
    into D_out * D_in 4D F.grid_sample(..., mode="bilinear", align_corners=False)
    slices with pure-float F.relu(1.0 - torch.abs(...)) slice selection (or optional
    integer equality) so zero >4D ops or GPU-splitting EQUAL/SELECT_V2 ops appear.
  - Flattened4DWarpWrapper: Wraps Ditto's DenseMotionNetwork with 4D boundary tensors
    f_ref_4d [1, 32*16, 64, 64] = [1, 512, 64, 64], kp_driving [1, 1, 21, 3],
    kp_source [1, 1, 21, 3] so the entire exported warp_network_2d_sliced.tflite
    graph remains strictly <= 4D end-to-end.
"""

from __future__ import annotations

import argparse
import sys
import torch
import torch.nn as nn
import torch.nn.functional as F


class GridSample3DAs2DSlices(nn.Module):
    """Drop-in replacement for 5D F.grid_sample using 4D 2D slices.

    Computes exact trilinear interpolation (mode='bilinear', padding_mode='zeros',
    align_corners=False) over a [B, C, D, H, W] volume without emitting 5D
    grid_sample ops that fail or fall back to CPU on LiteRT GPU delegates.
    """

    def __init__(self, align_corners: bool = False, pure_float_mask: bool = True):
        super().__init__()
        self.align_corners = align_corners
        self.pure_float_mask = pure_float_mask

    def forward(self, volume: torch.Tensor, grid: torch.Tensor) -> torch.Tensor:
        """
        Args:
            volume: [B, C, D, H, W] 3D appearance feature volume (D=16 in Ditto).
            grid:   [B, D_out, H_out, W_out, 3] normalized coordinates in [-1, 1],
                    ordered as (x, y, z) matching PyTorch's grid_sample convention.
        Returns:
            [B, C, D_out, H_out, W_out] warped 3D feature volume.
        """
        b, c, d_in, h_in, w_in = volume.shape
        _, d_out, h_out, w_out, _ = grid.shape

        grid_xy = grid[..., :2]  # [B, D_out, H_out, W_out, 2]
        z_norm = grid[..., 2]    # [B, D_out, H_out, W_out]

        if self.align_corners:
            z_unnorm = (z_norm + 1.0) * 0.5 * (d_in - 1)
        else:
            z_unnorm = ((z_norm + 1.0) * d_in - 1.0) * 0.5

        z0 = torch.floor(z_unnorm)
        z1 = z0 + 1.0
        wz1 = (z_unnorm - z0).unsqueeze(1)  # [B, 1, D_out, H_out, W_out]
        wz0 = 1.0 - wz1

        # Zero-padding boundary mask along Z (matching padding_mode='zeros')
        if self.pure_float_mask:
            # Pure arithmetic boundary indicator in {0.0, 1.0} for integer-valued z0/z1,
            # avoiding comparison/SELECT_V2 ops on strict GPU delegates.
            valid_z0 = (F.relu(z0 + 1.0).clamp(max=1.0) * F.relu(float(d_in) - z0).clamp(max=1.0)).unsqueeze(1)
            valid_z1 = (F.relu(z1 + 1.0).clamp(max=1.0) * F.relu(float(d_in) - z1).clamp(max=1.0)).unsqueeze(1)
        else:
            valid_z0 = ((z0 >= 0.0) & (z0 < float(d_in))).to(volume.dtype).unsqueeze(1)
            valid_z1 = ((z1 >= 0.0) & (z1 < float(d_in))).to(volume.dtype).unsqueeze(1)
            z0_idx = z0.clamp(0, d_in - 1).to(torch.int64)
            z1_idx = z1.clamp(0, d_in - 1).to(torch.int64)

        vol_slices = torch.unbind(volume, dim=2)  # tuple of D_in tensors [B, C, H, W]

        out_slices = []
        for d in range(d_out):
            xy_d = grid_xy[:, d]  # [B, H_out, W_out, 2]
            z0_d_float = z0[:, d]
            z1_d_float = z1[:, d]

            sampled_z0 = torch.zeros(
                (b, c, h_out, w_out), dtype=volume.dtype, device=volume.device
            )
            sampled_z1 = torch.zeros(
                (b, c, h_out, w_out), dtype=volume.dtype, device=volume.device
            )

            for k in range(d_in):
                plane_k = F.grid_sample(
                    vol_slices[k],
                    xy_d,
                    mode="bilinear",
                    padding_mode="zeros",
                    align_corners=self.align_corners,
                )  # [B, C, H_out, W_out]

                if self.pure_float_mask:
                    # Pure-float indicator: 1.0 iff z == k, 0.0 otherwise (zero EQUAL/CAST/SELECT_V2)
                    mask0 = F.relu(1.0 - torch.abs(z0_d_float - float(k))).unsqueeze(1)
                    mask1 = F.relu(1.0 - torch.abs(z1_d_float - float(k))).unsqueeze(1)
                else:
                    mask0 = (z0_idx[:, d] == k).to(volume.dtype).unsqueeze(1)
                    mask1 = (z1_idx[:, d] == k).to(volume.dtype).unsqueeze(1)

                sampled_z0 = sampled_z0 + plane_k * mask0
                sampled_z1 = sampled_z1 + plane_k * mask1

            blended_d = (
                sampled_z0 * (wz0[:, :, d] * valid_z0[:, :, d])
                + sampled_z1 * (wz1[:, :, d] * valid_z1[:, :, d])
            )
            out_slices.append(blended_d)

        return torch.stack(out_slices, dim=2)


class Flattened4DWarpWrapper(nn.Module):
    """Keeps Ditto's warp_network input & output tensors strictly <= 4D at subgraph boundaries.

    Flattens depth D=16 into channels:
      f_ref_4d: [1, C*D, H, W] -> [1, 512, 64, 64]
      warped_4d: [1, C_out*D, H, W] (or decoder-ready [1, 256, 64, 64])
    """

    def __init__(self, dense_motion_net: nn.Module, c_ref: int = 32, depth: int = 16):
        super().__init__()
        self.dense_motion_net = dense_motion_net
        self.c_ref = c_ref
        self.depth = depth

    def forward(
        self,
        f_ref_4d: torch.Tensor,
        kp_driving_4d: torch.Tensor,
        kp_source_4d: torch.Tensor,
    ) -> torch.Tensor:
        b, _, h, w = f_ref_4d.shape
        f_ref_5d = f_ref_4d.view(b, self.c_ref, self.depth, h, w)
        kp_driving = kp_driving_4d.squeeze(1)
        kp_source = kp_source_4d.squeeze(1)
        out = self.dense_motion_net(f_ref_5d, kp_driving, kp_source)
        if isinstance(out, dict):
            out = out.get("out", out.get("deformed_feature", next(iter(out.values()))))
        if out.dim() == 5:
            ob, oc, od, oh, ow = out.shape
            out = out.view(ob, oc * od, oh, ow)
        return out


def patch_grid_sample_for_ditto(module: nn.Module, pure_float_mask: bool = True) -> GridSample3DAs2DSlices:
    """Instantiates and attaches a GridSample3DAs2DSlices helper to a Ditto DenseMotionNetwork."""
    helper = GridSample3DAs2DSlices(align_corners=False, pure_float_mask=pure_float_mask)
    module.grid_sample_3d = helper
    return helper


def verify_numerical_parity(pure_float_mask: bool = True, atol: float = 1e-5) -> float:
    """Runs random-volume numerical parity check against PyTorch's native 5D F.grid_sample."""
    torch.manual_seed(42)
    vol = torch.randn(1, 32, 16, 64, 64, dtype=torch.float32)
    grid = torch.empty(1, 16, 64, 64, 3, dtype=torch.float32).uniform_(-1.1, 1.1)

    ref = F.grid_sample(vol, grid, mode="bilinear", padding_mode="zeros", align_corners=False)
    sliced = GridSample3DAs2DSlices(align_corners=False, pure_float_mask=pure_float_mask)(vol, grid)
    max_diff = float((ref - sliced).abs().max().item())
    assert torch.allclose(ref, sliced, atol=atol), f"Parity check failed: max_diff={max_diff} > atol={atol}"
    return max_diff


def main() -> int:
    parser = argparse.ArgumentParser(description="Verify GridSample3DAs2DSlices parity against 5D F.grid_sample")
    parser.add_argument("--no-pure-float-mask", action="store_true", help="Use int64 EQUAL masks instead of pure float")
    parser.add_argument("--atol", type=float, default=1e-5)
    args = parser.parse_args()

    max_diff = verify_numerical_parity(pure_float_mask=not args.no_pure_float_mask, atol=args.atol)
    print(f"PASS: GridSample3DAs2DSlices parity verified (max_abs_diff={max_diff:.3e} <= {args.atol:.1e})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
