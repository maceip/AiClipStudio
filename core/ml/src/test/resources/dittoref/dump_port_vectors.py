#!/usr/bin/env python3
"""Dump small test vectors for the Kotlin port of ref_pipeline.py (host math only).
Everything expected here is produced by the functions of ref_pipeline.py itself (imported, not re-implemented)."""
import json, os, random, sys, wave
import numpy as np
sys.path.insert(0, "/data/work/clipstudio-aot/dittoref/out")
import ref_pipeline as R

F32 = np.float32
ROOT = "/data/work/clipstudio-aot/dittoref"
OUT = os.path.join(ROOT, "out/port_vectors")
os.makedirs(OUT, exist_ok=True)
C = {k: v for k, v in np.load(os.path.join(ROOT, "out/ditto_consts.npz")).items()}
D = np.load(os.path.join(ROOT, "out/smoke/ref_dump.npz"))

arrays, meta = {}, {}
def put(name, a):
    a = np.ascontiguousarray(np.asarray(a), dtype=F32)
    assert np.isfinite(a).all(), name
    arrays[name] = a

# ---------------- consts checks
meta["consts_sums"] = {k: float(np.asarray(v, np.float64).sum()) for k, v in C.items() if np.asarray(v).dtype.kind == "f"}
meta["consts_shapes"] = {k: list(np.asarray(v).shape) for k, v in C.items()}

# ---------------- S0 audio
pcm, sr = R.read_wav_mono(os.path.join(ROOT, "data/speech_3s.wav"))
pcm16 = R.resample_sinc(pcm, sr)
assert np.array_equal(pcm16, D["pcm16k"]), "pcm16k differs from the smoke dump"
meta["speech_3s"] = dict(sr=sr, n_in=int(len(pcm)), n_out=int(len(pcm16)))
put("smoke_pcm16k", pcm16)
rs = np.random.RandomState(7)
x44 = (rs.standard_normal(11025) * 0.2).astype(F32)
put("rs44_in", x44); put("rs44_out", R.resample_sinc(x44, 44100))
x8 = (rs.standard_normal(1601) * 0.2).astype(F32)
put("rs8_in", x8); put("rs8_out", R.resample_sinc(x8, 8000))
x48 = (rs.standard_normal(4801) * 0.2).astype(F32)
put("rs48_in", x48); put("rs48_out", R.resample_sinc(x48, 48000))

# ---------------- S3 hubert: record chunks + real encoder outputs for the smoke run (n = 6)
n_smoke = len(D["aud_feat"])
M = R.Models(os.path.join(ROOT, "../ditto-out"), 8)
chunks, encs = [], []
def rec_hubert(c):
    chunks.append(c.copy()); e = M.hubert_chunk(c); encs.append(e.copy()); return e
aud = R.hubert_features(pcm16, rec_hubert, n_smoke)
meta["hubert_smoke_maxdiff_vs_dump"] = float(np.abs(aud - D["aud_feat"]).max())
put("smoke_hubert_in", np.stack(chunks)); put("smoke_hubert_enc", np.stack(encs)); put("smoke_aud_feat", D["aud_feat"])

# plan table: lengths -> frames, calls, chunk starts, checksums of every chunk for a ramp signal
plan = []
for L in [1, 639, 640, 641, 3199, 3200, 3201, 6400, 44800, 44801, 49152, 51200, 51201, 96000, 112000, 112001]:
    ramp = (np.arange(L, dtype=np.float64) % 977 / 977.0 - 0.5).astype(F32)
    cs = []
    def stub(c):
        assert c.shape == (6400,)
        cs.append([float(c.astype(np.float64).sum()), float(c[0]), float(c[-1]), int(np.count_nonzero(c))])
        return np.zeros((19, 1024), F32)
    f = R.hubert_features(ramp, stub)
    n = R.num_video_frames(L)
    starts, idx = [], 0
    while idx < n: starts.append(idx); idx += R.VALID_CLIP_LEN
    plan.append(dict(samples=L, frames=n, feat_rows=int(len(f)), hubert_calls=len(cs), chunk_stats=cs, window_starts=starts))
meta["plan"] = plan

# ---------------- S4
put("smoke_cond_all", D["cond_all"])
assert np.array_equal(R.build_cond(D["aud_feat"], C), D["cond_all"])

# ---------------- S5 schedule
meta["alphas_cumprod"] = [float(v) for v in R.alphas_cumprod()]
meta["ddim"] = {}
for steps in (1, 2, 5, 10, 25, 50):
    sch = R.ddim_schedule(steps)
    meta["ddim"][str(steps)] = dict(times=R.ddim_times(steps),
        rows=[[int(t), int(tn), None if a is None else float(a), None if c is None else float(c), None if s is None else float(s)] for (t, tn, a, c, s) in sch])

# smoke window (real lmdm graph outputs)
meta["smoke_t"] = [int(v) for v in D["win0_t"]]
for k in ("win0_x_init", "step_noise", "win0_step_x", "win0_step_x_start", "win0_step_pred_noise", "win0_pred",
          "win0_res_after", "win0_cond_frame", "res_kp_seq", "motion_clipped", "x_d_prestitch", "src_cond_frame",
          "kp_canonical", "kp_source_graph", "x_s", "src_pose_deg"):
    put("smoke_" + k, D[k])
