#!/usr/bin/env python3
"""Quantizes Ditto's hubert_streaming.tflite (FP32 ~1.39 GiB) to INT8 weight-only (wi8_afp32)
so all 6 Ditto subgraphs fit well inside Google Play's 1.5 GB per-AI-pack and 4.0 GB total
Android App Bundle limits without changing FP32 [1, 6400] -> [19, 1024] tensor contracts.
"""

from __future__ import annotations

import argparse
from pathlib import Path
import shutil
import sys

import numpy as np

from inspect_tflite import inspect_tflite


def _run_hubert_interpreter(model_path: Path, audio_win: np.ndarray) -> np.ndarray:
    try:
        from ai_edge_litert.interpreter import Interpreter
    except ImportError:
        from tensorflow.lite.python.interpreter import Interpreter

    interp = Interpreter(model_path=str(model_path))
    interp.allocate_tensors()
    in_det = interp.get_input_details()[0]
    out_det = interp.get_output_details()[0]
    interp.set_tensor(in_det["index"], audio_win.astype(in_det["dtype"]))
    interp.invoke()
    return interp.get_tensor(out_det["index"]).copy()


def main() -> int:
    parser = argparse.ArgumentParser(description="Quantize Ditto hubert_streaming.tflite for Play AI Pack budget")
    parser.add_argument(
        "--hubert",
        type=Path,
        default=Path("artifacts/models/ditto-talkinghead-litert/hubert_streaming.tflite"),
    )
    parser.add_argument(
        "--recipe",
        choices=("weight_only_wi8_afp32", "dynamic_wi8_afp32"),
        default="weight_only_wi8_afp32",
    )
    parser.add_argument("--keep-backup", action="store_true")
    args = parser.parse_args()

    src = args.hubert.resolve()
    if not src.is_file():
        print(f"Missing HuBERT TFLite model: {src}", file=sys.stderr)
        return 2

    from ai_edge_quantizer import quantizer, recipe

    backup = src.with_name(src.stem + "_fp32.tflite.bak")
    tmp_out = src.with_name(src.stem + "_int8.tflite.tmp")

    shutil.copy2(src, backup)
    try:
        rng = np.random.default_rng(1234)
        sample_audio = (rng.standard_normal((1, 6400)).astype(np.float32) * 0.25)
        ref_out = _run_hubert_interpreter(backup, sample_audio)
        print(f"FP32 reference output shape={ref_out.shape}, finite={np.isfinite(ref_out).all()}")

        selected_recipe = (
            recipe.weight_only_wi8_afp32()
            if args.recipe == "weight_only_wi8_afp32"
            else recipe.dynamic_wi8_afp32()
        )
        print(f"Quantizing {src.name} with {args.recipe}...")
        qt = quantizer.Quantizer(float_model=str(backup), quantization_recipe=selected_recipe)
        # ai-edge-quantizer >= 0.5 returns a QuantizationResult instead of taking serialize_to_path.
        qt.quantize().export_model(str(tmp_out), overwrite=True)

        rc = inspect_tflite(str(tmp_out))
        if rc != 0:
            print("FAIL: Quantized HuBERT failed inspect_tflite audit.", file=sys.stderr)
            tmp_out.unlink(missing_ok=True)
            return rc

        q_out = _run_hubert_interpreter(tmp_out, sample_audio)
        if q_out.shape != ref_out.shape or not np.isfinite(q_out).all():
            print(f"FAIL: Invalid quantized output shape={q_out.shape}, finite={np.isfinite(q_out).all()}", file=sys.stderr)
            tmp_out.unlink(missing_ok=True)
            return 3

        max_diff = float(np.max(np.abs(ref_out - q_out)))
        cos_sim = float(
            np.dot(ref_out.ravel(), q_out.ravel())
            / (np.linalg.norm(ref_out.ravel()) * np.linalg.norm(q_out.ravel()) + 1e-12)
        )
        print(f"Parity check: shape={q_out.shape}, max_abs_diff={max_diff:.5f}, cosine_sim={cos_sim:.6f}")
        if cos_sim < 0.98:
            print(f"FAIL: Cosine similarity {cos_sim:.6f} below 0.98 threshold!", file=sys.stderr)
            tmp_out.unlink(missing_ok=True)
            return 4

        shutil.move(str(tmp_out), str(src))
        orig_mb = backup.stat().st_size / (1024 * 1024)
        new_mb = src.stat().st_size / (1024 * 1024)
        print(f"PASS: Quantized {src.name}: {orig_mb:.2f} MiB -> {new_mb:.2f} MiB")
        return 0
    finally:
        tmp_out.unlink(missing_ok=True)
        if not args.keep_backup and backup.is_file() and src.is_file():
            backup.unlink()


if __name__ == "__main__":
    sys.exit(main())
