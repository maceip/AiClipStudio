# Voice and face pipeline review · Xiaomi 15T Pro

## What the current enrollment tells us

The saved reference is mono PCM16 at 44.1 kHz. The original take lasts 10.53 seconds and the saved WAV lasts 10 seconds. The saved signal measures about −43 dBFS RMS with a peak near 0.105 and no clipped samples. The duration difference warrants checking the last words. These measurements alone cannot establish whether the transcript matches, whether the room is noisy, or whether any words were lost.

The avatar has a selfie, a 256 × 256 crop and all three identity tensors. The high-resolution portrait and crop coordinates were missing. A Pixel camera tag describes where a photo originated. It says nothing about which pipeline the Pixel runs. Only the Xiaomi was available for this review.

The closed-mouth portrait provides no view of the teeth. The mouth already changes in generated frames before video encoding. Better framing and compositing can protect the surrounding face. They cannot recover the person's real teeth from that image.

## Changes and remaining limits

1. Microphone capture counts samples, reuses the recording buffer and limits capture to the supported reference length. WAV import checks format and size. The transcript is editable so a different recording can be paired with its actual words. No speech recognizer verifies that pairing.
2. Reference preparation rejects corrupt, heavily clipped or effectively empty signals, trims quiet edges with a margin and checks the speech length. Staged files protect the previous enrollment on ordinary publish failures. A process death during a multi-file rename can still interrupt publication.
3. Both portrait pickers accept photos or video. Video selection scores seven samples in the first ten seconds for face detection and detail. One frame feeds Ditto. Motion and additional mouth poses from the video do not condition the model.
4. The enrollment saves the upright image at up to 1920 pixels on its longer side, the matching crop and checked tensors together. Legacy recovery requires an exact match to the enrolled crop to avoid mixing identities.
5. Export uses the original portrait during silence when available and anchors blending to the face rectangle. Trimmed speech uses the audio offset in milliseconds before quantizing to 25 fps. This removes up to one frame of rounding error. It does not measure phoneme alignment.
6. Export can reuse a complete batch of generated frames after checking ordered WAV content, identity files, model metadata, app build and sampling configuration. A changed utterance invalidates the entire batch because motion is planned jointly. Cache eviction requires fresh inference. Preview has its own rendering path.

## Device results · December 12, 2026

The debug build passed four acquisition checks and one opt-in benchmark on the Xiaomi. The benchmark used a disposable enrollment, then removed it. The established profile remained in place.

- The old selfie failed the exact crop check. A separate coarse search over square crops in both orientations also found a substantial pixel mismatch. The cause is unresolved. The old profile still needs approved framing to benefit from full-resolution compositing.
- The fresh selfie enrollment took 1.89 s. The saved portrait was 1440 × 1920. A shifted crop survived save and reload. Face selection also succeeded on the 1080 × 1920 reference video.
- Preparing the saved WAV reduced 441,000 samples to 407,925 (9.25 s) and raised peak amplitude from 0.105 to 0.8. Gain also amplifies noise. These checks used existing media and did not evaluate a new live microphone take or synthesized voice quality.

| Stage | Execution | Calls | Mean per call |
| --- | --- | ---: | ---: |
| Speech features | CPU | 3 | 464 ms |
| Motion generation | NPU | 25 | 136 ms |
| Face warp | CPU | 12 | 2,065 ms |
| Face decoder | GPU | 12 | 1,041 ms |

The first batch took 42.254 s for 0.48 s of speech. A second request took 30 ms and produced 12 byte-identical frames. This measures face generation only. The warp and decoder overlap, so their times cannot be added to predict elapsed time. The renderer already uses up to six CPU threads for warp. Its source documents an OpenCL crash on this graph on both chipset families. Keep the existing routing until a replacement graph passes numerical and visual comparisons on hardware.

The app, editor, ML and media unit suites reported 816 passed, 7 skipped, zero failures. No video encoder or model was changed. Full-length export, previously observed corrupt video samples, and perceptual likeness remain unverified in this pass.