meta["smoke_scale_ratio"] = float(D["scale_ratio"]); meta["smoke_blink_idx"] = [int(v) for v in D["blink_idx"]]
assert np.array_equal(D["win0_cond"], R.pad_window(D["cond_all"], 0))

# ---------------- synthetic multi-window runs: the REAL audio2motion_offline driver with a closed-form float32 step function
def syn_step(x, cond_frame, cond, t):
    x = x.astype(F32); cf = cond_frame.astype(F32); cd = cond.astype(F32)
    x_start = ((F32(0.5) * x + F32(0.25) * cf[:, None, :]) + F32(0.01) * cd[:, :, 0:265]) + F32(t) * F32(1e-4)
    pred_noise = F32(0.3) * x - F32(0.02) * cd[:, :, 838:1103]
    return x_start.astype(F32), pred_noise.astype(F32)

rs = np.random.RandomState(99)
syn_aud = (rs.standard_normal((150, 1024)) * 0.5).astype(F32)
STEPS = 5
noise_log = rs.standard_normal(((STEPS - 1) + 3, 80, 265)).astype(F32)   # 4 step noises, then one x_init per window
put("syn_aud_feat", syn_aud); put("syn_noise_log", noise_log)
src = R.make_source(D["src_cond_frame"], D["kp_canonical"].reshape(63))
scale_ratio = F32(C["ch_scale"][0] / src["scale"])
meta["syn"] = {}
blink_seed = None
for seed in range(1000):
    b = R.blink_schedule(150, len(C["delta_eye_arr"]), random.Random(seed))
    if b.any(): blink_seed = seed; break
class RecRng:
    def __init__(self, seed): self.r = random.Random(seed); self.draws = []
    def randint(self, a, b):
        v = self.r.randint(a, b); self.draws.append(v); return v
meta["blink_cases"] = []
for nfr, seed in [(150, blink_seed), (400, 3), (30, 1), (6, 1234), (1000, 5)]:
    rr = RecRng(seed); b = R.blink_schedule(nfr, 15, rr)
    meta["blink_cases"].append(dict(n=nfr, draws=rr.draws, idx=[int(v) for v in b]))
for n in (1, 6, 70, 71, 80, 150):
    cond_all = R.build_cond(syn_aud[:n], C)
    it = iter(noise_log); noise = lambda: next(it)[None].astype(F32)
    dump = dict(max_windows=10, windows=[])
    res, n_win = R.audio2motion_offline(cond_all, syn_step, C, R.ddim_schedule(STEPS), noise, dump)
    motion = R.clip_motion(res, C)
    blink = R.blink_schedule(n, 15, random.Random(blink_seed)) if n == 150 else np.zeros(n, np.int32)
    d0 = R.split_motion(motion[0])
    xd = np.stack([R.drive_frame(src, R.split_motion(motion[i]), d0, C["delta_eye_arr"][blink[i % len(blink)]], scale_ratio) for i in range(n)])
    put(f"syn{n}_res", res); put(f"syn{n}_xd", xd)
    if n == 150:
        put("syn150_motion_clipped", motion)
        put("syn150_cond_frames", np.stack([w["cond_frame"] for w in dump["windows"]]))
        put("syn150_win_pred", np.stack([w["pred"] for w in dump["windows"]]))
        meta["syn150_blink_idx"] = [int(v) for v in blink]
    meta["syn"][str(n)] = dict(windows=int(n_win), starts=[int(w["start"]) for w in dump["windows"]],
                               clipped_elems=int((motion != res).sum()), blink_nonzero=int(np.count_nonzero(blink)))
meta["syn_steps"] = STEPS

# ---------------- S8 render (64x64 centre crop of a real decoder output, plus the uint8 reference)
dec = D["keep_dec"][2]                                  # [1,3,256,256]
crop = dec[:, :, 96:160, 96:160]
r = R.render_to_hwc(crop)
put("render_dec_crop", crop); put("render_u8_crop", np.clip(np.floor(r + 0.5), 0, 255))
put("render_f32_crop", r)
meta["nchw_check"] = "to_nchw01(rgb)[0,c,y,x] == rgb[y,x,c]/255"
put("net_in_crop", D["net_in"][:, :, 100:108, 50:58]); put("rgb256_crop", D["rgb256"][100:108, 50:58].astype(F32))

# ---------------- write blob + manifest
off, man = 0, {}
with open(os.path.join(OUT, "vectors_f32le.bin"), "wb") as f:
    for k, a in arrays.items():
        f.write(a.astype("<f4").tobytes()); man[k] = dict(offset_floats=off, shape=list(a.shape)); off += a.size
json.dump(dict(blob="vectors_f32le.bin", total_floats=off, arrays=man, meta=meta), open(os.path.join(OUT, "vectors_manifest.json"), "w"))
print("floats", off, "bytes", off * 4, "blink_seed", blink_seed, "hubert diff", meta["hubert_smoke_maxdiff_vs_dump"])
print({k: v for k, v in meta["syn"].items()})
print("PORT_VECTORS_DONE")
