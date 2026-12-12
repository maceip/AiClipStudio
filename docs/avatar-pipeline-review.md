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
