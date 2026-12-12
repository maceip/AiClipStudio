# AiClipStudio · Editing contract 02

[Walkthrough](Super-story.html) · [Review tool](Style-guide.html#review) · [Rule data](system/editing-rules.json)

This document specifies proposed Android behavior. The walkthrough simulates selected examples. Evidence from a real device or instrumented test is required for a release verdict.

## One edit, regardless of who asked

A creator drags train footage over a phrase. An assistant proposes the same placement from a prompt. Both resolve to the same operation and must produce the same composition. The assistant cannot supply authoritative timestamps, approve its own proposal or publish a file.

1. **Scope.** Capture project, working revision, actor, selected IDs and a unique request ID. Retain the caller’s checkpoint. Read original media without modifying it.
2. **Resolve.** Match stable words to measured speech alignment. Convert source samples to project time and quantize output to real frame boundaries. Do not infer position from a percentage of text length. If alignment is missing, use sentence boundaries or manual trim.
3. **Preview.** Show the range, actual time delta, affected assets and preserved work. Highlight changed facts. Unselected proposals are inert. A change of scope invalidates this preview.
4. **Commit.** Check the expected revision again. Store the edit, new revision, source lineage and receipt atomically. Reuse the original response on duplicate requests. Failed validation creates no edit. Use a durable queue with a stable operation ID for background work.
5. **Render.** Invalidate affected dependencies. Keep earlier assets playable until replacements pass checks. A changed sentence can require downstream recomposition even if the remaining five performances are reused.
6. **Recover.** Undo adds a compensating transaction. If later work relies on the edit, preview the dependency conflict before applying anything. Repeated Undo on the same target returns its original reversal. Keep per-take choice, undo history and published versions distinct.

### Example placement receipt

Illustrative fields for the Android design, not a wire-compatible BaoCut object. Intervals include their first instant and exclude their last. Store integer time units with a declared timebase. Render at 30 frames per second in this example.

```json
{
  "requestId": "place-017",
  "transactionId": "tx-017",
  "actor": "creator",
  "proposedBy": "assistant",
  "projectId": "solar",
  "baseRevision": 16,
  "revision": 17,
  "operation": "InsertBroll",
  "source": {"assetId":"train.mov","inUs":23000000,"outUs":29000000},
  "destination": {"beatId":"beat-2","inUs":6000000,"outUs":12000000},
  "outputFrames": [180,360],
  "created": ["shot-11"],
  "updated": ["composition"],
  "preserved": ["voice-track","take-4a","take-4b","source-train"],
  "durationDeltaUs": 0,
  "undoOf": null
}
```

**Creator-facing confirmation:** “Train added from 0:06 to 0:12. Your voice continues.” Offer Undo and History. Before persistence use “Adding footage…” instead. A saved edit and an encoded export are different events.

## Evidence matrix

| Rule | Exercise | Required evidence |
|---|---|---|
| E01 | Tap Apply twice, then restart. Cancel a separate proposal. | One transaction, one revision change and one matching receipt. No transaction for the cancel. |
| E02 | Undo after reopening. Repeat and try again after a dependent edit. | One inverse, no second inversion, explicit conflict when dependent work exists. |
| E03 | Remove a phrase and replace a shot. Restore the phrase and reopen the source. | Original file hashes match. Source trim and unrelated overlays survive. |
| E04 | Open Clean up and reject everything. Accept two independent suggestions together. | Zero preselection, zero changes on rejection, one reversible batch. |
| E05 | Select “At noon” from the transcript and the same frame from the filmstrip. Repeat without word timings. | Same measured interval both directions. Sentence or manual fallback when unaligned. |
| E06 | Replace 4.0 seconds with 4.5 seconds. | 24.0 → 24.5 s. Subsequent speech moves 0.5 s. A time-locked headline stays fixed. Recheck any overlaps. |
| E07 | Fail a replacement while playing the original. Retry and switch takes. | Original still plays. The accepted take becomes active only on commit. Other sentence outputs remain reusable. |
| E08 | Compare 40/30 mph, Maya/Mia and “runs”/“does not run.” | Differences visible in text and audible in context. None can be silently removed or bundled. |
| E09 | Activate model A, request B, then finish A late. Repeat after leaving the project. | B stays selected. No late success for A, duplicate job, forced navigation or wrong-project write. |
| E10 | Test a valid MP4 and one with missing final speech. | Only the valid file reaches delivery. Preserve the previous valid file, identify the failed check and retry the smallest affected step. |

## Boundary checks for Render 2

Sample encoded output on both sides of 2, 6, 7 and 12 seconds. At 30 fps compare frames 59/60, 179/180, 209/210 and 359/360 using decoded presentation timestamps. Allow for the specified fade. Check the final spoken interval against the source audio and listen around each join. Inspect crop, caption safety, oval placement and lip sync manually. Frame sampling alone does not establish perceptual quality. Keep the verification record bound to the output file and revision. For Render 1, use its own plan without the train and headline.

## Portable review protocol

Choose the relevant screen, attach the candidate, identify reviewer, commit and device. Each active rule needs evidence. A failure rejects the candidate. Unresolved checks remain pending. Use N/A only with a specific reason where the profile permits it. Export Markdown before leaving. A verified screen does not certify the rest of the app.

## Design provenance

Adapted for this project after reviewing BaoCut at [daf23e9](https://github.com/JimLiu/baocut/tree/daf23e92dbdc6ba741d7251996413a73b46f0d90). Relevant references include [transaction receipts](https://github.com/JimLiu/baocut/blob/daf23e92dbdc6ba741d7251996413a73b46f0d90/crates/video-engine/src/receipt.rs), [retake candidates](https://github.com/JimLiu/baocut/blob/daf23e92dbdc6ba741d7251996413a73b46f0d90/packages/runtime-core/src/ai-tools/retake-candidates.ts), [dead-air analysis](https://github.com/JimLiu/baocut/blob/daf23e92dbdc6ba741d7251996413a73b46f0d90/packages/runtime-core/src/agent-tools/dead-air.ts) and [background undo](https://github.com/JimLiu/baocut/blob/daf23e92dbdc6ba741d7251996413a73b46f0d90/packages/ui/src/components/thread/change-undo.ts). The Android rules, fixture timings and thresholds here are design decisions for AiClipStudio.
