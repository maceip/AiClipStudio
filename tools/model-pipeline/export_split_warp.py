"""Partition an installed Ditto warp without changing its public inputs or final features."""

import argparse
import copy
from pathlib import Path

import flatbuffers
import numpy as np
from ai_edge_litert import schema_py_generated as s
from ai_edge_litert.interpreter import Interpreter

from export_warp_hourglass import export


def unpack(data):
    return s.ModelT.InitFromObj(s.Model.GetRootAsModel(data, 0))


def pack(model):
    graph, = model.subgraphs
    signature = s.SignatureDefT()
    signature.signatureKey = "serving_default"

    def bindings(prefix, tensors):
        result = []
        for i, tensor in enumerate(tensors):
            if graph.tensors[tensor].type != s.TensorType.FLOAT32:
                raise ValueError("Split requires FP32 boundaries")
            item = s.TensorMapT()
            item.name, item.tensorIndex = f"{prefix}_{i}", int(tensor)
            result.append(item)
        return result

    signature.inputs = bindings("args", graph.inputs)
    signature.outputs = bindings("output", graph.outputs)
    model.signatureDefs = [signature]
    model.metadata = model.metadataBuffer = None
    builder = flatbuffers.Builder(1024)
    builder.Finish(model.Pack(builder), file_identifier=b"TFL3")
    return bytes(builder.Output())


def partition(model, ops, inputs, outputs):
    graph, = model.subgraphs
    result = copy.copy(model)
    part = copy.copy(graph)
    result.subgraphs = [part]
    result.buffers = [model.buffers[0]]
    part.tensors = []
    indices = {-1: -1}
    available = set(inputs)

    def use(i):
        if i not in indices:
            t = copy.copy(graph.tensors[i])
            buf = model.buffers[t.buffer]
            if buf.data is not None and buf.data.size:
                t.buffer = len(result.buffers)
                result.buffers.append(buf)
            else:
                if i not in available:
                    raise ValueError(f"Unbound tensor {i} at split")
                t.buffer = 0
            indices[i] = len(part.tensors)
            part.tensors.append(t)
        return indices[i]

    part.inputs = [use(i) for i in inputs]
    part.operators = []
    for original in ops:
        op = copy.copy(original)
        if op.intermediates is not None and len(op.intermediates):
            raise ValueError("Unexpected scratch tensors")
        op.inputs = [use(i) for i in original.inputs]
        available.update(original.outputs)
        op.outputs = [use(i) for i in original.outputs]
        part.operators.append(op)
    part.outputs = [use(i) for i in outputs]
    return pack(result)


def split(data):
    model = unpack(data)
    graph, = model.subgraphs
    ops = graph.operators

    def match(code, shape):
        index, = [i for i, op in enumerate(ops)
                  if model.operatorCodes[op.opcodeIndex].builtinCode == code
                  and tuple(graph.tensors[op.inputs[0]].shape) == shape]
        return index

    first = match(s.BuiltinOperator.CONV_2D, (16, 64, 64, 110))
    last = match(s.BuiltinOperator.SOFTMAX, (16, 64, 64, 22))
    # Both device graphs have two skip connections spanning the entire hourglass.
    produced = {j for op in ops[:last + 1] for j in op.outputs}
    consumed = {j for op in ops[last + 1:] for j in op.inputs}
    edges = produced & consumed

    def edge(shape):
        tensor, = [j for j in edges if tuple(graph.tensors[j].shape) == shape]
        return tensor

    mask, occlusion = edge((16, 64, 64, 22)), edge((16, 64, 64, 142))
    residual = [edge((16, 32, 64, 64)), edge((21, 3))]
    front = partition(model, ops[:first], graph.inputs, [ops[first].inputs[0], *residual])
    back = partition(model, ops[last + 1:], [mask, occlusion, *residual], graph.outputs)
    return front, pack(unpack(export(data, True))), back


def run(data, *values):
    engine = Interpreter(model_content=data, num_threads=4)
    engine.allocate_tensors()
    args = engine.get_input_details()
    inputs = {f"args_{i}": v.reshape(t["shape"]) for i, (t, v) in
              enumerate(zip(args, values, strict=True))}
    result = engine.get_signature_runner("serving_default")(**inputs)
    if not all(np.isfinite(v).all() for v in result.values()):
        raise ValueError("Nonfinite features")
    return [result[f"output_{i}"] for i in range(len(result))]


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("warp", type=Path)
    cli.add_argument("enrollment", type=Path, help="Contains f_ref.bin and c_ref.bin")
    cli.add_argument("output", type=Path, help="New versioned directory; never overwrite a staged model")
    args = cli.parse_args()
    original = args.warp.read_bytes()
    front, tiled, back = split(original)
    features = np.fromfile(args.enrollment / "f_ref.bin", dtype="<f4")
    source, canonical = np.fromfile(args.enrollment / "c_ref.bin", dtype="<f4").reshape(2, 63)
    # A neutral pass alone could mask broken driving/source order or missing keypoint deltas.
    for driving in (source, canonical):
        reference, = run(original, features, driving, source)
        volume, skip, delta = run(front, features, driving, source)
        mask, occlusion = run(tiled, volume)
        reconstructed, = run(back, mask, occlusion, skip, delta)
        print("Maximum absolute full warp error:", np.abs(reference - reconstructed).max())
        np.testing.assert_allclose(reference, reconstructed, rtol=1e-5, atol=1e-5)
    args.output.mkdir()
    for name, contents in (("front", front), ("tiled", tiled), ("back", back)):
        (args.output / f"{name}.tflite").write_bytes(contents)
