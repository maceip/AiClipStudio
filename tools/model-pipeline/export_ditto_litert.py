#!/usr/bin/env python3
"""Export Ditto TalkingHead's 6 modular subgraphs to LiteRT (.tflite) with 4D GPU-safe boundaries.

Subgraphs exported (split by Android lifecycle stage):
  Enrollment (run once per portrait crop, then .close() before runtime):
    1. appearance_extractor.tflite   [1, 3, 256, 256] -> f_ref_4d [1, 512, 64, 64]
    2. motion_extractor.tflite       [1, 3, 256, 256] -> cond_frame [1, 265], kp_source [1, 1, 21, 3], kp_canonical [1, 1, 21, 3]

  Runtime (HuBERT on XNNPACK CPU; LMDM / Warp / Decoder on GPU):
    3. hubert_streaming.tflite       [1, 6400] (0.4 s @ 16 kHz) -> [19, 1024]
    4. lmdm_step.tflite              (x [1, 80, 265], cond_frame [1, 265], cond [1, 80, 1103], time_cond [1]) -> (x_start [1, 80, 265], pred_noise [1, 80, 265])
    5. warp_network_2d_sliced.tflite (f_ref_4d [1, 512, 64, 64], kp_driving [1, 1, 21, 3], kp_source [1, 1, 21, 3]) -> [1, 256, 64, 64]
    6. decoder_stitch.tflite         [1, 256, 64, 64] -> [1, 3, 256, 256]

All InsightFace / MediaPipe crop models (det_10g, 2d106det, landmark203, face_landmarker)
are excluded by design; face cropping runs on Android via PortraitCropper (FaceDetector RGB_565).
"""

from __future__ import annotations

import argparse
import gc
from pathlib import Path
import sys
from typing import Callable


SUBGRAPH_SPECS = [
    ("appearance_extractor.tflite", "enrollment", "GPU", [(1, 3, 256, 256)]),
    ("motion_extractor.tflite", "enrollment", "GPU", [(1, 3, 256, 256)]),
    ("hubert_streaming.tflite", "runtime", "CPU", [(1, 6400)]),
    (
        "lmdm_step.tflite",
        "runtime",
        "GPU",
        [(1, 80, 265), (1, 265), (1, 80, 1103), (1,)],
    ),
    (
        "warp_network_2d_sliced.tflite",
        "runtime",
        "GPU",
        [(1, 512, 64, 64), (1, 1, 21, 3), (1, 1, 21, 3)],
    ),
    ("decoder_stitch.tflite", "runtime", "GPU", [(1, 256, 64, 64)]),
]


def _tanh_gelu_fn(x):
    import torch

    return 0.5 * x * (1.0 + torch.tanh(0.7978845608028654 * (x + 0.044715 * x * x * x)))


def _mish_gpu_safe_fn(x):
    import torch
    import torch.nn.functional as F

    softplus = F.relu(x) + torch.log(torch.exp(-torch.abs(x)) + 1.0)
    return x * torch.tanh(softplus)


def _replace_mish_with_gpu_safe(root) -> int:
    import torch.nn as nn

    class GpuSafeMish(nn.Module):
        def forward(self, x):
            return _mish_gpu_safe_fn(x)

    replaced = 0
    for parent in root.modules():
        for name, child in list(parent.named_children()):
            if isinstance(child, nn.Mish):
                setattr(parent, name, GpuSafeMish())
                replaced += 1
    return replaced


def _stitching_network_gpu_safe(stitch_net, kp_source, kp_driving):
    import torch

    bs, num_kp = kp_source.shape[:2]
    delta = stitch_net._forward(torch.cat([kp_source.view(bs, -1), kp_driving.view(bs, -1)], dim=1))
    delta_exp = delta[..., : 3 * num_kp].reshape(bs, num_kp, 3)
    delta_tx_ty = delta[..., 3 * num_kp : 3 * num_kp + 2].reshape(bs, 1, 2)
    delta_xyz = torch.cat([delta_tx_ty, torch.zeros_like(delta_tx_ty[..., :1])], dim=-1)
    return kp_driving + delta_exp + delta_xyz


def _make_conv3d_as_4d(conv3d, depth: int = 16):
    import torch
    import torch.nn as nn
    import torch.nn.functional as F

    class Conv3dAs4D(nn.Module):
        def __init__(self):
            super().__init__()
            w = conv3d.weight.detach().clone()
            self.kD, self.kH, self.kW = conv3d.kernel_size
            self.pD, self.pH, self.pW = conv3d.padding
            self.stride_hw = (conv3d.stride[1], conv3d.stride[2])
            self.groups = conv3d.groups
            self.depth = depth
            for kd in range(self.kD):
                self.register_buffer(f"w_{kd}", w[:, :, kd, :, :].contiguous())
            if conv3d.bias is not None:
                self.register_buffer("bias", conv3d.bias.detach().clone())
            else:
                self.bias = None

        def forward(self, x_4d: torch.Tensor) -> torch.Tensor:
            d = self.depth
            center_kd = self.kD // 2
            out = F.conv2d(
                x_4d,
                getattr(self, f"w_{center_kd}"),
                bias=self.bias,
                stride=self.stride_hw,
                padding=(self.pH, self.pW),
                groups=self.groups,
            )
            for kd in range(self.kD):
                if kd == center_kd:
                    continue
                shift = kd - center_kd
                w_kd = getattr(self, f"w_{kd}")
                if shift < 0:
                    k = -shift
                    conv_part = F.conv2d(
                        x_4d[: d - k],
                        w_kd,
                        bias=None,
                        stride=self.stride_hw,
                        padding=(self.pH, self.pW),
                        groups=self.groups,
                    )
                    zero_head = torch.zeros(
                        (k, conv_part.shape[1], conv_part.shape[2], conv_part.shape[3]),
                        dtype=conv_part.dtype,
                        device=conv_part.device,
                    )
                    out = out + torch.cat([zero_head, conv_part], dim=0)
                else:
                    k = shift
                    conv_part = F.conv2d(
                        x_4d[k:],
                        w_kd,
                        bias=None,
                        stride=self.stride_hw,
                        padding=(self.pH, self.pW),
                        groups=self.groups,
                    )
                    zero_tail = torch.zeros(
                        (k, conv_part.shape[1], conv_part.shape[2], conv_part.shape[3]),
                        dtype=conv_part.dtype,
                        device=conv_part.device,
                    )
                    out = out + torch.cat([conv_part, zero_tail], dim=0)
            return out

    return Conv3dAs4D()


