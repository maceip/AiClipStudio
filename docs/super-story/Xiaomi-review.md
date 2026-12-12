# Story reachability on Xiaomi 15T Pro

The 117 entries are interaction states. This review combines ADB observations with production call-site tracing from ClipStudioAppShell. Observed covers only the specific behavior described. Disconnected means the planned host has no path from the active surface in this review. It does not rule out equivalent functionality elsewhere.

Observed 13 · Control only 10 · Partial 16 · Pending 15 · Disconnected 63

## Why navigation tests missed this

NavigationReachabilityTest scans key references and treats all controller references as roots. It cannot tell whether a callback is invoked or whether a composable outside the route enum is ever mounted. The active editor is EditorScreen and the queue is WorkRenderQueueScreen. The standalone Spark entry and RenderJob need explicit launch tests. Keep the live timeline available when restoring sentence tools. Check save, cancel, reopen and export against the same clip ID before exposing review sessions.

## State inventory

| # | Planned state | Evidence | Finding |
|---:|---|---|---|
| 1 | Start with the story | Observed | Typed a question and started generation without a permission prompt. Draft recovery before generation untested. |
| 2 | Speak the idea | Control only | Spark offers the action. Result unverified. |
| 3 | Choose an opening | Control only | Spark offers the action. Result unverified. |
| 4 | Read all four beats | Observed | Four editable beats appeared. Writing progress repeated while loading. Removed repeated verb. |
| 5 | Move a beat | Control only | Drag, move buttons, text fields and rewrite choices rendered. Undo and acceptance not verified. |
| 6 | Make it speakable | Control only | Drag, move buttons, text fields and rewrite choices rendered. Undo and acceptance not verified. |
| 7 | Accept a rewrite | Control only | Drag, move buttons, text fields and rewrite choices rendered. Undo and acceptance not verified. |
| 8 | Bring your own voice | Partial | Make my clip went to beat narration on an enrolled device. No fresh enrollment tested. |
| 9 | Record a voice sample | Observed | Opened Clones and switched Voice to Avatar. Save Voice explained why capture was required. Existing portrait preserved. |
| 10 | Hear the room | Pending | CloneStudioScreen needs a controlled capture or import fixture. Did not replace saved identity or record the room. |
| 11 | Name and save the voice | Pending | CloneStudioScreen needs a controlled capture or import fixture. Did not replace saved identity or record the room. |
| 12 | Choose a portrait | Observed | Opened Clones and switched Voice to Avatar. Save Voice explained why capture was required. Existing portrait preserved. |
| 13 | Take one photo | Pending | CloneStudioScreen needs a controlled capture or import fixture. Did not replace saved identity or record the room. |
| 14 | Check the face | Pending | CloneStudioScreen needs a controlled capture or import fixture. Did not replace saved identity or record the room. |
| 15 | Check the pairing | Pending | CloneStudioScreen needs a controlled capture or import fixture. Did not replace saved identity or record the room. |
| 16 | Listen before animating | Partial | Voice offers per-beat synthesis and mic. Generated one 2.5 s take. No sentence selection or FirstRenderHost flow. |
| 17 | Teach a pronunciation | Disconnected | FirstRenderHost has no launch call. Make my clip opened VoiceRecordScreen. |
| 18 | Direct one line | Disconnected | FirstRenderHost has no launch call. Make my clip opened VoiceRecordScreen. |
| 19 | Start with saved defaults | Disconnected | FirstRenderHost has no launch call. Make my clip opened VoiceRecordScreen. |
| 20 | Set the starting look | Disconnected | FirstRenderHost has no launch call. Make my clip opened VoiceRecordScreen. |
| 21 | Resolve only real issues | Disconnected | FirstRenderHost has no launch call. Make my clip opened VoiceRecordScreen. |
| 22 | Render 1 begins | Disconnected | FirstRenderHost has no launch call. Make my clip opened VoiceRecordScreen. |
| 23 | Watch while it finishes | Disconnected | FirstRenderHost has no launch call. Make my clip opened VoiceRecordScreen. |
| 24 | See yourself first | Disconnected | FirstRenderHost has no launch call. Make my clip opened VoiceRecordScreen. |
| 25 | Keep a good first take | Disconnected | FirstRenderHost has no launch call. Make my clip opened VoiceRecordScreen. |
| 26 | Select what sounds wrong | Partial | Timeline and Edit Story Beats opened. Full beat fields available instead of word-range editing. |
| 27 | Choose the exact range | Disconnected | EditorScreen opens the timeline. SpeechEditingHost and ClipEditorHost lack production entry points. |
| 28 | Work on one sentence | Disconnected | EditorScreen opens the timeline. SpeechEditingHost and ClipEditorHost lack production entry points. |
| 29 | Change the wording | Partial | Timeline and Edit Story Beats opened. Full beat fields available instead of word-range editing. |
| 30 | Regenerate just this line | Partial | Voice offers per-beat synthesis and mic. Generated one 2.5 s take. No sentence selection or FirstRenderHost flow. |
| 31 | Say it yourself | Partial | Voice offers per-beat synthesis and mic. Generated one 2.5 s take. No sentence selection or FirstRenderHost flow. |
| 32 | Choose a performance | Disconnected | EditorScreen opens the timeline. SpeechEditingHost and ClipEditorHost lack production entry points. |
| 33 | See what moves | Disconnected | EditorScreen opens the timeline. SpeechEditingHost and ClipEditorHost lack production entry points. |
| 34 | Listen across a pause | Disconnected | EditorScreen opens the timeline. SpeechEditingHost and ClipEditorHost lack production entry points. |
| 35 | Review the join | Disconnected | EditorScreen opens the timeline. SpeechEditingHost and ClipEditorHost lack production entry points. |
| 36 | Choose what changes | Partial | B-Roll & Overlays opened with Pick Media and CameraX Capture. No new media imported. PictureSoundHost remains disconnected. |
| 37 | Choose moving footage | Partial | B-Roll & Overlays opened with Pick Media and CameraX Capture. No new media imported. PictureSoundHost remains disconnected. |
| 38 | Bring in a file | Partial | B-Roll & Overlays opened with Pick Media and CameraX Capture. No new media imported. PictureSoundHost remains disconnected. |
| 39 | Capture a cutaway | Partial | B-Roll & Overlays opened with Pick Media and CameraX Capture. No new media imported. PictureSoundHost remains disconnected. |
| 40 | Generate a cutaway | Disconnected | PictureSoundScreen implements this state behind PictureSoundHost or ClipEditorHost. Neither is opened by EditorScreen. |
| 41 | Pick six source seconds | Partial | Timeline trim and export caption and aspect controls exist. Detailed Story controls not found in this path. |
| 42 | Set the cut and return | Disconnected | PictureSoundScreen implements this state behind PictureSoundHost or ClipEditorHost. Neither is opened by EditorScreen. |
| 43 | Anchor a cut to words | Disconnected | PictureSoundScreen implements this state behind PictureSoundHost or ClipEditorHost. Neither is opened by EditorScreen. |
| 44 | Keep Maya on screen | Disconnected | PictureSoundScreen implements this state behind PictureSoundHost or ClipEditorHost. Neither is opened by EditorScreen. |
| 45 | Let the footage fill the frame | Disconnected | PictureSoundScreen implements this state behind PictureSoundHost or ClipEditorHost. Neither is opened by EditorScreen. |
| 46 | Compare compositions | Disconnected | PictureSoundScreen implements this state behind PictureSoundHost or ClipEditorHost. Neither is opened by EditorScreen. |
| 47 | Keep the face clear | Disconnected | PictureSoundScreen implements this state behind PictureSoundHost or ClipEditorHost. Neither is opened by EditorScreen. |
| 48 | Hear the transition | Disconnected | PictureSoundScreen implements this state behind PictureSoundHost or ClipEditorHost. Neither is opened by EditorScreen. |
| 49 | Bring in the train quietly | Disconnected | PictureSoundScreen implements this state behind PictureSoundHost or ClipEditorHost. Neither is opened by EditorScreen. |
| 50 | Choose the join | Disconnected | PictureSoundScreen implements this state behind PictureSoundHost or ClipEditorHost. Neither is opened by EditorScreen. |
| 51 | Check the return | Disconnected | PictureSoundScreen implements this state behind PictureSoundHost or ClipEditorHost. Neither is opened by EditorScreen. |
| 52 | Try another outfit | Disconnected | PictureSoundScreen implements this state behind PictureSoundHost or ClipEditorHost. Neither is opened by EditorScreen. |
| 53 | Review a broader change | Disconnected | PictureSoundScreen implements this state behind PictureSoundHost or ClipEditorHost. Neither is opened by EditorScreen. |
| 54 | Write the lower third | Disconnected | PictureSoundScreen implements this state behind PictureSoundHost or ClipEditorHost. Neither is opened by EditorScreen. |
| 55 | Set type and position | Disconnected | PictureSoundScreen implements this state behind PictureSoundHost or ClipEditorHost. Neither is opened by EditorScreen. |
| 56 | Add a separate graphic | Disconnected | PictureSoundScreen implements this state behind PictureSoundHost or ClipEditorHost. Neither is opened by EditorScreen. |
| 57 | Decide when it disappears | Disconnected | PictureSoundScreen implements this state behind PictureSoundHost or ClipEditorHost. Neither is opened by EditorScreen. |
| 58 | Follow a moving shot | Disconnected | PictureSoundScreen implements this state behind PictureSoundHost or ClipEditorHost. Neither is opened by EditorScreen. |
| 59 | Check the words on screen | Partial | Timeline trim and export caption and aspect controls exist. Detailed Story controls not found in this path. |
| 60 | Correct a written word | Disconnected | PictureSoundScreen implements this state behind PictureSoundHost or ClipEditorHost. Neither is opened by EditorScreen. |
| 61 | Check the output crop | Partial | Timeline trim and export caption and aspect controls exist. Detailed Story controls not found in this path. |
| 62 | Review the difference | Disconnected | SecondRenderHost has no production caller. No revision comparison in WorkRenderQueueScreen. |
| 63 | Render 2 begins | Disconnected | SecondRenderHost has no production caller. No revision comparison in WorkRenderQueueScreen. |
| 64 | Watch the finished change | Disconnected | SecondRenderHost has no production caller. No revision comparison in WorkRenderQueueScreen. |
| 65 | Compare matching moments | Disconnected | SecondRenderHost has no production caller. No revision comparison in WorkRenderQueueScreen. |
| 66 | Revisit the original | Disconnected | SecondRenderHost has no production caller. No revision comparison in WorkRenderQueueScreen. |
| 67 | Start a second interpretation | Disconnected | SecondRenderHost has no production caller. No revision comparison in WorkRenderQueueScreen. |
| 68 | Confirm the actual output | Observed | Editor opened Export Video with one of four beats narrated. Start Render and Cancel visible. |
| 69 | Create the MP4 | Observed | Dismissed notification permission. Queue advanced through animation and encoding. First MP4 was 25 fps despite 30 fps selection. |
| 70 | Watch, save or share | Observed | Completed job exposed Watch, Save and Share and showed file size. |
| 71 | Know where it went | Control only | Action visible. No gallery write or external send performed. |
| 72 | Hand off deliberately | Control only | Action visible. No gallery write or external send performed. |
| 73 | Watch an existing file | Partial | Watch opened Android player chooser. Decoded file separately. |
| 74 | Find a project again | Observed | Returned to Spark and resumed test project from past clips. |
| 75 | Delete deliberately | Control only | Delete project and Use in a new clip present. No project deleted. |
| 76 | Make the next clip | Control only | Delete project and Use in a new clip present. No project deleted. |
| 77 | Manage the creator | Observed | Opened Clones and switched Voice to Avatar. Save Voice explained why capture was required. Existing portrait preserved. |
| 78 | Find ongoing work | Observed | Left active render for Settings and returned to same job with advancing progress. |
| 79 | Open the exact job | Pending | Notification permission dismissed. No live deep link exercised. No RenderJob constructor found in the app shell. |
| 80 | Start from an Android request | Pending | Shell has entry handling. Need a real inbound request and interrupted project to validate payload and return. |
| 81 | Reopen after interruption | Pending | Shell has entry handling. Need a real inbound request and interrupted project to validate payload and return. |
| 82 | Change a default | Observed | Render → Settings → Test voice → Choose a model → Back to Settings returned to Test voice. Then Return to Render succeeded. No engine change made. |
| 83 | Hear the selected engine | Observed | Render → Settings → Test voice → Choose a model → Back to Settings returned to Test voice. Then Return to Render succeeded. No engine change made. |
| 84 | Verify the model choice | Observed | Render → Settings → Test voice → Choose a model → Back to Settings returned to Test voice. Then Return to Render succeeded. No engine change made. |
| 85 | Return after an update | Control only | Check for updates visible. No update applied. |
| 86 | Keep the good sentences | Pending | Need controlled job failure, cancellation, interruption, low storage or stale link. Successful completion does not exercise recovery. |
| 87 | Leave without losing work | Pending | Need controlled job failure, cancellation, interruption, low storage or stale link. Successful completion does not exercise recovery. |
| 88 | Resume safely | Pending | Need controlled job failure, cancellation, interruption, low storage or stale link. Successful completion does not exercise recovery. |
| 89 | Recover from denial | Pending | CloneStudioScreen needs a controlled capture or import fixture. Did not replace saved identity or record the room. |
| 90 | Keep the saved face | Pending | CloneStudioScreen needs a controlled capture or import fixture. Did not replace saved identity or record the room. |
| 91 | Reconnect the source | Partial | New clip incorrectly claimed the original train video was missing. Fixed visibility to require a missing URI. Genuine replacement still needs a fixture. |
| 92 | Recover an interrupted export | Pending | Need controlled job failure, cancellation, interruption, low storage or stale link. Successful completion does not exercise recovery. |
| 93 | Handle a stale link | Pending | Need controlled job failure, cancellation, interruption, low storage or stale link. Successful completion does not exercise recovery. |
| 94 | Test a detour | Partial | Real Settings detour returned to Render. Separate demo entry not established. |
| 95 | Review before cutting | Disconnected | ReviewHost depends on the unused editor path. It creates local sessions. Verify persistence against real clip revisions before enabling. |
| 96 | Leave room to breathe | Disconnected | ReviewHost depends on the unused editor path. It creates local sessions. Verify persistence against real clip revisions before enabling. |
| 97 | Listen on both sides | Disconnected | ReviewHost depends on the unused editor path. It creates local sessions. Verify persistence against real clip revisions before enabling. |
| 98 | See the saved change | Disconnected | ReviewHost depends on the unused editor path. It creates local sessions. Verify persistence against real clip revisions before enabling. |
| 99 | Protect a factual change | Disconnected | ReviewHost depends on the unused editor path. It creates local sessions. Verify persistence against real clip revisions before enabling. |
| 100 | Catch a changed meaning | Disconnected | ReviewHost depends on the unused editor path. It creates local sessions. Verify persistence against real clip revisions before enabling. |
| 101 | Approve selected edits | Disconnected | ReviewHost depends on the unused editor path. It creates local sessions. Verify persistence against real clip revisions before enabling. |
| 102 | Read the combined effect | Disconnected | ReviewHost depends on the unused editor path. It creates local sessions. Verify persistence against real clip revisions before enabling. |
| 103 | Keep the batch reversible | Disconnected | ReviewHost depends on the unused editor path. It creates local sessions. Verify persistence against real clip revisions before enabling. |
| 104 | Find a previous decision | Disconnected | ReviewHost depends on the unused editor path. It creates local sessions. Verify persistence against real clip revisions before enabling. |
| 105 | Inspect the receipt | Disconnected | ReviewHost depends on the unused editor path. It creates local sessions. Verify persistence against real clip revisions before enabling. |
| 106 | Recover hidden material | Disconnected | ReviewHost depends on the unused editor path. It creates local sessions. Verify persistence against real clip revisions before enabling. |
| 107 | Undo without losing history | Disconnected | ReviewHost depends on the unused editor path. It creates local sessions. Verify persistence against real clip revisions before enabling. |
| 108 | Resolve an outdated edit | Disconnected | ReviewHost depends on the unused editor path. It creates local sessions. Verify persistence against real clip revisions before enabling. |
| 109 | Describe a specific change | Disconnected | ReviewHost depends on the unused editor path. It creates local sessions. Verify persistence against real clip revisions before enabling. |
| 110 | Inspect an assistant edit | Disconnected | ReviewHost depends on the unused editor path. It creates local sessions. Verify persistence against real clip revisions before enabling. |
| 111 | Confirm the cutaway | Disconnected | ReviewHost depends on the unused editor path. It creates local sessions. Verify persistence against real clip revisions before enabling. |
| 112 | Fix a missing capability | Disconnected | ReviewHost depends on the unused editor path. It creates local sessions. Verify persistence against real clip revisions before enabling. |
| 113 | Check the exported file | Disconnected | ExportVerificationHost sits under ExportReturnHost. WorkRenderQueueScreen opens the editor or external player. No job verification action found. |
| 114 | Separate checks from judgment | Disconnected | ExportVerificationHost sits under ExportReturnHost. WorkRenderQueueScreen opens the editor or external player. No job verification action found. |
| 115 | Review the actual boundaries | Disconnected | ExportVerificationHost sits under ExportReturnHost. WorkRenderQueueScreen opens the editor or external player. No job verification action found. |
| 116 | Keep a bad file out of the gallery | Disconnected | ExportVerificationHost sits under ExportReturnHost. WorkRenderQueueScreen opens the editor or external player. No job verification action found. |
| 117 | Check the last performance | Disconnected | ExportVerificationHost sits under ExportReturnHost. WorkRenderQueueScreen opens the editor or external player. No job verification action found. |

## Export verification and retest

On December 12, 2026 the Xiaomi 15T Pro rendered the same solar train project with one narrated beat three times. The first output used 25 fps despite the 30 fps setting. The next two used the selected 30 fps. FFprobe counted 628 of 630 video frames on the first, 751 of 756 on the second, and 751 of 756 on the third. Strict FFmpeg decoding failed on the third. Its SHA-256 matched the file on the phone. A software encoder preference did not solve this and was removed. Actual codec selection in that experiment was not confirmed.

Treat export integrity as a release blocker. The queue marks these files completed. A nonzero file size does not establish decodability.

Retested the clean B-roll screen without a false missing-source warning, one Ming choice, progress during preparation and animation, and returning through Settings. Watch export in Past Clips opened the player chooser. Share opened the Android share chooser and was dismissed without sending. These checks establish handoff only.