## Next fidelity comparison

Use the same utterance and compare the original portrait, pre-encode frames, final composite, poor reference and hosted ceiling at closed lips, lip closure during speech, open vowels and visible teeth. Check motion outside the mouth, jaw outline and timing separately. The hosted ceiling was not located. The existing local reference video was used only to exercise frame selection. Do not treat a successful face detection or cache hit as a likeness score.

## Two-phone follow-up · guided enrollment and warp experiments

The Pixel 11 Pro XL was connected for this follow-up. SHA-256 comparisons showed identical selfie, crop and F/M/C tensors on the two phones. Both existing profiles lacked the full portrait and framing metadata. Their installed warp files differ. The Pixel graph has 955 operators without RELU_0_TO_1 or SELECT. The Xiaomi graph has 915 operators including 24 RELU_0_TO_1 and two SELECTs. No installed model was replaced.

### Capture

Clones now gives microphone distance and timing guidance, runs the Ming conditioning checks before saving and suggests retakes for faint audio, possible clipping, sustained noise or abrupt endings. These are level heuristics, not speech recognition. Listen back and correct the transcript. The Xiaomi take triggered the faint-audio advice. The Pixel take did not.

The portrait flow checks for multiple faces, insufficient eye spacing and off-center framing. The square preview uses the crop width for dragging. Sharpness, exposure, face size and confidence inform video frame selection. There is no demand to turn the head. The downstream model still accepts just one view. A new approved portrait is necessary for profiles whose old crop cannot be matched.

### Timed comparison

Run FacePipelineBenchmark with instrumentation extras benchmarkFace=true and compareRate=true. This opt-in path enrolls the local selfie under a disposable ID, reloads the upright high-resolution portrait and crop, and uses the middle second of that device's stored WAV. The seed is 7. Different audio and installed models mean this compares modes within each phone. Times cover model execution and frame generation, excluding enrollment, composition and video encoding.

| Phone | 25 inferred frames | 13 inferred plus 12 interpolated | Reduction | Mean absolute RGB difference on interpolated lower-face crops |
| --- | ---: | ---: | ---: | ---: |
| Pixel 11 Pro XL | 109.30 s | 66.82 s | 38.9% | 1.70 / 255 |
| Xiaomi 15T Pro | 71.84 s | 43.73 s | 39.1% | 1.41 / 255 |

Each mode ran once per phone, full rate first. Both use a 25 Hz motion schedule. The experiment averages neighboring RGB predictions before JPEG compression, keeps both endpoints and never crosses speech boundaries. The retained lower-face crops matched exactly. The comparison region is x 76–179 and y 133–204 in 256-pixel model space. Small mean errors can hide localized tooth and lip differences. A visual check of four Xiaomi frame pairs showed softer mouth detail during interpolation. Neither these stills nor the numeric metric establish audiovisual sync. Keep full-rate inference enabled.

The raw Xiaomi frames showed a bright band near row 224 in both modes. Full-resolution composition now fades to the original portrait between 79% and 85% of the square height. This protects the shoulders while keeping the center of the face opaque. It does not repair raw model output or profiles without a verified backdrop.

### Hardware investigation

Use tools/model-pipeline/rewrite_warp_clamps.py with the Xiaomi graph and a new output path. It replaces 24 FP32 clamps with lower and upper bounds. The original and candidate CPU features had maximum absolute difference zero for each of two synthetic input sets. These are numerical smoke tests. The standalone Android FP32 OpenCL benchmark could not prepare either the candidate on Xiaomi or the installed graph on Pixel. The ADD delegate reported a non-unit batch. Unsupported embedding lookup, slices and tensor layouts also remained. Both LiteRT AOT target attempts stopped because the macOS distribution lacked apply_plugin_main. The local Linux VM was stopped. No NPU binary was produced.

