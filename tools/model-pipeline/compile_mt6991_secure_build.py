#!/usr/bin/env python3
"""
Reproducible MediaTek Dimensity MT6991 (NeuroPilot v8.2.30 / ai-edge-litert 2.4.1) AOT compiler
for secure.build (`devuser@secure.build`, `/data/work/clipstudio-aot`).

Compiles:
1. `gemma-4-E2B-it_MediaTek_MT6991.litertlm` from `litert-community/gemma-4-E2B-it-litert-lm`
   (`gemma-4-E2B-it_NPU_Uncompiled.litertlm`), applying bit-exact INT2->INT4 constant buffer
   unpacking (`max_diff == 0.0`) on `Section3_TFLiteModel_tf_lite_prefill_decode.tflite` and
   BOOL->INT8 RESHAPE wrapping on `Section7` (`audio_encoder_hw`) and `Section8` (`audio_adapter`),
   then repacking inline (`weights_in_model_graph=True`) via `litert_lm_builder`.
2. Ditto TalkingHead 4 NPU subgraphs (`appearance_extractor`, `motion_extractor`, `lmdm_step`,
   `decoder_stitch`) -> `*_MediaTek_MT6991.tflite` with verified `.dla` bytecode.
3. Ming-3.0-tts-0.5B 6 NPU subgraphs (`lm2_wfp16`, `agg_r4b_wfp16`, `flow_r4b_s10_wfp16`,
   `dec_c16_wfp16`, `enc_ref_wfp16`, `spk_wav44k_fp32`) -> `*_MediaTek_MT6991.tflite` with
   verified `.dla` bytecode.

Run on secure.build with `/data` scratch redirection:
  LD_PRELOAD=/data/work/clipstudio-aot/faketmp/libfaketmp.so \
  TMPDIR=/data/work/clipstudio-aot/tmp \
  ~/litert-aot/venv-mtk/bin/python tools/model-pipeline/compile_mt6991_secure_build.py --mode all
"""

from __future__ import annotations

import argparse
import hashlib
import json
import pathlib
import re
import time

PART_RE = re.compile(
    r"Subgraph\s+(\d+)\s+(.*?):\s+(\d+)\s*/\s*(\d+)\s+ops\s+offloaded\s+to\s+(\d+)\s+partitions"
)


