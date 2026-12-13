"""Export a separate LiteRT warp candidate. Check CPU parity before device trials."""
import argparse
import copy
from pathlib import Path

import flatbuffers
import numpy as np
from ai_edge_litert import schema_py_generated as schema
from ai_edge_litert.interpreter import Interpreter


def rewrite(data):
    model = schema.ModelT.InitFromObj(schema.Model.GetRootAsModel(data, 0))
    graph, = model.subgraphs
    ops = schema.BuiltinOperator
    indices = {}
    for code in (ops.MAXIMUM, ops.MINIMUM):
        entry = schema.OperatorCodeT()
        entry.builtinCode = entry.deprecatedBuiltinCode = code
        indices[code] = len(model.operatorCodes)
        model.operatorCodes.append(entry)
    constants = []
    for value in (0, 1):
        buf = schema.BufferT()
        buf.data = np.array([value], dtype='<f4').view(np.uint8)
        tensor = schema.TensorT()
        tensor.name = f"warp_clamp_{value}"
        tensor.type = schema.TensorType.FLOAT32
        tensor.shape = [1]
        tensor.buffer = len(model.buffers)
        model.buffers.append(buf)
        constants.append(len(graph.tensors))
        graph.tensors.append(tensor)
    result = []
    count = 0
    for op in graph.operators:
        if model.operatorCodes[op.opcodeIndex].builtinCode != ops.RELU_0_TO_1:
            result.append(op)
            continue
        mid = len(graph.tensors)
        tensor = copy.deepcopy(graph.tensors[op.outputs[0]])
        if tensor.type != schema.TensorType.FLOAT32:
            raise ValueError("Only FP32 clamps are supported")
        tensor.name = f"warp_mid_{count}"
        graph.tensors.append(tensor)
        for code, source, bound, dest in (
            (ops.MAXIMUM, op.inputs[0], constants[0], mid),
            (ops.MINIMUM, mid, constants[1], op.outputs[0]),
        ):
            piece = schema.OperatorT()
            piece.opcodeIndex = indices[code]
            piece.inputs = [source, bound]
            piece.outputs = [dest]
            piece.builtinOptionsType = schema.BuiltinOptions.MaximumMinimumOptions
            piece.builtinOptions = schema.MaximumMinimumOptionsT()
            result.append(piece)
        count += 1
    if not count:
        raise ValueError("No RELU_0_TO_1 operators found")
    graph.operators = result
    builder = flatbuffers.Builder(1024)
    builder.Finish(model.Pack(builder), file_identifier=b'TFL3')
    print(f"Replaced {count} clamps")
    return bytes(builder.Output())


def evaluate(data):
    engine = Interpreter(model_content=data, num_threads=4)
    engine.allocate_tensors()
    for seed in (7, 21):
        rng = np.random.default_rng(seed)
        for arg in engine.get_input_details():
            engine.set_tensor(arg['index'], rng.uniform(-0.4, 0.4, arg['shape']).astype(np.float32))
        engine.invoke()
        output = engine.get_tensor(engine.get_output_details()[0]['index'])
        if not np.isfinite(output).all():
            raise ValueError("Nonfinite features")
        yield output


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path)
    parser.add_argument('candidate', type=Path)
    args = parser.parse_args()
    original = args.source.read_bytes()
    candidate = rewrite(original)
    for ref, out in zip(evaluate(original), evaluate(candidate), strict=True):
        print("Max absolute feature difference", np.abs(ref - out).max())
        np.testing.assert_allclose(ref, out, atol=1e-6, rtol=1e-6)
    with args.candidate.open("xb") as file:
        file.write(candidate)