On Pixel, XNNPACK profiling attributed 66.8% of instrumented warp time to convolutions. Counting dense convolution shapes gives about 159.5 billion multiply-accumulates per frame. The depth-sliced network represents depth as batches of up to 16. tools/model-pipeline/probe_warp_slice.py extracts one depth plane from the largest convolution for a standalone timing test. With the same Pixel weights, six CPU threads, FP32 OpenCL, three warmups and 15 timed invocations, the second run averaged 22.53 ms CPU and 10.43 ms GPU on Pixel, 7.68 ms CPU and 6.66 ms GPU on Xiaomi. This excludes the other planes, transfers between models and contention with the existing GPU decoder. It cannot predict end-to-end savings.

A dedicated implementation should benchmark a fused depth convolution with resident weights and a tiled depth dimension, retain the existing boundary padding and verify the entire feature tensor before comparing lip closures and teeth in motion. A loop with a separate GPU dispatch and host transfer for every plane risks losing the isolated speedup. The existing verified frame cache remains active for repeat exports.

## Matched capture and native reconstruction pass

The phones no longer have identical active profiles. The Pixel now has a new portrait and crop metadata. The Xiaomi still has a studio headshot with no matching full-size image. Its camera selfie is a different picture. Neither default profile was replaced. The tests enrolled a separate copy of the same camera selfie on each phone. The resulting 1440 x 1920 JPEG, approved crop PNG, and one-second WAV matched byte for byte between devices. The source rectangle was (79,277)-(1347,1545). This is **not** a before/after comparison against the studio portrait.

Voice review and Ming enrollment now share the same preparation function. Imported takes are checked for clipping before conversion to 44.1 kHz as well as after it. Large camera and video crops use successive filtered reductions, including after a pan, instead of sampling just four source pixels per output pixel. Legacy recovery still reproduces the old sampler and demands exact equality. The device checks used stored recordings, not a fresh microphone take. Video still supplies one selected frame.

### What changed visually

The decoder already computes RGB at 512 x 512 before its final resize. `tools/model-pipeline/export_native_decoder.py` exposes that tensor in a separate file. Given a real warp feature tensor, the maximum CPU error after reducing the native RGB back to 256 was 5.96e-8 on both model files. The native output skips the Android 256-only sharpening pass. More pixels did not correct the generated tooth shape. Xiaomi raw frames still showed the bright horizontal shoulder artifact; the high-resolution composite masked it.

`compare_lip_geometry.py` is an offline alternative: align the generated face to the photo using eye and nose landmarks, warp the photographed lip texture, and take the mouth interior from Ditto. It preserves the surrounding face, but also freezes blinks and head motion. It does not learn the person's teeth. Neither variant has been selected as the production default.

### One second of identical speech

One run per mode, seed 7, 25 PNGs per result. Times include model setup, motion, rendering and writing the raw frames. The last column measures loading and compositing all 25 frames using the Android overlay, excluding saving the proof JPEGs. No video encoding is included. The first-frame times show why these single runs should not be interpreted as steady-state speedups.

| Phone | Mode | First frame (s) | Render (s) | Warp mean (ms/call) | Decoder mean (ms/call) | Composite (s) |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| Xiaomi | 256 | 19.19 | 71.34 | 2174 | 1045 | 4.23 |
| Xiaomi | 512 | 26.04 | 81.75 | 2323 | 1120 | 0.60 |
| Xiaomi | 512 half rate | 18.22 | 47.02 | 2373 | 1192 | 0.71 |
| Pixel | 256 | 38.97 | 109.04 | 2944 | 757 | 4.75 |
| Pixel | 512 | 61.92 | 132.80 | 2974 | 798 | 0.79 |
| Pixel | 512 half rate | 27.16 | 62.90 | 3008 | 779 | 0.66 |

Xiaomi ran 256 then 512; half rate ran separately. Pixel ran 512, 256, half rate. Thermal status was NONE at Xiaomi endpoints and changed from NONE to LIGHT during Pixel's 256 run. Both selected CPU audio features, CPU warp and GPU reconstruction. Motion selected GPU on Pixel and the NPU artifact on Xiaomi; XNNPACK also delegated 56/123 nodes in the latter. Graph selection is not proof of exclusive NPU execution.

