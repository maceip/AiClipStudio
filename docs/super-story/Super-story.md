# AiClipStudio · The super story

Maya wants to explain how a train can run on sunlight after dark. She has one sentence in mind, a portrait and a 45-second video. She wants to publish a vertical clip in her own voice. On first playback she hears a phrase she would never say. The test is whether she can fix it, illustrate it and leave with a playable file without losing any earlier work.

[Open the visual style guide](Style-guide.html) · [Review a Compose preview](Style-guide.html#review) · [Token values](system/tokens.json)

The style guide governs visual requirements. Storyboard illustrations describe behavior and are not pixel references.

## Read this first

This is a proposed Android interaction contract. The 94 entries below include optional sheets, selections, errors, system handoffs and alternate entry points. They are not a 94-step funnel. The HTML is a guided, simulated review. Follow Next scene for the extended story, or use All views to jump. The named screen keys in this document give the default path. **The actual caller always overrides a default return route.**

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
10. She chooses Export and checks the actual crop, graphics and captions. A single job writes an MP4. She watches the encoded result, saves a copy and optionally opens Android Share. Her second project starts on Spark with her creator already available.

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

## View directory

The chapter entries below describe alternative paths as well as the main narrative. Phone views are illustrative. The Android shell retains Spark, Clones and Render. Editor selections, takes, style controls and export are contextual. External system surfaces hand control back to their caller.

## First launch

### 01 · Start with the story (home)

How can a train run on sunlight after dark?

Maya opens Clip Studio for the first time and types one question. The app saves the draft immediately. Required device models download quietly from DigitalOcean Spaces. No account, camera or microphone prompt interrupts typing.

Generate>beats · Explore angles>angles · Use the microphone>dictate · Open past clips>library

### 02 · Speak the idea (dictate)

How can a train run on sunlight after dark?

Ask for microphone access only on tap. Transcribe into an editable draft. Never submit an unreviewed recording or replace text already typed.

Use these words>home · Type instead>home · Microphone unavailable>permissions

### 03 · Choose an opening (angles)

This train runs on sunshine after dark. / Where does solar power go at noon? / What powers your evening commute?

Optional. Each opening changes the emphasis. Keep the source idea and let Maya return without accepting a rewrite.

Use the first angle>beats · Keep my original>home

### 04 · Read all four beats (beats)

A 24-second draft

Generate four editable beats from the question. Maya reads the hook, explanation, evidence and final thought together. This example uses six sentences across four beats. Before audio exists, durations are estimates.

Make my clip>identity · Edit a line>draft · Hear the script>listen · Reorder beats>order · Model unavailable>models

### 05 · Move a beat (order)

Drag a shot to move its words with it.

The thumbnail, text and attached footage travel together. Recalculate downstream times. Offer move up and down as accessible alternatives to drag.

Done>beats · Undo move>beats

### 06 · Make it speakable (draft)

At noon, solar panels charge the batteries. They store energy for later.

Tap a sentence to type. Highlight only the changed words. A long breath group offers Split here. Splitting the text does not create an extra story beat.

Keep changes>beats · Shorten>short · Hear it>listen

### 07 · Accept a rewrite (short)

At noon, solar panels charge batteries. They store energy for later.

Read the proposed wording in context before accepting it. Preserve the previous version in edit history. The entire four-beat script is never silently replaced.

Use rewrite>beats · Keep original>draft

## Creator setup

### 08 · Bring your own voice (identity)

Use your own voice and portrait in this clip.

First use only. Open the missing setup step from the project. Keep the draft and return address. A returning creator with a working voice and portrait goes straight to generation when no review is needed.

Set up my voice>voice · Use saved creator>check · Back to script>beats

### 09 · Record a voice sample (voice)

Read this aloud at your normal pace. “My train leaves at sunset, just as the city lights come on.”

Voice and Avatar are the two Clones tabs. Request the microphone just in time. Save Voice stays unavailable until a valid recording or import exists.

Record>record · Import WAV>take · Permission denied>permissions · Avatar>avatar

### 10 · Hear the room (record)

My train leaves at sunset, just as the city lights come on.

Display elapsed time and the actual input level. Stop cleanly on interruption. Keep the previous saved voice until the new sample is validated and saved.

Stop recording>take · Discard>voice

### 11 · Name and save the voice (take)

Maya Chen     ✎

Maya listens and renames the voice inline. Save both the name and usable voice data. From standalone Clones, remain there after saving and offer Avatar. In clip setup, continue to the missing portrait.

Save Voice>avatar · Play take>take · Record again>voice

### 12 · Choose a portrait (avatar)

Use a clear photo of yourself.

Keep the existing portrait until a replacement succeeds. Use Android Photo Picker for one image. A photo with no usable face leads to another selection.

Pick photo>crop · Take selfie>camera · Voice>voice

### 13 · Take one photo (camera)

Face the camera in even light.

Show the live camera and a face guide. Back releases the camera and restores the previous screen. Do not change the saved portrait yet.

Take photo>crop · Use a photo instead>avatar · Permission denied>permissions

### 14 · Check the face (crop)

Keep your eyes and mouth inside the frame.

Maya aligns the crop and checks the result. Commit the new avatar only after processing succeeds. Save a reference to the chosen creator version in the project.

Save portrait>audition · Choose another>avatar · Face not found>noface

### 15 · Check the pairing (audition)

This train runs on sunshine.

Play a short synchronized sample with the saved voice. A project audition must never overwrite the global avatar. The time to create this sample is separate from a full video render.

Use in this clip>listen · Try another photo>avatar · Back to Clones>clones

## First render

### 16 · Listen before animating (listen)

This train runs on sunshine. Even after dark.

Audio-only audition is optional. Tap any sentence to hear it. If no voice exists, offer setup or the selected device voice. A pre-render recording returns here after audition.

Sounds right>check · Fix pronunciation>pronounce · Change delivery>delivery · Record a line>resay

### 17 · Teach a pronunciation (pronounce)

Read “7 PM” as “seven P M” / Hear the sentence / Remember for future scripts

Keep caption spelling separate from speech input. Replay the whole line. Saving a pronunciation for future projects is an explicit choice.

Use for this clip>listen · Cancel>listen

### 18 · Direct one line (delivery)

Even after dark.  / Read it more slowly, with a pause before “dark”.

Only offer adjustments supported by the chosen speech engine. A line can override the project default. Preserve the previous take if synthesis fails.

Hear this version>listen · Use my recording>resay

### 19 · Start with saved defaults (check)

Maya Chen · 4 beats · 6 sentences

Skip this review when the creator has already confirmed their defaults. The first render is a playable talking-head draft. Exporting a delivery file happens later.

Generate video>render1 · Change appearance>look · Listen first>listen · Needs attention>warning

### 20 · Set the starting look (look)

Home studio · Vertical video

Preview the actual crop and background. Returning users inherit their saved look. Changes here affect this project only.

Use this look>check · Adjust framing>frame · Cancel>check

### 21 · Resolve only real issues (warning)

The second line may be hard to say in one breath.

An advisory can be ignored. Missing voice files or required models block only the affected operation. Never show fabricated processing times, credits or percentages.

Edit the sentence>draft · Keep it>render1 · Check downloads>models

### 22 · Render 1 begins (render1)

Animating the first sentence

Snapshot the script, creator, voice and timing. Save each completed segment. Use the translucent loader briefly, then reveal playable results. Background continuation requires a resumable job.

Watch the first line>partial · Continue in background>queue · A sentence fails>failed · Cancel>cancel

### 23 · Watch while it finishes (partial)

Three of six sentences are ready.

Play only completed contiguous segments. Stop at the unfinished boundary without a black frame. If Maya edits a ready line, invalidate only affected work and ignore stale results.

Watch the full draft>reveal · Edit a ready sentence>sentence · See progress>queue

### 24 · See yourself first (reveal)

This train runs on sunshine.

Show the first draft edge to edge with sound and controls on tap. No editor panels obscure the first viewing. Maya hears “the train uses noon power” and wants a more natural line.

Finish watching>verdict · Edit now>editor · Export>export

### 25 · Keep a good first take (verdict)

24 seconds · 6 sentences

Keep Render 1 available. Going into Edit creates a working revision. An alternate generation never overwrites the original.

Edit video>editor · Export this version>export · Make another version>another

## Speech editing

### 26 · Select what sounds wrong (editor)

At sunset, the train uses noon power.

The portrait, spoken text, filmstrip and waveform share one playhead. Maya taps the fourth sentence. A tap seeks, a long press selects a range. Back clears selection before leaving the project.

Select a word>word · Select sentence>sentence · Edit visuals>visual · Captions>captions · Reframe>frame · Export>export

### 27 · Choose the exact range (word)

At sunset, the train uses noon power.

Drag word selection handles or use the waveform. A cut shortens the clip. Fix words changes the script. Cover changes only the picture. Disable word precision without alignment data.

Fix words>fix · Cut 0.8 seconds>undo · Cover with footage>visual

### 28 · Work on one sentence (sentence)

At sunset, the train uses noon power.

Select the entire sentence and see its duration. Keep the original performance playable while an alternative is being prepared.

Change wording>fix · Re-say>resay · Compare takes>takes · Review pauses>pause · Visuals>visual

### 29 · Change the wording (fix)

At sunset, the train draws on stored energy.

Replace “uses noon power” with “draws on stored energy.” Show the affected sentence before generating. Only sentence four needs a new performance.

Generate new take>rerender · Record it myself>resay · Keep original>editor

### 30 · Regenerate just this line (rerender)

At sunset, the train draws on stored energy.

Generate the replacement audio and synchronized face together. Render 1 stays playable. Discard a late result if its source text changed while the job ran.

Compare takes>takes · Keep editing>editor · Cancel take>sentence

### 31 · Say it yourself (resay)

At sunset, the train draws on stored energy.

Show a readable prompter and actual recording level. A manual take can replace synthesized speech. Keep the original until the recording is accepted and lip sync is ready.

Stop and listen>takes · Record again>resay · Cancel>sentence

### 32 · Choose a performance (takes)

At sunset, the train draws on stored energy.

Audition the original and revised line with surrounding speech. The corrected take lasts 4.5 seconds instead of 4.0. The selected take is a project choice. Other takes remain available.

Use take 2>retime · Keep take 1>editor · Record another>resay

### 33 · See what moves (retime)

At sunset, the train draws on stored energy.

The project grows from 24.0 to 24.5 seconds. Later speech and attached visuals move by half a second. Flag any fixed-time graphic that now overlaps a cut. Do not stretch the voice to hide the change.

Keep timing>visual · Compare again>takes · Undo>editor

### 34 · Listen across a pause (pause)

Even after dark.

Play the breath in context. A pause can carry meaning. Offer shorten before removing it entirely. Keep changes reversible and update all speech anchors.

Shorten pause>undo · Remove pause>undo · Keep pause>editor

### 35 · Review the join (undo)

Listen to the cut.

Loop a short section around the edit. Keep undo and redo available after the temporary confirmation disappears. The removed source remains in the project.

Undo>editor · Keep cut>editor

## Picture and sound

### 36 · Choose what changes (visual)

At noon, solar panels charge the batteries.

Maya selects the second beat, from 0:06 to 0:12. The base presenter and narration continue underneath. Choosing a visual must never rewrite the selected words.

Add B-roll>source · Edit presenter>presenter · Add graphic>graphic · Change outfit>outfit · Back to edit>editor

### 37 · Choose moving footage (source)

A train passing solar panels at sunset

Preview moving clips with sound muted. Suggestions use the selected words. Generated footage is an optional capability. Keep the selection when opening a picker or camera.

Choose video>import · Generate footage>generate · Record footage>capture · Use suggested shot>trim

### 38 · Bring in a file (import)

train.mov · 45 seconds

The Android picker returns to the calling sheet. Copy or retain a durable URI, verify video decoding, then save the asset. Importing alone never inserts a shot. Back during transfer keeps a resumable copy running when supported.

Import and return>trim · File unavailable>missing · Cancel>source

### 39 · Capture a cutaway (capture)

Frame the train and tap record.

Release the camera on Back. Ask before discarding an unsaved recording. A completed recording goes straight to source trim in this project.

Use recording>trim · Retake>capture · Cancel>source

### 40 · Generate a cutaway (generate)

A silver train passing a solar farm at sunset.

Keep each generated candidate. Preview before insertion. If the device cannot generate footage, offer Record or Choose video instead of a dead action.

Use this result>trim · Try another>generate · Cancel>source

### 41 · Pick six source seconds (trim)

Use 0:23–0:29 of the 0:45 recording.

Drag the source handles to find the moving train. This selects which frames to use. It does not yet change the project timeline.

Place in clip>place · Different video>source

### 42 · Set the cut and return (place)

Cut in 0:06 · Back to you 0:12

The upper track covers six seconds of narration. Drag the whole range to move it or adjust either edge. A short source prompts trim or choose another. No silent freeze or loop.

Choose presenter>presenter · Snap to speech>snap · Replace footage>source

### 43 · Anchor a cut to words (snap)

From “At noon” to just before “At sunset”

Highlight the linked phrase and both boundaries. Snapping moves the picture cut only. Splitting video and deleting speech remain separate actions.

Use these boundaries>place · Adjust by hand>place

### 44 · Keep Maya on screen (presenter)

Show my face over the train.

Outside the cutaway the presenter fills the frame. During it Maya chooses an oval. Drag and pinch the actual preview. Voice stays audible in every layout.

Use oval>mix · Hide presenter>hide · Other layouts>layouts · Reposition>position

### 45 · Let the footage fill the frame (hide)

Your voice continues over the footage.

Hide the image only. At 0:12 return to the uninterrupted presenter track. No separate return event is required.

Use full footage>mix · Show me again>presenter

### 46 · Compare compositions (layouts)

Circle / Cutout / Side by side

Preview circle, background-removed cutout or split screen using the selected media. Offer cutout only when segmentation is available.

Keep oval>presenter · Adjust position>position

### 47 · Keep the face clear (position)

Drag to move. Pinch to resize.

Snap to safe corners. Avoid captions and lower thirds. Also offer accessible position and size adjustments. Keep the change scoped to this shot by default.

Apply to this shot>mix · Reset>presenter

### 48 · Hear the transition (mix)

Voice 100% / Train sound 0% / Straight cut

Mute source audio by default and preserve spoken audio. Preview entry and exit at their real positions. Adjust the two cuts independently.

Replay both cuts>reviewcut · Adjust sound>sound · Change transition>transition

### 49 · Bring in the train quietly (sound)

Voice 100% / Train sound 12%

Audition the sound under speech and guard against clipping. Never replace narration with source audio on import.

Keep mix>mix · Mute footage>mix

### 50 · Choose the join (transition)

Straight cut / Dissolve / Slide

Loop the join. A straight cut has zero duration. Only show duration for transitions that need it. Keep spoken time fixed.

Keep straight cut>reviewcut · Back to sound>mix

### 51 · Check the return (reviewcut)

0:12 · Back to Maya

At six seconds the train appears. At twelve seconds Maya fills the frame again and speaks the corrected line. Confirm the oval disappears and audio remains continuous.

Add headline>graphic · Replay from 0:05>place · Edit video>editor

### 52 · Try another outfit (outfit)

A rust canvas jacket

Use the creator’s own preview. Compare candidates before applying. Preserve identity and audio. Flag any shot requiring regeneration and keep the existing version until acceptance.

Apply to this shot>visual · Apply to all presenter shots>scope · Cancel>visual

### 53 · Review a broader change (scope)

This will change every shot where Maya appears.

Show the affected shots before a broad edit. Preserve the current version. Never change the saved global creator from the project.

Create alternate version>another · Only this shot>visual

### 54 · Write the lower third (graphic)

Solar after dark / Maya Chen · Transit

Tap the headline directly to edit it. Drag within the video-safe region. The graphic is independent of captions and the spoken transcript.

Set timing>gtime · Change style>style · Ticker or logo>ticker

### 55 · Set type and position (style)

Left aligned / White text / Chartreuse rule

Adjust text size, contrast, alignment and position over the actual video. Test both presenter and train backgrounds. Keep the speaker’s mouth visible.

Keep style>graphic · Reset>graphic

### 56 · Add a separate graphic (ticker)

Evening service · Solar storage

Choose ticker text or import a logo. Each has its own position, duration and visibility. Logo import returns here. Do not invent a news claim or watermark.

Set its timing>gtime · Cancel>graphic

### 57 · Decide when it disappears (gtime)

Show 0:02–0:07 · Fade out

The headline starts over Maya and stays for the first second of train footage. Its five-second range crosses the cut. Preview the join before committing.

Keep independent>captions · Link to B-roll>linked

### 58 · Follow a moving shot (linked)

Follow B-roll from 0:06 to 0:12.

Store the shot reference. If the cut moves, the graphic follows it. Removing a linked shot asks whether to keep the graphic at its last times.

Link to shot>captions · Keep independent>gtime

### 59 · Check the words on screen (captions)

At sunset, the train draws on stored energy.

Use real caption samples to choose style, size and vertical position. Break phrases at cuts. Keep text away from the oval and headline. Spoken pronunciations never overwrite caption spelling.

Review framing>frame · Edit caption text>captiontext · Review changes>revision

### 60 · Correct a written word (captiontext)

At sunset, the train draws on stored energy.

Caption edits affect displayed text only. If Maya wants a different performance, go to the sentence editor with the matching range selected.

Save caption>captions · Change speech instead>fix

### 61 · Check the output crop (frame)

9:16 / Follow face

Use a true output-ratio crop. Choose follow face or locked framing. Switching ratio requires checking text and presenter safe areas again. Return to Appearance when opened there.

Use this framing>revision · Return to edit>editor

## Second render

### 62 · Review the difference (revision)

One new take · One cutaway · One headline

Render 1 is still 24 seconds. The working version is 24.5 seconds. Reuse unchanged performances and composite the new visual layers. Export remains a separate explicit decision.

Render version 2>render2 · Back to edit>editor · Watch original>original

### 63 · Render 2 begins (render2)

Combining the new take and footage

Write a new revision, never over the known-good video. Check all dependencies before marking it playable. A failed render leaves Render 1 and the editable project intact.

Watch version 2>second · Continue in background>queue · Interrupted>resume · Cancel>cancel

### 64 · Watch the finished change (second)

At noon, solar panels charge the batteries.

Play the complete 24.5-second result. At 0:02 the headline enters, at 0:06 the train appears, at 0:07 the headline leaves, at 0:12 Maya returns. The corrected take ends at 0:16.5.

Compare with original>compare · Export>export · Keep editing>editor

### 65 · Compare matching moments (compare)

At sunset, the train draws on stored energy.

Compare by sentence anchor rather than raw seconds after the duration change. Preserve both renders. Selection changes the active version only after confirmation.

Keep version 2>export · Watch version 1>original · Revise again>editor

### 66 · Revisit the original (original)

At sunset, the train uses noon power.

The original remains untouched. Choosing it for export does not delete version 2 or uncommitted edits.

Return to comparison>compare · Use original>export

### 67 · Start a second interpretation (another)

Keep the script and try a new delivery.

Fork from the selected revision. Give the copy its own working state. Preserve source footage, creator references and all existing takes.

Create a copy>delivery · Cancel>verdict

## Export and return

### 68 · Confirm the actual output (export)

9:16 · 1080 × 1920 · 30 fps / Captions on · Headline on

Open one Material 3 bottom sheet over the selected version. Show the real composition and duration. Separate captions, graphics and any disclosure. Scroll above navigation insets. Back dismisses without starting a job.

Start export>encode · Change captions>captions · Back to editor>editor

### 69 · Create the MP4 (encode)

Writing the video file

Queue one job per version and output configuration. Repeated taps cannot enqueue duplicates. Publish a file only after finalization and playback checks.

View in Render>queue · Export complete>ready · Low storage>storage · Cancel>cancel

### 70 · Watch, save or share (ready)

Solar after dark

The completed export points to its exact revision. Watch plays the encoded file. Save writes a gallery copy. Share opens Android’s chooser without sending anything automatically.

Save to gallery>saved · Watch>watch · Share>share · Edit a copy>editor

### 71 · Know where it went (saved)

Solar after dark.mp4

Confirm only after the gallery write succeeds. A second tap opens the existing copy or asks before saving a duplicate. Preserve the editable project.

Back to Spark>library · Share>share · Watch>watch

### 72 · Hand off deliberately (share)

Solar after dark.mp4

Open Android’s share sheet with a temporary read grant. Dismissal returns to the same video. Do not claim a recipient received it.

Return to video>ready

### 73 · Watch an existing file (watch)

Solar after dark

Playback starts from the selected export. Back returns to the source list or detail with its position restored. Editing forks the matching revision.

Done>ready · Edit a copy>editor

### 74 · Find a project again (library)

Search clips or scripts

Search title and spoken text. Show real thumbnails and the next useful action. Draft resumes writing, unfinished work resumes editing, finished files offer Watch and Share.

Open draft>beats · Resume edit>editor · Watch export>ready · New clip>home · Delete project>delete

### 75 · Delete deliberately (delete)

Remove this draft and its takes? Gallery copies stay on your phone.

Name the project and explain scope. Stop active work only after confirmation. Shared creator profiles, other projects and external gallery copies survive.

Keep project>library · Confirm deletion>library

## Other entry points

### 76 · Make the next clip (returning)

What should I explain next?

A second project starts with saved creator defaults and fresh project media. Skip enrollment and routine checks. If a dependency is missing, open only that repair and return to this project.

Generate>beats · Continue a draft>library · Use saved setup>render1

### 77 · Manage the creator (clones)

Maya Chen · Voice and portrait

Standalone Clones stays in its own tab. In-context setup instead returns to the requesting clip. Changes create a new creator version. Existing videos never silently switch people.

Voice>voice · Avatar>avatar · Use in a new clip>home

### 78 · Find ongoing work (queue)

Solar after dark / Version 2 / Open the latest playable video

Show active, failed and completed jobs separately. Tap an exact job to see its project and revision. Cancelling a job is distinct from deleting the project.

Open result>ready · Resume job>resume · Review failure>failed · Back to Spark>library

### 79 · Open the exact job (notification)

Solar after dark / Version 2 is ready

A notification carries project, revision and job IDs. Cold start reconstructs the return path. Back leads to Render. No notification permission is required to find the result there.

Watch result>ready · Still running>queue · Job removed>gone

### 80 · Start from an Android request (function)

Saved script from an external request

The project’s createSparkFromIdea function saves a scripted clip. Open that exact project when requested. It must never initiate recording, export or sharing on its own.

Review draft>beats · Find in Spark>library

### 81 · Reopen after interruption (restore)

At sunset, the train draws on stored energy.

Restore project ID, revision, unsaved text, selection, time, sheet and pending detour. Reconcile saved jobs before showing progress. If the user deliberately opened another project, do not force a redirect.

Resume sentence 4>sentence · Resume pending job>resume · Open Spark>library

### 82 · Change a default (settings)

Speech engine / AI Models / Captions / Aspect ratio / App updates

Standalone Settings returns to its originating tab. A project request returns to its exact selection. Changing a default affects future work unless Maya explicitly applies it to this clip.

Test voice>test · AI Models>models · App update>update · Done>home

### 83 · Hear the selected engine (test)

This train runs on sunshine.

Play the selected sample before committing. Indicate whether this engine supports the saved voice. Never substitute a different speaker silently. Settings and AI Models share one saved choice.

Choose a model>models · Return to Settings>settings

### 84 · Verify the model choice (models)

Ming 3.0 · Current voice / Qwen3 TTS · Built-in voice / Import model

Required assets download on launch. Present usable options only, with quiet Retry for failures. Selection must be stored and the runtime must acknowledge it. Keep the last working model until activation succeeds.

Try the return-flow demo>demo · Back to Settings>settings

### 85 · Return after an update (update)

Your draft is saved before installation.

Use the project’s direct update channel. Resolve Android installation permission back to this request. If the system restarts the app, reopen the saved checkpoint.

Back to Settings>settings · Resume after restart>restore

## Recovery

### 86 · Keep the good sentences (failed)

Five sentences are ready. Sentence 6 could not finish.

Keep completed media and identify the failed task. Retry only the missing work. If a sentence is skipped, visibly mark the gap and require an explicit resolution before export.

Retry sentence 6>partial · Edit that line>sentence · Leave and resume>queue

### 87 · Leave without losing work (cancel)

Your script, saved takes and finished versions will stay.

Back leaves the job alone. Stop is explicit. Cancel only the current task, remove unfinished temporary output and retain the last durable checkpoint.

Keep working>queue · Stop job>library

### 88 · Resume safely (resume)

Last completed sentence saved / Check available footage

Reattach to an active job by ID. If interrupted, restart only the smallest incomplete unit from its checkpoint. Do not duplicate the job or show false progress.

Resume job>queue · Open editor>editor

### 89 · Recover from denial (permissions)

Allow access in Android settings or choose a file.

Recheck the permission on return. Resume the originating recorder or camera only after a new tap. Offer WAV for voice, Photo Picker for avatar and video picker for B-roll.

Return from Android settings>restore · Choose existing file>import · Cancel>restore

### 90 · Keep the saved face (noface)

No clear face was found. Your previous portrait is safe.

Show the reason, keep the previous enrollment usable and return to the same clip if setup was requested in context.

Pick another>avatar · Return to Clones>clones

### 91 · Reconnect the source (missing)

The original train video is unavailable.

Restore the source trim if compatible. Otherwise preview the replacement before changing timing. Keep a visible missing-media state until repaired or intentionally removed.

Choose replacement>import · Keep editing>editor

### 92 · Recover an interrupted export (storage)

The video could not be saved. Your project is safe.

Keep the validated render. Retry the file write after enough storage exists. Do not require another generation or remove user files.

Retry export>encode · Change output>export · Return to project>editor

### 93 · Handle a stale link (gone)

This job was removed.

A stale notification never opens the wrong clip. Offer the closest surviving parent and name what happened.

Open Render>queue · Find a project>library

### 94 · Test a detour (demo)

At sunset, the train draws on stored energy.

Use the live simulation to change a voice model, import a video or save a preference. Try leaving while the operation runs and force a failure. The same sentence, playhead and working text must survive.

Return to editor>editor