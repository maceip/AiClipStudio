#!/usr/bin/env python3
"""Regression tests for the SELECT-free Ditto export rewrites."""

from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parent))

import torch
import torch.nn.functional as F

from export_ditto_litert import _mish_gpu_safe_fn, _stitching_network_gpu_safe
from grid_sample_3d_2d_slices import GridSample3DAs2DSlices


class DittoGpuSafeRewritesTest(unittest.TestCase):
    def test_mish_rewrite_matches_reference_and_is_finite(self):
        x = torch.linspace(-100.0, 100.0, 20001, dtype=torch.float32)
        expected = F.mish(x)
        actual = _mish_gpu_safe_fn(x)
        self.assertTrue(torch.isfinite(actual).all().item())
        self.assertLessEqual(float((expected - actual).abs().max()), 2e-6)

    def test_mish_rewrite_does_not_overflow_for_large_magnitudes(self):
        x = torch.tensor([-1000.0, -100.0, 0.0, 100.0, 1000.0], dtype=torch.float32)
        actual = _mish_gpu_safe_fn(x)
        self.assertTrue(torch.isfinite(actual).all().item())
        self.assertAlmostEqual(float(actual[0]), 0.0, places=6)
        self.assertAlmostEqual(float(actual[-1]), 1000.0, places=3)

    def test_stitching_rewrite_matches_indexed_reference(self):
        class DummyStitch(torch.nn.Module):
            def _forward(self, x):
                return torch.tanh(x[:, :69] + 0.01)

        torch.manual_seed(7)
        batch, num_kp = 1, 21
        kp_source = torch.randn(batch, num_kp, 3) * 0.2
        kp_driving = torch.randn(batch, num_kp, 3) * 0.2
        stitch = DummyStitch()

        delta = stitch._forward(torch.cat([kp_source.view(batch, -1), kp_driving.view(batch, -1)], dim=1))
        delta_exp = delta[..., : 3 * num_kp].reshape(batch, num_kp, 3)
        delta_tx_ty = delta[..., 3 * num_kp : 3 * num_kp + 2].reshape(batch, 1, 2)
        delta_xyz = torch.zeros_like(delta_exp)
        delta_xyz[:, :, :2] = delta_tx_ty
        expected = kp_driving + delta_exp + delta_xyz

        actual = _stitching_network_gpu_safe(stitch, kp_source, kp_driving)
        self.assertTrue(torch.equal(expected, actual))

    def test_grid_sample_sliced_parity_with_pure_float_masks(self):
        torch.manual_seed(11)
        volume = torch.randn(1, 32, 16, 64, 64)
        grid = torch.empty(1, 16, 64, 64, 3).uniform_(-1.1, 1.1)
        expected = F.grid_sample(volume, grid, mode="bilinear", padding_mode="zeros", align_corners=False)
        actual = GridSample3DAs2DSlices(align_corners=False, pure_float_mask=True)(volume, grid)
        self.assertLessEqual(float((expected - actual).abs().max()), 1e-5)


if __name__ == "__main__":
    unittest.main()