def sha256_file(path: pathlib.Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as fh:
        for chunk in iter(lambda: fh.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def _ensure_opcode(model, schema, builtin_code: int, version: int = 1) -> int:
    for idx, oc in enumerate(model.operatorCodes):
        bc = oc.builtinCode if oc.builtinCode != 0 else oc.deprecatedBuiltinCode
        if bc == builtin_code and not oc.customCode:
            if oc.version < version:
                oc.version = version
            return idx
    oc = schema.OperatorCodeT()
    oc.deprecatedBuiltinCode = builtin_code if builtin_code < 127 else 127
    oc.builtinCode = builtin_code
    oc.version = version
    model.operatorCodes.append(oc)
    return len(model.operatorCodes) - 1


def rewrite_bool_reshapes(src_path: pathlib.Path, dst_path: pathlib.Path) -> int:
    import flatbuffers
    from litert_lm_builder import tflite_schema_py_generated as schema

    raw = src_path.read_bytes()
    model = schema.ModelT.InitFromPackedBuf(memoryview(raw), 0)
    cast_opc = _ensure_opcode(model, schema, schema.BuiltinOperator.CAST, 1)
    rewritten = 0
    for sg in model.subgraphs:
        if not sg.operators:
            continue
        new_ops = []
        for op in sg.operators:
            oc = model.operatorCodes[op.opcodeIndex]
            bc = oc.builtinCode if oc.builtinCode != 0 else oc.deprecatedBuiltinCode
            if bc == schema.BuiltinOperator.RESHAPE and len(op.inputs) >= 2 and len(op.outputs) == 1:
                t_in = sg.tensors[op.inputs[0]]
                t_out = sg.tensors[op.outputs[0]]
                if t_in.type == schema.TensorType.BOOL and t_out.type == schema.TensorType.BOOL:
                    b_in = schema.BufferT()
                    model.buffers.append(b_in)
                    bi_in = len(model.buffers) - 1
                    b_out = schema.BufferT()
                    model.buffers.append(b_out)
                    bi_out = len(model.buffers) - 1

                    tmp_in = schema.TensorT()
                    tmp_in.shape = list(t_in.shape) if t_in.shape is not None else []
                    tmp_in.shapeSignature = (
                        list(t_in.shapeSignature) if t_in.shapeSignature is not None else None
                    )
                    tmp_in.type = schema.TensorType.INT8
                    tmp_in.buffer = bi_in
                    tmp_in.name = (t_in.name or b"bool") + b"_cast_i8_in_" + str(rewritten).encode()
                    sg.tensors.append(tmp_in)
                    ti_in = len(sg.tensors) - 1

                    tmp_out = schema.TensorT()
                    tmp_out.shape = list(t_out.shape) if t_out.shape is not None else []
                    tmp_out.shapeSignature = (
                        list(t_out.shapeSignature) if t_out.shapeSignature is not None else None
                    )
                    tmp_out.type = schema.TensorType.INT8
                    tmp_out.buffer = bi_out
                    tmp_out.name = (t_out.name or b"bool") + b"_cast_i8_out_" + str(rewritten).encode()
                    sg.tensors.append(tmp_out)
                    ti_out = len(sg.tensors) - 1

                    c1 = schema.OperatorT()
                    c1.opcodeIndex = cast_opc
                    c1.inputs = [op.inputs[0]]
                    c1.outputs = [ti_in]
                    c1_opt = schema.CastOptionsT()
                    c1_opt.inDataType = schema.TensorType.BOOL
                    c1_opt.outDataType = schema.TensorType.INT8
                    c1.builtinOptionsType = schema.BuiltinOptions.CastOptions
                    c1.builtinOptions = c1_opt

                    r_op = schema.OperatorT()
                    r_op.opcodeIndex = op.opcodeIndex
                    r_op.inputs = [ti_in, op.inputs[1]]
                    r_op.outputs = [ti_out]
                    r_op.builtinOptionsType = op.builtinOptionsType
                    r_op.builtinOptions = op.builtinOptions

                    c2 = schema.OperatorT()
                    c2.opcodeIndex = cast_opc
                    c2.inputs = [ti_out]
                    c2.outputs = [op.outputs[0]]
                    c2_opt = schema.CastOptionsT()
                    c2_opt.inDataType = schema.TensorType.INT8
                    c2_opt.outDataType = schema.TensorType.BOOL
                    c2.builtinOptionsType = schema.BuiltinOptions.CastOptions
                    c2.builtinOptions = c2_opt

                    new_ops.extend([c1, r_op, c2])
                    rewritten += 1
                    continue
            new_ops.append(op)
        sg.operators = new_ops
    fbb = flatbuffers.Builder(len(raw) + 1024 * 1024)
    fbb.Finish(model.Pack(fbb), b"TFL3")
    dst_path.write_bytes(bytes(fbb.Output()))
    return rewritten


def unpack_int2_to_int4_flatbuffer(src_path: pathlib.Path, dst_path: pathlib.Path) -> int:
    import flatbuffers
    import numpy as np
    from litert_lm_builder import tflite_schema_py_generated as schema

    raw = src_path.read_bytes()
    model = schema.ModelT.InitFromPackedBuf(memoryview(raw), 0)
    converted_buffers: set[int] = set()
    converted_tensors = 0
    for sg in model.subgraphs:
        if not sg.tensors:
            continue
        for tensor in sg.tensors:
            if tensor.type == schema.TensorType.INT2:
                tensor.type = schema.TensorType.INT4
                converted_tensors += 1
                bi = tensor.buffer
                if bi not in converted_buffers and bi > 0:
                    buf_obj = model.buffers[bi]
                    if buf_obj.data is not None and len(buf_obj.data) > 0:
                        b_arr = np.asarray(buf_obj.data, dtype=np.uint8)
                        crumbs = np.stack(
                            [
                                (b_arr >> 0) & 3,
                                (b_arr >> 2) & 3,
                                (b_arr >> 4) & 3,
                                (b_arr >> 6) & 3,
                            ],
                            axis=-1,
                        ).reshape(-1).astype(np.int8)
                        vals_i8 = np.where(crumbs >= 2, crumbs - 4, crumbs).astype(np.int8)
                        nibbles = (vals_i8.astype(np.uint8) & 0x0F).reshape(-1, 2)
                        packed_i4 = (nibbles[:, 0] | (nibbles[:, 1] << 4)).astype(np.uint8)
                        buf_obj.data = packed_i4
                        converted_buffers.add(bi)
    fbb = flatbuffers.Builder(len(raw) + 400 * 1024 * 1024)
    fbb.Finish(model.Pack(fbb), b"TFL3")
    dst_path.write_bytes(bytes(fbb.Output()))
    return converted_tensors


def compile_gemma4_llm(work_root: pathlib.Path) -> int:
    from ai_edge_litert.aot import aot_compile as aot_lib
    from ai_edge_litert.aot.vendors.mediatek import target as mtk_target
    from litert_lm_builder import litertlm_builder

    llm_root = work_root / "llm"
    unpacked = llm_root / "unpacked"
    fixed_dir = llm_root / "fixed_inputs"
    mtk_out = llm_root / "mt6991_sections"
    fixed_dir.mkdir(parents=True, exist_ok=True)
    mtk_out.mkdir(parents=True, exist_ok=True)

    targets = [mtk_target.Target(mtk_target.SocModel.MT6991)]

    section_jobs = [
        ("Section3_TFLiteModel_tf_lite_prefill_decode.tflite", "prefill_decode", "int2_to_int4"),
        ("Section7_TFLiteModel_tf_lite_audio_encoder_hw.tflite", "audio_encoder_hw", "bool_reshape"),
        ("Section8_TFLiteModel_tf_lite_audio_adapter.tflite", "audio_adapter", "bool_reshape"),
        ("Section10_TFLiteModel_tf_lite_vision_encoder.tflite", "vision_encoder", "raw"),
        ("Section11_TFLiteModel_tf_lite_vision_adapter.tflite", "vision_adapter", "raw"),
    ]

    compiled_sections: dict[str, pathlib.Path] = {}
    for sec_file, tag, transform in section_jobs:
        src = unpacked / sec_file
        if transform == "int2_to_int4":
            prepared = fixed_dir / sec_file.replace(".tflite", "_int4.tflite")
            if not prepared.is_file():
                unpack_int2_to_int4_flatbuffer(src, prepared)
        elif transform == "bool_reshape":
            prepared = fixed_dir / sec_file
            rewrite_bool_reshapes(src, prepared)
        else:
            prepared = src

        sec_out = mtk_out / tag
        sec_out.mkdir(parents=True, exist_ok=True)
        res = aot_lib.aot_compile(str(prepared), output_dir=str(sec_out), target=targets, keep_going=True)
        candidates = sorted(sec_out.glob("*_apply_plugin.tflite"))
        if not candidates or b".dla" not in candidates[0].read_bytes():
            raise RuntimeError(f"Failed compiling LLM section {tag}:\n{res.compilation_report()}")
        compiled_sections[tag] = candidates[0]
        print(f"[MT6991 LLM] {tag} -> {candidates[0].stat().st_size} bytes")

    builder = litertlm_builder.LitertLmFileBuilder()
    builder.add_system_metadata(
        litertlm_builder.Metadata(
            key="Authors",
            value="Google ODML / ClipStudio MT6991 NeuroPilot v8 AOT",
            dtype=litertlm_builder.DType.STRING,
        )
    )
    builder.add_llm_metadata(str(unpacked / "Section1_LlmMetadataProto.pb"))
    builder.add_sentencepiece_tokenizer(str(unpacked / "Section2_SP_Tokenizer.spiece"))
    builder.add_tflite_model(
        str(compiled_sections["prefill_decode"]),
        litertlm_builder.TfLiteModelType.PREFILL_DECODE,
        backend_constraint="npu",
        weights_in_model_graph=True,
    )
    builder.add_tflite_model(
        str(unpacked / "Section4_TFLiteModel_tf_lite_embedder.tflite"),
        litertlm_builder.TfLiteModelType.EMBEDDER,
        weights_in_model_graph=True,
    )
    builder.add_tflite_model(
        str(unpacked / "Section5_TFLiteModel_tf_lite_aux.tflite"),
        litertlm_builder.TfLiteModelType.AUX,
        weights_in_model_graph=True,
    )
    builder.add_tflite_model(
        str(unpacked / "Section6_TFLiteModel_tf_lite_per_layer_embedder.tflite"),
        litertlm_builder.TfLiteModelType.PER_LAYER_EMBEDDER,
        weights_in_model_graph=True,
    )
    builder.add_tflite_model(
        str(compiled_sections["audio_encoder_hw"]),
        litertlm_builder.TfLiteModelType.AUDIO_ENCODER_HW,
        backend_constraint="npu",
        weights_in_model_graph=True,
    )
    builder.add_tflite_model(
        str(compiled_sections["audio_adapter"]),
        litertlm_builder.TfLiteModelType.AUDIO_ADAPTER,
        backend_constraint="npu",
        weights_in_model_graph=True,
    )
    builder.add_tflite_model(
        str(unpacked / "Section9_TFLiteModel_tf_lite_end_of_audio.tflite"),
        litertlm_builder.TfLiteModelType.END_OF_AUDIO,
        weights_in_model_graph=True,
    )
    builder.add_tflite_model(
        str(compiled_sections["vision_encoder"]),
        litertlm_builder.TfLiteModelType.VISION_ENCODER,
        backend_constraint="npu",
        weights_in_model_graph=True,
    )
    builder.add_tflite_model(
        str(compiled_sections["vision_adapter"]),
        litertlm_builder.TfLiteModelType.VISION_ADAPTER,
        backend_constraint="npu",
        weights_in_model_graph=True,
    )
    builder.add_tflite_model(
        str(unpacked / "Section12_TFLiteModel_tf_lite_end_of_vision.tflite"),
        litertlm_builder.TfLiteModelType.END_OF_VISION,
        weights_in_model_graph=True,
    )
    out_litertlm = llm_root / "gemma-4-E2B-it_MediaTek_MT6991.litertlm"
    with out_litertlm.open("wb") as fh:
        builder.build(fh)
    print(f"[MT6991 LLM] Packed {out_litertlm} ({out_litertlm.stat().st_size} bytes, sha256={sha256_file(out_litertlm)})")
    return 0


def rewrite_decoder_stitch_no65536(src_path: pathlib.Path, dst_path: pathlib.Path) -> pathlib.Path:
    """Rewrites PixelShuffle(2) [3,2,2,65536] -> [6,2,256,256] (max_diff == 0.0) so no axis exceeds MDLA uint16 65535."""
    import flatbuffers
    import numpy as np
    from litert_lm_builder import tflite_schema_py_generated as schema

    raw = src_path.read_bytes()
    model = schema.ModelT.InitFromPackedBuf(memoryview(raw), 0)
    sg = model.subgraphs[0]
    op341, op342 = sg.operators[341], sg.operators[342]

    b_shape = schema.BufferT()
    b_shape.data = np.array([6, 2, 256, 256], dtype=np.int32).tobytes()
    model.buffers.append(b_shape)
    t_shape = schema.TensorT()
    t_shape.shape = [4]
    t_shape.type = schema.TensorType.INT32
    t_shape.buffer = len(model.buffers) - 1
    t_shape.name = b"pixelshuffle_shape_6_2_256_256"
    sg.tensors.append(t_shape)
    op341.inputs = [int(op341.inputs[0]), len(sg.tensors) - 1]
    sg.tensors[int(op341.outputs[0])].shape = [6, 2, 256, 256]

    b_perm = schema.BufferT()
    b_perm.data = np.array([0, 2, 3, 1], dtype=np.int32).tobytes()
    model.buffers.append(b_perm)
    t_perm = schema.TensorT()
    t_perm.shape = [4]
    t_perm.type = schema.TensorType.INT32
    t_perm.buffer = len(model.buffers) - 1
    t_perm.name = b"pixelshuffle_perm_0_2_3_1"
    sg.tensors.append(t_perm)
    op342.inputs = [int(op342.inputs[0]), len(sg.tensors) - 1]
    sg.tensors[int(op342.outputs[0])].shape = [6, 256, 256, 2]

    fbb = flatbuffers.Builder(len(raw) + 65536)
    fbb.Finish(model.Pack(fbb), b"TFL3")
    dst_path.write_bytes(bytes(fbb.Output()))
    return dst_path


def compile_subgraphs(work_root: pathlib.Path) -> int:
    from ai_edge_litert.aot import aot_compile as aot_lib
    from ai_edge_litert.aot.vendors.mediatek import target as mtk_target

    out_dir = work_root / "out-mt6991-v2"
    out_dir.mkdir(parents=True, exist_ok=True)

    models = [
        ("ditto", "appearance_extractor", work_root / "src/appearance_extractor.tflite"),
        ("ditto", "motion_extractor", work_root / "src/motion_extractor.tflite"),
        ("ditto", "lmdm_step", work_root / "src/lmdm_step.tflite"),
        (
            "ditto",
            "decoder_stitch",
            rewrite_decoder_stitch_no65536(
                work_root / "src/decoder_stitch.tflite",
                work_root / "src/decoder_stitch_no65536.tflite",
            ),
        ),
        ("ming", "agg_r4b_wfp16", work_root / "src/agg_r4b_wfp16.tflite"),
        ("ming", "flow_r4b_s10_wfp16", work_root / "src/flow_r4b_s10_wfp16.tflite"),
        ("ming", "dec_c16_wfp16", work_root / "src/dec_c16_wfp16.tflite"),
        ("ming", "lm2_wfp16", work_root / "src/lm2_wfp16.tflite"),
        ("ming", "spk_wav44k_fp32", work_root / "voiceclone/out/spk_wav44k_fp32.tflite"),
        ("ming", "enc_ref_wfp16", work_root / "voiceclone/out/enc_ref_wfp16.tflite"),
    ]

    targets = [mtk_target.Target(mtk_target.SocModel.MT6991)]
    summary = []

    for group, name, src in models:
        sub_out = out_dir / group
        sub_out.mkdir(parents=True, exist_ok=True)
        work_sub = out_dir / "_work" / f"{group}_{name}"
        work_sub.mkdir(parents=True, exist_ok=True)
        t0 = time.monotonic()
        res = aot_lib.aot_compile(str(src), output_dir=str(work_sub), target=targets, keep_going=True)
        elapsed = round(time.monotonic() - t0, 2)
        report = res.compilation_report()
        (sub_out / f"{name}.mt6991.report.txt").write_text(report, encoding="utf-8")

        off, tot, parts = 0, 0, 0
        for match in PART_RE.finditer(report):
            off += int(match.group(3))
            tot += int(match.group(4))
            parts += int(match.group(5))

        candidates = sorted(work_sub.glob("*_apply_plugin.tflite"))
        if not candidates or "COMPILATION FAILURES:" in report:
            raise RuntimeError(f"Failed compiling {group}/{name}:\n{report}")

        data = candidates[0].read_bytes()
        if b".dla" not in data:
            raise RuntimeError(f"Compiled output for {group}/{name} missing NeuroPilot .dla payload")

        final_path = sub_out / f"{name}_MediaTek_MT6991.tflite"
        final_path.write_bytes(data)
        summary.append(
            {
                "group": group,
                "name": name,
                "status": "ok_dla",
                "elapsedSec": elapsed,
                "offloadedOps": off,
                "totalOps": tot,
                "partitions": parts,
                "outputPath": str(final_path),
                "outputBytes": len(data),
                "sha256": sha256_file(final_path),
            }
        )
        print(f"[MT6991] {group}/{name}: {off}/{tot} ops ({parts} parts) -> {len(data)} bytes")

    (out_dir / "mt6991_verified_manifest.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--work-root", default="/data/work/clipstudio-aot")
    parser.add_argument("--mode", choices=["subgraphs", "llm", "all"], default="all")
    args = parser.parse_args()
    root = pathlib.Path(args.work_root)
    if args.mode in ("subgraphs", "all"):
        compile_subgraphs(root)
    if args.mode in ("llm", "all"):
        compile_gemma4_llm(root)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
