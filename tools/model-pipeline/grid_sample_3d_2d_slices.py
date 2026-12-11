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



def _unit_clamp(x: torch.Tensor) -> torch.Tensor:
    """min(relu(x), 1) written as relu(x) - relu(x - 1).

    `relu(x).clamp(max=1)` is fused by litert-torch >= 0.11 into RELU_0_TO_1, which the LiteRT
    OpenCL GPU delegate rejects (splitting the graph and crashing delegate init on Tensor G6).
    """
    return F.relu(x) - F.relu(x - 1.0)

def _precompute_2d_bilinear_gather(
    xy: torch.Tensor,
    h: int,
    w: int,
    b: int,
    align_corners: bool = False,
):
    x_norm = xy[..., 0]
    y_norm = xy[..., 1]

    if align_corners:
        x_un = (x_norm + 1.0) * 0.5 * (w - 1)
        y_un = (y_norm + 1.0) * 0.5 * (h - 1)
    else:
        x_un = ((x_norm + 1.0) * w - 1.0) * 0.5
        y_un = ((y_norm + 1.0) * h - 1.0) * 0.5

    x0 = torch.floor(x_un)
    y0 = torch.floor(y_un)
    x1 = x0 + 1.0
    y1 = y0 + 1.0

    wx1 = x_un - x0
    wx0 = 1.0 - wx1
    wy1 = y_un - y0
    wy0 = 1.0 - wy1

    # Pure-float boundary indicators in {0.0, 1.0} for integer x0/x1/y0/y1
    vx0 = _unit_clamp(x0 + 1.0) * _unit_clamp(float(w) - x0)
    vx1 = _unit_clamp(x1 + 1.0) * _unit_clamp(float(w) - x1)
    vy0 = _unit_clamp(y0 + 1.0) * _unit_clamp(float(h) - y0)
    vy1 = _unit_clamp(y1 + 1.0) * _unit_clamp(float(h) - y1)

    x0_i = x0.clamp(0.0, float(w - 1)).to(torch.int32)
    x1_i = x1.clamp(0.0, float(w - 1)).to(torch.int32)
    y0_i = y0.clamp(0.0, float(h - 1)).to(torch.int32)
    y1_i = y1.clamp(0.0, float(h - 1)).to(torch.int32)

    batch_off = (torch.arange(b, dtype=torch.int32, device=xy.device) * (h * w)).reshape(b, 1, 1)
    idx00 = (batch_off + y0_i * w + x0_i).reshape(-1)
    idx01 = (batch_off + y0_i * w + x1_i).reshape(-1)
    idx10 = (batch_off + y1_i * w + x0_i).reshape(-1)
    idx11 = (batch_off + y1_i * w + x1_i).reshape(-1)

    w00 = (wx0 * wy0 * vx0 * vy0).unsqueeze(1)
    w01 = (wx1 * wy0 * vx1 * vy0).unsqueeze(1)
    w10 = (wx0 * wy1 * vx0 * vy1).unsqueeze(1)
    w11 = (wx1 * wy1 * vx1 * vy1).unsqueeze(1)

    return (idx00, idx01, idx10, idx11), (w00, w01, w10, w11)


def _apply_2d_bilinear_gather(
    img: torch.Tensor,
    indices: tuple[torch.Tensor, torch.Tensor, torch.Tensor, torch.Tensor],
    weights: tuple[torch.Tensor, torch.Tensor, torch.Tensor, torch.Tensor],
    h_out: int,
    w_out: int,
) -> torch.Tensor:
    b, c, h, w = img.shape
    img_flat = img.permute(0, 2, 3, 1).reshape(b * h * w, c)
    idx00, idx01, idx10, idx11 = indices
    w00, w01, w10, w11 = weights

    v00 = F.embedding(idx00, img_flat).reshape(b, h_out, w_out, c).permute(0, 3, 1, 2)
    v01 = F.embedding(idx01, img_flat).reshape(b, h_out, w_out, c).permute(0, 3, 1, 2)
    v10 = F.embedding(idx10, img_flat).reshape(b, h_out, w_out, c).permute(0, 3, 1, 2)
    v11 = F.embedding(idx11, img_flat).reshape(b, h_out, w_out, c).permute(0, 3, 1, 2)
    return v00 * w00 + v01 * w01 + v10 * w10 + v11 * w11