def _make_bn3d_as_4d(bn3d):
    import torch
    import torch.nn as nn

    class BatchNorm3dAs4D(nn.Module):
        def __init__(self):
            super().__init__()
            self.bn2d = nn.BatchNorm2d(bn3d.num_features, eps=bn3d.eps, affine=bn3d.affine)
            self.bn2d.load_state_dict(bn3d.state_dict())
            self.bn2d.eval()

        def forward(self, x_4d: torch.Tensor) -> torch.Tensor:
            return self.bn2d(x_4d)

    return BatchNorm3dAs4D()


def export_appearance_extractor(ditto_repo_dir: Path, checkpoint_dir: Path, output_dir: Path) -> Path:
    import torch
    import torch.nn as nn
    import torch.nn.functional as F
    import litert_torch
    from core.models.modules.appearance_feature_extractor import AppearanceFeatureExtractor  # type: ignore

    ckpt = checkpoint_dir / "ditto_pytorch" / "models" / "appearance_extractor.pth"
    orig = AppearanceFeatureExtractor().load_model(str(ckpt))

    class ResBlock3dAs4D(nn.Module):
        def __init__(self, rb, depth: int = 16):
            super().__init__()
            self.norm1 = _make_bn3d_as_4d(rb.norm1)
            self.conv1 = _make_conv3d_as_4d(rb.conv1, depth=depth)
            self.norm2 = _make_bn3d_as_4d(rb.norm2)
            self.conv2 = _make_conv3d_as_4d(rb.conv2, depth=depth)

        def forward(self, x_4d: torch.Tensor) -> torch.Tensor:
            out = self.conv1(F.relu(self.norm1(x_4d)))
            out = self.conv2(F.relu(self.norm2(out)))
            return out + x_4d

    class Appearance4D(nn.Module):
        def __init__(self, mod: AppearanceFeatureExtractor):
            super().__init__()
            self.first = mod.first
            self.down_blocks = mod.down_blocks
            self.second = mod.second
            self.resblocks_4d = nn.Sequential(*[ResBlock3dAs4D(m, depth=16) for m in mod.resblocks_3d])

        def forward(self, source_image: torch.Tensor) -> torch.Tensor:
            out = self.first(source_image)
            for db in self.down_blocks:
                out = db(out)
            out = self.second(out)  # [1, 512, 64, 64]
            x_4d = out.view(32, 16, 64, 64).permute(1, 0, 2, 3)
            x_4d = self.resblocks_4d(x_4d)
            return x_4d.permute(1, 0, 2, 3).reshape(1, 512, 64, 64)

    wrapper = Appearance4D(orig).eval()
    dummy = torch.randn(1, 3, 256, 256)
    with torch.no_grad():
        ref = orig(dummy).reshape(1, 512, 64, 64)
        got = wrapper(dummy)
        max_diff = float((ref - got).abs().max())
    print(f"      AppearanceExtractor 4D parity max_diff={max_diff:.3e}")

    out_path = output_dir / "appearance_extractor.tflite"
    edge_model = litert_torch.convert(wrapper, (dummy,))
    edge_model.export(str(out_path))
    del edge_model, wrapper, orig
    gc.collect()
    return out_path


