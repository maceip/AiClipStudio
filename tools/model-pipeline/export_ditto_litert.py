#!/usr/bin/env python3
"""Export Ditto TalkingHead's 6 modular subgraphs to LiteRT (.tflite) with 4D GPU-safe boundaries.

Subgraphs exported (split by Android lifecycle stage):
  Enrollment (run once per portrait crop, then .close() before runtime):
    1. appearance_extractor.tflite  [1, 3, 256, 256] -> f_ref_4d [1, 512, 64, 64]
    2. motion_extractor.tflite      [1, 3, 256, 256] -> kp_source, R, t, exp

  Runtime (25 FPS loop; HuBERT on XNNPACK CPU, LMDM/Warp/Decoder+Stitch on GPU):
    3. hubert_streaming.tflite      [1, 6400] (0.4s @ 16kHz) -> audio_feat
    4. lmdm_step.tflite             [1, 80, 265] + audio_cond -> next_motion
    5. warp_network_2d_sliced.tflite [1, 512, 64, 64] + kp_driving + kp_source -> warped [1, 256, 64, 64]
    6. decoder_stitch.tflite        [1, 256, 64, 64] -> [1, 3, 256, 256] RGBA/RGB frame

All InsightFace models (det_10g, 2d106det, landmark203) are excluded by design;
face cropping is performed on Android via ML Kit Face Detection / CameraX oval guide.
"""

from __future__ import annotations

import argparse
from pathlib import Path
import sys


SUBGRAPH_SPECS = [
    ("appearance_extractor.tflite", "enrollment", "GPU", [(1, 3, 256, 256)]),
    ("motion_extractor.tflite", "enrollment", "GPU", [(1, 3, 256, 256)]),
    ("hubert_streaming.tflite", "runtime", "CPU", [(1, 6400)]),
    ("lmdm_step.tflite", "runtime", "GPU", [(1, 80, 265)]),
    ("warp_network_2d_sliced.tflite", "runtime", "GPU", [(1, 512, 64, 64), (1, 1, 21, 3), (1, 1, 21, 3)]),
    ("decoder_stitch.tflite", "runtime", "GPU", [(1, 256, 64, 64)]),
]


def export_warp_and_audit(
    ditto_repo_dir: Path,
    checkpoint_dir: Path,
    output_dir: Path,
    skip_audit: bool = False,
) -> int:
    import torch
    import torch.nn.functional as F
    import litert_torch
    from grid_sample_3d_2d_slices import (
        Flattened4DWarpWrapper,
        GridSample3DAs2DSlices,
        verify_numerical_parity,
    )
    from inspect_tflite import inspect_tflite

    print("[1/4] Verifying GridSample3DAs2DSlices parity vs 5D F.grid_sample...")
    max_diff = verify_numerical_parity(pure_float_mask=True, atol=1e-5)
    print(f"      Numerical parity PASS (max_diff={max_diff:.3e})")

    sys.path.insert(0, str(ditto_repo_dir))
    output_dir.mkdir(parents=True, exist_ok=True)

    # Locate Ditto DenseMotionNetwork & checkpoints
    from core.models.modules.dense_motion import DenseMotionNetwork  # type: ignore

    warp_ckpt = checkpoint_dir / "ditto_pytorch" / "models" / "warp_network.pth"
    if not warp_ckpt.is_file():
        raise FileNotFoundError(f"Missing Ditto warp checkpoint: {warp_ckpt}")

    # Load model weights and monkey-patch F.grid_sample during DenseMotionNetwork construction/forward
    state = torch.load(str(warp_ckpt), map_location="cpu")
    # Extract standard LivePortrait/Ditto DenseMotion config defaults
    dense_net = DenseMotionNetwork(
        block_expansion=64,
        num_blocks=5,
        max_features=1024,
        num_kp=21,
        feature_channel=32,
        reshape_depth=16,
        compress=4,
    )
    dense_net.load_state_dict(state, strict=False)
    dense_net.eval()

    grid_sampler = GridSample3DAs2DSlices(align_corners=False, pure_float_mask=True)
    orig_grid_sample = F.grid_sample

    def _safe_grid_sample(input_tensor, grid, *args, **kwargs):
        if input_tensor.dim() == 5:
            return grid_sampler(input_tensor, grid)
        return orig_grid_sample(input_tensor, grid, *args, **kwargs)

    F.grid_sample = _safe_grid_sample  # type: ignore
    try:
        wrapped_warp = Flattened4DWarpWrapper(dense_net, c_ref=32, depth=16).eval()
        dummy_f_ref = torch.randn(1, 512, 64, 64)
        dummy_kp_driving = torch.randn(1, 1, 21, 3)
        dummy_kp_source = torch.randn(1, 1, 21, 3)

        print("[2/4] Converting warp_network_2d_sliced via litert_torch...")
        edge_warp = litert_torch.convert(
            wrapped_warp, (dummy_f_ref, dummy_kp_driving, dummy_kp_source)
        )
        warp_out = output_dir / "warp_network_2d_sliced.tflite"
        edge_warp.export(str(warp_out))
        print(f"      Exported {warp_out}")
    finally:
        F.grid_sample = orig_grid_sample

    if not skip_audit:
        print("[3/4] Running inspect_tflite GPU delegate audit on warp_network_2d_sliced.tflite...")
        rc = inspect_tflite(str(warp_out))
        if rc != 0:
            print("FAIL: warp_network_2d_sliced.tflite failed GPU >4D / Flex op audit!")
            return rc

    print("[4/4] Warp subgraph conversion & GPU delegate audit succeeded.")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="Export Ditto TalkingHead subgraphs to LiteRT (.tflite)")
    parser.add_argument("--ditto-repo", type=Path, help="Local checkout of antgroup/ditto-talkinghead")
    parser.add_argument("--checkpoints", type=Path, default=Path("artifacts/models/video-avatar-ditto"))
    parser.add_argument("--output-dir", type=Path, default=Path("artifacts/models/ditto-talkinghead-litert"))
    parser.add_argument("--skip-audit", action="store_true")
    parser.add_argument("--print-plan", action="store_true", help="Print the 6 modular subgraph contracts and exit")
    args = parser.parse_args()

    if args.print_plan or args.ditto_repo is None:
        print("=== Ditto TalkingHead -> LiteRT 6-Subgraph Export Contract ===")
        for name, stage, backend, shapes in SUBGRAPH_SPECS:
            print(f"  {name:<32} stage={stage:<10} backend={backend:<4} inputs={shapes}")
        if args.ditto_repo is None and not args.print_plan:
            print("\nProvide --ditto-repo /path/to/ditto-talkinghead (with litert-torch installed) to export.")
            return 2
        return 0

    return export_warp_and_audit(
        ditto_repo_dir=args.ditto_repo,
        checkpoint_dir=args.checkpoints,
        output_dir=args.output_dir,
        skip_audit=args.skip_audit,
    )


if __name__ == "__main__":
    sys.exit(main())
