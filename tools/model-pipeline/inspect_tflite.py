#!/usr/bin/env python3
"""LiteRT (.tflite) Op & Tensor Rank Auditor for GPU Delegate Compatibility.

Flags:
  - Any tensor (input, intermediate, output) with rank > 4 (LiteRT GPU delegate rejects/falls back).
  - Any Select TF / Flex op (Flex*) that forces CPU fallback.
  - Warning ops (EQUAL, NOT_EQUAL, SELECT, SELECT_V2, GATHER_ND, etc.) that may split GPU delegation.
"""

from __future__ import annotations

from collections import Counter
from pathlib import Path
import sys

try:
    from ai_edge_litert.interpreter import Interpreter, OpResolverType
except ImportError:
    try:
        from ai_edge_litert.interpreter import Interpreter
        OpResolverType = None
    except ImportError:
        from tensorflow.lite.python.interpreter import Interpreter
        OpResolverType = None


GPU_WARN_OPS = {
    "EQUAL",
    "NOT_EQUAL",
    "SELECT",
    "SELECT_V2",
    "WHERE",
    "GATHER_ND",
    "SCATTER_ND",
    "UNIQUE",
    "NON_MAX_SUPPRESSION_V4",
    "NON_MAX_SUPPRESSION_V5",
}


def inspect_tflite(model_path: str, strict_gpu: bool = False) -> int:
    kwargs = {"model_path": model_path}
    if OpResolverType is not None:
        kwargs["experimental_op_resolver_type"] = OpResolverType.BUILTIN_WITHOUT_DEFAULT_DELEGATES
    interpreter = Interpreter(**kwargs)
    interpreter.allocate_tensors()

    tensor_details = {t["index"]: t for t in interpreter.get_tensor_details()}
    ops = interpreter._get_ops_details()

    op_counts: Counter[str] = Counter()
    high_rank_tensors = []
    flex_ops = []
    warn_ops = []

    for idx, t in tensor_details.items():
        shape = list(t.get("shape", []))
        if len(shape) > 4:
            high_rank_tensors.append((idx, t["name"], shape, str(t["dtype"])))

    for op in ops:
        op_name = op["op_name"]
        op_counts[op_name] += 1

        if op_name.startswith("Flex"):
            flex_ops.append((op["index"], op_name))
        elif op_name in GPU_WARN_OPS:
            in_shapes = [
                list(tensor_details[i]["shape"])
                for i in op["inputs"]
                if i in tensor_details
            ]
            warn_ops.append((op["index"], op_name, in_shapes))

    size_bytes = Path(model_path).stat().st_size if Path(model_path).is_file() else 0
    inputs = [(d["name"], list(d["shape"]), str(d["dtype"].__name__)) for d in interpreter.get_input_details()]
    outputs = [(d["name"], list(d["shape"]), str(d["dtype"].__name__)) for d in interpreter.get_output_details()]

    print(f"=== Model: {model_path} ({size_bytes / (1024 * 1024):.2f} MiB) ===")
    print(f"Total ops: {len(ops)} | Total tensors: {len(tensor_details)}")
    print(f"Inputs:  {inputs}")
    print(f"Outputs: {outputs}\n")

    print("--- Operator Histogram ---")
    for name, count in op_counts.most_common():
        print(f"  {name:<28} {count}")

    print("\n--- >4D Tensor Check ---")
    if not high_rank_tensors:
        print("  PASS: 0 tensors with rank > 4.")
    else:
        print(f"  FAIL: Found {len(high_rank_tensors)} tensors with rank > 4:")
        for idx, name, shape, dtype in high_rank_tensors[:20]:
            print(f"    [tensor {idx}] shape={shape} dtype={dtype} name={name}")

    print("\n--- Select TF (Flex) Op Check ---")
    if not flex_ops:
        print("  PASS: 0 Flex ops.")
    else:
        print(f"  FAIL: Found {len(flex_ops)} Flex ops: {flex_ops[:10]}")

    print("\n--- GPU Delegate Warning Ops ---")
    if not warn_ops:
        print("  PASS: 0 high-risk GPU fallback ops.")
    else:
        print(f"  WARN: Found {len(warn_ops)} ops that may split GPU delegation:")
        for op_idx, name, shapes in warn_ops[:15]:
            print(f"    [op {op_idx}] {name} input_shapes={shapes}")

    has_errors = bool(high_rank_tensors or flex_ops or (strict_gpu and warn_ops))
    return 1 if has_errors else 0


if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser(description="Audit .tflite files for LiteRT GPU delegate compatibility")
    parser.add_argument("targets", nargs="*", default=["warp_network_2d_sliced.tflite"])
    parser.add_argument(
        "--strict-gpu",
        action="store_true",
        help="Fail when GPU delegation warning ops (SELECT/EQUAL/GATHER_ND/etc.) are present.",
    )
    args = parser.parse_args()

    exit_code = 0
    for target in args.targets:
        p = Path(target)
        if p.is_dir():
            for f in sorted(p.glob("*.tflite")):
                exit_code |= inspect_tflite(str(f), strict_gpu=args.strict_gpu)
        else:
            exit_code |= inspect_tflite(str(p), strict_gpu=args.strict_gpu)
    sys.exit(exit_code)