def export_motion_extractor(ditto_repo_dir: Path, checkpoint_dir: Path, output_dir: Path) -> Path:
    import torch
    import torch.nn as nn
    import torch.nn.functional as F
    import litert_torch
    from core.models.modules.motion_extractor import MotionExtractor  # type: ignore

    ckpt = checkpoint_dir / "ditto_pytorch" / "models" / "motion_extractor.pth"
    mot = MotionExtractor().load_model(str(ckpt))

    class TanhGelu(nn.Module):
        def forward(self, x: torch.Tensor) -> torch.Tensor:
            return _tanh_gelu_fn(x)

    for mod in mot.modules():
        if hasattr(mod, "act") and isinstance(mod.act, nn.GELU):
            mod.act = TanhGelu()

    def bin66_to_degree_torch(pred: torch.Tensor) -> torch.Tensor:
        idx = torch.arange(66, dtype=pred.dtype, device=pred.device).unsqueeze(0)
        probs = F.softmax(pred, dim=1)
        return (probs * idx).sum(dim=1) * 3.0 - 97.5

    def get_rotation_matrix_torch(
        pitch_deg: torch.Tensor, yaw_deg: torch.Tensor, roll_deg: torch.Tensor
    ) -> torch.Tensor:
        pi = 3.141592653589793
        x = (pitch_deg / 180.0 * pi).unsqueeze(1)
        y = (yaw_deg / 180.0 * pi).unsqueeze(1)
        z = (roll_deg / 180.0 * pi).unsqueeze(1)
        bs = x.shape[0]
        ones = torch.ones((bs, 1), dtype=x.dtype, device=x.device)
        zeros = torch.zeros((bs, 1), dtype=x.dtype, device=x.device)
        rot_x = torch.cat(
            [ones, zeros, zeros, zeros, torch.cos(x), -torch.sin(x), zeros, torch.sin(x), torch.cos(x)],
            dim=1,
        ).reshape(bs, 3, 3)
        rot_y = torch.cat(
            [torch.cos(y), zeros, torch.sin(y), zeros, ones, zeros, -torch.sin(y), zeros, torch.cos(y)],
            dim=1,
        ).reshape(bs, 3, 3)
        rot_z = torch.cat(
            [torch.cos(z), -torch.sin(z), zeros, torch.sin(z), torch.cos(z), zeros, zeros, zeros, ones],
            dim=1,
        ).reshape(bs, 3, 3)
        rot = torch.bmm(torch.bmm(rot_z, rot_y), rot_x)
        return rot.transpose(1, 2)

    class MotionWrapper(nn.Module):
        def __init__(self, mod: MotionExtractor):
            super().__init__()
            self.mot = mod

        def forward(self, image: torch.Tensor):
            pitch, yaw, roll, t, exp, scale, kp = self.mot(image)
            cond_frame = torch.cat([scale - 1.0, pitch, yaw, roll, t, exp], dim=1)  # [1, 265]
            p_deg = bin66_to_degree_torch(pitch)
            y_deg = bin66_to_degree_torch(yaw)
            r_deg = bin66_to_degree_torch(roll)
            rot = get_rotation_matrix_torch(p_deg, y_deg, r_deg)
            kp_3d = kp.reshape(1, 21, 3)
            exp_3d = exp.reshape(1, 21, 3)
            kp_transformed = torch.bmm(kp_3d, rot) + exp_3d
            kp_transformed = kp_transformed * scale.unsqueeze(-1)
            kp_xy = kp_transformed[:, :, :2] + t[:, :2].unsqueeze(1)
            kp_z = kp_transformed[:, :, 2:3]
            kp_source = torch.cat([kp_xy, kp_z], dim=-1).unsqueeze(1)  # [1, 1, 21, 3]
            kp_canonical = kp_3d.unsqueeze(1)  # [1, 1, 21, 3]
            return cond_frame, kp_source, kp_canonical

    wrapper = MotionWrapper(mot).eval()
    dummy = torch.randn(1, 3, 256, 256)
    out_path = output_dir / "motion_extractor.tflite"
    edge_model = litert_torch.convert(wrapper, (dummy,))
    edge_model.export(str(out_path))
    del edge_model, wrapper, mot
    gc.collect()
    return out_path


