"""Extract the largest FP32 warp convolution as a one-depth-slice microbenchmark."""
import argparse
import math
from pathlib import Path

import flatbuffers
from ai_edge_litert import schema_py_generated as schema


def extract(data):
    model = schema.ModelT.InitFromObj(schema.Model.GetRootAsModel(data, 0))
    graph, = model.subgraphs
    conv = [op for op in graph.operators if
            model.operatorCodes[op.opcodeIndex].builtinCode == schema.BuiltinOperator.CONV_2D
            and graph.tensors[op.inputs[0]].shape[0] > 1]
    op = max(conv, key=lambda o: math.prod(map(int, graph.tensors[o.outputs[0]].shape))
             * math.prod(map(int, graph.tensors[o.inputs[1]].shape[1:])))
    src, weight, bias = op.inputs
    dst, = op.outputs
    graph.tensors = [graph.tensors[i] for i in (src, weight, bias, dst)]
    buffers = [model.buffers[0]]
    for index, tensor in enumerate(graph.tensors):
        if tensor.type != schema.TensorType.FLOAT32:
            raise ValueError("Expected floating point graph")
        if index in (0, 3):
            tensor.shape = [1, *tensor.shape[1:]]
            tensor.shapeSignature = None
            tensor.buffer = 0
        else:
            buffers.append(model.buffers[tensor.buffer])
            tensor.buffer = len(buffers) - 1
    model.buffers = buffers
    model.metadata = model.metadataBuffer = model.signatureDefs = None
    model.operatorCodes = [model.operatorCodes[op.opcodeIndex]]
    op.opcodeIndex = 0
    op.inputs, op.outputs = [0, 1, 2], [3]
    graph.inputs, graph.outputs, graph.operators = [0], [3], [op]
    builder = flatbuffers.Builder(1024)
    builder.Finish(model.Pack(builder), file_identifier=b'TFL3')
    return bytes(builder.Output())


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path)
    parser.add_argument('output', type=Path)
    args = parser.parse_args()
    candidate = extract(args.source.read_bytes())
    with args.output.open('xb') as f:
        f.write(candidate)
