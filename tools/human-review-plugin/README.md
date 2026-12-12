# Human Review Panel — Antigravity Side-Panel Plugin

Native Antigravity UI sidecar plugin (`sidecar://human-review-panel/panel/`) that renders directly inside the Antigravity Side Panel (`aux_pane`) without launching an external browser or requiring manual web-server startup:

- **VIEWS**: Universal Android Jetpack Compose `@Preview` 2-up review, vector arrow & text annotations, hit-tested Composable mapping, and live Antigravity SDK execution.
- **DRAW**: Freeform canvas with Pen, Color, Shapes, Arrow, Layering, Erase, and Undo.
- **REMOTE**: Live 60 FPS hardware-decoded USB physical Android mirroring (`android-cli` Device Hub WebCodecs) + LimRun Cloud Android 15 WebRTC streaming (`@limrun/ui` core).
- **Theme Sync**: Automatically matches the user's active Antigravity theme (`theme-change` / `--vscode-*` CSS variables).