def export_hubert_streaming(ditto_repo_dir: Path, checkpoint_dir: Path, output_dir: Path) -> Path:
    import onnx
    from onnx import numpy_helper
    import torch
    import torch.nn as nn
    import torch.nn.functional as F
    import litert_torch

    onnx_path = checkpoint_dir / "ditto_pytorch" / "aux_models" / "hubert_streaming_fix_kv.onnx"
    if not onnx_path.is_file():
        raise FileNotFoundError(f"Missing HuBERT ONNX model: {onnx_path}")

    m = onnx.load(str(onnx_path), load_external_data=False)
    inits = {i.name: numpy_helper.to_array(i).copy() for i in m.graph.initializer}
    consts = {
        n.output[0]: numpy_helper.to_array(n.attribute[0].t).copy()
        for n in m.graph.node
        if n.op_type == "Constant"
    }
    out_to_node = {o: n for n in m.graph.node for o in n.output}
    in_to_nodes: dict[str, list] = {}
    for n in m.graph.node:
        for inp in n.input:
            in_to_nodes.setdefault(inp, []).append(n)

    def trace_const_or_init(name: str):
        while name in out_to_node and out_to_node[name].op_type == "Identity":
            name = out_to_node[name].input[0]
        return inits[name] if name in inits else consts[name]

    weights = dict(inits)
    for n in m.graph.node:
        if n.op_type == "MatMul":
            mm_out = n.output[0]
            consumers = in_to_nodes.get(mm_out, [])
            if len(consumers) == 1 and consumers[0].op_type == "Add":
                bias_inputs = [x for x in consumers[0].input if x != mm_out and x.endswith(".bias")]
                if bias_inputs:
                    weights[bias_inputs[0][:-5] + ".weight"] = trace_const_or_init(n.input[1]).T.copy()
        elif n.op_type == "Conv" and n.input[1].startswith("onnx::"):
            if len(n.input) >= 3 and n.input[2].endswith(".bias"):
                weights[n.input[2][:-5] + ".weight"] = trace_const_or_init(n.input[1]).copy()

    kv_list = [
        consts[n.input[0]]
        for n in m.graph.node
        if n.op_type == "Concat"
        and len(n.input) == 2
        and n.input[0] in consts
        and consts[n.input[0]].shape == (1, 16, 980, 64)
    ]
    if len(kv_list) != 48:
        raise RuntimeError(f"Expected 48 fixed KV cache tensors in HuBERT ONNX, got {len(kv_list)}")

    sub_mean = float(consts["onnx::Sub_423"])
    div_std = float(consts["onnx::Div_425"])
    del m, inits, consts, out_to_node, in_to_nodes
    gc.collect()

    class TanhGelu(nn.Module):
        def forward(self, x: torch.Tensor) -> torch.Tensor:
            return _tanh_gelu_fn(x)

    class HubertConv(nn.Module):
        def __init__(self, in_c: int, out_c: int, k: int, s: int, has_bias: bool):
            super().__init__()
            self.conv = nn.Conv1d(in_c, out_c, kernel_size=k, stride=s, bias=has_bias)
            self.layer_norm = nn.LayerNorm(out_c, eps=1e-5)
            self.act = TanhGelu()

        def forward(self, x: torch.Tensor) -> torch.Tensor:
            return self.act(self.layer_norm(self.conv(x).transpose(1, 2)).transpose(1, 2))

    class HubertEnc(nn.Module):
        def __init__(self, k_c, v_c):
            super().__init__()
            self.layer_norm = nn.LayerNorm(1024, eps=1e-5)
            self.q_proj = nn.Linear(1024, 1024)
            self.k_proj = nn.Linear(1024, 1024)
            self.v_proj = nn.Linear(1024, 1024)
            self.out_proj = nn.Linear(1024, 1024)
            self.final_layer_norm = nn.LayerNorm(1024, eps=1e-5)
            self.intermediate_dense = nn.Linear(1024, 4096)
            self.intermediate_act = TanhGelu()
            self.output_dense = nn.Linear(4096, 1024)
            self.register_buffer("k_cache", torch.from_numpy(k_c))
            self.register_buffer("v_cache", torch.from_numpy(v_c))

        def forward(self, x: torch.Tensor) -> torch.Tensor:
            h = self.layer_norm(x)
            bsz, sl, _ = h.shape
            q = (self.q_proj(h) * 0.125).reshape(bsz, sl, 16, 64).transpose(1, 2)
            k = torch.cat([self.k_cache, self.k_proj(h).reshape(bsz, sl, 16, 64).transpose(1, 2)], dim=2)
            v = torch.cat([self.v_cache, self.v_proj(h).reshape(bsz, sl, 16, 64).transpose(1, 2)], dim=2)
            attn = F.softmax(
                torch.bmm(q.reshape(16, sl, 64), k.reshape(16, 980 + sl, 64).transpose(1, 2)),
                dim=-1,
            )
            out = (
                torch.bmm(attn, v.reshape(16, 980 + sl, 64))
                .reshape(bsz, 16, sl, 64)
                .transpose(1, 2)
                .reshape(bsz, sl, 1024)
            )
            x = x + self.out_proj(out)
            return x + self.output_dense(self.intermediate_act(self.intermediate_dense(self.final_layer_norm(x))))

    class HubertStreamingPyTorch(nn.Module):
        def __init__(self):
            super().__init__()
            self.register_buffer("sub_mean", torch.tensor(sub_mean, dtype=torch.float32))
            self.register_buffer("div_std", torch.tensor(div_std, dtype=torch.float32))
            self.conv_layers = nn.ModuleList(
                [
                    HubertConv(1, 512, 10, 5, True),
                    HubertConv(512, 512, 3, 2, False),
                    HubertConv(512, 512, 3, 2, False),
                    HubertConv(512, 512, 3, 2, False),
                    HubertConv(512, 512, 3, 2, False),
                    HubertConv(512, 512, 2, 2, False),
                    HubertConv(512, 512, 2, 2, False),
                ]
            )
            self.feat_ln = nn.LayerNorm(512, eps=1e-5)
            self.feat_proj = nn.Linear(512, 1024)
            self.pos_conv = nn.Conv1d(1024, 1024, kernel_size=128, padding=64, groups=16)
            self.pos_act = TanhGelu()
            self.layers = nn.ModuleList([HubertEnc(kv_list[2 * i], kv_list[2 * i + 1]) for i in range(24)])
            self.final_ln = nn.LayerNorm(1024, eps=1e-5)

            for i, c in enumerate(self.conv_layers):
                p = f"model.feature_extractor.conv_layers.{i}"
                c.conv.weight.data.copy_(torch.from_numpy(weights[f"{p}.conv.weight"]))
                if c.conv.bias is not None:
                    c.conv.bias.data.copy_(torch.from_numpy(weights[f"{p}.conv.bias"]))
                c.layer_norm.weight.data.copy_(torch.from_numpy(weights[f"{p}.layer_norm.weight"]))
                c.layer_norm.bias.data.copy_(torch.from_numpy(weights[f"{p}.layer_norm.bias"]))
            self.feat_ln.weight.data.copy_(torch.from_numpy(weights["model.feature_projection.layer_norm.weight"]))
            self.feat_ln.bias.data.copy_(torch.from_numpy(weights["model.feature_projection.layer_norm.bias"]))
            self.feat_proj.weight.data.copy_(torch.from_numpy(weights["model.feature_projection.projection.weight"]))
            self.feat_proj.bias.data.copy_(torch.from_numpy(weights["model.feature_projection.projection.bias"]))
            self.pos_conv.weight.data.copy_(torch.from_numpy(weights["model.encoder.pos_conv_embed.conv.weight"]))
            self.pos_conv.bias.data.copy_(torch.from_numpy(weights["model.encoder.pos_conv_embed.conv.bias"]))
            self.final_ln.weight.data.copy_(torch.from_numpy(weights["model.encoder.layer_norm.weight"]))
            self.final_ln.bias.data.copy_(torch.from_numpy(weights["model.encoder.layer_norm.bias"]))
            for i, layer in enumerate(self.layers):
                p = f"model.encoder.layers.{i}"
                for name, mod in [
                    ("layer_norm", layer.layer_norm),
                    ("attention.q_proj", layer.q_proj),
                    ("attention.k_proj", layer.k_proj),
                    ("attention.v_proj", layer.v_proj),
                    ("attention.out_proj", layer.out_proj),
                    ("final_layer_norm", layer.final_layer_norm),
                    ("feed_forward.intermediate_dense", layer.intermediate_dense),
                    ("feed_forward.output_dense", layer.output_dense),
                ]:
                    mod.weight.data.copy_(torch.from_numpy(weights[f"{p}.{name}.weight"]))
                    mod.bias.data.copy_(torch.from_numpy(weights[f"{p}.{name}.bias"]))

        def forward(self, input_values: torch.Tensor) -> torch.Tensor:
            x = ((input_values - self.sub_mean) / self.div_std).unsqueeze(1)
            for c in self.conv_layers:
                x = c(x)
            x = self.feat_proj(self.feat_ln(x.transpose(1, 2)))
            x = x + self.pos_act(self.pos_conv(x.transpose(1, 2))[:, :, :-1]).transpose(1, 2)
            for layer in self.layers:
                x = layer(x)
            return self.final_ln(x).squeeze(0)

    hubert_mod = HubertStreamingPyTorch().eval()
    del weights, kv_list
    gc.collect()

    out_path = output_dir / "hubert_streaming.tflite"
    edge_model = litert_torch.convert(hubert_mod, (torch.zeros(1, 6400),))
    edge_model.export(str(out_path))
    del edge_model, hubert_mod
    gc.collect()
    return out_path


