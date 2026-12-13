"""Expose Ditto's native RGB output without retraining or changing the installed model."""

import argparse
from pathlib import Path

import flatbuffers
import numpy as np
from ai_edge_litert import schema_py_generated as schema
from ai_edge_litert.interpreter import Interpreter


def native_decoder(data):
    model = schema.ModelT.InitFromObj(schema.Model.GetRootAsModel(data, 0))
    graph, = model.subgraphs
    signature, = model.signatureDefs
    output, = graph.outputs
    binding, = signature.outputs
    if binding.tensorIndex != output or binding.name != b"output_0":
        raise ValueError("Unexpected Ditto signature")
    ops = schema.BuiltinOperator
    index = output
    # Walk the actual graph, not tensor numbers (the two device exports differ).
    for op, code, shape in zip(reversed(graph.operators[-3:]),
                               (ops.TRANSPOSE, ops.RESIZE_BILINEAR, ops.TRANSPOSE),
                               ((1, 3, 256, 256), (1, 256, 256, 3), (1, 512, 512, 3)),
                               strict=True):
        tensor = graph.tensors[index]
        if (model.operatorCodes[op.opcodeIndex].builtinCode != code or
                list(op.outputs) != [index] or tuple(tensor.shape) != shape or
                tensor.type != schema.TensorType.FLOAT32):
            raise ValueError("Not a Ditto decoder with a final 2:1 RGB reduction")
        if code == ops.RESIZE_BILINEAR:
            if op.builtinOptions.alignCorners or not op.builtinOptions.halfPixelCenters:
                raise ValueError("Unexpected resampling grid")
        index = op.inputs[0]
    native = graph.tensors[index]
    if tuple(native.shape) != (1, 3, 512, 512) or native.type != schema.TensorType.FLOAT32:
        raise ValueError("Missing native NCHW output")
    graph.operators = graph.operators[:-3]
    graph.outputs = [int(index)]
    binding.tensorIndex = int(index)
    builder = flatbuffers.Builder(len(data))
    builder.Finish(model.Pack(builder), file_identifier=b"TFL3")
    return bytes(builder.Output())


def decode(model, features):
    interpreter = Interpreter(model_content=model, num_threads=4)
    interpreter.allocate_tensors()
    rgb = interpreter.get_signature_runner("serving_default")(args_0=features)["output_0"]
    if not np.isfinite(rgb).all():
        raise ValueError("Non-finite decoder output")
    return rgb


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("candidate", type=Path)
    parser.add_argument("features", type=Path, help="One raw little-endian FP32 warp output")
    args = parser.parse_args()
    original = args.source.read_bytes()
    candidate = native_decoder(original)
    features = np.fromfile(args.features, dtype="<f4").reshape(1, 256, 64, 64)
    reference = decode(original, features)
    native = decode(candidate, features)
    # Half-pixel bilinear sampling at exactly 2:1 averages each 2x2 cell.
    reduced = native.reshape(1, 3, 256, 2, 256, 2).mean(axis=(3, 5))
    np.testing.assert_allclose(reference, reduced, atol=1e-6, rtol=1e-6)
    print("Max absolute difference after reduction:", np.abs(reference - reduced).max())
    with args.candidate.open("xb") as f:
        f.write(candidate)
