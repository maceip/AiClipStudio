---
name: human-review-panel
description: Open and drive the native Human Review Panel inside Antigravity's side pane (aux_pane) for any Android Compose app — 2-up Compose Preview comparison & arrow/text annotation, freeform DRAW canvas, and live 60 FPS USB physical phone + LimRun cloud Android streaming. Use instead of opening an external browser whenever the user wants to review Android UI screens, sketch feedback, or interact with a live USB/LimRun Android screen.
---

# Human Review Panel Sidecar Skill

The **Human Review Panel** plugin runs an automatic Antigravity UI sidecar (`human-review-panel/panel`) directly inside the Side Panel (`aux_pane`) — no manual local server startup and no browser window required.

## Opening the Side Panel in Chat

Surface the native side-pane pill link so the user can open or focus the panel in one click:

```markdown
[Human Review Panel](sidecar://human-review-panel/panel/)
```

## Capabilities Inside the Panel

1. **VIEWS**: Discovers and renders `@Preview` composables for the active Android workspace automatically (`workspace-change` auto-follow), supports vector arrows + text annotations + live Antigravity SDK turns, and pins annotations directly to the active chat composer (`window.sidecar.ui.addArtifactComment`).
2. **DRAW**: Sliding freeform sketch canvas with Pen, Color, Shapes, Arrow, Layering, Erase, and Undo.
3. **REMOTE**: Streams live 60 FPS WebCodecs video + touch/keyboard/hardware-key input from USB-connected physical Android phones (strictly zero local emulators) and LimRun Cloud Android 15 instances (`@limrun/ui` WebRTC `createDeviceStream`).
4. **Live Theme Matching**: Automatically syncs with the user's active Antigravity light/dark theme and `--vscode-*` / `--background` tokens.

## Programmatic Control (Optional)

Read `~/.gemini/config/plugins/human-review-panel/runtime.json` to discover the loopback port (`http://127.0.0.1:<port>`):
- Switch active Android repository: `POST /api/project` `{"projectDir": "/path/to/android-app"}`
- Trigger Compose Preview re-render: `POST /api/render`
- List connected USB & LimRun devices: `GET /api/remote/devices`