def export_lmdm_step(ditto_repo_dir: Path, checkpoint_dir: Path, output_dir: Path) -> Path:
    import torch
    import torch.nn as nn
    import torch.nn.functional as F
    import litert_torch
    from core.models.modules.LMDM import LMDM  # type: ignore

    ckpt = checkpoint_dir / "ditto_pytorch" / "models" / "lmdm_v0.4_hubert.pth"
    lmdm = LMDM(
        motion_feat_dim=265,
        audio_feat_dim=1103,
        seq_frames=80,
        device="cpu",
    ).load_model(str(ckpt))

    for layer in lmdm.model.cond_encoder:
        layer.activation = _tanh_gelu_fn
    for layer in lmdm.model.seqTransDecoder.stack:
        layer.activation = _tanh_gelu_fn
    mish_count = _replace_mish_with_gpu_safe(lmdm.model)
    print(f"      Replaced {mish_count} Mish activations with SELECT-free stable softplus form")

    class LmdmStepWrapper(nn.Module):
        def __init__(self, mod: LMDM):
            super().__init__()
            self.lmdm = mod

        def _forward_branch(
            self,
            x: torch.Tensor,
            cond_frame: torch.Tensor,
            cond_embed: torch.Tensor,
            times: torch.Tensor,
            unconditioned: bool,
        ) -> torch.Tensor:
            dec = self.lmdm.model
            x_in = torch.cat([x, cond_frame.unsqueeze(1).repeat(1, x.shape[1], 1)], dim=-1)
            x_in = dec.abs_pos_encoding(dec.input_projection(x_in))

            if unconditioned:
                cond_tokens = dec.null_cond_embed.to(x_in.dtype)
                cond_hidden = dec.null_cond_hidden.to(x_in.dtype)
            else:
                cond_tokens = dec.cond_encoder(dec.abs_pos_encoding(dec.cond_projection(cond_embed)))
                cond_hidden = dec.non_attn_cond_projection(cond_tokens.mean(dim=-2))

            t_hidden = dec.time_mlp(times)
            t = dec.to_time_cond(t_hidden) + cond_hidden
            t_tokens = dec.to_time_tokens(t_hidden)
            c = dec.norm_cond(torch.cat((cond_tokens, t_tokens), dim=-2))
            return dec.final_layer(dec.seqTransDecoder(x_in, c, t))

        def forward(
            self,
            x: torch.Tensor,
            cond_frame: torch.Tensor,
            cond: torch.Tensor,
            time_cond: torch.Tensor,
        ):
            # time_cond is float32 [1] in [0, 999] so all subgraph IOs remain float32
            t_int = time_cond.to(torch.int32).clamp(0, 999)
            unc = self._forward_branch(x, cond_frame, cond, time_cond, unconditioned=True)
            conditioned = self._forward_branch(x, cond_frame, cond, time_cond, unconditioned=False)
            x_start = self.lmdm.maybe_clip(unc + (conditioned - unc) * self.lmdm.guidance_weight)

            # Match LMDM.predict_noise_from_start: (a * x_t - x0 / b) using 1D F.embedding
            a = F.embedding(t_int, self.lmdm.sqrt_recip1m_alphas_cumprod.unsqueeze(1)).reshape(1, 1, 1)
            b = F.embedding(t_int, self.lmdm.sqrt_recipm1_alphas_cumprod.unsqueeze(1)).reshape(1, 1, 1)
            pred_noise = a * x - x_start / b
            return x_start, pred_noise

    wrapper = LmdmStepWrapper(lmdm).eval()
    x = torch.randn(1, 80, 265)
    cond_frame = torch.randn(1, 265)
    cond = torch.randn(1, 80, 1103)
    t_float = torch.tensor([999.0], dtype=torch.float32)

    with torch.no_grad():
        ref_noise, ref_start = lmdm(x, cond_frame, cond, torch.tensor([999], dtype=torch.long))
        got_start, got_noise = wrapper(x, cond_frame, cond, t_float)
        diff_start = float((ref_start - got_start).abs().max())
        diff_noise = float((ref_noise - got_noise).abs().max())
    print(f"      LMDM parity max_diff: x_start={diff_start:.3e}, pred_noise={diff_noise:.3e}")

    out_path = output_dir / "lmdm_step.tflite"
    edge_model = litert_torch.convert(wrapper, (x, cond_frame, cond, t_float))
    edge_model.export(str(out_path))
    del edge_model, wrapper, lmdm
    gc.collect()
    return out_path


