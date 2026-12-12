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
