"""Export the depth-sliced Ditto warp hourglass as a single batch-one GPU probe.

This is a subgraph, not a replacement for warp_network_2d_sliced.tflite.
The two outputs feed the deformation field and the occlusion branch respectively.
"""

import argparse
import copy
from pathlib import Path

import flatbuffers
import numpy as np
from ai_edge_litert import schema_py_generated as s
from ai_edge_litert.interpreter import Interpreter


def export(data, tiled):
    model = s.ModelT.InitFromObj(s.Model.GetRootAsModel(data, 0))
    graph, = model.subgraphs
    codes = s.BuiltinOperator
    tensors = graph.tensors

    def kind(op):
        return model.operatorCodes[op.opcodeIndex].builtinCode

    start, = [i for i, op in enumerate(graph.operators) if kind(op) == codes.CONV_2D
              and tuple(tensors[op.inputs[0]].shape) == (16, 64, 64, 110)]
    stop, = [i for i, op in enumerate(graph.operators) if kind(op) == codes.SOFTMAX
             and tuple(tensors[op.outputs[0]].shape) == (16, 64, 64, 22)]
    block = graph.operators[start:stop + 1]
    source = block[0].inputs[0]
    mask = block[-1].outputs[0]
    consumers = {i for op in graph.operators[stop + 1:] for i in op.inputs}
    occlusion, = [op.outputs[0] for op in block if op.outputs[0] in consumers and op.outputs[0] != mask]
    if tuple(tensors[occlusion].shape) != (16, 64, 64, 142):
        raise ValueError("Unexpected occlusion feature shape")
    graph.inputs, graph.outputs = [source], [mask, occlusion]
    model.signatureDefs = model.metadata = model.metadataBuffer = None
    original_shapes = [tuple(map(int, t.shape)) if t.shape is not None else () for t in tensors]
    ops = []

    def tensor(shape, values=None):
        t = s.TensorT()
        t.name = f"tile_{len(tensors)}"
        t.shape = shape
        t.hasRank = True
        t.type = s.TensorType.FLOAT32
        if values is not None:
            t.type = s.TensorType.INT32
            b = s.BufferT()
            b.data = np.asarray(values, dtype="<i4").ravel().view(np.uint8)
            t.buffer = len(model.buffers)
            model.buffers.append(b)
        tensors.append(t)
        return len(tensors) - 1

    def vector(values):
        return tensor([len(values)], values)

    def emit(code, inputs, shape, output=None):
        entry = next((i for i, c in enumerate(model.operatorCodes) if c.builtinCode == code), None)
        if entry is None:
            c = s.OperatorCodeT()
            c.builtinCode = c.deprecatedBuiltinCode = code
            entry = len(model.operatorCodes)
            model.operatorCodes.append(c)
        op = s.OperatorT()
        op.opcodeIndex = entry
        op.inputs = inputs
        op.outputs = [tensor(shape) if output is None else output]
        if code == codes.PAD:
            op.builtinOptionsType = s.BuiltinOptions.PadOptions
            op.builtinOptions = s.PadOptionsT()
        ops.append(op)
        return op.outputs[0]

    def reshape(index, shape, output=None):
        return emit(codes.RESHAPE, [index, vector(shape)], shape, output)

    def fold(index):
        d, h, w, c = original_shapes[index]
        tensors[index].shape = [1, d * h, w, c]
        tensors[index].shapeSignature = None

    if tiled:
        fold(source)
    for original in block:
        op = copy.deepcopy(original)
        code = kind(op)
        x = op.inputs[0]
        y, = op.outputs
        if not tiled:
            ops.append(op)
            continue
        fold(y)
        d, h, w, c = original_shapes[y]
        if code == codes.CONV_2D:
            _, kh, kw, channels = original_shapes[op.inputs[1]]
            if (kh != kw or kh not in (3, 7) or original_shapes[x] != (d, h, w, channels)
                    or op.builtinOptions.padding != s.Padding.SAME or op.builtinOptions.dilationHFactor != 1):
                raise ValueError("Expected SAME spatial convolution")
            # A single radius of zeros separates consecutive planes. Discard the
            # gutter outputs before skip connections, pooling or subsequent layers.
            gap = kh // 2
            rows = reshape(x, [1, d, h * w, channels])
            pad = tensor([4, 2], [[0, 0], [0, 0], [0, gap * w], [0, 0]])
            padded = emit(codes.PAD, [rows, pad], [1, d, (h + gap) * w, channels])
            op.inputs = [reshape(padded, [1, d * (h + gap), w, channels]), *op.inputs[1:]]
            op.outputs = [tensor([1, d * (h + gap), w, c])]
            ops.append(op)
            rows = reshape(op.outputs[0], [1, d, (h + gap) * w, c])
            size = [1, d, h * w, c]
            valid = emit(codes.SLICE, [rows, vector([0] * 4), vector(size)], size)
            reshape(valid, tensors[y].shape, y)
            continue
        if code == codes.SLICE:
            begin = np.frombuffer(model.buffers[tensors[op.inputs[1]].buffer].data, dtype="<i4")
            if np.any(begin[1:]) or original_shapes[x][1:] != (h, w, c):
                raise ValueError("Expected depth-only slice")
            op.inputs = [x, vector([0, int(begin[0]) * h, 0, 0]), vector(tensors[y].shape)]
        elif code == codes.CONCATENATION and op.builtinOptions.axis == 0:
            op.builtinOptions.axis = 1
            for index in op.inputs:
                fold(index)
        elif code == codes.RESIZE_NEAREST_NEIGHBOR:
            if op.builtinOptions.alignCorners or original_shapes[x] != (d, h // 2, w // 2, c):
                raise ValueError("Expected exact 2x resize")
            op.inputs = [x, vector([d * h, w])]
        elif code not in (codes.ADD, codes.MUL, codes.SUB, codes.AVERAGE_POOL_2D,
                          codes.CONCATENATION, codes.SOFTMAX):
            raise ValueError(f"Unexpected hourglass operator {code}")
        ops.append(op)

    # Drop unrelated warp operators and their weights, keeping tensor references dense.
    used = sorted({int(i) for op in ops for i in (*op.inputs, *op.outputs)})
    remap = {old: new for new, old in enumerate(used)}
    graph.tensors = [tensors[i] for i in used]
    buffers = [model.buffers[0]]
    for i, t in zip(used, graph.tensors, strict=True):
        buf = model.buffers[t.buffer]
        t.buffer = 0
        if buf.data is not None and len(buf.data):
            t.buffer = len(buffers)
            buffers.append(buf)
    model.buffers = buffers
    graph.inputs = [remap[source]]
    graph.outputs = [remap[mask], remap[occlusion]]
    graph.operators = ops
    for op in ops:
        op.inputs = [remap[i] for i in op.inputs]
        op.outputs = [remap[i] for i in op.outputs]
    builder = flatbuffers.Builder(len(data))
    builder.Finish(model.Pack(builder), file_identifier=b"TFL3")
    return bytes(builder.Output())


def run(data, inputs):
    engine = Interpreter(model_content=data, num_threads=4)
    engine.allocate_tensors()
    arg, = engine.get_input_details()
    engine.set_tensor(arg["index"], inputs.reshape(arg["shape"]))
    engine.invoke()
    return [engine.get_tensor(t["index"]).ravel() for t in engine.get_output_details()]


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("warp", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    data = args.warp.read_bytes()
    original = export(data, False)
    tiled = export(data, True)
    inputs = np.random.default_rng(7).standard_normal((16, 64, 64, 110), dtype=np.float32)
    for a, b in zip(run(original, inputs), run(tiled, inputs), strict=True):
        if not np.isfinite(a).all() or not np.isfinite(b).all():
            raise ValueError("Nonfinite features")
        print("Values:", a.size, "max absolute error:", np.abs(a - b).max())
        np.testing.assert_allclose(a, b, atol=1e-5, rtol=1e-5)
    with args.output.open("xb") as f:
        f.write(tiled)