def export_warp_network(ditto_repo_dir: Path, checkpoint_dir: Path, output_dir: Path) -> Path:
    import torch
    import torch.nn as nn
    import torch.nn.functional as F
    import litert_torch
    from core.models.modules.warping_network import WarpingNetwork  # type: ignore
    from core.models.modules.stitching_network import StitchingNetwork  # type: ignore
    from core.models.modules.util import make_coordinate_grid  # type: ignore
    from grid_sample_3d_2d_slices import GridSample3DAs2DSlices, verify_numerical_parity

    max_diff = verify_numerical_parity(pure_float_mask=True, atol=1e-5)
    print(f"      GridSample3DAs2DSlices numerical parity PASS (max_diff={max_diff:.3e})")

    warp_ckpt = checkpoint_dir / "ditto_pytorch" / "models" / "warp_network.pth"
    stitch_ckpt = checkpoint_dir / "ditto_pytorch" / "models" / "stitch_network.pth"
    orig_warp = WarpingNetwork().load_model(str(warp_ckpt))
    stitch = StitchingNetwork().load_model(str(stitch_ckpt)) if stitch_ckpt.is_file() else None
    if stitch is not None:
        test_src = torch.randn(1, 21, 3) * 0.2
        test_drv = torch.randn(1, 21, 3) * 0.2
        with torch.no_grad():
            stitch_ref = stitch(test_src.clone(), test_drv.clone())
            stitch_got = _stitching_network_gpu_safe(stitch, test_src, test_drv)
            stitch_diff = float((stitch_ref - stitch_got).abs().max())
        print(f"      StitchingNetwork SELECT-free parity max_diff={stitch_diff:.3e}")
        assert stitch_diff <= 1e-6, f"StitchingNetwork rewrite mismatch: {stitch_diff}"

    class DownBlock3dAs4D(nn.Module):
        def __init__(self, db3d, depth: int = 16):
            super().__init__()
            self.conv = _make_conv3d_as_4d(db3d.conv, depth=depth)
            self.norm = _make_bn3d_as_4d(db3d.norm)
            self.pool = nn.AvgPool2d(kernel_size=(2, 2))

        def forward(self, x_4d: torch.Tensor) -> torch.Tensor:
            return self.pool(F.relu(self.norm(self.conv(x_4d))))

    class UpBlock3dAs4D(nn.Module):
        def __init__(self, ub3d, depth: int = 16):
            super().__init__()
            self.conv = _make_conv3d_as_4d(ub3d.conv, depth=depth)
            self.norm = _make_bn3d_as_4d(ub3d.norm)

        def forward(self, x_4d: torch.Tensor) -> torch.Tensor:
            out = F.interpolate(x_4d, scale_factor=2, mode="nearest")
            return F.relu(self.norm(self.conv(out)))

    class Hourglass4D(nn.Module):
        def __init__(self, hg, depth: int = 16):
            super().__init__()
            self.down_blocks = nn.ModuleList([DownBlock3dAs4D(m, depth=depth) for m in hg.encoder.down_blocks])
            self.up_blocks = nn.ModuleList([UpBlock3dAs4D(m, depth=depth) for m in hg.decoder.up_blocks])
            self.conv = _make_conv3d_as_4d(hg.decoder.conv, depth=depth)
            self.norm = _make_bn3d_as_4d(hg.decoder.norm)

        def forward(self, x_4d: torch.Tensor) -> torch.Tensor:
            outs = [x_4d]
            for db in self.down_blocks:
                outs.append(db(outs[-1]))
            out = outs.pop()
            for ub in self.up_blocks:
                out = ub(out)
                skip = outs.pop()
                out = torch.cat([out, skip], dim=1)
            return F.relu(self.norm(self.conv(out)))

    class WarpingNetwork4D(nn.Module):
        def __init__(self, warp: WarpingNetwork, stitch_net: StitchingNetwork | None, depth: int = 16, h: int = 64, w: int = 64):
            super().__init__()
            dm = warp.dense_motion_network
            self.depth = depth
            self.h = h
            self.w = w
            self.num_kp = dm.num_kp
            self.stitch = stitch_net
            self.compress = _make_conv3d_as_4d(dm.compress, depth=depth)
            self.norm = _make_bn3d_as_4d(dm.norm)
            self.hourglass = Hourglass4D(dm.hourglass, depth=depth)
            self.mask = _make_conv3d_as_4d(dm.mask, depth=depth)
            self.flag_estimate_occlusion_map = dm.flag_estimate_occlusion_map
            self.occlusion = dm.occlusion
            self.third = warp.third
            self.fourth = warp.fourth
            self.flag_use_occlusion_map = warp.flag_use_occlusion_map
            self.grid_sample_3d = GridSample3DAs2DSlices(align_corners=False, pure_float_mask=True)
            id_grid = make_coordinate_grid((depth, h, w), ref=torch.zeros(1))
            self.register_buffer("identity_grid", id_grid)

        def forward(
            self,
            f_ref_4d: torch.Tensor,
            kp_driving_4d: torch.Tensor,
            kp_source_4d: torch.Tensor,
        ) -> torch.Tensor:
            kp_driving = kp_driving_4d.reshape(1, self.num_kp, 3)
            kp_source = kp_source_4d.reshape(1, self.num_kp, 3)
            if self.stitch is not None:
                kp_driving = _stitching_network_gpu_safe(self.stitch, kp_source, kp_driving)

            f_ref_d_c = f_ref_4d.reshape(32, self.depth, self.h, self.w).permute(1, 0, 2, 3)
            feat = F.relu(self.norm(self.compress(f_ref_d_c)))

            delta_kp = kp_source[0] - kp_driving[0]
            delta_all = torch.cat(
                [torch.zeros((1, 3), dtype=delta_kp.dtype, device=delta_kp.device), delta_kp],
                dim=0,
            )

            vol_slices_sparse = [feat[k : k + 1] for k in range(self.depth)]
            xy_slices_sparse = []
            z_slices_sparse = []
            delta_xy = delta_all[:, :2].reshape(22, 1, 1, 2)
            # Tile delta_z to [22, H, W] with a nearest-neighbour resize: a plain broadcast add against
            # the per-depth-constant z grid is rewritten to BROADCAST_TO, which the GPU delegate rejects.
            delta_z = F.interpolate(
                delta_all[:, 2].reshape(22, 1, 1, 1), size=(self.h, self.w), mode="nearest"
            ).reshape(22, self.h, self.w)
            for d in range(self.depth):
                xy_slices_sparse.append(self.identity_grid[d : d + 1, :, :, :2] + delta_xy)
                z_slices_sparse.append(self.identity_grid[d : d + 1, :, :, 2] + delta_z)

            deformed_slices = self.grid_sample_3d.sample_4d_slices(
                vol_slices_sparse, xy_slices_sparse, z_slices_sparse
            )

            coord_flat = self.identity_grid.reshape(1, self.depth * self.h * self.w, 3)
            g_drv = torch.exp(-0.5 * ((coord_flat - kp_driving[0].reshape(21, 1, 3)) ** 2).sum(-1) / 0.01)
            g_src = torch.exp(-0.5 * ((coord_flat - kp_source[0].reshape(21, 1, 3)) ** 2).sum(-1) / 0.01)
            hm_21 = (g_drv - g_src).reshape(21, self.depth, self.h, self.w).permute(1, 0, 2, 3)
            bg_hm = torch.zeros((self.depth, 1, self.h, self.w), dtype=hm_21.dtype, device=hm_21.device)
            hm_22 = torch.cat([bg_hm, hm_21], dim=1)

            def_bhw = torch.cat([s.reshape(1, 22, 4, self.h * self.w) for s in deformed_slices], dim=0)
            hm_bhw = hm_22.reshape(self.depth, 22, 1, self.h * self.w)
            hg_in = torch.cat([hm_bhw, def_bhw], dim=2).reshape(self.depth, 110, self.h, self.w)

            pred = self.hourglass(hg_in)
            mask = F.softmax(self.mask(pred), dim=1)

            mask_kp_flat = mask[:, 1:, :, :].permute(0, 2, 3, 1).reshape(self.depth * self.h * self.w, 21)
            def_delta = torch.matmul(mask_kp_flat, delta_kp).reshape(self.depth, self.h, self.w, 3)
            deformation_4d = self.identity_grid + def_delta

            f_ref_slices = [f_ref_d_c[k : k + 1] for k in range(self.depth)]
            def_xy_slices = [deformation_4d[d : d + 1, :, :, :2] for d in range(self.depth)]
            def_z_slices = [deformation_4d[d : d + 1, :, :, 2] for d in range(self.depth)]
            warped_slices = self.grid_sample_3d.sample_4d_slices(f_ref_slices, def_xy_slices, def_z_slices)
            warped_d_c = torch.cat(warped_slices, dim=0)
            warped_flat = warped_d_c.permute(1, 0, 2, 3).reshape(1, 512, self.h, self.w)

            out = self.third(warped_flat)
            out = self.fourth(out)
            if self.flag_use_occlusion_map and self.flag_estimate_occlusion_map and self.occlusion is not None:
                pred_flat = pred.permute(1, 0, 2, 3).reshape(1, -1, self.h, self.w)
                occ = torch.sigmoid(self.occlusion(pred_flat))
                out = out * occ
            return out

    wrapper_nostitch = WarpingNetwork4D(orig_warp, stitch_net=None).eval()
    f5d = torch.randn(1, 32, 16, 64, 64)
    f4d = f5d.reshape(1, 512, 64, 64)
    kps = torch.randn(1, 21, 3) * 0.2
    kpd = torch.randn(1, 21, 3) * 0.2
    with torch.no_grad():
        ref = orig_warp(f5d, kps, kpd)
        got = wrapper_nostitch(f4d, kpd.unsqueeze(1), kps.unsqueeze(1))
        warp_diff = float((ref - got).abs().max())
    print(f"      WarpingNetwork 4D parity max_diff={warp_diff:.3e}")

    wrapper = WarpingNetwork4D(orig_warp, stitch_net=stitch).eval()
    out_path = output_dir / "warp_network_2d_sliced.tflite"
    edge_model = litert_torch.convert(wrapper, (f4d, kpd.unsqueeze(1), kps.unsqueeze(1)))
    edge_model.export(str(out_path))
    del edge_model, wrapper, wrapper_nostitch, orig_warp, stitch
    gc.collect()
    return out_path


