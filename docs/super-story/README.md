# AiClipStudio review bundle

Unzip the entire folder. Open **Super-story.html** in a desktop browser. No server or network connection is needed. The header opens **Style-guide.html**. The walkthrough includes the play-by-play and its 117 proposed interaction states.

- **Tokens** shows dimensions, colors, pair contrast, font roles and visual samples. The proposed values are in system/tokens.json. Type arrays mean size in sp, line height in sp and weight.
- **Components** shows static specimens and a simulated save, activation and failure sequence.
- **Icons** contains 48 individual SVG redrawings and two concept sheets. The transparent vectors use a light foreground for dark surfaces.
- **Review a screen** offers 12 bundled Roborazzi preview candidates and local screenshot import. Choose the closest screen profile before loading a candidate. Evidence is entered by a human reviewer. Export Markdown before closing or replacing a candidate. See Review-example.md for an example.
- **Super-story.md** is the narrative and behavior contract. The visual standard takes precedence over incidental styling in screenshots and illustrative storyboard frames.

Use the Android project instructions for mandatory architecture and navigation. The guide proposes concrete default values where the project left a choice open. It does not certify any app build or modify production resources.

## Standard 02

Use **Next scene** for the guided story. **All views** finds every route. In **Clean up**, choose Select cuts, tick one or both candidates, review the duration and apply. Inspect the saved entry in History, then undo. **Try a detour** simulates a settings change while leaving a project. **Verify export** presents successful and failed outcomes. A state’s “Review this state” link opens its specific acceptance profile. The original twelve Roborazzi examples are separate reference candidates. Import your own PNG or JPEG for the new states.

The HTML is an offline walkthrough with branching examples. It simulates decisions, receipt history and asynchronous responses, not a media engine. Stored demo events are tab-local where session storage is supported. The illustrated media and durations are scripted, not recalculated throughout the app. Opening a scene directly does not perform the preceding edits. The written contract defines required Android behavior.

See Editing-contract.md for the complete E01–E10 evidence matrix. Review-example.md shows a rejection. No app build is certified by the bundle.