At half rate, all 13 inferred frames matched the corresponding 512 frames exactly. Averaging adjacent predictions visibly doubled the edges of teeth during quick changes, especially frame 23. `compare_warp_interpolation.py` evaluates an alternative using mesh alignment before averaging. On 12 held-out odd frames, mean absolute RGB error around the lips fell from 3.02 to 2.48 on Pixel and 2.56 to 1.98 on Xiaomi (0-255). Only 7 of 12 frames improved per device. The region is the bounding box of both neighboring lip contours plus four pixels. This measures agreement with Ditto, not phoneme sync or real likeness.

The one-second measurements above were written before an additional forced-FP16 trial aborted both instrumentation processes while packing weights. Retrying without that cache on Xiaomi failed in `EMBEDDING_LOOKUP` with an invalid index on the real input. The forced-FP16 option was removed. A successful standalone timing run with arbitrary inputs was not sufficient.

### Five-second proof and repeat exports

Xiaomi completed an isolated full-rate native render of the middle five seconds of the same original recording. The 125 frames took 374.288 s, including 32.009 s to first frame. Compositing took another 5.299 s excluding JPEG writes. Android reported thermal status NONE at both endpoints; that is not a continuous temperature trace. Graph means including readback: audio features 187 ms (25 calls), motion 139 ms (50), warp 2755 ms (125), decoder 1308 ms (125). Warp and decoding overlap. The separate Mac review encode took 1.32 s for a 1620 x 1080 H.264/AAC comparison with 125 frames and 5.000 s on both streams. This is **not** a Media3 export timing or evidence of phoneme alignment.

The left view uses Android's native-size decoder experiment and full portrait composite. The right uses the offline lip transfer on the same frames. The latter preserves skin detail, but the open-mouth frames still show generated lower teeth. The smallest tracked inner-lip gap was 2.72 pixels in 256-space, not a confirmed lip seal. The smiling selfie is a poor control for assessing closures. The next controlled capture should include a relaxed closed mouth and visible teeth during actual speech with synchronized audio. The hosted ceiling file remains unverified.

On 62 held-out frames from this longer sample, mesh alignment reduced mean lip-region error from 3.01 to 2.53, improving 38 frames. This is an offline comparison, not a measured on-device speedup. Keep 25 fps inference.

On Pixel the separate production frame-track test took 79.543 s for 12 frames and 45 ms to reuse them byte for byte. Those times include the export renderer's setup, unlike the raw graph measurements. Changing the spoken audio still invalidates the batch. Eight focused host tests and six acquisition tests per phone passed. Both phones received the debug build without the rejected FP16 option.

### GPU warp partition

`export_warp_hourglass.py` isolates the 40 convolutions and surrounding operations between the initial deformation sampler and the mask/occlusion outputs. It stacks the depth slices vertically, pads between planes and removes each gutter before other layers. Both output tensors matched the original CPU partition exactly for a seeded input. This is **not** the whole warp model; sampling, stitching, transfers and GPU contention with the decoder remain outside the measurement.

Same Pixel-derived weights on both phones. Standalone Android `benchmark_model`, six CPU threads or FP32 OpenCL, two warmups and five timed calls. The GPU delegated 424/424 operators in one partition on each phone. The CPU returned exactly the host reference; GPU maximum absolute errors across the mask and occlusion tensors respectively were 3.41e-5 and 6.10e-5 on Xiaomi, 3.79e-5 and 6.10e-5 on Pixel. All 10,747,904 values per invocation were finite in the saved outputs; correlations exceeded 0.99999999999 on both tensors.

| Phone | Tiled CPU (ms) | Tiled GPU (ms) |
| --- | ---: | ---: |
| Xiaomi | 1974 | 1069 |
| Pixel | 1768 | 1076 |