def export_decoder_stitch(ditto_repo_dir: Path, checkpoint_dir: Path, output_dir: Path) -> Path:
    import torch
    import torch.nn as nn
    import torch.nn.functional as F
    import litert_torch
    from core.models.modules.spade_generator import SPADEDecoder  # type: ignore

    ckpt = checkpoint_dir / "ditto_pytorch" / "models" / "decoder.pth"
    dec = SPADEDecoder().load_model(str(ckpt))
    dummy_w = torch.randn(1, 256, 64, 64)
    with torch.no_grad():
        ref = F.interpolate(dec(dummy_w), size=(256, 256), mode="bilinear", align_corners=False)

    for m in dec.modules():
        try:
            torch.nn.utils.remove_spectral_norm(m)
        except ValueError:
            pass

    class Decoder256Wrapper(nn.Module):
        def __init__(self, mod: SPADEDecoder):
            super().__init__()
            self.dec = mod

        def forward(self, warped_feat: torch.Tensor) -> torch.Tensor:
            out512 = self.dec(warped_feat)
            return F.interpolate(out512, size=(256, 256), mode="bilinear", align_corners=False)

    wrapper = Decoder256Wrapper(dec).eval()
    with torch.no_grad():
        got = wrapper(dummy_w)
        max_diff = float((ref - got).abs().max())
    print(f"      SPADEDecoder spectral_norm fold max_diff={max_diff:.3e}")

    out_path = output_dir / "decoder_stitch.tflite"
    edge_model = litert_torch.convert(wrapper, (dummy_w,))
    edge_model.export(str(out_path))
    del edge_model, wrapper, dec
    gc.collect()
    return out_path