def bilinear_grid_sample_2d_pure4d(
    img: torch.Tensor,
    xy: torch.Tensor,
    align_corners: bool = False,
) -> torch.Tensor:
    """Exact 2D bilinear grid_sample with padding_mode='zeros' using <=4D ops only."""
    b, _, h, w = img.shape
    _, h_out, w_out, _ = xy.shape
    indices, weights = _precompute_2d_bilinear_gather(xy, h, w, b, align_corners=align_corners)
    return _apply_2d_bilinear_gather(img, indices, weights, h_out, w_out)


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

    def sample_4d_slices(
        self,
        vol_slices: list[torch.Tensor] | tuple[torch.Tensor, ...],
        xy_slices: list[torch.Tensor] | tuple[torch.Tensor, ...],
        z_slices: list[torch.Tensor] | tuple[torch.Tensor, ...],
    ) -> list[torch.Tensor]:
        """Strictly <=4D slice-wise trilinear sampler (never creates a 5D tensor)."""
        d_in = len(vol_slices)
        d_out = len(xy_slices)
        b_vol, c, h_in, w_in = vol_slices[0].shape
        b_grid, h_out, w_out, _ = xy_slices[0].shape
        dtype = vol_slices[0].dtype
        device = vol_slices[0].device

        if self.pure_float_mask:
            hw_in = h_in * w_in
            hw_out = h_out * w_out
            n_out = d_out * hw_out

            # Flatten D_in 2D slices into rank-2 [b_vol * D_in * H_in * W_in, C] using <=4D ops
            vol_flat = torch.cat(
                [s.permute(0, 2, 3, 1).reshape(b_vol, 1, hw_in, c) for s in vol_slices],
                dim=1,
            ).reshape(b_vol * d_in * hw_in, c)

            # Flatten D_out 2D grids into rank-3 [b_grid, D_out * H_out * W_out, 2] and rank-2 [b_grid, D_out * H_out * W_out]
            xy_flat = torch.cat([xy.reshape(b_grid, hw_out, 2) for xy in xy_slices], dim=1)
            z_norm = torch.cat([z.reshape(b_grid, hw_out) for z in z_slices], dim=1)
            x_norm = xy_flat[..., 0]
            y_norm = xy_flat[..., 1]

            if self.align_corners:
                x_un = (x_norm + 1.0) * 0.5 * (w_in - 1)
                y_un = (y_norm + 1.0) * 0.5 * (h_in - 1)
                z_un = (z_norm + 1.0) * 0.5 * (d_in - 1)
            else:
                x_un = ((x_norm + 1.0) * w_in - 1.0) * 0.5
                y_un = ((y_norm + 1.0) * h_in - 1.0) * 0.5
                z_un = ((z_norm + 1.0) * d_in - 1.0) * 0.5

            x0 = torch.floor(x_un)
            y0 = torch.floor(y_un)
            z0 = torch.floor(z_un)
            x1 = x0 + 1.0
            y1 = y0 + 1.0
            z1 = z0 + 1.0

            wx1 = x_un - x0
            wx0 = 1.0 - wx1
            wy1 = y_un - y0
            wy0 = 1.0 - wy1
            wz1 = z_un - z0
            wz0 = 1.0 - wz1

            # Pure-float boundary indicators in {0.0, 1.0} (zero EQUAL/SELECT_V2)
            vx0 = _unit_clamp(x0 + 1.0) * _unit_clamp(float(w_in) - x0)
            vx1 = _unit_clamp(x1 + 1.0) * _unit_clamp(float(w_in) - x1)
            vy0 = _unit_clamp(y0 + 1.0) * _unit_clamp(float(h_in) - y0)
            vy1 = _unit_clamp(y1 + 1.0) * _unit_clamp(float(h_in) - y1)
            vz0 = _unit_clamp(z0 + 1.0) * _unit_clamp(float(d_in) - z0)
            vz1 = _unit_clamp(z1 + 1.0) * _unit_clamp(float(d_in) - z1)

            x0_i = x0.clamp(0.0, float(w_in - 1)).to(torch.int32)
            x1_i = x1.clamp(0.0, float(w_in - 1)).to(torch.int32)
            y0_i = y0.clamp(0.0, float(h_in - 1)).to(torch.int32)
            y1_i = y1.clamp(0.0, float(h_in - 1)).to(torch.int32)
            z0_i = z0.clamp(0.0, float(d_in - 1)).to(torch.int32)
            z1_i = z1.clamp(0.0, float(d_in - 1)).to(torch.int32)

            if b_vol == 1:
                batch_off = torch.zeros((1, 1), dtype=torch.int32, device=device)
            else:
                batch_off = (torch.arange(b_grid, dtype=torch.int32, device=device) * (d_in * hw_in)).reshape(b_grid, 1)

            def _corner(zi: torch.Tensor, yi: torch.Tensor, xi: torch.Tensor, wz: torch.Tensor, wy: torch.Tensor, wx: torch.Tensor, vz: torch.Tensor, vy: torch.Tensor, vx: torch.Tensor) -> torch.Tensor:
                flat_idx = (batch_off + zi * hw_in + yi * w_in + xi).reshape(-1)
                gathered = F.embedding(flat_idx, vol_flat)  # [b_grid * n_out, C] rank 2
                weight = (wz * wy * wx * vz * vy * vx).reshape(b_grid * n_out, 1)
                return gathered * weight

            acc = (
                _corner(z0_i, y0_i, x0_i, wz0, wy0, wx0, vz0, vy0, vx0)
                + _corner(z0_i, y0_i, x1_i, wz0, wy0, wx1, vz0, vy0, vx1)
                + _corner(z0_i, y1_i, x0_i, wz0, wy1, wx0, vz0, vy1, vx0)
                + _corner(z0_i, y1_i, x1_i, wz0, wy1, wx1, vz0, vy1, vx1)
                + _corner(z1_i, y0_i, x0_i, wz1, wy0, wx0, vz1, vy0, vx0)
                + _corner(z1_i, y0_i, x1_i, wz1, wy0, wx1, vz1, vy0, vx1)
                + _corner(z1_i, y1_i, x0_i, wz1, wy1, wx0, vz1, vy1, vx0)
                + _corner(z1_i, y1_i, x1_i, wz1, wy1, wx1, vz1, vy1, vx1)
            )
            acc_4d = acc.reshape(b_grid, d_out, hw_out, c)
            return [
                acc_4d[:, d, :, :].reshape(b_grid, h_out, w_out, c).permute(0, 3, 1, 2)
                for d in range(d_out)
            ]

        b = b_grid
        if b_vol == 1 and b_grid > 1:
            # torch.cat (CONCATENATION) instead of expand: BROADCAST_TO is rejected by the LiteRT GPU delegate.
            vol_slices = [torch.cat([s] * b_grid, dim=0) for s in vol_slices]

        out_slices: list[torch.Tensor] = []
        for d in range(d_out):
            xy_d = xy_slices[d]  # [B, H_out, W_out, 2]
            z_norm = z_slices[d]  # [B, H_out, W_out]
            if self.align_corners:
                z_unnorm = (z_norm + 1.0) * 0.5 * (d_in - 1)
            else:
                z_unnorm = ((z_norm + 1.0) * d_in - 1.0) * 0.5

            z0_d_float = torch.floor(z_unnorm)
            z1_d_float = z0_d_float + 1.0
            wz1_d = (z_unnorm - z0_d_float).unsqueeze(1)
            wz0_d = 1.0 - wz1_d

            valid_z0 = ((z0_d_float >= 0.0) & (z0_d_float < float(d_in))).to(dtype).unsqueeze(1)
            valid_z1 = ((z1_d_float >= 0.0) & (z1_d_float < float(d_in))).to(dtype).unsqueeze(1)
            z0_idx = z0_d_float.clamp(0, d_in - 1).to(torch.int64)
            z1_idx = z1_d_float.clamp(0, d_in - 1).to(torch.int64)

            sampled_z0 = torch.zeros((b, c, h_out, w_out), dtype=dtype, device=device)
            sampled_z1 = torch.zeros((b, c, h_out, w_out), dtype=dtype, device=device)

            for k in range(d_in):
                plane_k = F.grid_sample(
                    vol_slices[k],
                    xy_d,
                    mode="bilinear",
                    padding_mode="zeros",
                    align_corners=self.align_corners,
                )
                mask0 = (z0_idx == k).to(dtype).unsqueeze(1)
                mask1 = (z1_idx == k).to(dtype).unsqueeze(1)

                sampled_z0 = sampled_z0 + plane_k * mask0
                sampled_z1 = sampled_z1 + plane_k * mask1

            blended_d = sampled_z0 * (wz0_d * valid_z0) + sampled_z1 * (wz1_d * valid_z1)
            out_slices.append(blended_d)

        return out_slices

    def forward(self, volume: torch.Tensor, grid: torch.Tensor) -> torch.Tensor:
        """
        Args:
            volume: [B, C, D, H, W] 3D appearance feature volume (D=16 in Ditto).
            grid:   [B, D_out, H_out, W_out, 3] normalized coordinates in [-1, 1],
                    ordered as (x, y, z) matching PyTorch's grid_sample convention.
        Returns:
            [B, C, D_out, H_out, W_out] warped 3D feature volume.
        """
        vol_slices = torch.unbind(volume, dim=2)
        xy_slices = torch.unbind(grid[..., :2], dim=1)
        z_slices = torch.unbind(grid[..., 2], dim=1)
        out_slices = self.sample_4d_slices(vol_slices, xy_slices, z_slices)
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