The Linux x86-64 LiteRT 2.4.1 AOT test produced no usable NPU binary. MediaTek's plugin could not load NeuronAdapter even after installing the SDK package. The Tensor SDK download returned 404; the local Tensor compiler required AVX, which was unavailable in the translated environment. Retry on a native AVX-capable Linux host with working vendor libraries. Do not deploy the partial outputs.

### Complete split warp and synchronization follow-up

`export_split_warp.py` exports the full computation as three models. The two CPU samplers retain the original stitching, grid lookup and skip tensors. Only the batch-one convolution section runs on the GPU. On each installed export, CPU execution of the three parts gave zero maximum absolute feature error for two tests: the enrolled source as both keypoint arrays, then canonical points as the driving array. The latter is a wiring check, not speech.

`FacePipelineBenchmark#retainedComparison` with `-e modes split -e splitDir NAME` uses `front.tflite`, `tiled.tflite` and `back.tflite` in a new versioned `cache/NAME` and the native decoder. One second of matched 25 fps speech, seed 7, 25 calls per partition excluding warmup:

| Phone | CPU warp + concurrent decoder (s) | Split + serial decoder (s) | Split first frame (s) | Front / tiled / back / decode (ms per frame) |
| --- | ---: | ---: | ---: | --- |
| Xiaomi | 81.75 | 101.99 | 27.05 | 624 / 1269 / 167 / 1057 |
| Pixel | 132.80 | 131.54 | 53.96 | 652 / 1322 / 513 / 749 |

`compare_avatar_motion.py` checked the speech, source, crop and indices before comparing raw RGB frames. Maximum channel difference was 1/255 on each phone. The largest measured change in inner gap, width or outer height was under 0.002 pixels in the 256 crop on either phone. This reproduces the *rejected* mouth closely. Both GPUs delegated the 424-node middle; extra transfers and serial decoder execution are included in wall time. Do not enable the split: Xiaomi regressed and the single Pixel run cannot establish a gain. The native compilation blockers above still apply.