EXPORTERS: dict[str, Callable[[Path, Path, Path], Path]] = {
    "appearance_extractor": export_appearance_extractor,
    "motion_extractor": export_motion_extractor,
    "hubert_streaming": export_hubert_streaming,
    "lmdm_step": export_lmdm_step,
    "warp_network_2d_sliced": export_warp_network,
    "decoder_stitch": export_decoder_stitch,
}


def export_all_subgraphs(
    ditto_repo_dir: Path,
    checkpoint_dir: Path,
    output_dir: Path,
    targets: list[str],
    skip_audit: bool = False,
) -> int:
    from inspect_tflite import inspect_tflite

    if not ditto_repo_dir.is_dir():
        raise FileNotFoundError(f"Missing Ditto repo directory: {ditto_repo_dir}")
    if not checkpoint_dir.is_dir():
        raise FileNotFoundError(f"Missing Ditto checkpoint directory: {checkpoint_dir}")

    sys.path.insert(0, str(ditto_repo_dir))
    output_dir.mkdir(parents=True, exist_ok=True)

    exported_paths: list[Path] = []
    total = len(targets)
    for idx, key in enumerate(targets, start=1):
        if key not in EXPORTERS:
            raise ValueError(f"Unknown subgraph '{key}'. Choose from: {list(EXPORTERS.keys())}")
        print(f"[{idx}/{total}] Exporting {key}...")
        out_path = EXPORTERS[key](ditto_repo_dir, checkpoint_dir, output_dir)
        size_mib = out_path.stat().st_size / (1024 * 1024)
        print(f"      Wrote {out_path} ({size_mib:.2f} MiB)")
        exported_paths.append(out_path)

    if not skip_audit:
        print("\n=== Running inspect_tflite GPU/4D/Flex audit ===")
        overall_rc = 0
        for p in exported_paths:
            rc = inspect_tflite(str(p), strict_gpu=True)
            overall_rc |= rc
        if overall_rc != 0:
            print("FAIL: One or more exported .tflite subgraphs failed >4D / Flex op audit!", file=sys.stderr)
            return overall_rc
        print("\nPASS: All exported Ditto subgraphs passed 0 >4D tensors, 0 Flex ops, and 0 high-risk GPU ops.")

    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="Export all 6 Ditto TalkingHead subgraphs to LiteRT (.tflite)")
    parser.add_argument(
        "--ditto-repo",
        type=Path,
        default=Path("artifacts/ditto-talkinghead"),
        help="Local checkout of antgroup/ditto-talkinghead",
    )
    parser.add_argument(
        "--checkpoints",
        type=Path,
        default=Path("artifacts/models/video-avatar-ditto"),
        help="Root directory containing ditto_pytorch/models/*.pth and aux_models/",
    )
    parser.add_argument(
        "--output-dir",
        type=Path,
        default=Path("artifacts/models/ditto-talkinghead-litert"),
    )
    parser.add_argument(
        "--only",
        default="",
        help="Optional comma-separated subgraph names to export",
    )
    parser.add_argument("--skip-audit", action="store_true")
    parser.add_argument("--print-plan", action="store_true", help="Print the 6 modular subgraph contracts and exit")
    args = parser.parse_args()

    if args.print_plan:
        print("=== Ditto TalkingHead -> LiteRT 6-Subgraph Export Contract ===")
        for name, stage, backend, shapes in SUBGRAPH_SPECS:
            print(f"  {name:<32} stage={stage:<10} backend={backend:<4} inputs={shapes}")
        return 0

    targets = [t.strip() for t in args.only.split(",") if t.strip()] if args.only else list(EXPORTERS.keys())
    return export_all_subgraphs(
        ditto_repo_dir=args.ditto_repo,
        checkpoint_dir=args.checkpoints,
        output_dir=args.output_dir,
        targets=targets,
        skip_audit=args.skip_audit,
    )


if __name__ == "__main__":
    sys.exit(main())
