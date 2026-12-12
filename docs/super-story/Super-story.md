# AiClipStudio · The super story

Maya wants to explain how a train can run on sunlight after dark. She has one sentence in mind, a portrait and a 45-second video. She wants to publish a vertical clip in her own voice. On first playback she hears a phrase she would never say. The test is whether she can fix it, illustrate it and leave with a playable file without losing any earlier work.

[Open the visual style guide](Style-guide.html) · [Review a Compose preview](Style-guide.html#review) · [Token values](system/tokens.json)

The style guide governs visual requirements. Storyboard illustrations describe behavior and are not pixel references.

## Read this first

This is a proposed Android interaction contract. The 117 entries below include optional sheets, selections, errors, system handoffs and alternate entry points. Most are optional. The HTML is a guided, simulated review. Follow Next scene for the extended story, or use All views to jump. The screen links in this document give the default path. **The actual caller always overrides a default return route.**

### The play-by-play

1. Maya opens Spark, types the question and taps Generate. She sees four beats on one surface. She edits only what she dislikes.
2. She asks to make the video. Because this is her first clip, she records a sample, saves “Maya Chen” and picks a portrait. Each save acknowledges its own outcome. Finishing setup brings her directly back to the same script. A returning creator skips setup.
3. She can listen first. Pronunciation overrides change what the engine says while preserving caption spelling. She hears the first sentence while the other five are being animated.
4. Render 1 is a complete 24-second talking-head performance. Maya can immediately export it. She instead hears “the train uses noon power,” selects the phrase and changes it to “the train draws on stored energy.”
5. **Detour test.** With sentence four selected at 0:13.2 she needs another voice. The app checkpoints the text and caret before opening the model picker. She chooses a model and returns during loading. The original take still plays. If activation fails, Retry is available in context. No silent voice replacement. She can stay with her saved clone.
6. She generates only the new line and auditions both takes. The new one lasts 4.5 seconds. The next line moves half a second later. She keeps the original as an alternative.
7. She selects “At noon” through the end of beat two. She opens Android’s picker, imports train.mov, returns to the same placement and chooses seconds 23–29 from the source. The video covers 0:06–0:12 of the project. She chooses an oval and keeps narration continuous. The train audio starts muted.
8. She puts “Solar after dark” on screen between 0:02 and 0:07, checks her captions and replays both cuts. The title is independent of the cutaway. The oval disappears automatically when the cutaway ends.
9. Render 2 reuses five performances and composites the updated picture. It is 24.5 seconds. Maya can compare by sentence, revert or keep going. Nothing goes to the gallery yet.
10. She chooses Export and checks the actual crop, graphics and captions. A single job writes an MP4. Before delivery, check tracks, duration, cut boundaries and the final spoken words. A failed check preserves the last working export. She watches the encoded result, saves a copy and optionally opens Android Share. Her second project starts on Spark with her creator already available.

### Timing ledger

| Project interval | Render 1 | Render 2 |
|---|---|---|
| 0–2 s | Presenter | Presenter |
| 2–6 s | Presenter | Presenter and headline |
| 6–7 s | Presenter | Train, oval, headline |
| 7–12 s | Presenter | Train and oval |
| 12–16 s | Original sentence four | Corrected take |
| 16–16.5 s | Next sentence | Corrected take ends |
| 16.5–24.5 s | Original ends at 24 s | Remaining lines, shifted 0.5 s |

These are example times. Audio establishes the actual duration. An alternate version and a second project are separate concepts. A new project starts with the saved creator, never the previous project’s words or footage.

## Navigation is a promise

The Android owner of a detour issues a request ID with an origin route, project and revision IDs, beat and sentence IDs, selected text offsets, playhead, scroll and focus, active sheet, draft checkpoint and pending intent. Persist durable state before leaving. Keep only stable references in navigation arguments. Nested requests resolve in reverse order. A task completing after the user has left can update its origin but never force a navigation.

| Entry | Return contract |
|---|---|
| Editor → Settings → AI Models | System Back returns one level. A named “Return to sentence 4” can finish the whole request chain. Only pop the entries opened by that request. |
| Standalone Settings or Clones | Return to the original tab with query and scroll intact. Do not invent a project. |
| Voice capture → permission → system settings | Recheck permission on resume, then restore the recorder idle. Never begin recording automatically. |
| Import WAV, portrait, logo, model or footage | Return the asset to the requesting control. Distinguish file copied, verified, selected and applied. Cancellation preserves the previous asset. |
| Render notification or cold launch | Resolve job to exact version. Rebuild Render as parent when no previous stack exists. A stale ID opens recovery, never a different project. |
| Update, rotation, process death or interrupted copy | Rehydrate the checkpoint. Reconcile job IDs before launching work. Recover a missing URI through a picker in place. |
| Switch root tabs | Save each tab’s stack and restore it on return. Re-tapping Spark must never silently reset a script. |
| Share or gallery | Dismissal goes back to that video. Report a gallery save only after finalization. The chooser opening does not prove delivery. |

**System Back order:** dismiss keyboard → dismiss temporary selection → dismiss sheet → pop one caller → leave root. An unsaved recording or irreversible discard receives a clear choice. Routine autosaved edits do not cause confirmation fatigue. Always offer a visible named return in a detour, even when a gesture also works.

## One operation pattern throughout Android

Use one shared operation presenter in the design system and one durable operation record per request. Model a stable ID, target revision, phase, readable verb, measured fraction if available, allowed actions and recovery destination. Screens observe it. Do not implement custom loading gestures per feature.

| Phase | Visible response | Behavior |
|---|---|---|
| Press | Material pressed feedback immediately | Accept once, preserve width and focus, block repeat submission. |
| Pending | Saving voice… or Importing video… | After 200 ms use the same thin chartreuse line. Measured progress only when reliable. Static line and live verb for reduced motion. |
| Checkpoint | Choice saved. Loading voice… | Show “You can leave” only once the checkpoint and resumable work are durable. |
| Ready | Voice active. Existing takes unchanged. | Read back stored setting and verify engine activation. Announce once. Return to caller with the same outcome visible. |
| Failed | Couldn’t load voice. Maya is still active. Retry | Preserve the working value. Retry just that operation. Never show success on enqueue. |
| Canceled | Import canceled. Original kept. | Cancel only on explicit request. Discard temporary output, preserve draft and prior selection. |

Use the line below the initiating action, under the affected sentence or beneath the queued item. Only a genuinely blocking task uses a scrim. Long-running operations expose playable segments or Leave and notify when supported. Keep errors until resolved or dismissed. TalkBack announces changes in phase, not every tick. No disabled gray button without a nearby explanation.

### Release checks

- Double-tap every slow action. Verify a single operation and exactly one result.
- Background immediately before and after checkpointing. Only the latter can promise safe departure. Kill and restore. Check text, time, revision, selection and sheet.
- Complete an old activation after a newer choice. Ignore the stale result, including its success message.
- Leave during a save, open a different clip, then finish. No forced redirect or wrong-project change.
- Cancel the picker, deny permission, choose corrupt media and run out of storage. Preserve the prior usable asset in every case.
- Fail sentence six. Retry that sentence. Verify the other five outputs and the first render are untouched.
- Compare preview and exported frames on either side of 2, 6, 7 and 12 seconds. Confirm continuous narration, legible headline and exact return.
- Reopen both completed versions after export. Confirm the gallery copy plays independently.

## Editing standard 02

[Editing contract and release tests](Editing-contract.md) · [Start cleanup](Super-story.html#cleanup) · [Review an assistant proposal](Super-story.html#assistant) · [Exercise a failed export](Super-story.html#badexport)

The main story leaves the optional cleanup untouched. In the alternate exercise Maya previews two suggestions. The 0.8-second breath becomes 0.3 seconds and removing the false start saves another 1.2 seconds. Selecting both takes the sample from 24.0 to 22.3 seconds. The 40/30 mph retake example is deliberately separate from the solar train script. It never enters the batch.

The first beat contains “This train runs on sunshine.” and “Even after dark.” Beat two contains “At noon, solar panels charge the batteries for later.” Beat three is sentence four, “At sunset, the train uses noon power.” Beat four closes with “The sun is down.” and “Your ride home runs on stored daylight.”

## View directory

These are review states, including alternate outcomes. Follow the caller when a sheet is opened from another route. Each entry links to a dedicated evidence checklist.

## First launch

### 001 · [Start with the story](Super-story.html#home)

How can a train run on sunlight after dark?

Maya opens Clip Studio for the first time and types one question. The app saves the draft immediately. Required device models download quietly from DigitalOcean Spaces. No account, camera or microphone prompt interrupts typing.

[Generate](Super-story.html#beats) · [Explore angles](Super-story.html#angles) · [Use the microphone](Super-story.html#dictate) · [Open past clips](Super-story.html#library)

[Review this state](Style-guide.html#case-home) · E04 · E09 — Distinguish proposals from accepted changes. Start unselected. Rejecting or leaving a proposal leaves the project unchanged.

### 002 · [Speak the idea](Super-story.html#dictate)

How can a train run on sunlight after dark?

Ask for microphone access only on tap. Transcribe into an editable draft. Never submit an unreviewed recording or replace text already typed.

[Use these words](Super-story.html#home) · [Type instead](Super-story.html#home) · [Microphone unavailable](Super-story.html#permissions)

[Review this state](Style-guide.html#case-dictate) · E04 · E09 — Distinguish proposals from accepted changes. Start unselected. Rejecting or leaving a proposal leaves the project unchanged.

### 003 · [Choose an opening](Super-story.html#angles)

This train runs on sunshine after dark. / Where does solar power go at noon? / What powers your evening commute?

Optional. Each opening changes the emphasis. Keep the source idea and let Maya return without accepting a rewrite.

[Use the first angle](Super-story.html#beats) · [Keep my original](Super-story.html#home)

[Review this state](Style-guide.html#case-angles) · E04 · E09 — Distinguish proposals from accepted changes. Start unselected. Rejecting or leaving a proposal leaves the project unchanged.

### 004 · [Read all four beats](Super-story.html#beats)

A 24-second draft

Generate four editable beats from the question. Maya reads the hook, explanation, evidence and final thought together. This example uses six sentences across four beats. Before audio exists, durations are estimates.

[Make my clip](Super-story.html#identity) · [Edit a line](Super-story.html#draft) · [Hear the script](Super-story.html#listen) · [Reorder beats](Super-story.html#order) · [Model unavailable](Super-story.html#models) · [Check device readiness](Super-story.html#models)

[Review this state](Style-guide.html#case-beats) · E04 · E05 · E09 — Distinguish proposals from accepted changes. Start unselected. Rejecting or leaving a proposal leaves the project unchanged.

### 005 · [Move a beat](Super-story.html#order)

Drag a shot to move its words with it.

The thumbnail, text and attached footage travel together. Recalculate downstream times. Offer move up and down as accessible alternatives to drag.

[Done](Super-story.html#beats) · [Undo move](Super-story.html#beats)

[Review this state](Style-guide.html#case-order) · E04 · E05 · E09 — Distinguish proposals from accepted changes. Start unselected. Rejecting or leaving a proposal leaves the project unchanged.

### 006 · [Make it speakable](Super-story.html#draft)

At noon, solar panels charge the batteries. They store energy for later.

Tap a sentence to type. Highlight only the changed words. A long breath group offers Split here. Splitting the text does not create an extra story beat.

[Keep changes](Super-story.html#beats) · [Shorten](Super-story.html#short) · [Hear it](Super-story.html#listen)

[Review this state](Style-guide.html#case-draft) · E04 · E05 · E09 — Distinguish proposals from accepted changes. Start unselected. Rejecting or leaving a proposal leaves the project unchanged.

### 007 · [Accept a rewrite](Super-story.html#short)

At noon, solar panels charge batteries. They store energy for later.

Read the proposed wording in context before accepting it. Preserve the previous version in edit history. The entire four-beat script is never silently replaced.

[Use rewrite](Super-story.html#beats) · [Keep original](Super-story.html#draft)

[Review this state](Style-guide.html#case-short) · E04 · E05 · E09 — Distinguish proposals from accepted changes. Start unselected. Rejecting or leaving a proposal leaves the project unchanged.

## Creator setup

### 008 · [Bring your own voice](Super-story.html#identity)

Use your own voice and portrait in this clip.

First use only. Open the missing setup step from the project. Keep the draft and return address. A returning creator with a working voice and portrait goes straight to generation when no review is needed.

[Set up my voice](Super-story.html#voice) · [Use saved creator](Super-story.html#check) · [Back to script](Super-story.html#beats)

[Review this state](Style-guide.html#case-identity) · E03 · E07 · E09 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 009 · [Record a voice sample](Super-story.html#voice)

Read this aloud at your normal pace. “My train leaves at sunset, just as the city lights come on.”

Voice and Avatar are the two Clones tabs. Request the microphone just in time. Save Voice stays unavailable until a valid recording or import exists.

[Record](Super-story.html#record) · [Import WAV](Super-story.html#take) · [Permission denied](Super-story.html#permissions) · [Avatar](Super-story.html#avatar)

[Review this state](Style-guide.html#case-voice) · E03 · E07 · E09 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 010 · [Hear the room](Super-story.html#record)

My train leaves at sunset, just as the city lights come on.

Display elapsed time and the actual input level. Stop cleanly on interruption. Keep the previous saved voice until the new sample is validated and saved.

[Stop recording](Super-story.html#take) · [Discard](Super-story.html#voice)

[Review this state](Style-guide.html#case-record) · E03 · E07 · E09 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 011 · [Name and save the voice](Super-story.html#take)

Maya Chen     ✎

Maya listens and renames the voice inline. Save both the name and usable voice data. From standalone Clones, remain there after saving and offer Avatar. In clip setup, continue to the missing portrait.

[Save Voice](Super-story.html#avatar) · [Play take](Super-story.html#take) · [Record again](Super-story.html#voice)

[Review this state](Style-guide.html#case-take) · E03 · E07 · E09 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 012 · [Choose a portrait](Super-story.html#avatar)

Use a clear photo of yourself.

Keep the existing portrait until a replacement succeeds. Use Android Photo Picker for one image. A photo with no usable face leads to another selection.

[Pick photo](Super-story.html#crop) · [Take selfie](Super-story.html#camera) · [Voice](Super-story.html#voice)

[Review this state](Style-guide.html#case-avatar) · E03 · E07 · E09 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 013 · [Take one photo](Super-story.html#camera)

Face the camera in even light.

Show the live camera and a face guide. Back releases the camera and restores the previous screen. Do not change the saved portrait yet.

[Take photo](Super-story.html#crop) · [Use a photo instead](Super-story.html#avatar) · [Permission denied](Super-story.html#permissions)

[Review this state](Style-guide.html#case-camera) · E03 · E07 · E09 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 014 · [Check the face](Super-story.html#crop)

Keep your eyes and mouth inside the frame.

Maya aligns the crop and checks the result. Commit the new avatar only after processing succeeds. Save a reference to the chosen creator version in the project.

[Save portrait](Super-story.html#audition) · [Choose another](Super-story.html#avatar) · [Face not found](Super-story.html#noface)

[Review this state](Style-guide.html#case-crop) · E03 · E07 · E09 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 015 · [Check the pairing](Super-story.html#audition)

This train runs on sunshine.

Play a short synchronized sample with the saved voice. A project audition must never overwrite the global avatar. The time to create this sample is separate from a full video render.

[Use in this clip](Super-story.html#listen) · [Try another photo](Super-story.html#avatar) · [Back to Clones](Super-story.html#clones)

[Review this state](Style-guide.html#case-audition) · E03 · E07 · E09 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

## First render

### 016 · [Listen before animating](Super-story.html#listen)

This train runs on sunshine. Even after dark.

Audio-only audition is optional. Tap any sentence to hear it. If no voice exists, offer setup or the selected device voice. A pre-render recording returns here after audition.

[Sounds right](Super-story.html#check) · [Fix pronunciation](Super-story.html#pronounce) · [Change delivery](Super-story.html#delivery) · [Record a line](Super-story.html#resay) · [Missing voice model](Super-story.html#repair)

[Review this state](Style-guide.html#case-listen) · E01 · E07 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 017 · [Teach a pronunciation](Super-story.html#pronounce)

Read “7 PM” as “seven P M” / Hear the sentence / Remember for future scripts

Keep caption spelling separate from speech input. Replay the whole line. Saving a pronunciation for future projects is an explicit choice.

[Use for this clip](Super-story.html#listen) · [Cancel](Super-story.html#listen)

[Review this state](Style-guide.html#case-pronounce) · E01 · E07 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 018 · [Direct one line](Super-story.html#delivery)

Even after dark.  / Read it more slowly, with a pause before “dark”.

Only offer adjustments supported by the chosen speech engine. A line can override the project default. Preserve the previous take if synthesis fails.

[Hear this version](Super-story.html#listen) · [Use my recording](Super-story.html#resay)

[Review this state](Style-guide.html#case-delivery) · E01 · E07 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 019 · [Start with saved defaults](Super-story.html#check)

Maya Chen · 4 beats · 6 sentences

Skip this review when the creator has already confirmed their defaults. The first render is a playable talking-head draft. Exporting a delivery file happens later.

[Generate video](Super-story.html#render1) · [Change appearance](Super-story.html#look) · [Listen first](Super-story.html#listen) · [Needs attention](Super-story.html#warning)

[Review this state](Style-guide.html#case-check) · E01 · E07 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 020 · [Set the starting look](Super-story.html#look)

Home studio · Vertical video

Preview the actual crop and background. Returning users inherit their saved look. Changes here affect this project only.

[Use this look](Super-story.html#check) · [Adjust framing](Super-story.html#frame) · [Cancel](Super-story.html#check)

[Review this state](Style-guide.html#case-look) · E01 · E07 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 021 · [Resolve only real issues](Super-story.html#warning)

The second line may be hard to say in one breath.

An advisory can be ignored. Missing voice files or required models block only the affected operation. Never show fabricated processing times, credits or percentages.

[Edit the sentence](Super-story.html#draft) · [Keep it](Super-story.html#render1) · [Check downloads](Super-story.html#models)

[Review this state](Style-guide.html#case-warning) · E01 · E07 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 022 · [Render 1 begins](Super-story.html#render1)

Animating the first sentence

Snapshot the script, creator, voice and timing. Save each completed segment. Use the translucent loader briefly, then reveal playable results. Background continuation requires a resumable job.

[Watch the first line](Super-story.html#partial) · [Continue in background](Super-story.html#queue) · [A sentence fails](Super-story.html#failed) · [Cancel](Super-story.html#cancel)

[Review this state](Style-guide.html#case-render1) · E01 · E07 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 023 · [Watch while it finishes](Super-story.html#partial)

Three of six sentences are ready.

Play only completed contiguous segments. Stop at the unfinished boundary without a black frame. If Maya edits a ready line, invalidate only affected work and ignore stale results.

[Watch the full draft](Super-story.html#reveal) · [Edit a ready sentence](Super-story.html#sentence) · [See progress](Super-story.html#queue)

[Review this state](Style-guide.html#case-partial) · E01 · E07 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 024 · [See yourself first](Super-story.html#reveal)

This train runs on sunshine.

Show the first draft edge to edge with sound and controls on tap. No editor panels obscure the first viewing. Maya hears “the train uses noon power” and wants a more natural line.

[Finish watching](Super-story.html#verdict) · [Edit now](Super-story.html#editor) · [Export](Super-story.html#export)

[Review this state](Style-guide.html#case-reveal) · E01 · E07 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 025 · [Keep a good first take](Super-story.html#verdict)

24 seconds · 6 sentences

Keep Render 1 available. Going into Edit creates a working revision. An alternate generation never overwrites the original.

[Edit video](Super-story.html#editor) · [Export this version](Super-story.html#export) · [Make another version](Super-story.html#another)

[Review this state](Style-guide.html#case-verdict) · E01 · E07 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

## Speech editing

### 026 · [Select what sounds wrong](Super-story.html#editor)

At sunset, the train uses noon power.

The portrait, spoken text, filmstrip and waveform share one playhead. Maya taps the fourth sentence. A tap seeks, a long press selects a range. Back clears selection before leaving the project. Clean up and Edit by request open proposals. Neither changes the project until accepted.

[Select a word](Super-story.html#word) · [Select sentence](Super-story.html#sentence) · [Edit visuals](Super-story.html#visual) · [Captions](Super-story.html#captions) · [Reframe](Super-story.html#frame) · [Export](Super-story.html#export) · [Clean up](Super-story.html#cleanup) · [Project history](Super-story.html#history) · [Edit by request](Super-story.html#assistant) · [Change voice](Super-story.html#demo)

[Review this state](Style-guide.html#case-editor) · E02 · E05 · E06 · E07 — Offer an accessible inverse for reversible changes. Retry Undo without repeating it. Resolve dependent changes before restoring.

### 027 · [Choose the exact range](Super-story.html#word)

At sunset, the train uses noon power.

Drag word selection handles or use the waveform. A cut shortens the clip. Fix words changes the script. Cover changes only the picture. Disable word precision without alignment data.

[Fix words](Super-story.html#fix) · [Cut 0.8 seconds](Super-story.html#undo) · [Cover with footage](Super-story.html#visual)

[Review this state](Style-guide.html#case-word) · E02 · E05 · E06 · E07 — Offer an accessible inverse for reversible changes. Retry Undo without repeating it. Resolve dependent changes before restoring.

### 028 · [Work on one sentence](Super-story.html#sentence)

At sunset, the train uses noon power.

Select the entire sentence and see its duration. Keep the original performance playable while an alternative is being prepared.

[Change wording](Super-story.html#fix) · [Re-say](Super-story.html#resay) · [Compare takes](Super-story.html#takes) · [Review pauses](Super-story.html#pause) · [Visuals](Super-story.html#visual) · [Check for retakes](Super-story.html#difference)

[Review this state](Style-guide.html#case-sentence) · E02 · E05 · E06 · E07 — Offer an accessible inverse for reversible changes. Retry Undo without repeating it. Resolve dependent changes before restoring.

### 029 · [Change the wording](Super-story.html#fix)

At sunset, the train draws on stored energy.

Replace “uses noon power” with “draws on stored energy.” Show the affected sentence before generating. Only sentence four needs a new performance.

[Generate new take](Super-story.html#rerender) · [Record it myself](Super-story.html#resay) · [Keep original](Super-story.html#editor)

[Review this state](Style-guide.html#case-fix) · E02 · E05 · E06 · E07 — Offer an accessible inverse for reversible changes. Retry Undo without repeating it. Resolve dependent changes before restoring.

### 030 · [Regenerate just this line](Super-story.html#rerender)

At sunset, the train draws on stored energy.

Generate the replacement audio and synchronized face together. Render 1 stays playable. Discard a late result if its source text changed while the job ran.

[Compare takes](Super-story.html#takes) · [Keep editing](Super-story.html#editor) · [Cancel take](Super-story.html#sentence) · [Script changed](Super-story.html#conflict)

[Review this state](Style-guide.html#case-rerender) · E02 · E05 · E06 · E07 — Offer an accessible inverse for reversible changes. Retry Undo without repeating it. Resolve dependent changes before restoring.

### 031 · [Say it yourself](Super-story.html#resay)

At sunset, the train draws on stored energy.

Show a readable prompter and actual recording level. A manual take can replace synthesized speech. Keep the original until the recording is accepted and lip sync is ready.

[Stop and listen](Super-story.html#takes) · [Record again](Super-story.html#resay) · [Cancel](Super-story.html#sentence)

[Review this state](Style-guide.html#case-resay) · E02 · E05 · E06 · E07 — Offer an accessible inverse for reversible changes. Retry Undo without repeating it. Resolve dependent changes before restoring.

### 032 · [Choose a performance](Super-story.html#takes)

At sunset, the train draws on stored energy.

Audition the original and revised line with surrounding speech. The corrected take lasts 4.5 seconds instead of 4.0. The selected take is a project choice. Other takes remain available.

[Use take 2](Super-story.html#retime) · [Keep take 1](Super-story.html#editor) · [Record another](Super-story.html#resay) · [Compare meaningful differences](Super-story.html#difference)

[Review this state](Style-guide.html#case-takes) · E04 · E07 · E08 — Distinguish proposals from accepted changes. Start unselected. Rejecting or leaving a proposal leaves the project unchanged.

### 033 · [See what moves](Super-story.html#retime)

At sunset, the train draws on stored energy.

The project grows from 24.0 to 24.5 seconds. Later speech and attached visuals move by half a second. Flag any fixed-time graphic that now overlaps a cut. Do not stretch the voice to hide the change. Keep timing commits the selected take and writes the revision entry.

[Keep timing](Super-story.html#visual) · [Compare again](Super-story.html#takes) · [Undo](Super-story.html#editor)

[Review this state](Style-guide.html#case-retime) · E02 · E05 · E06 · E07 — Offer an accessible inverse for reversible changes. Retry Undo without repeating it. Resolve dependent changes before restoring.

### 034 · [Listen across a pause](Super-story.html#pause)

Even after dark.

Play the breath in context. A pause can carry meaning. Offer shorten before removing it entirely. Keep changes reversible and update all speech anchors.

[Shorten pause](Super-story.html#undo) · [Remove pause](Super-story.html#undo) · [Keep pause](Super-story.html#editor) · [Leave a natural breath](Super-story.html#tighten)

[Review this state](Style-guide.html#case-pause) · E02 · E05 · E06 · E07 — Offer an accessible inverse for reversible changes. Retry Undo without repeating it. Resolve dependent changes before restoring.

### 035 · [Review the join](Super-story.html#undo)

Listen to the cut.

Loop a short section around the edit. Keep undo and redo available after the temporary confirmation disappears. The removed source remains in the project.

[Undo](Super-story.html#editor) · [Keep cut](Super-story.html#editor) · [Show removed material](Super-story.html#removed)

[Review this state](Style-guide.html#case-undo) · E02 · E05 · E06 · E07 — Offer an accessible inverse for reversible changes. Retry Undo without repeating it. Resolve dependent changes before restoring.

## Picture and sound

### 036 · [Choose what changes](Super-story.html#visual)

At noon, solar panels charge the batteries.

Maya selects the second beat, from 0:06 to 0:12. The base presenter and narration continue underneath. Choosing a visual must never rewrite the selected words.

[Add B-roll](Super-story.html#source) · [Edit presenter](Super-story.html#presenter) · [Add graphic](Super-story.html#graphic) · [Change outfit](Super-story.html#outfit) · [Back to edit](Super-story.html#editor) · [Describe a change](Super-story.html#assistant)

[Review this state](Style-guide.html#case-visual) · E03 · E05 · E06 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 037 · [Choose moving footage](Super-story.html#source)

A train passing solar panels at sunset

Preview moving clips with sound muted. Suggestions use the selected words. Generated footage is an optional capability. Keep the selection when opening a picker or camera.

[Choose video](Super-story.html#import) · [Generate footage](Super-story.html#generate) · [Record footage](Super-story.html#capture) · [Use suggested shot](Super-story.html#trim)

[Review this state](Style-guide.html#case-source) · E03 · E05 · E06 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 038 · [Bring in a file](Super-story.html#import)

train.mov · 45 seconds

The Android picker returns to the calling sheet. Copy or retain a durable URI, verify video decoding, then save the asset. Importing alone never inserts a shot. Back during transfer keeps a resumable copy running when supported.

[Import and return](Super-story.html#trim) · [File unavailable](Super-story.html#missing) · [Cancel](Super-story.html#source)

[Review this state](Style-guide.html#case-import) · E03 · E05 · E06 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 039 · [Capture a cutaway](Super-story.html#capture)

Frame the train and tap record.

Release the camera on Back. Ask before discarding an unsaved recording. A completed recording goes straight to source trim in this project.

[Use recording](Super-story.html#trim) · [Retake](Super-story.html#capture) · [Cancel](Super-story.html#source)

[Review this state](Style-guide.html#case-capture) · E03 · E05 · E06 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 040 · [Generate a cutaway](Super-story.html#generate)

A silver train passing a solar farm at sunset.

Keep each generated candidate. Preview before insertion. If the device cannot generate footage, offer Record or Choose video instead of a dead action.

[Use this result](Super-story.html#trim) · [Try another](Super-story.html#generate) · [Cancel](Super-story.html#source)

[Review this state](Style-guide.html#case-generate) · E03 · E05 · E06 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 041 · [Pick six source seconds](Super-story.html#trim)

Use 0:23–0:29 of the 0:45 recording.

Drag the source handles to find the moving train. This selects which frames to use. It does not yet change the project timeline.

[Place in clip](Super-story.html#place) · [Different video](Super-story.html#source)

[Review this state](Style-guide.html#case-trim) · E01 · E03 · E05 · E06 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 042 · [Set the cut and return](Super-story.html#place)

Cut in 0:06 · Back to you 0:12

The upper track covers six seconds of narration. Drag the whole range to move it or adjust either edge. A short source prompts trim or choose another. No silent freeze or loop.

[Choose presenter](Super-story.html#presenter) · [Snap to speech](Super-story.html#snap) · [Replace footage](Super-story.html#source)

[Review this state](Style-guide.html#case-place) · E01 · E03 · E05 · E06 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 043 · [Anchor a cut to words](Super-story.html#snap)

From “At noon” to just before “At sunset”

Highlight the linked phrase and both boundaries. Snapping moves the picture cut only. Splitting video and deleting speech remain separate actions.

[Use these boundaries](Super-story.html#place) · [Adjust by hand](Super-story.html#place)

[Review this state](Style-guide.html#case-snap) · E01 · E03 · E05 · E06 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 044 · [Keep Maya on screen](Super-story.html#presenter)

Show my face over the train.

Outside the cutaway the presenter fills the frame. During it Maya chooses an oval. Drag and pinch the actual preview. Voice stays audible in every layout.

[Use oval](Super-story.html#mix) · [Hide presenter](Super-story.html#hide) · [Other layouts](Super-story.html#layouts) · [Reposition](Super-story.html#position)

[Review this state](Style-guide.html#case-presenter) · E03 · E05 · E06 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 045 · [Let the footage fill the frame](Super-story.html#hide)

Your voice continues over the footage.

Hide the image only. At 0:12 return to the uninterrupted presenter track. No separate return event is required.

[Use full footage](Super-story.html#mix) · [Show me again](Super-story.html#presenter)

[Review this state](Style-guide.html#case-hide) · E03 · E05 · E06 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 046 · [Compare compositions](Super-story.html#layouts)

Circle / Cutout / Side by side

Preview circle, background-removed cutout or split screen using the selected media. Offer cutout only when segmentation is available.

[Keep oval](Super-story.html#presenter) · [Adjust position](Super-story.html#position)

[Review this state](Style-guide.html#case-layouts) · E03 · E05 · E06 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 047 · [Keep the face clear](Super-story.html#position)

Drag to move. Pinch to resize.

Snap to safe corners. Avoid captions and lower thirds. Also offer accessible position and size adjustments. Keep the change scoped to this shot by default.

[Apply to this shot](Super-story.html#mix) · [Reset](Super-story.html#presenter)

[Review this state](Style-guide.html#case-position) · E03 · E05 · E06 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 048 · [Hear the transition](Super-story.html#mix)

Voice 100% / Train sound 0% / Straight cut

Mute source audio by default and preserve spoken audio. Preview entry and exit at their real positions. Adjust the two cuts independently.

[Save cutaway](Super-story.html#placed) · [Adjust sound](Super-story.html#sound) · [Change transition](Super-story.html#transition)

[Review this state](Style-guide.html#case-mix) · E03 · E05 · E06 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 049 · [Bring in the train quietly](Super-story.html#sound)

Voice 100% / Train sound 12%

Audition the sound under speech and guard against clipping. Never replace narration with source audio on import.

[Keep mix](Super-story.html#mix) · [Mute footage](Super-story.html#mix)

[Review this state](Style-guide.html#case-sound) · E03 · E05 · E06 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 050 · [Choose the join](Super-story.html#transition)

Straight cut / Dissolve / Slide

Loop the join. A straight cut has zero duration. Only show duration for transitions that need it. Keep spoken time fixed.

[Keep straight cut](Super-story.html#reviewcut) · [Back to sound](Super-story.html#mix)

[Review this state](Style-guide.html#case-transition) · E03 · E05 · E06 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 051 · [Check the return](Super-story.html#reviewcut)

0:12 · Back to Maya

At six seconds the train appears. At twelve seconds Maya fills the frame again and speaks the corrected line. Confirm the oval disappears and audio remains continuous.

[Add headline](Super-story.html#graphic) · [Replay from 0:05](Super-story.html#place) · [Edit video](Super-story.html#editor)

[Review this state](Style-guide.html#case-reviewcut) · E03 · E05 · E06 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 052 · [Try another outfit](Super-story.html#outfit)

A rust canvas jacket

Use the creator’s own preview. Compare candidates before applying. Preserve identity and audio. Flag any shot requiring regeneration and keep the existing version until acceptance.

[Apply to this shot](Super-story.html#visual) · [Apply to all presenter shots](Super-story.html#scope) · [Cancel](Super-story.html#visual)

[Review this state](Style-guide.html#case-outfit) · E03 · E05 · E06 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 053 · [Review a broader change](Super-story.html#scope)

This will change every shot where Maya appears.

Show the affected shots before a broad edit. Preserve the current version. Never change the saved global creator from the project.

[Create alternate version](Super-story.html#another) · [Only this shot](Super-story.html#visual)

[Review this state](Style-guide.html#case-scope) · E03 · E05 · E06 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 054 · [Write the lower third](Super-story.html#graphic)

Solar after dark / Maya Chen · Transit

Tap the headline directly to edit it. Drag within the video-safe region. The graphic is independent of captions and the spoken transcript.

[Set timing](Super-story.html#gtime) · [Change style](Super-story.html#style) · [Ticker or logo](Super-story.html#ticker)

[Review this state](Style-guide.html#case-graphic) · E03 · E05 · E06 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 055 · [Set type and position](Super-story.html#style)

Left aligned / White text / Chartreuse rule

Adjust text size, contrast, alignment and position over the actual video. Test both presenter and train backgrounds. Keep the speaker’s mouth visible.

[Keep style](Super-story.html#graphic) · [Reset](Super-story.html#graphic)

[Review this state](Style-guide.html#case-style) · E03 · E05 · E06 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 056 · [Add a separate graphic](Super-story.html#ticker)

Evening service · Solar storage

Choose ticker text or import a logo. Each has its own position, duration and visibility. Logo import returns here. Do not invent a news claim or watermark.

[Set its timing](Super-story.html#gtime) · [Cancel](Super-story.html#graphic)

[Review this state](Style-guide.html#case-ticker) · E03 · E05 · E06 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 057 · [Decide when it disappears](Super-story.html#gtime)

Show 0:02–0:07 · Fade out

The headline starts over Maya and stays for the first second of train footage. Its five-second range crosses the cut. Preview the join before committing.

[Keep independent](Super-story.html#captions) · [Link to B-roll](Super-story.html#linked)

[Review this state](Style-guide.html#case-gtime) · E03 · E05 · E06 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 058 · [Follow a moving shot](Super-story.html#linked)

Follow B-roll from 0:06 to 0:12.

Store the shot reference. If the cut moves, the graphic follows it. Removing a linked shot asks whether to keep the graphic at its last times.

[Link to shot](Super-story.html#captions) · [Keep independent](Super-story.html#gtime)

[Review this state](Style-guide.html#case-linked) · E03 · E05 · E06 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 059 · [Check the words on screen](Super-story.html#captions)

At sunset, the train draws on stored energy.

Use real caption samples to choose style, size and vertical position. Break phrases at cuts. Keep text away from the oval and headline. Spoken pronunciations never overwrite caption spelling.

[Review framing](Super-story.html#frame) · [Edit caption text](Super-story.html#captiontext) · [Review changes](Super-story.html#revision)

[Review this state](Style-guide.html#case-captions) · E03 · E05 · E06 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 060 · [Correct a written word](Super-story.html#captiontext)

At sunset, the train draws on stored energy.

Caption edits affect displayed text only. If Maya wants a different performance, go to the sentence editor with the matching range selected.

[Save caption](Super-story.html#captions) · [Change speech instead](Super-story.html#fix)

[Review this state](Style-guide.html#case-captiontext) · E03 · E05 · E06 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 061 · [Check the output crop](Super-story.html#frame)

9:16 / Follow face

Use a true output-ratio crop. Choose follow face or locked framing. Switching ratio requires checking text and presenter safe areas again. Return to Appearance when opened there.

[Use this framing](Super-story.html#revision) · [Return to edit](Super-story.html#editor)

[Review this state](Style-guide.html#case-frame) · E03 · E05 · E06 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

## Second render

### 062 · [Review the difference](Super-story.html#revision)

One new take · One cutaway · One headline

Render 1 is still 24 seconds. The working version is 24.5 seconds. Reuse unchanged performances and composite the new visual layers. Export remains a separate explicit decision.

[Render version 2](Super-story.html#render2) · [Back to edit](Super-story.html#editor) · [Watch original](Super-story.html#original) · [Project history](Super-story.html#history)

[Review this state](Style-guide.html#case-revision) · E01 · E03 · E07 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 063 · [Render 2 begins](Super-story.html#render2)

Combining the new take and footage

Write a new revision, never over the known-good video. Check all dependencies before marking it playable. A failed render leaves Render 1 and the editable project intact.

[Watch version 2](Super-story.html#second) · [Continue in background](Super-story.html#queue) · [Interrupted](Super-story.html#resume) · [Cancel](Super-story.html#cancel)

[Review this state](Style-guide.html#case-render2) · E01 · E03 · E07 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 064 · [Watch the finished change](Super-story.html#second)

At noon, solar panels charge the batteries.

Play the complete 24.5-second result. At 0:02 the headline enters, at 0:06 the train appears, at 0:07 the headline leaves, at 0:12 Maya returns. The corrected take ends at 0:16.5.

[Compare with original](Super-story.html#compare) · [Export](Super-story.html#export) · [Keep editing](Super-story.html#editor)

[Review this state](Style-guide.html#case-second) · E01 · E03 · E07 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 065 · [Compare matching moments](Super-story.html#compare)

At sunset, the train draws on stored energy.

Compare by sentence anchor rather than raw seconds after the duration change. Preserve both renders. Selection changes the active version only after confirmation.

[Keep version 2](Super-story.html#export) · [Watch version 1](Super-story.html#original) · [Revise again](Super-story.html#editor)

[Review this state](Style-guide.html#case-compare) · E01 · E03 · E07 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 066 · [Revisit the original](Super-story.html#original)

At sunset, the train uses noon power.

The original remains untouched. Choosing it for export does not delete version 2 or uncommitted edits.

[Return to comparison](Super-story.html#compare) · [Export original](Super-story.html#export)

[Review this state](Style-guide.html#case-original) · E01 · E03 · E07 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 067 · [Start a second interpretation](Super-story.html#another)

Keep the script and try a new delivery.

Fork from the selected revision. Give the copy its own working state. Preserve source footage, creator references and all existing takes.

[Create a copy](Super-story.html#delivery) · [Cancel](Super-story.html#verdict)

[Review this state](Style-guide.html#case-another) · E01 · E03 · E07 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

## Export and return

### 068 · [Confirm the actual output](Super-story.html#export)

9:16 · 1080 × 1920 · 30 fps / Captions on · Headline on

Open one Material 3 bottom sheet over the selected version. Show the real composition and duration. Separate captions, graphics and any disclosure. Scroll above navigation insets. Back dismisses without starting a job. Verify the selected revision again before sharing.

[Start export](Super-story.html#encode) · [Change captions](Super-story.html#captions) · [Back to editor](Super-story.html#editor)

[Review this state](Style-guide.html#case-export) · E03 · E09 · E10 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 069 · [Create the MP4](Super-story.html#encode)

Writing the video file

Queue one job per version and output configuration. Repeated taps cannot enqueue duplicates. Publish a file only after finalization and playback checks. A successful encoder callback starts verification. It never enables sharing on its own.

[Verify output](Super-story.html#verify) · [Continue in background](Super-story.html#queue) · [Low storage](Super-story.html#storage) · [Cancel](Super-story.html#cancel)

[Review this state](Style-guide.html#case-encode) · E09 · E10 — Match job, project, revision and selection before applying results. Ignore stale completions and deduplicate repeated submissions.

### 070 · [Watch, save or share](Super-story.html#ready)

Solar after dark

The completed export points to its exact revision. Watch plays the encoded file. Save writes a gallery copy. Share opens Android’s chooser without sending anything automatically.

[Save to gallery](Super-story.html#saved) · [Watch](Super-story.html#watch) · [Share](Super-story.html#share) · [Edit a copy](Super-story.html#editor) · [See verification report](Super-story.html#report)

[Review this state](Style-guide.html#case-ready) · E09 · E10 — Match job, project, revision and selection before applying results. Ignore stale completions and deduplicate repeated submissions.

### 071 · [Know where it went](Super-story.html#saved)

Solar after dark.mp4

Confirm only after the gallery write succeeds. A second tap opens the existing copy or asks before saving a duplicate. Preserve the editable project.

[Back to Spark](Super-story.html#library) · [Share](Super-story.html#share) · [Watch](Super-story.html#watch)

[Review this state](Style-guide.html#case-saved) · E09 · E10 — Match job, project, revision and selection before applying results. Ignore stale completions and deduplicate repeated submissions.

### 072 · [Hand off deliberately](Super-story.html#share)

Solar after dark.mp4

Open Android’s share sheet with a temporary read grant. Dismissal returns to the same video. Do not claim a recipient received it.

[Return to video](Super-story.html#ready)

[Review this state](Style-guide.html#case-share) · E09 · E10 — Match job, project, revision and selection before applying results. Ignore stale completions and deduplicate repeated submissions.

### 073 · [Watch an existing file](Super-story.html#watch)

Solar after dark

Playback starts from the selected export. Back returns to the source list or detail with its position restored. Editing forks the matching revision.

[Done](Super-story.html#ready) · [Edit a copy](Super-story.html#editor)

[Review this state](Style-guide.html#case-watch) · E09 · E10 — Match job, project, revision and selection before applying results. Ignore stale completions and deduplicate repeated submissions.

### 074 · [Find a project again](Super-story.html#library)

Search clips or scripts

Search title and spoken text. Show real thumbnails and the next useful action. Draft resumes writing, unfinished work resumes editing, finished files offer Watch and Share.

[Open draft](Super-story.html#beats) · [Resume edit](Super-story.html#editor) · [Watch export](Super-story.html#ready) · [New clip](Super-story.html#home) · [Delete project](Super-story.html#delete)

[Review this state](Style-guide.html#case-library) · E01 · E03 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 075 · [Delete deliberately](Super-story.html#delete)

Remove this draft and its takes? Gallery copies stay on your phone.

Name the project and explain scope. Stop active work only after confirmation. Shared creator profiles, other projects and external gallery copies survive.

[Keep project](Super-story.html#library) · [Confirm deletion](Super-story.html#library)

[Review this state](Style-guide.html#case-delete) · E01 · E03 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

## Other entry points

### 076 · [Make the next clip](Super-story.html#returning)

What should I explain next?

A second project starts with saved creator defaults and fresh project media. Skip enrollment and routine checks. If a dependency is missing, open only that repair and return to this project.

[Generate](Super-story.html#beats) · [Continue a draft](Super-story.html#library) · [Resume prepared draft](Super-story.html#check)

[Review this state](Style-guide.html#case-returning) · E01 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 077 · [Manage the creator](Super-story.html#clones)

Maya Chen · Voice and portrait

Standalone Clones stays in its own tab. In-context setup instead returns to the requesting clip. Changes create a new creator version. Existing videos never silently switch people.

[Voice](Super-story.html#voice) · [Avatar](Super-story.html#avatar) · [Use in a new clip](Super-story.html#home)

[Review this state](Style-guide.html#case-clones) · E01 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 078 · [Find ongoing work](Super-story.html#queue)

Solar after dark / Version 2 / Open the latest playable video

Show active, failed and completed jobs separately. Tap an exact job to see its project and revision. Cancelling a job is distinct from deleting the project.

[Open result](Super-story.html#ready) · [Resume job](Super-story.html#resume) · [Review failure](Super-story.html#failed) · [Back to Spark](Super-story.html#library) · [Check the export](Super-story.html#verify) · [Project history](Super-story.html#history)

[Review this state](Style-guide.html#case-queue) · E01 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 079 · [Open the exact job](Super-story.html#notification)

Solar after dark / Version 2 is ready

A notification carries project, revision and job IDs. Cold start reconstructs the return path. Back leads to Render. No notification permission is required to find the result there.

[Watch result](Super-story.html#ready) · [Still running](Super-story.html#queue) · [Job removed](Super-story.html#gone)

[Review this state](Style-guide.html#case-notification) · E01 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 080 · [Start from an Android request](Super-story.html#function)

Saved script from an external request

The project’s createSparkFromIdea function saves a scripted clip. Open that exact project when requested. It must never initiate recording, export or sharing on its own.

[Review draft](Super-story.html#beats) · [Find in Spark](Super-story.html#library)

[Review this state](Style-guide.html#case-function) · E01 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 081 · [Reopen after interruption](Super-story.html#restore)

At sunset, the train draws on stored energy.

Restore project ID, revision, unsaved text, selection, time, sheet and pending detour. Reconcile saved jobs before showing progress. If the user deliberately opened another project, do not force a redirect.

[Resume sentence 4](Super-story.html#sentence) · [Resume pending job](Super-story.html#resume) · [Open Spark](Super-story.html#library) · [Project history](Super-story.html#history)

[Review this state](Style-guide.html#case-restore) · E01 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 082 · [Change a default](Super-story.html#settings)

Speech engine / AI Models / Captions / Aspect ratio / App updates

Standalone Settings returns to its originating tab. A project request returns to its exact selection. Changing a default affects future work unless Maya explicitly applies it to this clip.

[Test voice](Super-story.html#test) · [AI Models](Super-story.html#models) · [App update](Super-story.html#update) · [Done](Super-story.html#home)

[Review this state](Style-guide.html#case-settings) · E01 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 083 · [Hear the selected engine](Super-story.html#test)

This train runs on sunshine.

Play the selected sample before committing. Indicate whether this engine supports the saved voice. Never substitute a different speaker silently. Settings and AI Models share one saved choice.

[Choose a model](Super-story.html#models) · [Return to Settings](Super-story.html#settings)

[Review this state](Style-guide.html#case-test) · E01 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 084 · [Verify the model choice](Super-story.html#models)

Ming 3.0 · Current voice / Qwen3 TTS · Built-in voice / Import model

Required assets download on launch. Present usable options only, with quiet Retry for failures. Selection must be stored and the runtime must acknowledge it. Keep the last working model until activation succeeds.

[Try the return-flow demo](Super-story.html#demo) · [Back to Settings](Super-story.html#settings) · [Voice missing](Super-story.html#repair)

[Review this state](Style-guide.html#case-models) · E01 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 085 · [Return after an update](Super-story.html#update)

Your draft is saved before installation.

Use the project’s direct update channel. Resolve Android installation permission back to this request. If the system restarts the app, reopen the saved checkpoint.

[Back to Settings](Super-story.html#settings) · [Resume after restart](Super-story.html#restore)

[Review this state](Style-guide.html#case-update) · E01 · E09 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

## Recovery

### 086 · [Keep the good sentences](Super-story.html#failed)

Five sentences are ready. Sentence 6 could not finish.

Keep completed media and identify the failed task. Retry only the missing work. If a sentence is skipped, visibly mark the gap and require an explicit resolution before export.

[Retry sentence 6](Super-story.html#partial) · [Inspect sentence 6](Super-story.html#lastline) · [Leave and resume](Super-story.html#queue)

[Review this state](Style-guide.html#case-failed) · E03 · E09 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 087 · [Leave without losing work](Super-story.html#cancel)

Your script, saved takes and finished versions will stay.

Back leaves the job alone. Stop is explicit. Cancel only the current task, remove unfinished temporary output and retain the last durable checkpoint.

[Keep working](Super-story.html#queue) · [Stop job](Super-story.html#library)

[Review this state](Style-guide.html#case-cancel) · E03 · E09 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 088 · [Resume safely](Super-story.html#resume)

Last completed sentence saved / Check available footage

Reattach to an active job by ID. If interrupted, restart only the smallest incomplete unit from its checkpoint. Do not duplicate the job or show false progress.

[Resume job](Super-story.html#queue) · [Open editor](Super-story.html#editor)

[Review this state](Style-guide.html#case-resume) · E03 · E09 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 089 · [Recover from denial](Super-story.html#permissions)

Allow access in Android settings or choose a file.

Recheck the permission on return. Resume the originating recorder or camera only after a new tap. Offer WAV for voice, Photo Picker for avatar and video picker for B-roll.

[Return from Android settings](Super-story.html#restore) · [Choose existing file](Super-story.html#import) · [Cancel](Super-story.html#restore)

[Review this state](Style-guide.html#case-permissions) · E03 · E09 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 090 · [Keep the saved face](Super-story.html#noface)

No clear face was found. Your previous portrait is safe.

Show the reason, keep the previous enrollment usable and return to the same clip if setup was requested in context.

[Pick another](Super-story.html#avatar) · [Return to Clones](Super-story.html#clones)

[Review this state](Style-guide.html#case-noface) · E03 · E09 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 091 · [Reconnect the source](Super-story.html#missing)

The original train video is unavailable.

Restore the source trim if compatible. Otherwise preview the replacement before changing timing. Keep a visible missing-media state until repaired or intentionally removed.

[Choose replacement](Super-story.html#import) · [Keep editing](Super-story.html#editor)

[Review this state](Style-guide.html#case-missing) · E03 · E09 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 092 · [Recover an interrupted export](Super-story.html#storage)

The video could not be saved. Your project is safe.

Keep the validated render. Retry the file write after enough storage exists. Do not require another generation or remove user files.

[Retry export](Super-story.html#encode) · [Change output](Super-story.html#export) · [Return to project](Super-story.html#editor)

[Review this state](Style-guide.html#case-storage) · E03 · E09 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 093 · [Handle a stale link](Super-story.html#gone)

This job was removed.

A stale notification never opens the wrong clip. Offer the closest surviving parent and name what happened.

[Open Render](Super-story.html#queue) · [Find a project](Super-story.html#library)

[Review this state](Style-guide.html#case-gone) · E03 · E09 — Preserve original media, trim boundaries and usable versions after editing, canceling and reopening.

### 094 · [Test a detour](Super-story.html#demo)

At sunset, the train draws on stored energy.

Use the live simulation to change a voice model, import a video or save a preference. Try leaving while the operation runs and force a failure. The same sentence, playhead and working text must survive. Back never cancels an activation. A newly selected default cannot rewrite a saved performance.

[Return to editor](Super-story.html#editor) · [Repair unavailable model](Super-story.html#repair)

[Review this state](Style-guide.html#case-demo) · E07 · E09 — Keep the last working performance available during regeneration and after failure. Compare alternatives before activation.

## Review and recovery

### 095 · [Review before cutting](Super-story.html#cleanup)

No changes yet / 0:03.2 · Pause 0.8 s / 0:12 · Two similar takes / 0:20 · Possible false start

AI proposals live beside manual edits. Audition each in context. Nothing starts checked, including high confidence matches. Keep dismissals tied to the source revision.

[Review pause](Super-story.html#tighten) · [Compare takes](Super-story.html#difference) · [Select cuts](Super-story.html#batch) · [Keep everything](Super-story.html#editor)

[Review this state](Style-guide.html#case-cleanup) · E04 · E05 · E06 · E08 — Distinguish proposals from accepted changes. Start unselected. Rejecting or leaving a proposal leaves the project unchanged.

### 096 · [Leave room to breathe](Super-story.html#tighten)

Even after dark. / Original 0.8 s / Proposed 0.3 s · Save 0.5 s

Protect speech on either side. Check visual motion before shortening. Quiet footage can still be meaningful. These are example timings, never universal thresholds.

[Preview join](Super-story.html#join) · [Keep pause](Super-story.html#cleanup) · [Change length](Super-story.html#pause)

[Review this state](Style-guide.html#case-tighten) · E04 · E05 · E06 · E08 — Distinguish proposals from accepted changes. Start unselected. Rejecting or leaving a proposal leaves the project unchanged.

### 097 · [Listen on both sides](Super-story.html#join)

0:02.2 → 0:05.0 / Pause 0.8 s → 0.3 s / Narration after the pause moves 0.5 s earlier.

Loop one second before and after the edit. Preserve both original boundaries for Restore. Commit only on Apply. This optional exercise starts from the 24-second original.

[Apply cut](Super-story.html#cutreceipt) · [Keep original](Super-story.html#cleanup)

[Review this state](Style-guide.html#case-join) · E04 · E05 · E06 · E08 — Distinguish proposals from accepted changes. Start unselected. Rejecting or leaving a proposal leaves the project unchanged.

### 098 · [See the saved change](Super-story.html#cutreceipt)

24.0 s → 23.5 s / Removed 0.5 s of silence / Source recording retained

A saved edit has a revision and an undo target. Reopening the project must not erase that target. The visible confirmation comes from the stored change.

[Restore pause](Super-story.html#restored) · [View history](Super-story.html#history) · [Keep editing](Super-story.html#editor)

[Review this state](Style-guide.html#case-cutreceipt) · E01 · E02 · E03 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 099 · [Protect a factual change](Super-story.html#difference)

Take 1 · The train runs at 40 mph. / Take 2 · The train runs at 30 mph. / Different numbers. Both kept.

This separate retake example tests a factual difference. Compare numbers, names and negations before suggesting a duplicate. Never infer which statement is true from timing or order.

[Keep both](Super-story.html#cleanup) · [Review another example](Super-story.html#negation)

[Review this state](Style-guide.html#case-difference) · E04 · E07 · E08 — Distinguish proposals from accepted changes. Start unselected. Rejecting or leaving a proposal leaves the project unchanged.

### 100 · [Catch a changed meaning](Super-story.html#negation)

Maya · The train runs at night. / Mia · The train does not run at night. / Name and negation differ.

Highlight names and negation separately. Without reliable alignment or semantic support, use exact matches only. Never auto-delete either performance.

[Keep both](Super-story.html#cleanup) · [Compare numbers](Super-story.html#difference)

[Review this state](Style-guide.html#case-negation) · E04 · E07 · E08 — Distinguish proposals from accepted changes. Start unselected. Rejecting or leaving a proposal leaves the project unchanged.

### 101 · [Approve selected edits](Super-story.html#batch)

Choose a change to preview its impact.

Select a shorter pause or a false start. Neither is applied yet. Protected differences are excluded. Overlapping ranges must be resolved before summing time savings.

[Review selection](Super-story.html#batchreview) · [Cancel](Super-story.html#cleanup)

[Review this state](Style-guide.html#case-batch) · E04 · E05 · E06 · E08 — Distinguish proposals from accepted changes. Start unselected. Rejecting or leaving a proposal leaves the project unchanged.

### 102 · [Read the combined effect](Super-story.html#batchreview)

Selected edits / Sources remain available.

Show total time removed and preserved assets. Apply the accepted set once as a reversible transaction. A stale project revision requires a fresh preview.

[Apply selected](Super-story.html#batchdone) · [Adjust selection](Super-story.html#batch) · [Cancel](Super-story.html#cleanup)

[Review this state](Style-guide.html#case-batchreview) · E04 · E05 · E06 · E08 — Distinguish proposals from accepted changes. Start unselected. Rejecting or leaving a proposal leaves the project unchanged.

### 103 · [Keep the batch reversible](Super-story.html#batchdone)

Original recording kept / Undo restores the group.

A duplicate tap reuses the same request. One Undo reverses the entire group. An interrupted commit cannot leave half of a cleanup applied.

[Undo group](Super-story.html#restored) · [View history](Super-story.html#history)

[Review this state](Style-guide.html#case-batchdone) · E01 · E02 · E03 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 104 · [Find a previous decision](Super-story.html#history)

Open an edit to see its effect.

Keep project history after leaving the editor. Distinguish a suggestion from an accepted change and identify whether a person or an assistant proposed it. Undo targets a transaction rather than the current screen.

[Review cleanup](Super-story.html#cleanup) · [Removed material](Super-story.html#removed) · [Return to editing](Super-story.html#editor)

[Review this state](Style-guide.html#case-history) · E01 · E02 · E03 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 105 · [Inspect the receipt](Super-story.html#detail)

Saved to project

Record the command, previous and resulting revision, affected IDs, preserved media and compensating action. If later edits depend on the target, preview the conflict before undoing.

[Undo this edit](Super-story.html#restored) · [Newer edits conflict](Super-story.html#conflict) · [Back to history](Super-story.html#history)

[Review this state](Style-guide.html#case-detail) · E01 · E02 · E03 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 106 · [Recover hidden material](Super-story.html#removed)

Original media is intact.

Removed ranges remain linked to their source words and source time. Preview surrounding speech. Restoring an earlier cut must preserve unrelated later changes.

[Back to history](Super-story.html#history)

[Review this state](Style-guide.html#case-removed) · E01 · E02 · E03 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 107 · [Undo without losing history](Super-story.html#restored)

Original selection restored / No source media deleted

Append an inverse edit. Do not erase the old transaction. A second undo of that same target reports already restored. Project versions remain separate from edit history.

[View history](Super-story.html#history) · [Return to editor](Super-story.html#editor)

[Review this state](Style-guide.html#case-restored) · E01 · E02 · E03 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 108 · [Resolve an outdated edit](Super-story.html#conflict)

The script changed during processing. / The previous take is still active. / No change applied.

Reject late results with stale revision or creator IDs. Never attach them to a newer selection. Preserve the candidate for comparison only when it can be safely identified.

[Review current take](Super-story.html#takes) · [Keep current version](Super-story.html#editor)

[Review this state](Style-guide.html#case-conflict) · E07 · E09 — Keep the last working performance available during regeneration and after failure. Compare alternatives before activation.

### 109 · [Describe a specific change](Super-story.html#assistant)

“Cover the second beat with the train. Keep my voice and show my face in an oval.”

Optional request entry. Use the current project and selected beat only. The assistant identifies words and intent. The media engine resolves exact frames. No permission to publish or share is implied.

[Review proposed edit](Super-story.html#proposal) · [Edit manually](Super-story.html#visual)

[Review this state](Style-guide.html#case-assistant) · E04 · E05 · E06 · E08 — Distinguish proposals from accepted changes. Start unselected. Rejecting or leaving a proposal leaves the project unchanged.

### 110 · [Inspect an assistant edit](Super-story.html#proposal)

Beat 2 · 0:06–0:12 / train.mov · 0:23–0:29 / Oval presenter · Original narration

Show a preview and the exact affected range before committing. Route both manual and assisted changes through the same operation. A rejected proposal does not touch history.

[Apply to beat 2](Super-story.html#placed) · [Adjust timing](Super-story.html#place) · [Reject](Super-story.html#editor) · [Original selection changed](Super-story.html#conflict)

[Review this state](Style-guide.html#case-proposal) · E04 · E05 · E06 · E08 — Distinguish proposals from accepted changes. Start unselected. Rejecting or leaving a proposal leaves the project unchanged.

### 111 · [Confirm the cutaway](Super-story.html#placed)

0:06–0:12 · Train footage / Narration unchanged / Full presenter returns at 0:12

Save the placement, layout and narration policy together. A receipt refers to the actual source and destination ranges. Keep the project duration fixed.

[Replay the join](Super-story.html#reviewcut) · [View history](Super-story.html#history) · [Undo](Super-story.html#restored)

[Review this state](Style-guide.html#case-placed) · E01 · E03 · E05 · E06 — Commit once and confirm the persisted revision, actor, affected IDs and outcome. A canceled preview creates no edit.

### 112 · [Fix a missing capability](Super-story.html#repair)

The new voice needs a model. / Ming is still active. / Your draft is saved.

Identify the unavailable capability in context. Offer only a relevant remedy. Return to the requesting action by ID after activation. Do not expose accelerators or repeat onboarding.

[Retry and return](Super-story.html#demo) · [Review models](Super-story.html#models) · [Keep current voice](Super-story.html#editor)

[Review this state](Style-guide.html#case-repair) · E07 · E09 — Keep the last working performance available during regeneration and after failure. Compare alternatives before activation.

### 113 · [Check the exported file](Super-story.html#verify)

Opening encoded MP4 / Checking audio, duration and cut points / Previous file kept until checks finish

The encoder finishing begins validation. Decode the output, check expected tracks and duration, sample both sides of every visible cut and test the last speech interval. This walkthrough simulates both results.

[Checks pass](Super-story.html#report) · [Last sentence missing](Super-story.html#badexport) · [Continue in background](Super-story.html#queue)

[Review this state](Style-guide.html#case-verify) · E09 · E10 — Match job, project, revision and selection before applying results. Ignore stale completions and deduplicate repeated submissions.

### 114 · [Separate checks from judgment](Super-story.html#report)

MP4 opens · 1080 × 1920 / Audio and video decoded / Last sentence present / Watch to judge timing and lip sync

Match the report to the selected version and file. Sample checks are not a guarantee of perceived quality. Identify what still needs human review. A gallery copy is a separate action.

[Open video](Super-story.html#ready) · [Review sampled frames](Super-story.html#frames)

[Review this state](Style-guide.html#case-report) · E09 · E10 — Match job, project, revision and selection before applying results. Ignore stale completions and deduplicate repeated submissions.

### 115 · [Review the actual boundaries](Super-story.html#frames)

0:05.9 · Presenter / 0:06.1 · Train and oval / 0:12.1 · Presenter again

Compare decoded samples with the composition plan. Check graphic entry and exit at 2 and 7 seconds too. For audio, audition around the joins. The examples here are storyboard stills.

[Done](Super-story.html#ready) · [Fix timing](Super-story.html#place)

[Review this state](Style-guide.html#case-frames) · E09 · E10 — Match job, project, revision and selection before applying results. Ignore stale completions and deduplicate repeated submissions.

### 116 · [Keep a bad file out of the gallery](Super-story.html#badexport)

Audio ends before the final line. / Your project and last good video are safe.

Quarantine the failed output. Never present Watch, Save or Share for that file. Retry encoding from the validated composition without rerunning clean performances.

[Retry export](Super-story.html#encode) · [Inspect final line](Super-story.html#lastline) · [Return to Render](Super-story.html#queue)

[Review this state](Style-guide.html#case-badexport) · E09 · E10 — Match job, project, revision and selection before applying results. Ignore stale completions and deduplicate repeated submissions.

### 117 · [Check the last performance](Super-story.html#lastline)

Your ride home runs on stored daylight. / Source sentence plays to the end.

Compare the project’s last spoken sample with the output. If the source is complete, retry only encoding. If generation failed, repair that sentence first.

[Retry export](Super-story.html#encode) · [Return to project](Super-story.html#editor) · [Retry failed performance](Super-story.html#partial)

[Review this state](Style-guide.html#case-lastline) · E09 · E10 — Match job, project, revision and selection before applying results. Ignore stale completions and deduplicate repeated submissions.