`measure_avatar_sync.py` uses [Oxford SyncNet](https://github.com/joonson/syncnet_python) v2 with a fixed portrait-derived face box and equal interior support at offsets from -15 through +15 frames. For the five-second Xiaomi proof, full rate, averaging held-out odd frames' neighbors and mesh-aligned interpolation all minimized distance at a one-frame video lag (40 ms). The three-frame delayed control moved each minimum to four frames. Median minus minimum distance was 4.01, 3.56 and 3.65 respectively. These are relative diagnostics on one utterance, not evidence of phoneme accuracy. Neither interpolation variant resolved tooth ghosting.

### Dedicated reconstruction alternatives

The tested accelerated reconstruction path is the native 512 GPU decoder after the split above. Neither it nor the offline local lip replacement fixed the mouth. The following are architecture feasibility checks, **not** measured replacement renders:

- [MuseTalk](https://github.com/TMElyralab/MuseTalk) changes a 256-square face region using Whisper Tiny, a VAE and a cross-attention UNet. It can use a real speaking reference video, but cannot consume Ditto's HuBERT tensors or replace just the decoder. Its published real-time result uses a Tesla V100, not either phone.
- [LivePortrait](https://github.com/KlingTeam/LivePortrait) provides retargeting and video-driven reconstruction, not an audio-to-motion replacement. Moving to its standard warper still requires dense 3D sampling. A matched recorded driving clip would isolate reconstruction quality from audio prediction.
- [EchoMimic](https://github.com/BadToBest/EchoMimic) supports audio plus selected landmarks; the accelerated pipeline reports about 50 seconds for 240 frames on a V100. No deployable phone artifact or comparable mobile measurements were found here.

None supplies the missing evidence of this speaker's real mouth shapes. Keep production rendering unchanged. Use speaking enrollment to obtain reference geometry; validate on held-out real speech before claiming accuracy or enabling an experimental driver.

### Source geometry experiment and capture validation

`-e modes source` changes three inputs together: the motion condition, the 63 canonical coordinates and the scale ratio. The eye channels remain the template's. This mode does **not** apply the speaking-video mouth limits. Compare against `native`, not `base`.

| Device and duration | Native median width | Source median width | Native median inner gap | Source median inner gap |
| --- | ---: | ---: | ---: | ---: |
| Pixel, 1 s | 56.96 | 53.86 | 10.44 | 10.42 |
| Xiaomi, 5 s | 53.62 | 52.88 | 9.31 | 4.87 |

Units are pixels in the aligned 256 crop. Source geometry took 111.633 s on Pixel and 357.641 s on Xiaomi. The 125-frame Xiaomi result barely articulates in the first motion window. SyncNet's median-minus-minimum fell from 4.01 to 2.15 and the best offset moved from +1 to -1 frames. Its delayed control moved to +3 rather than the expected +2, so the new offset is unstable. Reject this variant: reducing expansion by suppressing speech is not a fix.

The camera scan records video without audio. The portrait reader maps 478 points per accepted face crop and corrects in-plane roll on the full portrait; it cannot reconstruct occluded features or correct substantial yaw. A speaking clip can supply separate rest, open, wide, jaw and inner-mouth views. Inner-mouth brightness ranks visible detail; it is not a tooth detector. These are local enrollment assets, not evidence that the decoder learned a person's teeth.

For a paired limit test, use a real speaking clip in private `cache/avatar-scans/` and pass `-e speakingFile NAME.mp4` instead of `-e photoFile ...` with `-e modes native`. This builds an isolated profile, then writes `native/` and `calibrated/` from the same predictions. `MouthLimits` operates only in the comparison. Check the held-out movement and closures against synchronized footage of the same speaker before promoting it. No benchmark should treat video generated by the renderer as the speaker's ground truth.

The bundled MediaPipe detector is the `face_landmarks_detector.tflite` member of the existing manifest's Ditto task (member SHA-256 `c7d54204ce0448474c7f3fa9af494787c0965cbdd6f20fc72867e43046bd43d5`). Opt-in voice isolation uses [DTLN](https://github.com/breizhn/DTLN/tree/1de1f15a8b5b7e1c44905618ff2ef70ca8277fbc), both full-precision pretrained stages, with the upstream MIT license in the assets directory. It produces a separate 16 kHz take, not a lossless 44.1 kHz signal or speaker identification. Listen to the processed take before saving.

### Reproducing the comparison

Use the bundled LiteRT runtime for the vendor dispatch libraries. Supply explicit local input filenames from `files/enrollments/{avatar,voice}/creator_default`. The candidate is separate from installed models. `proofName` must be a new private cache directory name. The retained test intentionally leaves personal media there; do not commit or upload it.

```sh
python tools/model-pipeline/export_native_decoder.py "$DECODER" "$OUTPUT" "$FP32_WARP_FEATURES"
adb -s "$SERIAL" shell run-as com.clipstudio mkdir cache/native-probe
adb -s "$SERIAL" shell -T 'run-as com.clipstudio sh -c "cat > cache/native-probe/decoder512.tflite"' < "$OUTPUT"
adb -s "$SERIAL" shell am instrument -w -r \
  -e class 'com.clipstudio.FacePipelineBenchmark#retainedComparison' \
  -e benchmarkFace true -e proofName matched-proof -e seconds 1 \
  -e modes base.native.half -e photoFile "$PHOTO" -e voiceFile "$WAV" \
  -e candidateDir native-probe com.clipstudio.test/androidx.test.runner.AndroidJUnitRunner
adb -s "$SERIAL" exec-out run-as com.clipstudio tar -cf - -C cache matched-proof > "$ARCHIVE"
```

After extracting locally, run the two `compare_*.py` scripts with the proof directory and the Ditto `face_landmarker.task` (also pass `native` as the second argument to `compare_lip_geometry.py`). They require NumPy, Pillow, SciPy and ai-edge-litert. Neither host experiment is part of the measured phone timings.
