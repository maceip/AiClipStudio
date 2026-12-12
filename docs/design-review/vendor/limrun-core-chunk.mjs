const z = {
  INJECT_KEYCODE: 0,
  INJECT_TEXT: 1,
  INJECT_TOUCH_EVENT: 2,
  // iOS-specific: send two touch points in one message (Option/Alt+drag pinch)
  INJECT_TWO_FINGER_TOUCH_EVENT: 18,
  INJECT_SCROLL_EVENT: 3,
  BACK_OR_SCREEN_ON: 4,
  EXPAND_NOTIFICATION_PANEL: 5,
  EXPAND_SETTINGS_PANEL: 6,
  COLLAPSE_PANELS: 7,
  GET_CLIPBOARD: 8,
  SET_CLIPBOARD: 9,
  SET_DISPLAY_POWER: 10,
  ROTATE_DEVICE: 11,
  // macOS and Windows: a desktop pointer, with hover moves and a button mask.
  INJECT_MOUSE_EVENT: 40,
  // macOS and Windows: a key by its macOS virtual key code, so modifiers travel on their own.
  INJECT_MAC_KEY: 41,
  // macOS and Windows: wheel and trackpad scrolling, as pixel deltas.
  INJECT_MAC_SCROLL: 42
}, Qe = {
  DOWN: 0,
  UP: 1,
  MOVE: 2
}, Ze = {
  ACTION_DOWN: 0,
  ACTION_UP: 1,
  ACTION_MOVE: 2,
  ACTION_CANCEL: 3,
  ACTION_POINTER_DOWN: 5,
  ACTION_POINTER_UP: 6,
  BUTTON_PRIMARY: 1,
  BUTTON_SECONDARY: 2,
  BUTTON_TERTIARY: 4
}, s = {
  // Actions
  ACTION_DOWN: 0,
  ACTION_UP: 1,
  // Meta state flags (from android.view.KeyEvent)
  META_NONE: 0,
  META_SHIFT_ON: 1,
  META_ALT_ON: 2,
  META_CTRL_ON: 4096,
  // META_CTRL_LEFT_ON | META_CTRL_RIGHT_ON
  META_META_ON: 65536,
  // META_META_LEFT_ON | META_META_RIGHT_ON
  // Keycodes (from android.view.KeyEvent)
  KEYCODE_UNKNOWN: 0,
  KEYCODE_SOFT_LEFT: 1,
  KEYCODE_SOFT_RIGHT: 2,
  KEYCODE_HOME: 3,
  KEYCODE_BACK: 4,
  KEYCODE_CALL: 5,
  KEYCODE_ENDCALL: 6,
  KEYCODE_0: 7,
  KEYCODE_1: 8,
  KEYCODE_2: 9,
  KEYCODE_3: 10,
  KEYCODE_4: 11,
  KEYCODE_5: 12,
  KEYCODE_6: 13,
  KEYCODE_7: 14,
  KEYCODE_8: 15,
  KEYCODE_9: 16,
  KEYCODE_STAR: 17,
  KEYCODE_POUND: 18,
  DPAD_UP: 19,
  // KEYCODE_DPAD_UP
  DPAD_DOWN: 20,
  // KEYCODE_DPAD_DOWN
  DPAD_LEFT: 21,
  // KEYCODE_DPAD_LEFT
  DPAD_RIGHT: 22,
  // KEYCODE_DPAD_RIGHT
  KEYCODE_DPAD_CENTER: 23,
  KEYCODE_VOLUME_UP: 24,
  KEYCODE_VOLUME_DOWN: 25,
  KEYCODE_POWER: 26,
  KEYCODE_CAMERA: 27,
  KEYCODE_CLEAR: 28,
  KEYCODE_A: 29,
  KEYCODE_B: 30,
  KEYCODE_C: 31,
  KEYCODE_D: 32,
  KEYCODE_E: 33,
  KEYCODE_F: 34,
  KEYCODE_G: 35,
  KEYCODE_H: 36,
  KEYCODE_I: 37,
  KEYCODE_J: 38,
  KEYCODE_K: 39,
  KEYCODE_L: 40,
  KEYCODE_M: 41,
  KEYCODE_N: 42,
  KEYCODE_O: 43,
  KEYCODE_P: 44,
  KEYCODE_Q: 45,
  KEYCODE_R: 46,
  KEYCODE_S: 47,
  KEYCODE_T: 48,
  KEYCODE_U: 49,
  KEYCODE_V: 50,
  KEYCODE_W: 51,
  KEYCODE_X: 52,
  KEYCODE_Y: 53,
  KEYCODE_Z: 54,
  KEYCODE_COMMA: 55,
  KEYCODE_PERIOD: 56,
  KEYCODE_ALT_LEFT: 57,
  KEYCODE_ALT_RIGHT: 58,
  KEYCODE_SHIFT_LEFT: 59,
  KEYCODE_SHIFT_RIGHT: 60,
  KEYCODE_TAB: 61,
  KEYCODE_SPACE: 62,
  KEYCODE_SYM: 63,
  KEYCODE_EXPLORER: 64,
  KEYCODE_ENVELOPE: 65,
  ENTER: 66,
  // KEYCODE_ENTER
  DEL: 67,
  // KEYCODE_DEL (Backspace)
  KEYCODE_GRAVE: 68,
  // `
  KEYCODE_MINUS: 69,
  // -
  KEYCODE_EQUALS: 70,
  // =
  KEYCODE_LEFT_BRACKET: 71,
  // [
  KEYCODE_RIGHT_BRACKET: 72,
  // ]
  KEYCODE_BACKSLASH: 73,
  // \
  KEYCODE_SEMICOLON: 74,
  // ;
  KEYCODE_APOSTROPHE: 75,
  // '
  KEYCODE_SLASH: 76,
  // /
  KEYCODE_AT: 77,
  // @
  KEYCODE_NUM: 78,
  KEYCODE_HEADSETHOOK: 79,
  KEYCODE_FOCUS: 80,
  KEYCODE_PLUS: 81,
  MENU: 82,
  // KEYCODE_MENU
  KEYCODE_NOTIFICATION: 83,
  KEYCODE_SEARCH: 84,
  KEYCODE_MEDIA_PLAY_PAUSE: 85,
  KEYCODE_MEDIA_STOP: 86,
  KEYCODE_MEDIA_NEXT: 87,
  KEYCODE_MEDIA_PREVIOUS: 88,
  KEYCODE_MEDIA_REWIND: 89,
  KEYCODE_MEDIA_FAST_FORWARD: 90,
  KEYCODE_MUTE: 91,
  KEYCODE_PAGE_UP: 92,
  KEYCODE_PAGE_DOWN: 93,
  KEYCODE_PICTSYMBOLS: 94,
  KEYCODE_SWITCH_CHARSET: 95,
  KEYCODE_BUTTON_A: 96,
  KEYCODE_BUTTON_B: 97,
  KEYCODE_BUTTON_C: 98,
  KEYCODE_BUTTON_X: 99,
  KEYCODE_BUTTON_Y: 100,
  KEYCODE_BUTTON_Z: 101,
  KEYCODE_BUTTON_L1: 102,
  KEYCODE_BUTTON_R1: 103,
  KEYCODE_BUTTON_L2: 104,
  KEYCODE_BUTTON_R2: 105,
  KEYCODE_BUTTON_THUMBL: 106,
  KEYCODE_BUTTON_THUMBR: 107,
  KEYCODE_BUTTON_START: 108,
  KEYCODE_BUTTON_SELECT: 109,
  KEYCODE_BUTTON_MODE: 110,
  KEYCODE_ESCAPE: 111,
  FORWARD_DEL: 112,
  // KEYCODE_FORWARD_DEL (Delete key)
  KEYCODE_CTRL_LEFT: 113,
  KEYCODE_CTRL_RIGHT: 114,
  KEYCODE_CAPS_LOCK: 115,
  KEYCODE_SCROLL_LOCK: 116,
  KEYCODE_META_LEFT: 117,
  KEYCODE_META_RIGHT: 118,
  KEYCODE_FUNCTION: 119,
  KEYCODE_SYSRQ: 120,
  KEYCODE_BREAK: 121,
  KEYCODE_MOVE_HOME: 122,
  KEYCODE_MOVE_END: 123,
  KEYCODE_INSERT: 124,
  KEYCODE_FORWARD: 125,
  KEYCODE_MEDIA_PLAY: 126,
  KEYCODE_MEDIA_PAUSE: 127,
  KEYCODE_MEDIA_CLOSE: 128,
  KEYCODE_MEDIA_EJECT: 129,
  KEYCODE_MEDIA_RECORD: 130,
  KEYCODE_F1: 131,
  KEYCODE_F2: 132,
  KEYCODE_F3: 133,
  KEYCODE_F4: 134,
  KEYCODE_F5: 135,
  KEYCODE_F6: 136,
  KEYCODE_F7: 137,
  KEYCODE_F8: 138,
  KEYCODE_F9: 139,
  KEYCODE_F10: 140,
  KEYCODE_F11: 141,
  KEYCODE_F12: 142,
  KEYCODE_NUM_LOCK: 143,
  KEYCODE_NUMPAD_0: 144,
  KEYCODE_NUMPAD_1: 145,
  KEYCODE_NUMPAD_2: 146,
  KEYCODE_NUMPAD_3: 147,
  KEYCODE_NUMPAD_4: 148,
  KEYCODE_NUMPAD_5: 149,
  KEYCODE_NUMPAD_6: 150,
  KEYCODE_NUMPAD_7: 151,
  KEYCODE_NUMPAD_8: 152,
  KEYCODE_NUMPAD_9: 153,
  KEYCODE_NUMPAD_DIVIDE: 154,
  KEYCODE_NUMPAD_MULTIPLY: 155,
  KEYCODE_NUMPAD_SUBTRACT: 156,
  KEYCODE_NUMPAD_ADD: 157,
  KEYCODE_NUMPAD_DOT: 158,
  KEYCODE_NUMPAD_COMMA: 159,
  KEYCODE_NUMPAD_ENTER: 160,
  KEYCODE_NUMPAD_EQUALS: 161,
  KEYCODE_NUMPAD_LEFT_PAREN: 162,
  KEYCODE_NUMPAD_RIGHT_PAREN: 163,
  KEYCODE_VOLUME_MUTE: 164,
  KEYCODE_INFO: 165,
  KEYCODE_CHANNEL_UP: 166,
  KEYCODE_CHANNEL_DOWN: 167,
  KEYCODE_ZOOM_IN: 168,
  KEYCODE_ZOOM_OUT: 169,
  KEYCODE_TV: 170,
  KEYCODE_WINDOW: 171,
  KEYCODE_GUIDE: 172,
  KEYCODE_DVR: 173,
  KEYCODE_BOOKMARK: 174,
  KEYCODE_CAPTIONS: 175,
  KEYCODE_SETTINGS: 176,
  KEYCODE_TV_POWER: 177,
  KEYCODE_TV_INPUT: 178,
  KEYCODE_STB_POWER: 179,
  KEYCODE_STB_INPUT: 180,
  KEYCODE_AVR_POWER: 181,
  KEYCODE_AVR_INPUT: 182,
  KEYCODE_PROG_RED: 183,
  KEYCODE_PROG_GREEN: 184,
  KEYCODE_PROG_YELLOW: 185,
  KEYCODE_PROG_BLUE: 186,
  KEYCODE_APP_SWITCH: 187,
  KEYCODE_LANGUAGE_SWITCH: 204,
  KEYCODE_ASSIST: 219,
  KEYCODE_BRIGHTNESS_DOWN: 220,
  KEYCODE_BRIGHTNESS_UP: 221,
  KEYCODE_SLEEP: 223,
  KEYCODE_WAKEUP: 224,
  KEYCODE_SOFT_SLEEP: 276
}, or = {
  KeyA: s.KEYCODE_A,
  KeyB: s.KEYCODE_B,
  KeyC: s.KEYCODE_C,
  KeyD: s.KEYCODE_D,
  KeyE: s.KEYCODE_E,
  KeyF: s.KEYCODE_F,
  KeyG: s.KEYCODE_G,
  KeyH: s.KEYCODE_H,
  KeyI: s.KEYCODE_I,
  KeyJ: s.KEYCODE_J,
  KeyK: s.KEYCODE_K,
  KeyL: s.KEYCODE_L,
  KeyM: s.KEYCODE_M,
  KeyN: s.KEYCODE_N,
  KeyO: s.KEYCODE_O,
  KeyP: s.KEYCODE_P,
  KeyQ: s.KEYCODE_Q,
  KeyR: s.KEYCODE_R,
  KeyS: s.KEYCODE_S,
  KeyT: s.KEYCODE_T,
  KeyU: s.KEYCODE_U,
  KeyV: s.KEYCODE_V,
  KeyW: s.KEYCODE_W,
  KeyX: s.KEYCODE_X,
  KeyY: s.KEYCODE_Y,
  KeyZ: s.KEYCODE_Z,
  Digit0: s.KEYCODE_0,
  Digit1: s.KEYCODE_1,
  Digit2: s.KEYCODE_2,
  Digit3: s.KEYCODE_3,
  Digit4: s.KEYCODE_4,
  Digit5: s.KEYCODE_5,
  Digit6: s.KEYCODE_6,
  Digit7: s.KEYCODE_7,
  Digit8: s.KEYCODE_8,
  Digit9: s.KEYCODE_9,
  Backquote: s.KEYCODE_GRAVE,
  Minus: s.KEYCODE_MINUS,
  Equal: s.KEYCODE_EQUALS,
  BracketLeft: s.KEYCODE_LEFT_BRACKET,
  BracketRight: s.KEYCODE_RIGHT_BRACKET,
  Backslash: s.KEYCODE_BACKSLASH,
  Semicolon: s.KEYCODE_SEMICOLON,
  Quote: s.KEYCODE_APOSTROPHE,
  Comma: s.KEYCODE_COMMA,
  Period: s.KEYCODE_PERIOD,
  Slash: s.KEYCODE_SLASH,
  Space: s.KEYCODE_SPACE,
  Tab: s.KEYCODE_TAB,
  Escape: s.KEYCODE_ESCAPE,
  ArrowUp: s.DPAD_UP,
  ArrowDown: s.DPAD_DOWN,
  ArrowLeft: s.DPAD_LEFT,
  ArrowRight: s.DPAD_RIGHT,
  Enter: s.ENTER,
  Backspace: s.DEL,
  Delete: s.FORWARD_DEL,
  Home: s.KEYCODE_MOVE_HOME,
  End: s.KEYCODE_MOVE_END,
  PageUp: s.KEYCODE_PAGE_UP,
  PageDown: s.KEYCODE_PAGE_DOWN,
  Insert: s.KEYCODE_INSERT,
  F1: s.KEYCODE_F1,
  F2: s.KEYCODE_F2,
  F3: s.KEYCODE_F3,
  F4: s.KEYCODE_F4,
  F5: s.KEYCODE_F5,
  F6: s.KEYCODE_F6,
  F7: s.KEYCODE_F7,
  F8: s.KEYCODE_F8,
  F9: s.KEYCODE_F9,
  F10: s.KEYCODE_F10,
  F11: s.KEYCODE_F11,
  F12: s.KEYCODE_F12,
  ShiftLeft: s.KEYCODE_SHIFT_LEFT,
  ShiftRight: s.KEYCODE_SHIFT_RIGHT,
  ControlLeft: s.KEYCODE_CTRL_LEFT,
  ControlRight: s.KEYCODE_CTRL_RIGHT,
  AltLeft: s.KEYCODE_ALT_LEFT,
  AltRight: s.KEYCODE_ALT_RIGHT,
  MetaLeft: s.KEYCODE_META_LEFT,
  MetaRight: s.KEYCODE_META_RIGHT,
  // Windows/Command key
  ContextMenu: s.MENU,
  // Often the Menu key
  // Numpad mappings
  Numpad0: s.KEYCODE_NUMPAD_0,
  Numpad1: s.KEYCODE_NUMPAD_1,
  Numpad2: s.KEYCODE_NUMPAD_2,
  Numpad3: s.KEYCODE_NUMPAD_3,
  Numpad4: s.KEYCODE_NUMPAD_4,
  Numpad5: s.KEYCODE_NUMPAD_5,
  Numpad6: s.KEYCODE_NUMPAD_6,
  Numpad7: s.KEYCODE_NUMPAD_7,
  Numpad8: s.KEYCODE_NUMPAD_8,
  Numpad9: s.KEYCODE_NUMPAD_9,
  NumpadDivide: s.KEYCODE_NUMPAD_DIVIDE,
  NumpadMultiply: s.KEYCODE_NUMPAD_MULTIPLY,
  NumpadSubtract: s.KEYCODE_NUMPAD_SUBTRACT,
  NumpadAdd: s.KEYCODE_NUMPAD_ADD,
  NumpadDecimal: s.KEYCODE_NUMPAD_DOT,
  NumpadComma: s.KEYCODE_NUMPAD_COMMA,
  // Some numpads have comma
  NumpadEnter: s.KEYCODE_NUMPAD_ENTER,
  NumpadEqual: s.KEYCODE_NUMPAD_EQUALS
}, ar = {
  KeyA: 0,
  KeyS: 1,
  KeyD: 2,
  KeyF: 3,
  KeyH: 4,
  KeyG: 5,
  KeyZ: 6,
  KeyX: 7,
  KeyC: 8,
  KeyV: 9,
  IntlBackslash: 10,
  KeyB: 11,
  KeyQ: 12,
  KeyW: 13,
  KeyE: 14,
  KeyR: 15,
  KeyY: 16,
  KeyT: 17,
  Digit1: 18,
  Digit2: 19,
  Digit3: 20,
  Digit4: 21,
  Digit6: 22,
  Digit5: 23,
  Equal: 24,
  Digit9: 25,
  Digit7: 26,
  Minus: 27,
  Digit8: 28,
  Digit0: 29,
  BracketRight: 30,
  KeyO: 31,
  KeyU: 32,
  BracketLeft: 33,
  KeyI: 34,
  KeyP: 35,
  Enter: 36,
  KeyL: 37,
  KeyJ: 38,
  Quote: 39,
  KeyK: 40,
  Semicolon: 41,
  Backslash: 42,
  Comma: 43,
  Slash: 44,
  KeyN: 45,
  KeyM: 46,
  Period: 47,
  Tab: 48,
  Space: 49,
  Backquote: 50,
  Backspace: 51,
  Escape: 53,
  MetaRight: 54,
  MetaLeft: 55,
  ShiftLeft: 56,
  CapsLock: 57,
  AltLeft: 58,
  ControlLeft: 59,
  ShiftRight: 60,
  AltRight: 61,
  ControlRight: 62,
  Fn: 63,
  F17: 64,
  NumpadDecimal: 65,
  NumpadMultiply: 67,
  NumpadAdd: 69,
  NumLock: 71,
  NumpadDivide: 75,
  NumpadEnter: 76,
  NumpadSubtract: 78,
  F18: 79,
  F19: 80,
  NumpadEqual: 81,
  Numpad0: 82,
  Numpad1: 83,
  Numpad2: 84,
  Numpad3: 85,
  Numpad4: 86,
  Numpad5: 87,
  Numpad6: 88,
  Numpad7: 89,
  F20: 90,
  Numpad8: 91,
  Numpad9: 92,
  F5: 96,
  F6: 97,
  F7: 98,
  F3: 99,
  F8: 100,
  F9: 101,
  F11: 103,
  F13: 105,
  F16: 106,
  F14: 107,
  F10: 109,
  ContextMenu: 110,
  F12: 111,
  F15: 113,
  Help: 114,
  Insert: 114,
  Home: 115,
  PageUp: 116,
  Delete: 117,
  F4: 118,
  End: 119,
  F2: 120,
  PageDown: 121,
  F1: 122,
  ArrowLeft: 123,
  ArrowRight: 124,
  ArrowDown: 125,
  ArrowUp: 126
};
function Nt(t) {
  return ar[t];
}
function sr(t, e, r, i, d, a, o = 1, E = 0, C = 0) {
  const p = new ArrayBuffer(32), S = new DataView(p);
  let g = 0;
  S.setUint8(g, z.INJECT_TOUCH_EVENT), g += 1;
  const A = t === Ze.ACTION_POINTER_DOWN ? Ze.ACTION_DOWN : t === Ze.ACTION_POINTER_UP ? Ze.ACTION_UP : t;
  return S.setUint8(g, A), g += 1, S.setBigInt64(g, BigInt(e), !0), g += 8, S.setInt32(g, Math.round(d), !0), g += 4, S.setInt32(g, Math.round(a), !0), g += 4, S.setUint16(g, r, !0), g += 2, S.setUint16(g, i, !0), g += 2, S.setInt16(g, Math.round(o * 65535), !0), g += 2, S.setInt32(g, E, !0), g += 4, S.setInt32(g, C, !0), p;
}
function nn(t, e, r, i, d, a, o) {
  const E = new ArrayBuffer(24), C = new DataView(E);
  let p = 0;
  return C.setUint8(p, z.INJECT_TWO_FINGER_TOUCH_EVENT), p += 1, C.setUint8(p, t), p += 1, C.setInt32(p, Math.round(i), !0), p += 4, C.setInt32(p, Math.round(d), !0), p += 4, C.setInt32(p, Math.round(a), !0), p += 4, C.setInt32(p, Math.round(o), !0), p += 4, C.setUint16(p, e, !0), p += 2, C.setUint16(p, r, !0), p += 2, C.setUint16(p, 0, !0), E;
}
function cr(t, e = !0) {
  const i = new TextEncoder().encode(t), d = new ArrayBuffer(14 + i.length), a = new DataView(d);
  let o = 0;
  return a.setUint8(o, z.SET_CLIPBOARD), o += 1, a.setBigInt64(o, BigInt(0), !1), o += 8, a.setUint8(o, e ? 1 : 0), o += 1, a.setUint32(o, i.length, !1), o += 4, new Uint8Array(d, o).set(i), d;
}
function on(t) {
  const e = new TextEncoder().encode(t), r = new ArrayBuffer(5 + e.length), i = new DataView(r);
  return i.setUint8(0, z.INJECT_TEXT), i.setUint32(1, e.length, !1), new Uint8Array(r, 5).set(e), r;
}
function lt(t, e, r = 0, i = 0) {
  const d = new ArrayBuffer(14), a = new DataView(d);
  let o = 0;
  return a.setUint8(o, z.INJECT_KEYCODE), o += 1, a.setUint8(o, t), o += 1, a.setInt32(o, e, !0), o += 4, a.setInt32(o, r, !0), o += 4, a.setInt32(o, i, !0), d;
}
function an(t, e, r, i, d, a) {
  const o = new ArrayBuffer(18), E = new DataView(o);
  return E.setUint8(0, z.INJECT_MOUSE_EVENT), E.setUint8(1, t), E.setInt32(2, Math.round(i), !0), E.setInt32(6, Math.round(d), !0), E.setUint16(10, e, !0), E.setUint16(12, r, !0), E.setInt32(14, a, !0), o;
}
function lr(t, e) {
  const r = new ArrayBuffer(4), i = new DataView(r);
  return i.setUint8(0, z.INJECT_MAC_KEY), i.setUint8(1, t), i.setUint16(2, e, !0), r;
}
function sn(t, e, r, i, d, a) {
  const o = new ArrayBuffer(21), E = new DataView(o);
  return E.setUint8(0, z.INJECT_MAC_SCROLL), E.setInt32(1, Math.round(r), !0), E.setInt32(5, Math.round(i), !0), E.setUint16(9, t, !0), E.setUint16(11, e, !0), E.setFloat32(13, d, !0), E.setFloat32(17, a, !0), o;
}
function cn(t) {
  return t?.displays.find((e) => e.id === (t.angleDegrees < 90 ? "outer" : "inner"));
}
function ln(t) {
  const e = t.displays.filter((r) => r.active).map((r) => r.id);
  return e.length ? e : [t.angleDegrees < 90 ? "outer" : "inner"];
}
function dr(t) {
  return t === 2 ? 2 : t === 3 ? 1 : t === 4 ? 3 : 0;
}
class dn {
  constructor(e) {
    this.send = e;
  }
  send;
  screenId;
  turns = 0;
  held;
  get active() {
    return this.held !== void 0;
  }
  setDisplay(e, r = dr(e?.orientation)) {
    (this.screenId !== e?.screenId || this.turns !== r) && this.release(), this.screenId = e?.screenId, this.turns = r;
  }
  /** Coordinates are normalized; native input already accounts for the viewer's rotation. */
  touch(e, r, i, d = !1) {
    if (this.screenId === void 0) return;
    const a = ur(r, i, d ? 0 : this.turns);
    e === "begin" && (this.release(), this.held = { screenId: this.screenId, ...a }), this.held && (Object.assign(this.held, a), e === "end" ? this.release() : this.send(e === "begin" ? 0 : 2, this.held.screenId, a.x, a.y));
  }
  /** Call on pointer cancellation, lost capture, disconnect, and viewer disposal. */
  release() {
    if (!this.held) return;
    const { screenId: e, x: r, y: i } = this.held;
    this.held = void 0, this.send(1, e, r, i);
  }
}
const un = { width: 164.6, height: 117.8, depth: 5.2 }, fn = {
  width: 150.4,
  height: 155.2,
  depth: 5,
  innerWidth: 141.7,
  innerHeight: 146.9,
  coverWidth: 68.8,
  coverHeight: 149.1,
  corner: 14,
  hingeCorner: 3,
  innerScreenCorner: 9.7,
  coverCorner: 10.5
};
function En(t, e, r, i, d = 12) {
  const a = [], o = (E, C, p, S) => {
    if (p <= 0) {
      a.push([E, C]);
      return;
    }
    for (let g = 0; g <= d; g++) {
      const A = S + Math.PI / 2 * (g / d), R = Math.cos(A), D = Math.sin(A);
      a.push([
        E + p * Math.sign(R) * Math.abs(R) ** 0.6666666666666666,
        C + p * Math.sign(D) * Math.abs(D) ** 0.6666666666666666
      ]);
    }
  };
  return o(t / 2 - i, -e / 2 + i, i, -Math.PI / 2), o(t / 2 - i, e / 2 - i, i, 0), o(-t / 2 + r, e / 2 - r, r, Math.PI / 2), o(-t / 2 + r, -e / 2 + r, r, Math.PI), a;
}
function ur(t, e, r) {
  return t = Math.max(0, Math.min(1, t)), e = Math.max(0, Math.min(1, e)), r === 1 ? { x: e, y: 1 - t } : r === 2 ? { x: 1 - t, y: 1 - e } : r === 3 ? { x: 1 - e, y: t } : { x: t, y: e };
}
function fr(t) {
  return Number.isFinite(t) && t >= 0 && t <= 180;
}
function hn(t, e) {
  return { x: Math.max(0, Math.min(1, t)), y: Math.max(0, Math.min(1, 1 - e)) };
}
function pn(t, e, r) {
  return e && (t || !r) ? "touch" : t ? "ignore" : "orbit";
}
function Er(t, e, r, i) {
  if (!Number.isInteger(t) || t < 0 || t > 3 || !Number.isInteger(e) || e < 1 || e > 255 || !Number.isFinite(r) || !Number.isFinite(i) || r < 0 || r > 1 || i < 0 || i > 1)
    throw new RangeError("Invalid display touch coordinates");
  const d = new ArrayBuffer(12), a = new DataView(d);
  return a.setUint8(0, 19), a.setUint8(1, t), a.setUint8(2, e), a.setFloat32(4, r, !0), a.setFloat32(8, i, !0), d;
}
class mn {
  constructor(e, r) {
    this.send = e, this.failed = r;
  }
  send;
  failed;
  latest;
  running = !1;
  stopped = !1;
  set(e) {
    this.stopped || !fr(e) || (this.latest = e, this.flush());
  }
  stop() {
    this.stopped = !0, this.latest = void 0;
  }
  async flush() {
    if (!(this.running || this.stopped)) {
      this.running = !0;
      try {
        for (; this.latest !== void 0 && !this.stopped; ) {
          const e = this.latest;
          this.latest = void 0, await this.send(e);
        }
      } catch (e) {
        this.latest = void 0, this.stopped || this.failed(e);
      } finally {
        this.running = !1;
      }
    }
  }
}
const Cn = {
  side: "Sleep/Wake",
  volumeUp: "Volume Up",
  volumeDown: "Volume Down"
};
class On {
  constructor(e, r) {
    this.send = e, this.failed = r;
  }
  send;
  failed;
  held;
  tail = Promise.resolve();
  timeout;
  press(e) {
    this.held || (this.held = e, this.enqueue(e, !0), this.timeout = setTimeout(() => this.release(), 1e4));
  }
  release() {
    if (!this.held) return;
    clearTimeout(this.timeout);
    const e = this.held;
    this.held = void 0, this.enqueue(e, !1);
  }
  enqueue(e, r) {
    this.tail = this.tail.then(() => this.send(e, r)).catch(this.failed);
  }
}
const dt = "Accessibility unavailable on this device.", ze = 500, Ft = (t, e) => Math.abs(t.x - e.x) < 0.5 && Math.abs(t.y - e.y) < 0.5 && Math.abs(t.width - e.width) < 0.5 && Math.abs(t.height - e.height) < 0.5, hr = (t) => Math.max(0, t.width) * Math.max(0, t.height), pr = (t) => {
  const e = t.find((r) => r.frame && r.frame.width > 0 && r.frame.height > 0);
  return e?.frame ? ((Math.abs(e.frame.x) > 0.5 || Math.abs(e.frame.y) > 0.5) && console.warn(
    `[ax-tree] iOS root frame is not anchored at (0,0): (${e.frame.x},${e.frame.y}). Element positions may be slightly off from the rendered video.`
  ), { x: 0, y: 0, width: e.frame.width, height: e.frame.height }) : { x: 0, y: 0, width: 1, height: 1 };
}, mr = (t) => {
  const e = {};
  return typeof t.AXUniqueId == "string" && t.AXUniqueId.length > 0 && (e.AXUniqueId = t.AXUniqueId), typeof t.AXLabel == "string" && t.AXLabel.length > 0 && (e.AXLabel = t.AXLabel), typeof t.type == "string" && t.type.length > 0 && (e.className = t.type), e;
}, Cr = (t) => {
  const e = {};
  for (const [r, i] of Object.entries(t))
    r !== "children" && (e[r] = i);
  return e;
};
function Or(t) {
  const e = Array.isArray(t) ? t : [t], r = pr(e), i = [], d = (a, o) => {
    if (i.length >= ze) return;
    const E = a.frame;
    if (E && E.width > 0 && E.height > 0 && !Ft(E, r)) {
      const p = a.role_description || a.role || "", S = (typeof a.AXLabel == "string" ? a.AXLabel : "") || (typeof a.title == "string" ? a.title : "") || "";
      i.push({
        id: typeof a.AXUniqueId == "string" && a.AXUniqueId.length > 0 ? a.AXUniqueId : o,
        path: o,
        label: S,
        value: typeof a.AXValue == "string" ? a.AXValue : "",
        role: p,
        type: typeof a.type == "string" ? a.type : "",
        enabled: a.enabled !== !1,
        focused: a.focused === !0,
        frame: { x: E.x, y: E.y, width: E.width, height: E.height },
        selectors: mr(a),
        raw: Cr(a)
      });
    }
    const C = Array.isArray(a.children) ? a.children : [];
    for (let p = 0; p < C.length && i.length < ze; p++)
      d(C[p], `${o}.${p}`);
  };
  for (let a = 0; a < e.length && i.length < ze; a++)
    d(e[a], String(a));
  return {
    platform: "ios",
    screen: { width: r.width, height: r.height },
    elements: i,
    capturedAt: Date.now()
  };
}
const Dr = (t) => {
  let e = { x: 0, y: 0, width: 1, height: 1 }, r = 0;
  for (const i of t) {
    const d = i.parsedBounds;
    if (!d) continue;
    const a = d.right - d.left, o = d.bottom - d.top, E = Math.max(0, a) * Math.max(0, o);
    E > r && (r = E, e = { x: 0, y: 0, width: a, height: o });
  }
  return e;
}, _r = (t) => {
  const e = {};
  return typeof t.resourceId == "string" && t.resourceId.length > 0 && (e.resourceId = t.resourceId), typeof t.contentDesc == "string" && t.contentDesc.length > 0 && (e.contentDesc = t.contentDesc), typeof t.text == "string" && t.text.length > 0 && (e.text = t.text), typeof t.className == "string" && t.className.length > 0 && (e.className = t.className), e;
};
function gr(t) {
  const e = Dr(t), r = [];
  for (let i = 0; i < t.length && r.length < ze; i++) {
    const d = t[i], a = d.parsedBounds;
    if (!a) continue;
    const o = Math.max(0, a.right - a.left), E = Math.max(0, a.bottom - a.top);
    if (o <= 0 || E <= 0) continue;
    const C = { x: a.left, y: a.top, width: o, height: E };
    if (Ft(C, { x: 0, y: 0, width: e.width, height: e.height })) continue;
    const p = d.contentDesc || d.text || "", S = d.className || "";
    r.push({
      id: d.resourceId && d.resourceId.length > 0 ? d.resourceId : d.contentDesc && d.contentDesc.length > 0 ? `cd:${d.contentDesc}` : String(i),
      path: String(i),
      label: p,
      value: typeof d.text == "string" ? d.text : "",
      role: S,
      type: S,
      enabled: d.enabled !== !1,
      focused: d.focused === !0,
      frame: C,
      selectors: _r(d),
      raw: { ...d }
    });
  }
  return {
    platform: "android",
    screen: { width: e.width, height: e.height },
    elements: r,
    capturedAt: Date.now()
  };
}
function Dn(t, e) {
  const r = Math.max(0, t.x), i = Math.max(0, t.y), d = Math.min(e.width, t.x + t.width), a = Math.min(e.height, t.y + t.height), o = Math.max(0, d - r), E = Math.max(0, a - i);
  return o > 0 && E > 0 ? { x: r, y: i, width: o, height: E } : null;
}
function yr(t, e) {
  if (t === e) return !0;
  if (t.id !== e.id || t.path !== e.path || t.label !== e.label || t.value !== e.value || t.role !== e.role || t.type !== e.type || t.enabled !== e.enabled || t.focused !== e.focused) return !1;
  const r = t.frame, i = e.frame;
  return r.x === i.x && r.y === i.y && r.width === i.width && r.height === i.height;
}
function Tr(t, e) {
  if (t === e) return !0;
  if (!t || !e || t.platform !== e.platform || t.screen.width !== e.screen.width || t.screen.height !== e.screen.height || t.elements.length !== e.elements.length) return !1;
  for (let r = 0; r < t.elements.length; r++)
    if (!yr(t.elements[r], e.elements[r])) return !1;
  return !0;
}
function _n(t, e, r) {
  let i = null, d = 1 / 0;
  for (const a of t.elements) {
    const o = a.frame;
    if (e < o.x || r < o.y || e > o.x + o.width || r > o.y + o.height) continue;
    const E = hr(o);
    E < d && (d = E, i = a);
  }
  return i;
}
function gn(t, e) {
  if (e === "ios") {
    if (t.selectors.AXUniqueId)
      return `client.tapElement({ AXUniqueId: ${JSON.stringify(t.selectors.AXUniqueId)} })`;
    if (t.selectors.AXLabel) {
      const r = t.selectors.className ? `, type: ${JSON.stringify(t.selectors.className)}` : "";
      return `client.tapElement({ AXLabel: ${JSON.stringify(t.selectors.AXLabel)}${r} })`;
    }
    return null;
  }
  return t.selectors.resourceId ? `client.tap({ selector: { resourceId: ${JSON.stringify(t.selectors.resourceId)} } })` : t.selectors.contentDesc ? `client.tap({ selector: { contentDesc: ${JSON.stringify(t.selectors.contentDesc)} } })` : t.selectors.text ? `client.tap({ selector: { text: ${JSON.stringify(t.selectors.text)} } })` : null;
}
function Sr(t) {
  const e = t.role || t.type || "";
  if (!e) return "element";
  let r = e.replace(/^AX/, "");
  return r.includes(".") && (r = r.split(".").pop()), r === "GenericElement" ? "Element" : (r = r.replace(/([a-z])([A-Z])/g, "$1 $2"), r);
}
const bt = 80;
function yn(t) {
  const e = Sr(t), r = t.label || t.value || "";
  if (!r) return e;
  const i = r.length > bt ? r.slice(0, bt).trimEnd() + "…" : r;
  return `${e} · ${i}`;
}
const Kr = 500, Mr = 2e3, Yt = 5e3, vr = 8e3, Ar = 1200, wr = 250, Nr = () => `ax-rc-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
class br {
  platform;
  send;
  onSnapshot;
  onStatusChange;
  baseIntervalMs;
  maxBackoffMs;
  androidElementTreeOptions;
  pending = /* @__PURE__ */ new Map();
  running = !1;
  timer;
  currentInterval;
  lastSnapshot = null;
  // Single-flight: only one outstanding request at a time. Avoids piling
  // identical requests on a slow server.
  inflight = !1;
  // Rate-limit floor for bumpActivity so high-frequency input (drags,
  // typing) doesn't trigger a request storm.
  lastBumpAtMs = 0;
  // Wall-clock timestamp until which we're in "activity boost" mode and
  // schedule fetches at ACTIVITY_BOOST_INTERVAL_MS instead of the normal
  // backed-off interval. Set by bumpActivity().
  boostUntilMs = 0;
  // Coarse-grained current status; deduplicated before emission so
  // identical-to-current transitions are no-ops.
  status = "idle";
  constructor(e) {
    this.platform = e.platform, this.send = e.send, this.onSnapshot = e.onSnapshot, this.onStatusChange = e.onStatusChange, this.baseIntervalMs = e.baseIntervalMs ?? Kr, this.maxBackoffMs = e.maxBackoffMs ?? Mr, this.androidElementTreeOptions = e.androidElementTreeOptions, this.currentInterval = this.baseIntervalMs;
  }
  start() {
    this.running || (this.running = !0, this.currentInterval = this.baseIntervalMs, this.boostUntilMs = 0, this.setStatus("starting"), this.runOnce());
  }
  stop() {
    this.running && (this.running = !1, this.timer !== void 0 && (window.clearTimeout(this.timer), this.timer = void 0), this.failAllPending("Inspector stopped"), this.lastSnapshot = null, this.setStatus("idle"), this.onSnapshot(null));
  }
  getStatus() {
    return this.status;
  }
  setStatus(e, r) {
    if (this.status !== e && (this.status = e, !!this.onStatusChange))
      try {
        this.onStatusChange(e, r);
      } catch (i) {
        console.error("[AxFetcher] onStatusChange threw:", i);
      }
  }
  // Called after any user-driven action that's likely to change the UI
  // (taps, scrolls, key events, openUrl, app termination, orientation
  // change, etc.). Has two effects:
  //
  //   1. Resets the polling interval to base and triggers an immediate
  //      fetch (rate-limited so drags / rapid typing don't request-storm).
  //   2. Enters a brief "boost" window during which scheduleNext() uses a
  //      shorter interval (ACTIVITY_BOOST_INTERVAL_MS), so we capture the
  //      mid- and post-animation tree without waiting for the next
  //      back-off cycle.
  bumpActivity() {
    if (!this.running) return;
    const e = Date.now();
    this.boostUntilMs = e + Ar;
    const r = Math.max(150, Math.floor(this.baseIntervalMs / 2));
    if (e - this.lastBumpAtMs < r) {
      this.currentInterval = this.baseIntervalMs;
      return;
    }
    this.lastBumpAtMs = e, this.currentInterval = this.baseIntervalMs, this.timer !== void 0 && (window.clearTimeout(this.timer), this.timer = void 0), this.inflight || this.runOnce();
  }
  // Fire a one-shot fetch independent of the poll loop. Useful for the
  // imperative refresh() ref method customers may call.
  //
  // Goes through the same change-detect path as the regular poll loop —
  // identical-to-last-snapshot responses do NOT re-emit via onSnapshot, so
  // a customer calling refresh() in a tight loop doesn't see a stream of
  // duplicate snapshots. The returned promise still resolves with the
  // (possibly identical) snapshot for the caller's own use.
  async refresh() {
    const e = await this.requestOnce();
    return this.running && this.deliver(e), e;
  }
  // Returns the latest snapshot delivered to onSnapshot. May be stale.
  getLatest() {
    return this.lastSnapshot;
  }
  // Called by RemoteControl's ws.onmessage when it sees a message type we own.
  // Returns true when the message was a response we were waiting for.
  handleMessage(e) {
    if (!e || typeof e.id != "string") return !1;
    const r = e.id;
    if (!this.pending.get(r)) return !1;
    if (this.platform === "ios") {
      if (e.type !== "elementTreeResult") return !1;
      const E = typeof e.error == "string" ? e.error : null;
      if (E)
        return this.settleReject(r, new Error(E)), !0;
      const C = typeof e.json == "string" ? e.json : "";
      try {
        const p = JSON.parse(C), S = Or(p);
        this.settleResolve(r, S);
      } catch (p) {
        this.settleReject(r, p instanceof Error ? p : new Error(String(p)));
      }
      return !0;
    }
    if (e.type !== "getElementTreeResult") return !1;
    const d = e.error;
    if (d && typeof d == "object") {
      const E = typeof d.message == "string" ? d.message : "getElementTree failed";
      return this.settleReject(r, new Error(E)), !0;
    }
    const a = e.payload, o = Array.isArray(a?.nodes) ? a.nodes : [];
    try {
      const E = gr(o);
      this.settleResolve(r, E);
    } catch (E) {
      this.settleReject(r, E instanceof Error ? E : new Error(String(E)));
    }
    return !0;
  }
  buildRequest(e) {
    return this.platform === "ios" ? { type: "elementTree", id: e } : { type: "getElementTree", id: e, ...this.androidElementTreeOptions };
  }
  async requestOnce() {
    const e = Nr();
    return new Promise((r, i) => {
      const d = window.setTimeout(
        () => {
          this.pending.delete(e), i(new Error("elementTree request timed out"));
        },
        vr + (this.androidElementTreeOptions?.waitForIdleTimeoutMs ?? 0)
      );
      this.pending.set(e, { resolve: r, reject: i, timer: d }), this.send(this.buildRequest(e)) || (window.clearTimeout(d), this.pending.delete(e), i(new Error("elementTree send failed (WebSocket not open)")));
    });
  }
  async runOnce() {
    if (this.running && !this.inflight) {
      this.inflight = !0;
      try {
        const e = await this.requestOnce();
        if (!this.running) return;
        this.deliver(e);
      } catch (e) {
        if (!this.running) return;
        const r = e instanceof Error ? e.message : String(e), i = /unavailable|not (yet )?running|failed|timeout/i.test(r);
        this.currentInterval = i ? Yt : Math.min(this.currentInterval * 2, this.maxBackoffMs), this.setStatus(i ? "unavailable" : "error", r);
      } finally {
        this.inflight = !1, this.scheduleNext();
      }
    }
  }
  deliver(e) {
    const r = this.lastSnapshot;
    if (Tr(r, e)) {
      this.currentInterval = Math.min(this.currentInterval * 2, this.maxBackoffMs), this.lastSnapshot = e, e.errors?.includes(dt) || this.setStatus("ready");
      return;
    }
    this.lastSnapshot = e, this.currentInterval = this.baseIntervalMs, e.errors?.includes(dt) ? (this.currentInterval = Yt, this.setStatus("unavailable", dt)) : this.setStatus("ready"), this.onSnapshot(e);
  }
  scheduleNext() {
    if (!this.running) return;
    this.timer !== void 0 && window.clearTimeout(this.timer);
    const e = Date.now() < this.boostUntilMs ? Math.min(wr, this.currentInterval) : this.currentInterval;
    this.timer = window.setTimeout(() => {
      this.timer = void 0, this.runOnce();
    }, e);
  }
  settleResolve(e, r) {
    const i = this.pending.get(e);
    i && (window.clearTimeout(i.timer), this.pending.delete(e), i.resolve(r));
  }
  settleReject(e, r) {
    const i = this.pending.get(e);
    i && (window.clearTimeout(i.timer), this.pending.delete(e), i.reject(r));
  }
  failAllPending(e) {
    for (const [r, i] of this.pending.entries())
      window.clearTimeout(i.timer), i.reject(new Error(e)), this.pending.delete(r);
  }
}
function It(t, e) {
  if (e != null && (!Number.isFinite(e) || e < 0 || e > 4e3)) {
    console.warn("RemoteControl: jitterBufferTargetMs must be a finite number between 0 and 4000.");
    return;
  }
  if (!("jitterBufferTarget" in t)) return;
  const r = e ?? null;
  try {
    t.jitterBufferTarget !== r && (t.jitterBufferTarget = r);
  } catch (i) {
    console.warn("RemoteControl: could not set the jitter buffer target.", i);
  }
}
const Bt = `(function(){"use strict";let e,t;self.onmessage=async({data:s})=>{s.type==="start"?(e=new AbortController,t=s.readable.pipeTo(s.writable,{signal:e.signal}).catch(o=>{e?.signal.aborted||self.postMessage({type:"error",message:String(o)})})):s.type==="stop"&&(e?.abort(),await t,self.postMessage({type:"stopped"}),self.close())}})();
`, Rt = typeof self < "u" && self.Blob && new Blob(["(self.URL || self.webkitURL).revokeObjectURL(self.location.href);", Bt], { type: "text/javascript;charset=utf-8" });
function Yr(t) {
  let e;
  try {
    if (e = Rt && (self.URL || self.webkitURL).createObjectURL(Rt), !e) throw "";
    const r = new Worker(e, {
      name: t?.name
    });
    return r.addEventListener("error", () => {
      (self.URL || self.webkitURL).revokeObjectURL(e);
    }), r;
  } catch {
    return new Worker(
      "data:text/javascript;charset=utf-8," + encodeURIComponent(Bt),
      {
        name: t?.name
      }
    );
  }
}
function Ir(t, e, r) {
  const { MediaStreamTrackProcessor: i, MediaStreamTrackGenerator: d } = globalThis, a = e.getVideoTracks()[0];
  let o, E, C, p, S = !1;
  const g = () => {
    S || (S = !0, o?.stop(), E?.stop(), C && (C.postMessage({ type: "stop" }), p = setTimeout(() => C?.terminate(), 1e3)));
  }, A = (D) => {
    t.srcObject = D, t.play().catch(() => {
    });
  }, R = (D) => {
    S || (g(), r(D), A(e));
  };
  try {
    if (a && i && d) {
      o = a.clone();
      const D = new i({ track: o, maxBufferSize: 1 }), V = new d({ kind: "video" });
      E = V, C = new Yr(), C.onmessage = ({ data: B }) => {
        B.type === "error" ? R(new Error(B.message)) : B.type === "stopped" && (clearTimeout(p), C?.terminate());
      }, C.onerror = (B) => R(new Error(B.message)), C.postMessage({ type: "start", readable: D.readable, writable: V.writable }, [
        D.readable,
        V.writable
      ]), A(new MediaStream(e.getTracks().map((B) => B === a ? V : B)));
    } else
      A(e);
  } catch (D) {
    R(D);
  }
  return g;
}
function Le(t) {
  return typeof t == "number" && Number.isFinite(t);
}
function Se(t, e) {
  if (!(!Le(t) || !Le(e) || t < e || e < 0))
    return t - e;
}
class Rr {
  previous = /* @__PURE__ */ new Map();
  reset() {
    this.previous.clear();
  }
  read(e, r, i) {
    const d = { timestamp: 0, video: [], audio: [] };
    i == null ? d.requestedTargetMs = null : Le(i) && i >= 0 && i <= 4e3 && (d.requestedTargetMs = i);
    const a = /* @__PURE__ */ new Map();
    return e.forEach((o) => {
      if (o.type !== "inbound-rtp" || !Le(o.timestamp)) return;
      const E = o.kind ?? o.mediaType;
      if (E !== "video" && E !== "audio") return;
      const C = r.filter((L) => L.kind === E), p = o.trackIdentifier ? C.find((L) => L.trackId === o.trackIdentifier) : o.mid != null ? C.find((L) => L.mid === o.mid) : C.length === 1 ? C[0] : void 0;
      if (!p) return;
      const S = this.previous.get(o.id), A = S?.trackId === p.trackId && S.stats.ssrc === o.ssrc ? S.stats : void 0, R = A ? o.timestamp - A.timestamp : void 0, D = {
        id: o.id,
        trackId: p.trackId,
        timestamp: o.timestamp
      };
      if (R !== void 0 && R > 0) {
        D.intervalMs = R;
        const L = Se(o.jitterBufferEmittedCount, A?.jitterBufferEmittedCount), x = Se(o.jitterBufferDelay, A?.jitterBufferDelay);
        L !== void 0 && L > 0 && x !== void 0 && (D.bufferDelayMs = x / L * 1e3);
        const W = Se(o.bytesReceived, A?.bytesReceived);
        W !== void 0 && (D.bitrateBps = W * 8e3 / R);
      }
      if (E === "video") {
        const L = { ...D, display: p.display ?? "primary" };
        if (D.intervalMs !== void 0) {
          const x = Se(o.framesDecoded, A?.framesDecoded);
          x !== void 0 && (L.fps = x * 1e3 / D.intervalMs), L.droppedFrames = Se(o.framesDropped, A?.framesDropped), L.freezes = Se(o.freezeCount, A?.freezeCount);
        }
        d.video.push(L);
      } else d.audio.push(D);
      d.timestamp = Math.max(d.timestamp, o.timestamp), a.set(
        o.id,
        A && o.timestamp <= A.timestamp ? S : { stats: o, trackId: p.trackId }
      );
      const V = o.transportId ? e.get(o.transportId) : void 0, B = V?.selectedCandidatePairId ? e.get(V.selectedCandidatePairId) : void 0;
      B?.state === "succeeded" && Le(B.currentRoundTripTime) && B.currentRoundTripTime >= 0 && (d.rttMs = B.currentRoundTripTime * 1e3);
    }), this.previous = a, d.video.length || d.audio.length ? d : null;
  }
}
const ut = /* @__PURE__ */ new WeakSet();
function kr(t, e, r) {
  const { peer: i, displays: d } = t, a = new Rr();
  let o, E = !1, C = !1, p = !1, S = 0, g = !1, A = !1;
  const R = () => !E && !document.hidden && i.connectionState === "connected", D = (x) => {
    if (!(!x && !g)) {
      g = x !== null;
      try {
        e()?.(x);
      } catch (W) {
        console.error('[RemoteControl] customer callback "onPlaybackStats" threw:', W);
      }
    }
  }, V = () => {
    C = !1, S++, clearTimeout(o), a.reset(), D(null);
  }, B = async () => {
    if (p || !R()) return;
    if (ut.has(i)) {
      o = setTimeout(() => {
        B();
      }, 2e3);
      return;
    }
    p = !0, ut.add(i);
    const x = S;
    try {
      const W = await i.getStats();
      if (x !== S || !R()) return;
      const se = i.getTransceivers().filter(
        (I) => (I.currentDirection === "recvonly" || I.currentDirection === "sendrecv") && I.receiver.track.readyState !== "ended"
      ).map((I) => ({
        trackId: I.receiver.track.id,
        kind: I.receiver.track.kind,
        mid: I.mid,
        display: d.get(I.receiver)
      }));
      D(a.read(W, se, r())), A = !1;
    } catch (W) {
      if (x !== S || !R()) return;
      A || console.warn("[RemoteControl] could not read playback stats:", W), A = !0, a.reset(), D(null);
    } finally {
      p = !1, ut.delete(i), C && R() && (o = setTimeout(
        () => {
          B();
        },
        x === S ? 2e3 : 0
      ));
    }
  }, L = () => {
    if (!R()) {
      V();
      return;
    }
    C || (C = !0, B());
  };
  return document.addEventListener("visibilitychange", L), i.addEventListener("connectionstatechange", L), L(), () => {
    E = !0, document.removeEventListener("visibilitychange", L), i.removeEventListener("connectionstatechange", L), V();
  };
}
function Ur(t, e) {
  const r = t.createDataChannel("latency-trace-v1", {
    ordered: !0,
    negotiated: !0,
    id: 2
  });
  let i = !1, d = !1, a = 0;
  return r.onmessage = (o) => {
    if (d) return;
    let E;
    try {
      E = JSON.parse(o.data);
    } catch (C) {
      console.warn("Invalid latency trace message", C);
      return;
    }
    E && typeof E == "object" && !Array.isArray(E) && e(E);
  }, r.onclose = () => {
    d = !0, i = !1;
  }, {
    accept(o) {
      i = !d && o === 1;
    },
    wrap(o) {
      if (!i || o.byteLength === 0) return o;
      const E = new DataView(o), C = E.getUint8(0), p = C === z.INJECT_MOUSE_EVENT || C === z.INJECT_MAC_KEY || C === z.INJECT_MAC_SCROLL, S = o.byteLength === 32 && C === z.INJECT_TOUCH_EVENT && E.getUint8(1) <= 2;
      if (!p && !S) return o;
      const g = new ArrayBuffer(6 + o.byteLength), A = new DataView(g);
      return A.setUint8(0, 240), A.setUint8(1, 1), A.setUint32(2, ++a, !0), new Uint8Array(g, 6).set(new Uint8Array(o)), g;
    },
    close() {
      d = !0, i = !1, r.onmessage = null, r.onclose = null, r.close();
    }
  };
}
class Pr {
  generation = 0;
  tail = Promise.resolve();
  get currentGeneration() {
    return this.generation;
  }
  enqueue(e) {
    const r = ++this.generation;
    return this.append(r, e);
  }
  /**
   * Queues related work without superseding an already queued request.
   *
   * The operation retains the generation current at enqueue time and becomes
   * stale if a later camera request increments it before this work starts.
   */
  enqueueCurrent(e) {
    return this.append(this.generation, e);
  }
  append(e, r) {
    const i = {
      generation: e,
      isCurrent: () => e === this.generation
    }, d = this.tail.then(() => r(i));
    return this.tail = d.catch(() => {
    }), d;
  }
  invalidate() {
    ++this.generation;
  }
}
function Lr(t) {
  if (!t || typeof t != "object") return null;
  const e = t;
  if (e.type !== "cameraRequest" || typeof e.active != "boolean") return null;
  const r = { active: e.active };
  return (e.facingMode === "user" || e.facingMode === "environment") && (r.facingMode = e.facingMode), r;
}
function Fr(t) {
  const e = {
    frameRate: { ideal: 30, max: 30 }
  };
  return t?.facingMode && (e.facingMode = { ideal: t.facingMode }), e;
}
function Br(t, e) {
  return !t || t.facingMode !== e.facingMode;
}
function xr(t) {
  const e = t.getSettings();
  return {
    width: e.width,
    height: e.height,
    frameRate: e.frameRate,
    deviceId: e.deviceId,
    label: t.label || void 0,
    facingMode: e.facingMode
  };
}
function Wr(t) {
  return {
    type: "cameraResult",
    granted: !0,
    camera: xr(t)
  };
}
const le = (...t) => {
  window.debugRemoteControl && console.log(...t);
}, K = (...t) => {
  window.debugRemoteControl && console.warn(...t);
}, kt = ["click", "keydown"], et = /* @__PURE__ */ new WeakMap(), $r = (t) => {
  et.get(t)?.();
}, xt = (t, e) => {
  if (et.has(t)) {
    Promise.resolve(t.play()).catch(() => {
    });
    return;
  }
  Promise.resolve(t.play()).catch((r) => {
    if (r?.name !== "NotAllowedError" || t.muted) return;
    t.muted = !0, Promise.resolve(t.play()).catch(() => {
    });
    const i = t.ownerDocument, d = () => {
      a(), t.muted = !1, xt(t, e);
    }, a = () => {
      for (const o of kt) i.removeEventListener(o, d, !0);
      et.delete(t);
    };
    for (const o of kt) i.addEventListener(o, d, !0);
    et.set(t, a), e();
  });
}, P = (t, e, ...r) => {
  if (e)
    try {
      e(...r);
    } catch (i) {
      console.error(`[RemoteControl] customer callback "${t}" threw:`, i);
    }
}, qr = (t) => t.includes("/macos_") && t.includes("/simulators/") ? "ios" : t.includes("/android_") ? "android" : t.includes("/macos_") ? "macos" : t.includes("/windows_") ? "windows" : "ios", Ut = (t) => t === "macos" || t === "windows", tt = (t, e) => {
  const r = new URL(t);
  return r.searchParams.set("token", e), r.toString();
}, ft = 3, Vr = 1e3, Hr = 15e3, Jr = 3e3, Gr = 4e3;
function Pt() {
  const t = crypto.getRandomValues(new Uint8Array(16));
  t[6] = t[6] & 15 | 64, t[8] = t[8] & 63 | 128;
  const e = Array.from(t, (r) => r.toString(16).padStart(2, "0")).join("");
  return `${e.slice(0, 8)}-${e.slice(8, 12)}-${e.slice(12, 16)}-${e.slice(16, 20)}-${e.slice(20)}`;
}
function Tn(t) {
  let e = { ...t };
  const { url: r, deviceModel: i } = e;
  let d = e.token;
  const a = e.watchOnly ?? !1, o = e.sessionId ?? Pt(), E = e.platform ?? qr(r ?? "");
  let C = {
    connection: "idle",
    videoReady: !1,
    controlReady: !1,
    duo: !1,
    duoState: null
  };
  const p = (n) => {
    C = { ...C, ...n }, P("onStateChange", e.onStateChange, C);
  }, S = (n) => p({ videoReady: n }), g = (n) => p({ duoState: n }), A = (n) => p({ duoError: n }), R = (n) => p({ duo: n }), D = (n) => le(n);
  let V = null, B;
  const L = () => {
    B?.(), B = V && e.onPlaybackStats ? kr(
      V,
      () => e.onPlaybackStats,
      () => e.jitterBufferTargetMs
    ) : void 0;
  }, x = /* @__PURE__ */ new Map(), W = /* @__PURE__ */ new Set(), se = /* @__PURE__ */ new Set(), I = /* @__PURE__ */ new Map();
  let Ee = !1;
  const Fe = /* @__PURE__ */ new Map(), Et = (n, f, l) => {
    f.stop?.(), f.stop = Ir(n, l, (u) => K("Video playback fallback:", u));
  }, Ke = /* @__PURE__ */ new Set();
  let Me = null;
  const ht = (n) => {
    n.srcObject = Me, Me && xt(n, () => P("onSpeakerBlocked", e.onSpeakerBlocked));
  }, $t = () => {
    Fe.clear(), Me = null;
    for (const n of Ke) n.srcObject = null;
    for (const [n, f] of x)
      f.clear?.(), f.stop?.(), f.stop = void 0, n.srcObject = null;
  };
  let he = !1, ve = !1, Be = 0, y = null, pe = null;
  const pt = () => {
    !pe || pe !== y || pe.readyState === WebSocket.OPEN && pe.send(
      JSON.stringify({ type: "speakerAudio", sessionId: o, enabled: !(e.speakerMuted ?? !0) })
    );
  };
  let k = null, $ = null, xe = null, me, Ae, we, We, Ce, de = 0, $e = 0, re = !1, ue = null, Q = null, fe;
  const rt = new Pr();
  let Ne = null, qe = null, nt = !a && (e.microphoneEnabled ?? !1), it = !1, be = null, te = null, Ve = 0, mt = Promise.resolve(), Oe = null, Ye = !1, ne = /* @__PURE__ */ new Map(), ee = /* @__PURE__ */ new Map(), ce = /* @__PURE__ */ new Map(), ie = /* @__PURE__ */ new Map(), H = null, Ie = null, Ct = 0;
  const He = (n) => {
    if (n === null && Ie === null) return;
    Ie = n;
    const f = ++Ct;
    queueMicrotask(() => {
      f === Ct && P("onAxSnapshotChange", e.onAxSnapshotChange, n);
    });
  };
  let De = null, _e = /* @__PURE__ */ new Map();
  const qt = (n, f) => new Promise((l, u) => {
    if (a) {
      u(new Error("Device is watch-only"));
      return;
    }
    const M = y;
    if (!M || M.readyState !== WebSocket.OPEN) {
      u(new Error("Simulator disconnected"));
      return;
    }
    const m = Pt(), O = setTimeout(() => {
      _e.delete(m), u(new Error("Device control timed out"));
    }, 5e3);
    _e.set(m, { resolve: l, reject: u, timer: O }), M.send(JSON.stringify({ type: n, id: m, ...f }));
  }), ge = (n) => {
    De !== n && (De = n, p({ connection: n }), P("onConnectionStateChange", e.onConnectionStateChange, n));
  }, oe = (n) => {
    a || !$ || $.readyState !== "open" || ($.send(xe?.wrap(n) ?? n), H?.bumpActivity());
  }, Vt = () => {
    y && y.readyState === WebSocket.OPEN && y.send(
      JSON.stringify({
        type: "keepAlive",
        sessionId: o
      })
    );
  }, Ot = () => {
    me && window.clearInterval(me), me = window.setInterval(Vt, 1e4);
  }, Re = () => {
    me && (window.clearInterval(me), me = void 0);
  }, Je = () => {
    Ae && (window.clearTimeout(Ae), Ae = void 0);
  }, Ge = () => {
    we && (window.clearTimeout(we), we = void 0);
  }, ke = () => {
    We && (window.clearInterval(We), We = void 0);
  }, Ue = () => {
    Ce !== void 0 && (window.clearTimeout(Ce), Ce = void 0);
  }, Ht = () => {
    Ye || (Ye = !0, ke(), S(!0), ge("connected"));
  }, J = (n) => {
    for (const f of n.getTracks())
      try {
        f.stop();
      } catch (l) {
        K("track.stop() failed:", l);
      }
  }, Jt = () => {
    const n = Q;
    n && (Q = null, J(n));
  }, Dt = (n) => {
    const f = mt.then(n).catch((l) => {
      K("microphone operation failed:", l);
    });
    return mt = f, f;
  }, ot = () => nt || it, _t = (n) => {
    const f = `ui-mic-${Date.now()}-${Math.random().toString(36).substring(2, 9)}`;
    Oe = f, n.send(JSON.stringify({ type: "microphoneStart", id: f }));
  }, at = () => Dt(() => Gt()), Gt = async () => {
    const n = Ve, f = () => n === Ve && ot(), l = (h) => {
      P("onMicrophoneStateChange", e.onMicrophoneStateChange, {
        active: !1,
        error: h
      });
    };
    if (!f()) return;
    const u = y, M = be;
    if (!u || u.readyState !== WebSocket.OPEN || !M || te) return;
    if (!navigator.mediaDevices || typeof navigator.mediaDevices.getUserMedia != "function") {
      console.warn(
        "[RemoteControl] navigator.mediaDevices.getUserMedia unavailable. getUserMedia requires a secure context (https or http://localhost)."
      ), l("Microphone capture requires a secure context (https)");
      return;
    }
    let m = null;
    try {
      m = await navigator.mediaDevices.getUserMedia({ audio: !0, video: !1 });
    } catch (h) {
      console.warn("[RemoteControl] microphone getUserMedia denied/failed:", h);
    }
    if (!f()) {
      m && J(m);
      return;
    }
    if (!m) {
      l("Microphone permission denied or no device available");
      return;
    }
    const O = m.getAudioTracks()[0] ?? null;
    if (!O) {
      J(m), l("Captured stream has no audio track");
      return;
    }
    try {
      await M.replaceTrack(O);
    } catch (h) {
      K("replaceTrack(audioTrack) failed:", h), J(m), l("Failed to attach the microphone track to the connection");
      return;
    }
    if (!f()) {
      try {
        await M.replaceTrack(null);
      } catch (h) {
        K("replaceTrack(null) on stale mic attach failed:", h);
      }
      J(m);
      return;
    }
    te = m, O.onended = () => {
      te === m && je("microphone capture ended by the browser");
    }, _t(u), P("onMicrophoneStateChange", e.onMicrophoneStateChange, {
      active: !0,
      label: O.label || void 0
    });
  }, je = (n) => (++Ve, Oe = null, Dt(async () => {
    const f = be, l = te;
    if (te = null, f && l)
      try {
        await f.replaceTrack(null);
      } catch (M) {
        K("replaceTrack(null) on mic detach failed:", M);
      }
    l && J(l);
    const u = y;
    if (l && u && u.readyState === WebSocket.OPEN) {
      const M = `ui-mic-${Date.now()}-${Math.random().toString(36).substring(2, 9)}`;
      u.send(JSON.stringify({ type: "microphoneStop", id: M }));
    }
    (l || n) && P("onMicrophoneStateChange", e.onMicrophoneStateChange, {
      active: !1,
      ...n !== void 0 && { error: n }
    });
  })), gt = (n, f) => {
    let l;
    try {
      l = Wr(f), console.info(
        `[RemoteControl] camera capture: ${l.camera?.width}x${l.camera?.height} @ ${l.camera?.frameRate ?? "?"}fps` + (l.camera?.label ? ` — ${l.camera.label}` : "")
      );
    } catch (u) {
      K("getSettings() on outbound camera track failed:", u), l = {
        type: "cameraResult",
        granted: !0,
        camera: {
          label: f.label || void 0
        }
      };
    }
    n.send(JSON.stringify(l)), P("onCameraDemandChange", e.onCameraDemandChange, !0, !0, l.camera);
  }, jt = (n) => {
    if (!n) return;
    const f = n.indexOf("/"), u = (f >= 0 ? n.slice(f + 1) : n).toUpperCase();
    return u === "HEVC" ? "H265" : u;
  }, Xt = async () => {
    const n = ue, f = e.onCameraStats;
    if (!n || !f) return;
    let l;
    try {
      l = await n.getStats();
    } catch {
      return;
    }
    let u, M, m;
    if (l.forEach((F) => {
      F.type === "outbound-rtp" && F.kind === "video" ? u = F : F.type === "remote-inbound-rtp" && F.kind === "video" && (m = F);
    }), u?.codecId) {
      const F = l.get(u.codecId);
      F && (M = F.mimeType);
    }
    if (!u) return;
    const O = u.timestamp ?? Date.now(), h = qe;
    let U, b, G;
    if (h && O > h.timestamp) {
      const F = (O - h.timestamp) / 1e3;
      if (typeof u.framesEncoded == "number" && typeof h.framesEncoded == "number" && (U = Math.max(0, (u.framesEncoded - h.framesEncoded) / F)), typeof u.bytesSent == "number" && typeof h.bytesSent == "number" && (b = Math.max(0, (u.bytesSent - h.bytesSent) * 8 / F)), typeof u.packetsSent == "number" && typeof h.packetsSent == "number" && m && typeof m.packetsLost == "number" && typeof h.packetsLost == "number") {
        const Pe = u.packetsSent - h.packetsSent, v = m.packetsLost - h.packetsLost;
        Pe > 0 && (G = Math.max(0, Math.min(100, v / Pe * 100)));
      }
    }
    qe = {
      timestamp: O,
      framesEncoded: u.framesEncoded,
      bytesSent: u.bytesSent,
      packetsSent: u.packetsSent,
      packetsLost: m?.packetsLost
    };
    const N = {
      codec: jt(M),
      encoderImplementation: u.encoderImplementation,
      hardwareAccelerated: typeof u.powerEfficientEncoder == "boolean" ? u.powerEfficientEncoder : void 0,
      framesPerSecond: U,
      framesEncoded: u.framesEncoded,
      bitrateBps: b,
      width: u.frameWidth,
      height: u.frameHeight,
      qualityLimitationReason: u.qualityLimitationReason,
      rttMs: typeof m?.roundTripTime == "number" ? m.roundTripTime * 1e3 : void 0,
      packetsLostPct: G
    };
    P("onCameraStats", e.onCameraStats, N);
  }, yt = () => {
    Ne === null && (qe = null, Ne = setInterval(() => {
      Xt();
    }, 1e3));
  }, Xe = () => {
    Ne !== null && (clearInterval(Ne), Ne = null), qe = null, P("onCameraStats", e.onCameraStats, null);
  }, Qt = (n, f, l, u) => rt.enqueue(async ({ isCurrent: M }) => {
    const m = () => M() && u() && y === f && ue === l;
    if (!m()) return;
    if (!n.active) {
      const N = Q;
      try {
        await l.replaceTrack(null);
      } catch (F) {
        K("replaceTrack(null) on camera detach failed:", F);
      }
      if (Q === N && (Q = null, fe = void 0, N && J(N)), Xe(), !m()) return;
      P("onCameraDemandChange", e.onCameraDemandChange, !1);
      return;
    }
    P("onCameraDemandChange", e.onCameraDemandChange, !0);
    const O = Q, h = O?.getVideoTracks()[0], U = fe;
    if (h?.readyState === "live" && U && !Br(U, n)) {
      fe = n, gt(f, h), yt();
      return;
    }
    if (O) {
      try {
        await l.replaceTrack(null);
      } catch (N) {
        K("replaceTrack(null) before camera switch failed:", N);
      }
      if (Q === O && (Q = null, fe = void 0, J(O)), Xe(), !m()) return;
    }
    if (!navigator.mediaDevices || typeof navigator.mediaDevices.getUserMedia != "function") {
      if (console.warn(
        "[RemoteControl] navigator.mediaDevices.getUserMedia unavailable. getUserMedia requires a secure context (https or http://localhost). Replying cameraResult granted=false so limulator falls back to black frames."
      ), !m()) return;
      f.send(JSON.stringify({ type: "cameraResult", granted: !1 })), P("onCameraDemandChange", e.onCameraDemandChange, !0, !1);
      return;
    }
    let b = null;
    try {
      b = await navigator.mediaDevices.getUserMedia({
        video: Fr(n),
        audio: !1
      });
    } catch (N) {
      console.warn("[RemoteControl] getUserMedia denied/failed:", N);
    }
    if (!m()) {
      b && J(b);
      return;
    }
    if (!b) {
      f.send(JSON.stringify({ type: "cameraResult", granted: !1 })), P("onCameraDemandChange", e.onCameraDemandChange, !0, !1);
      return;
    }
    const G = b.getVideoTracks()[0] ?? null;
    if (!G) {
      if (J(b), !m()) return;
      f.send(JSON.stringify({ type: "cameraResult", granted: !1 })), P("onCameraDemandChange", e.onCameraDemandChange, !0, !1);
      return;
    }
    try {
      G.contentHint = "motion";
    } catch {
    }
    try {
      await l.replaceTrack(G);
    } catch (N) {
      if (K("replaceTrack(videoTrack) failed:", N), J(b), !m()) return;
      f.send(JSON.stringify({ type: "cameraResult", granted: !1 })), P("onCameraDemandChange", e.onCameraDemandChange, !0, !1);
      return;
    }
    if (!m()) {
      try {
        await l.replaceTrack(null);
      } catch (N) {
        K("replaceTrack(null) for stale camera attach failed:", N);
      }
      J(b);
      return;
    }
    try {
      const N = l.getParameters();
      (!N.encodings || N.encodings.length === 0) && (N.encodings = [{}]), N.encodings[0].maxBitrate = 8e6, N.encodings[0].maxFramerate = 30, N.degradationPreference = "maintain-framerate", await l.setParameters(N);
    } catch (N) {
      K("setParameters on outbound camera failed:", N);
    }
    if (!m()) {
      try {
        await l.replaceTrack(null);
      } catch (N) {
        K("replaceTrack(null) for stale camera finalize failed:", N);
      }
      J(b);
      return;
    }
    Q = b, fe = n, G.onended = () => {
      Q === b && rt.enqueueCurrent(async ({ isCurrent: N }) => {
        if (!(!N() || Q !== b || !u() || y !== f || ue !== l)) {
          try {
            await l.replaceTrack(null);
          } catch (F) {
            K("replaceTrack(null) after camera ended failed:", F);
          }
          !N() || Q !== b || !u() || y !== f || ue !== l || (Q = null, fe = void 0, J(b), Xe(), f.send(JSON.stringify({ type: "cameraResult", granted: !1 })), P("onCameraDemandChange", e.onCameraDemandChange, !0, !1));
        }
      }).catch((N) => K("camera ended cleanup failed:", N));
    }, m() && (gt(f, G), yt());
  }), ye = () => {
    for (const n of se) n();
    se.clear();
    for (const n of I.values()) clearTimeout(n);
    I.clear();
    for (const n of ee.values())
      n(new Error("Simulator disconnected"));
    for (const n of ie.values())
      n(new Error("Simulator disconnected"));
    ee.clear(), ne.clear(), ie.clear(), ce.clear(), B?.(), B = void 0, $t(), V = null;
    for (const n of _e.values())
      clearTimeout(n.timer), n.reject(new Error("Simulator disconnected"));
    _e.clear(), g(null), p({ controlReady: !1, videoReady: !1 }), Ge(), Ue(), ke(), H && (H.stop(), H = null), Ie !== null && He(null), rt.invalidate(), Xe(), Jt(), fe = void 0, ue = null, ++Ve, it = !1, Oe = null, te && (J(te), te = null, P("onMicrophoneStateChange", e.onMicrophoneStateChange, {
      active: !1
    })), be = null, pe = null, y && (y.onopen = null, y.onmessage = null, y.onerror = null, y.onclose = null, y.close(), y = null), xe?.close(), xe = null, k && (k.onconnectionstatechange = null, k.oniceconnectionstatechange = null, k.ontrack = null, k.onicecandidate = null, k.close(), k = null), $ && ($.onopen = null, $.onclose = null, $.onerror = null, $.close(), $ = null);
  }, Tt = () => {
    document.hidden ? Re() : Ot();
  }, Zt = async () => {
    if (e.transport) return e.transport.isTerminated?.() ?? !1;
    if (typeof navigator < "u" && navigator.onLine === !1)
      return !1;
    let n;
    try {
      const u = new URL(r);
      u.protocol = u.protocol === "wss:" ? "https:" : u.protocol === "ws:" ? "http:" : u.protocol, n = tt(u.toString(), d);
    } catch {
      return !1;
    }
    const f = new AbortController(), l = window.setTimeout(() => f.abort(), Gr);
    try {
      return (await fetch(n, { method: "GET", cache: "no-store", signal: f.signal })).status === 404;
    } catch {
      return !1;
    } finally {
      window.clearTimeout(l);
    }
  }, zt = () => {
    he || (he = !0, de += 1, Je(), Ge(), Ue(), ye(), D("Instance terminated"), Re(), ge("terminated"), P("onTerminated", e.onTerminated));
  }, er = () => {
    if (he || ve) return;
    ve = !0;
    const n = Be;
    Zt().catch(() => !1).then((f) => {
      n === Be && (ve = !1, f && zt());
    });
  }, Te = (n, f) => {
    if (he || f !== de)
      return;
    if (er(), re) {
      if (e.autoReconnect === !1) {
        D(`Connection failed after it was established: ${n}`), Re(), ge("failed"), ye();
        return;
      }
      D(`Reconnecting after established session dropped: ${n}`), re = !1, $e = -1;
    }
    Je();
    const l = $e + 1;
    if (l >= ft) {
      D(`Connection failed after ${ft} attempts: ${n}`), Re(), ge("failed"), ye();
      return;
    }
    D(`Retrying connection (${l + 1}/${ft})`), ge("reconnecting"), ye(), Ae = window.setTimeout(() => {
      Ae = void 0, f === de && St(l);
    }, Vr);
  }, St = async (n = 0) => {
    const { openUrl: f, axPollIntervalMs: l, axMaxBackoffMs: u, androidElementTreeOptions: M } = e;
    if (he) return;
    const m = de + 1;
    de = m, $e = n, re = !1, n === 0 && De !== "reconnecting" && ge("connecting"), Je(), Ge(), ke(), Ye = !1, S(!1), ye();
    const O = () => m === de;
    we = window.setTimeout(() => {
      we = void 0, !(!O() || re) && Te("Connection did not succeed within 15 seconds", m);
    }, Hr);
    try {
      const h = e.transport ? await e.transport.connect() : new WebSocket(tt(r, d));
      if (!O()) {
        h.close();
        return;
      }
      if (y = h, await new Promise((_, c) => {
        let Y = !1;
        const q = () => w(() => c(new Error("Connection stopped")));
        se.add(q);
        const T = window.setTimeout(
          () => w(() => c(new Error("WebSocket connection timeout"))),
          3e4
        ), w = (Z) => {
          Y || (Y = !0, se.delete(q), window.clearTimeout(T), Z());
        };
        h.onopen = () => {
          !O() || y !== h || w(_);
        }, h.onerror = (Z) => {
          !O() || y !== h || (D("WebSocket error: " + Z), w(() => c(new Error("WebSocket connection failed"))));
        }, h.onclose = () => {
          !O() || y !== h || (D("WebSocket closed"), w(() => c(new Error("WebSocket closed before connection was established"))));
        }, h.readyState === WebSocket.OPEN ? w(_) : h.readyState !== WebSocket.CONNECTING && w(() => c(new Error("WebSocket is closed")));
      }), !O() || y !== h)
        return;
      h.onerror = (_) => {
        !O() || y !== h || D("WebSocket error: " + _);
      }, h.onclose = () => {
        !O() || y !== h || D("WebSocket closed");
      };
      const U = new Promise((_, c) => {
        let Y = !1;
        const q = () => T(() => c(new Error("Connection stopped")));
        se.add(q);
        const T = (j) => {
          Y || (Y = !0, se.delete(q), window.clearTimeout(w), h.removeEventListener("message", Z), j());
        }, w = window.setTimeout(
          () => T(() => c(new Error("RTCConfiguration timeout"))),
          3e4
        ), Z = (j) => {
          if (!(!O() || y !== h))
            try {
              const X = JSON.parse(j.data);
              if (X.type === "signalingError" && X.requestType === "requestRtcConfiguration" && X.sessionId === o) {
                const ir = typeof X.error == "string" ? X.error : "Unable to load streaming configuration";
                T(() => c(new Error(ir)));
              } else X.type === "rtcConfiguration" && T(
                () => _({
                  rtcConfiguration: X.rtcConfiguration,
                  cameraSupported: X.cameraSupported === !0,
                  foldSupported: X.foldSupported === !0
                })
              );
            } catch (X) {
              console.error("Error handling RTC configuration:", X), T(() => c(X));
            }
        };
        h.addEventListener("message", Z), h.send(
          JSON.stringify({
            type: "requestRtcConfiguration",
            sessionId: o
          })
        );
      }), {
        rtcConfiguration: b,
        cameraSupported: G,
        foldSupported: N
      } = await U;
      if (!O() || y !== h)
        return;
      const F = i === "iphone-duo" || N, Pe = F && E === "ios";
      R(F);
      const v = new RTCPeerConnection({ ...b, iceTransportPolicy: "relay" });
      k = v;
      const At = { peer: v, displays: /* @__PURE__ */ new Map() };
      V = At, L(), v.addTransceiver("audio", { direction: "recvonly" });
      const rr = v.addTransceiver("video", { direction: "recvonly" }), nr = Pe ? v.addTransceiver("video", { direction: "recvonly" }) : null, wt = !a && (E === "ios" || G), st = wt ? v.addTransceiver("video", {
        direction: "sendonly"
      }) : null;
      if (ue = st?.sender ?? null, be = (wt ? v.addTransceiver("audio", {
        direction: "sendonly"
      }) : null)?.sender ?? null, RTCRtpReceiver.getCapabilities) {
        const _ = RTCRtpReceiver.getCapabilities("video");
        if (_ && _.codecs) {
          const Y = _.codecs.sort((q, T) => {
            const w = (Z) => {
              const j = Z.mimeType.toLowerCase();
              return j.includes("h265") || j.includes("hevc") ? 1 : j.includes("h264") || j.includes("avc") ? 2 : 3;
            };
            return w(q) - w(T);
          });
          rr.setCodecPreferences(Y), nr?.setCodecPreferences(Y), le("Set codec preferences:", Y.map((q) => q.mimeType).join(", "));
        }
      }
      if (st && RTCRtpSender.getCapabilities) {
        const _ = RTCRtpSender.getCapabilities("video");
        if (_ && _.codecs) {
          const c = /* @__PURE__ */ new Set(["42e01f", "42e028", "640c1f"]), Y = (T) => {
            const w = T.mimeType.toLowerCase(), j = (T.sdpFmtpLine || "").toLowerCase().match(/profile-level-id=([0-9a-f]{6})/), X = j ? j[1] : "";
            return w === "video/h265" || w === "video/hevc" ? 1 : w === "video/h264" && c.has(X) ? 2 : w === "video/h264" ? 3 : w === "video/vp9" ? 4 : w === "video/vp8" ? 5 : w === "video/rtx" || w === "video/red" || w === "video/ulpfec" ? 0 : 6;
          }, q = [..._.codecs].sort((T, w) => Y(T) - Y(w));
          try {
            st.setCodecPreferences(q), le(
              "Outbound camera codec preferences:",
              q.map((T) => `${T.mimeType}${T.sdpFmtpLine ? `[${T.sdpFmtpLine}]` : ""}`).join(", ")
            );
          } catch (T) {
            K("Failed to set outbound camera codec preferences:", T);
          }
        }
      }
      const ae = v.createDataChannel("control", {
        ordered: !0,
        negotiated: !0,
        id: 1
      });
      $ = ae;
      const ct = !a && !F && e.onTrace ? Ur(v, (_) => {
        O() && k === v && P("onTrace", e.onTrace, _);
      }) : null;
      if (xe = ct, ae.onopen = () => {
        if (!O() || $ !== ae || y !== h)
          return;
        re = !0, p({ controlReady: !a }), Ge(), D("Control channel opened"), F && h.send(JSON.stringify({ type: "getFoldState", id: "duo-capabilities" })), !H && !Ut(E) && (H = new br({
          platform: E,
          baseIntervalMs: l,
          maxBackoffMs: u,
          androidElementTreeOptions: M,
          send: (c) => {
            if (!y || y.readyState !== WebSocket.OPEN) return !1;
            try {
              return y.send(JSON.stringify(c)), !0;
            } catch {
              return !1;
            }
          },
          onSnapshot: He,
          onStatusChange: (c, Y) => {
            P("onAxStatusChange", e.onAxStatusChange, c, Y);
          }
        }), (e.inspectMode === !0 || e.inspectMode === "hover-only") && H.start());
        const _ = () => {
          !O() || Ye || $ !== ae || y !== h || h.readyState !== WebSocket.OPEN || h.send(JSON.stringify({ type: "requestFrame", sessionId: o }));
        };
        if (_(), ke(), We = window.setInterval(() => {
          if (!O() || Ye || $ !== ae || y !== h || h.readyState !== WebSocket.OPEN) {
            ke();
            return;
          }
          _();
        }, 250), !a && f) {
          try {
            const c = decodeURIComponent(f);
            D("Opening URL"), h.send(
              JSON.stringify({
                type: "openUrl",
                url: c,
                sessionId: o
              })
            );
          } catch (c) {
            console.error({ error: c }, "Error decoding URL, falling back to the original URL"), h.send(
              JSON.stringify({
                type: "openUrl",
                url: f,
                sessionId: o
              })
            );
          }
          H?.bumpActivity();
        }
      }, ae.onclose = () => {
        !O() || $ !== ae || (p({ controlReady: !1 }), D("Control channel closed"));
      }, ae.onerror = (_) => {
        !O() || $ !== ae || (console.error("Control channel error:", _), D("Control channel error: " + _));
      }, v.onconnectionstatechange = () => {
        !O() || k !== v || (D("Connection state: " + v.connectionState), v.connectionState === "failed" && re && Te("WebRTC connection entered failed state", m));
      }, v.oniceconnectionstatechange = () => {
        if (!O() || k !== v)
          return;
        const _ = v.iceConnectionState;
        if (D("ICE state: " + _), _ === "connected" || _ === "completed") {
          Ue(), ot() && !te && at();
          return;
        }
        if (_ === "failed") {
          Ue(), re && Te("ICE connection entered failed state", m);
          return;
        }
        _ === "disconnected" && re && e.autoReconnect !== !1 && Ce === void 0 && (Ce = window.setTimeout(() => {
          Ce = void 0, !(!O() || k !== v) && v.iceConnectionState === "disconnected" && Te("ICE stayed disconnected past grace period", m);
        }, Jr));
      }, v.ontrack = (_) => {
        if (!O() || k !== v)
          return;
        It(_.receiver, e.jitterBufferTargetMs);
        const c = _.track.id === "duo-inner" || _.streams.some((Y) => Y.id === "duo-inner");
        if (_.track.kind === "video" && At.displays.set(_.receiver, c ? "inner" : "primary"), D("Received remote track: " + _.track.kind), _.track.kind === "video") {
          const Y = c ? "inner" : "primary", q = F ? new MediaStream([_.track]) : _.streams[0] ?? new MediaStream([_.track]);
          Fe.set(Y, q);
          for (const [T, w] of x)
            w.display === Y && Et(T, w, q);
        }
        if (_.track.kind === "audio") {
          Me = new MediaStream([_.track]);
          for (const Y of Ke) ht(Y);
        }
      }, v.onicecandidate = (_) => {
        if (!(!O() || k !== v || y !== h))
          if (_.candidate && h.readyState === WebSocket.OPEN) {
            const c = {
              type: "candidate",
              candidate: _.candidate.candidate,
              sdpMid: _.candidate.sdpMid,
              sdpMLineIndex: _.candidate.sdpMLineIndex,
              sessionId: o
            };
            h.send(JSON.stringify(c)), D("Sent ICE candidate");
          } else
            D("ICE candidate gathering completed");
      }, h.onmessage = async (_) => {
        if (!O() || y !== h)
          return;
        let c;
        try {
          c = JSON.parse(_.data);
        } catch (Y) {
          K("Error parsing message:", Y);
          return;
        }
        if (!H?.handleMessage(c))
          switch (D("Received: " + c.type), c.type) {
            case "performActionsResult":
            case "foldStateResult":
            case "foldStateChanged": {
              if (!F) break;
              c.state ? (g(c.state), A(void 0)) : c.id === "duo-capabilities" && A(
                c.error || (E === "ios" ? "This instance does not support native iPhone Duo displays." : "This instance does not support fold control.")
              );
              const T = _e.get(c.id);
              T && (clearTimeout(T.timer), _e.delete(c.id), c.error ? T.reject(new Error(c.error)) : T.resolve());
              break;
            }
            case "signalingError": {
              if (c.requestType !== "offer" || c.sessionId !== o)
                break;
              const T = typeof c.error == "string" ? c.error : "Unable to establish the streaming connection";
              D("Error: " + T), Te(T, m);
              break;
            }
            case "answer":
              if (!k || k !== v) {
                D("No peer connection, skipping answer");
                break;
              }
              if (ct?.accept(c.latencyTraceVersion), await v.setRemoteDescription(
                new RTCSessionDescription({
                  type: "answer",
                  sdp: c.sdp
                })
              ), !O() || k !== v)
                return;
              D("Set remote description"), pe = h, (e.speakerMuted ?? !0) || pt();
              break;
            case "candidate":
              if (!k || k !== v) {
                D("No peer connection, skipping candidate");
                break;
              }
              if (await v.addIceCandidate(
                new RTCIceCandidate({
                  candidate: c.candidate,
                  sdpMid: c.sdpMid,
                  sdpMLineIndex: c.sdpMLineIndex
                })
              ), !O() || k !== v)
                return;
              D("Added ICE candidate");
              break;
            case "screenshot":
            case "screenshotResult": {
              if (typeof c.id != "string") {
                K("Received invalid screenshot success message:", c);
                break;
              }
              const T = jr(c);
              if (T) {
                const j = ee.get(c.id);
                if (typeof j != "function") {
                  K(`Received screenshot error for unknown or handled id: ${c.id}`);
                  break;
                }
                K(`Received screenshot error for id ${c.id}: ${T}`), j(new Error(T)), ne.delete(c.id), ee.delete(c.id), clearTimeout(I.get(c.id)), I.delete(c.id);
                break;
              }
              const w = Xr(c);
              if (!w) {
                K("Received screenshot message without image data:", c);
                break;
              }
              const Z = ne.get(c.id);
              if (typeof Z != "function") {
                K(`Received screenshot data for unknown or handled id: ${c.id}`);
                break;
              }
              le(`Received screenshot data for id ${c.id}`), Z(w), ne.delete(c.id), ee.delete(c.id), clearTimeout(I.get(c.id)), I.delete(c.id);
              break;
            }
            case "screenshotError":
              if (typeof c.id != "string" || typeof c.message != "string") {
                K("Received invalid screenshot error message:", c);
                break;
              }
              const Y = ee.get(c.id);
              if (typeof Y != "function") {
                K(`Received screenshot error for unknown or handled id: ${c.id}`);
                break;
              }
              K(`Received screenshot error for id ${c.id}: ${c.message}`), Y(new Error(c.message)), ne.delete(c.id), ee.delete(c.id), clearTimeout(I.get(c.id)), I.delete(c.id);
              break;
            case "cameraRequest": {
              const T = ue;
              if (!T)
                break;
              const w = Lr(c);
              if (!w) {
                K("Received invalid cameraRequest:", c);
                break;
              }
              console.info("[RemoteControl] cameraRequest received:", w.active, w.facingMode), await Qt(w, h, T, O);
              break;
            }
            case "microphoneRequest": {
              if (!be)
                break;
              const T = c.active === !0;
              if (it = T, console.info("[RemoteControl] microphoneRequest received, active=", T), !T) {
                nt || await je();
                break;
              }
              if (te) {
                _t(h);
                break;
              }
              await at();
              break;
            }
            case "microphoneStartResult": {
              if (Oe === null || c.id !== Oe)
                break;
              Oe = null, typeof c.error == "string" && (console.warn("[RemoteControl] microphoneStart rejected by host:", c.error), je(c.error));
              break;
            }
            case "terminateAppResult":
              if (typeof c.id != "string") {
                K("Received invalid terminateApp result message:", c);
                break;
              }
              if (typeof c.error == "string") {
                const T = ie.get(c.id);
                if (typeof T != "function") {
                  K(`Received terminateApp error for unknown or handled id: ${c.id}`);
                  break;
                }
                K(`Received terminateApp error for id ${c.id}: ${c.error}`), T(new Error(c.error)), ce.delete(c.id), ie.delete(c.id), clearTimeout(I.get(c.id)), I.delete(c.id);
                break;
              }
              const q = ce.get(c.id);
              if (typeof q != "function") {
                K(`Received terminateApp result for unknown or handled id: ${c.id}`);
                break;
              }
              le(`Received terminateApp success for id ${c.id}`), q(), ce.delete(c.id), ie.delete(c.id), clearTimeout(I.get(c.id)), I.delete(c.id);
              break;
            default:
              K(`Received unhandled message type: ${c.type}`, c);
              break;
          }
      }, k === v) {
        const _ = await v.createOffer({
          offerToReceiveVideo: !0,
          // This legacy option overrides transceiver directions: false would
          // turn the speaker's receive-only audio section inactive.
          offerToReceiveAudio: !0
        });
        if (!O() || k !== v || (await v.setLocalDescription(_), !O() || k !== v))
          return;
        O() && y === h && h.readyState === WebSocket.OPEN && h.send(
          JSON.stringify({
            type: "offer",
            ...Pe ? { displayStreams: !0 } : {},
            speakerAudio: !0,
            ...ct ? { latencyTraceVersion: 1 } : {},
            sdp: _.sdp,
            sessionId: o
          })
        ), D("Sent offer");
      }
    } catch (h) {
      if (!O() || h instanceof Error && h.message === "Connection stopped")
        return;
      const U = h instanceof Error ? h.message : String(h);
      D("Error: " + U), Te(U, m);
    }
  }, Kt = () => {
    if (Ee) throw new Error("Device stream is disposed");
    Be++, ve = !1, He(null), De !== "reconnecting" && (De = null), document.addEventListener("visibilitychange", Tt), document.hidden || Ot(), he = !1, St(0);
  }, Mt = () => {
    Be++, ve = !1, Re(), document.removeEventListener("visibilitychange", Tt), de += 1, $e = 0, re = !1, Je(), Ue(), ye(), De = null, p({ connection: "idle", videoReady: !1, controlReady: !1 }), D("Stopped");
  }, tr = (n) => {
    if (Ee) throw new Error("Device stream is disposed");
    if (Ke.has(n)) throw new Error("Audio element is already attached");
    Ke.add(n), Me && ht(n);
    let f = !1;
    const l = () => {
      f || (f = !0, W.delete(l), Ke.delete(n), $r(n), n.srcObject = null);
    };
    return W.add(l), l;
  }, vt = (n, f = "primary") => {
    if (Ee) throw new Error("Device stream is disposed");
    if (x.has(n)) throw new Error("Video element is already attached");
    const l = { display: f };
    x.set(n, l);
    const u = () => {
      f === "primary" && Fe.has(f) && Ht();
    };
    n.addEventListener("loadeddata", u);
    const M = Fe.get(f);
    M && Et(n, l, M);
    let m = !1;
    const O = () => {
      m || (m = !0, W.delete(O), n.removeEventListener("loadeddata", u), l.stop?.(), x.delete(n), n.srcObject = null);
    };
    return W.add(O), O;
  };
  return {
    start: Kt,
    stop: Mt,
    attachVideo: vt,
    attachAudio: tr,
    attachFrameSink: (n, f = "primary") => {
      const l = document.createElement("video");
      l.muted = !0, l.playsInline = !0, l.autoplay = !0;
      const u = vt(l, f);
      let M = !1, m = 0, O = 0;
      const h = () => {
        l.cancelVideoFrameCallback?.(m), cancelAnimationFrame(O);
      }, U = () => {
        M || !l.srcObject || (l.readyState >= 2 && l.videoWidth > 0 && P(
          "present",
          (...N) => n.present(...N),
          l,
          l.videoWidth,
          l.videoHeight,
          f
        ), !(M || !l.srcObject) && (l.requestVideoFrameCallback ? m = l.requestVideoFrameCallback(U) : O = requestAnimationFrame(U)));
      }, b = () => {
        h(), U();
      };
      x.get(l).clear = h, l.addEventListener("loadeddata", b);
      const G = () => {
        M || (M = !0, W.delete(G), h(), l.removeEventListener("loadeddata", b), u(), l.remove());
      };
      return W.delete(u), W.add(G), l.readyState >= 2 && b(), G;
    },
    dispose: () => {
      if (!Ee) {
        Ee = !0, Mt();
        for (const n of W) n();
        W.clear();
      }
    },
    getState: () => C,
    /** A new token applies to the next connection attempt and termination probe. */
    updateOptions: ({
      token: n,
      ...f
    }) => {
      if (Ee) throw new Error("Device stream is disposed");
      n !== void 0 && !e.transport && (d = n);
      const l = e;
      if (e = { ...e, ...f }, l.jitterBufferTargetMs !== e.jitterBufferTargetMs)
        for (const u of k?.getTransceivers() ?? [])
          (u.currentDirection === "recvonly" || u.currentDirection === "sendrecv") && It(u.receiver, e.jitterBufferTargetMs);
      !!l.onPlaybackStats != !!e.onPlaybackStats && L(), !!l.microphoneEnabled != !!e.microphoneEnabled && (nt = !a && (e.microphoneEnabled ?? !1), ot() ? at() : je()), (l.speakerMuted ?? !0) !== (e.speakerMuted ?? !0) && pt(), !!l.inspectMode != !!e.inspectMode && (e.inspectMode ? H?.start() : (H?.stop(), Ie !== null && He(null)));
    },
    sendControl: oe,
    sendTouch: (n, f, l, u, M, m = 0) => oe(
      sr(
        n === "begin" ? 0 : n === "end" ? 1 : 2,
        m,
        u,
        M,
        f,
        l,
        n === "end" ? 0 : 1
      )
    ),
    sendText: (n) => oe(cr(n)),
    sendDisplayTouch: (n, f, l, u) => oe(Er(n, f, l, u)),
    sendDuoControl: qt,
    pressButton: (n) => {
      const f = { home: 3, back: 4, recents: 187, power: 26 }[n];
      oe(lt(0, f, 0, 0)), oe(lt(1, f, 0, 0));
    },
    rotate: () => oe(new Uint8Array([11]).buffer),
    bumpActivity: () => H?.bumpActivity(),
    getAxStatus: () => H?.getStatus() ?? "idle",
    openUrl: (n) => {
      if (!a) {
        if (!y || y.readyState !== WebSocket.OPEN) {
          K("WebSocket not open, cannot send open_url command.");
          return;
        }
        try {
          const f = decodeURIComponent(n);
          D("Opening URL"), y.send(
            JSON.stringify({
              type: "openUrl",
              url: f,
              sessionId: o
            })
          );
        } catch (f) {
          K("Error decoding or sending URL :", { error: f, url: n }), y.send(
            JSON.stringify({
              type: "openUrl",
              url: n,
              sessionId: o
            })
          );
        }
        H?.bumpActivity();
      }
    },
    sendKeyEvent: (n) => {
      if (!$ || $.readyState !== "open") {
        K("Data channel not ready for imperative key command:", $?.readyState);
        return;
      }
      if (Ut(E)) {
        const m = Nt(n.code);
        if (m === void 0) {
          K(`Unknown event.code for imperative command: ${n.code}`);
          return;
        }
        const O = [
          [n.metaKey, "Meta"],
          [n.ctrlKey, "Control"],
          [n.altKey, "Alt"],
          [n.shiftKey, "Shift"]
        ].filter(([U, b]) => U && !n.code.startsWith(b)).map(([, U]) => Nt(`${U}Left`)), h = (U, b) => oe(lr(U, b));
        if (n.type === "keydown") {
          for (const U of O) h(Qe.DOWN, U);
          h(Qe.DOWN, m);
        } else {
          h(Qe.UP, m);
          for (const U of [...O].reverse()) h(Qe.UP, U);
        }
        return;
      }
      const f = or[n.code];
      if (!f) {
        K(`Unknown event.code for imperative command: ${n.code}`);
        return;
      }
      let l = s.META_NONE;
      n.shiftKey && (l |= s.META_SHIFT_ON), n.altKey && (l |= s.META_ALT_ON), n.ctrlKey && (l |= s.META_CTRL_ON), n.metaKey && (l |= s.META_META_ON);
      const u = n.type === "keydown" ? s.ACTION_DOWN : s.ACTION_UP;
      le(
        `Sending Imperative Key Command: code=${n.code}, keycode=${f}, action=${u}, meta=${l}`
      );
      const M = lt(
        u,
        f,
        0,
        // repeat count, typically 0 for single presses
        l
      );
      M && oe(M);
    },
    screenshot: (n) => new Promise((f, l) => {
      if (!y || y.readyState !== WebSocket.OPEN)
        return K("WebSocket not open, cannot send screenshot command."), l(new Error("WebSocket is not connected or connection is not open."));
      const u = `ui-ss-${Date.now()}-${Math.random().toString(36).substring(2, 9)}`, M = {
        type: n ? "screenshotDisplay" : "screenshot",
        ...n ? { display: n } : {},
        id: u
      };
      ne.set(u, f), ee.set(u, l), le("Sending screenshot request:", M);
      try {
        y.send(JSON.stringify(M));
      } catch (m) {
        K("Failed to send screenshot request immediately:", m), ne.delete(u), ee.delete(u), l(m);
        return;
      }
      I.set(
        u,
        setTimeout(() => {
          I.delete(u), ne.has(u) && (K(`Screenshot request timed out for id ${u}`), ee.get(u)?.(new Error("Screenshot request timed out")), ne.delete(u), ee.delete(u));
        }, 3e4)
      );
    }),
    terminateApp: (n) => a ? Promise.reject(new Error("Device is watch-only")) : new Promise((f, l) => {
      if (!y || y.readyState !== WebSocket.OPEN)
        return K("WebSocket not open, cannot send terminateApp command."), l(new Error("WebSocket is not connected or connection is not open."));
      const u = `ui-term-${Date.now()}-${Math.random().toString(36).substring(2, 9)}`, M = {
        type: "terminateApp",
        id: u,
        bundleId: n
      };
      ce.set(u, f), ie.set(u, l), le("Sending terminateApp request:", M);
      try {
        y.send(JSON.stringify(M));
      } catch (m) {
        K("Failed to send terminateApp request immediately:", m), ce.delete(u), ie.delete(u), l(m);
        return;
      }
      H?.bumpActivity(), I.set(
        u,
        setTimeout(() => {
          I.delete(u), ce.has(u) && (K(`terminateApp request timed out for id ${u}`), ie.get(u)?.(new Error("terminateApp request timed out")), ce.delete(u), ie.delete(u));
        }, 3e4)
      );
    }),
    reconnect: () => Kt(),
    refreshAxTree: async () => {
      const n = H;
      if (!n)
        throw new Error("Inspect mode is not active");
      return n.refresh();
    },
    getAxSnapshot: () => Ie
  };
}
const jr = (t) => typeof t.message == "string" ? t.message : typeof t.error == "string" ? t.error : null, Xr = (t) => typeof t.dataUri == "string" ? { dataUri: t.dataUri } : typeof t.base64 == "string" ? t.base64.startsWith("data:") ? { dataUri: t.base64 } : { dataUri: `data:${t.base64.startsWith("/9j/") ? "image/jpeg" : "image/png"};base64,${t.base64}` } : null, Lt = 1e3, Qr = 3e4, Zr = (t) => t.replace(/\/+$/, ""), Wt = (t) => {
  const e = new URL(t);
  return e.protocol = e.protocol === "http:" ? "ws:" : "wss:", e.toString();
}, zr = (t) => {
  const e = t.replace(/^com\.apple\.CoreSimulator\.SimDeviceType\./, "");
  return /^iPhone-SE/.test(e) ? { deviceModel: "iphone-se", framed: !0 } : /^iPhone-1[67]e$/.test(e) ? { deviceModel: "iphone-17e", framed: !0 } : /^iPhone-(14-Pro|15|15-Pro|16|16-Pro|17|17-Pro)$/.test(e) ? { framed: !0 } : { framed: !1 };
}, en = (t, e) => {
  const r = `${t}/simulators/${encodeURIComponent(e.udid)}`;
  return {
    ...e,
    url: Wt(`${r}/signaling`),
    apiUrl: r,
    ...zr(e.deviceType)
  };
}, Sn = (t) => {
  const e = Zr(t.apiUrl), r = tt(`${e}/simulators`, t.token);
  let i = !1, d, a, o = Lt;
  const E = (g) => {
    i || (S(), P("onError", t.onError, g));
  }, C = async () => {
    try {
      const g = await fetch(r, { cache: "no-store" });
      if (g.status === 404) return E(new Error("the macOS instance is gone"));
      if (g.status === 401 || g.status === 403)
        return E(new Error(`the instance refused the token: HTTP ${g.status}`));
    } catch {
    }
    i || (a = setTimeout(p, o), o = Math.min(o * 2, Qr));
  }, p = () => {
    if (i) return;
    const g = new WebSocket(tt(Wt(`${e}/signaling`), t.token));
    d = g, g.addEventListener("message", (A) => {
      if (typeof A.data != "string") return;
      let R;
      try {
        R = JSON.parse(A.data);
      } catch {
        return;
      }
      if (R.type !== "simulatorsChanged" || !Array.isArray(R.simulators)) return;
      o = Lt;
      const D = R.simulators.map(
        (V) => en(e, V)
      );
      P("onChange", t.onChange, D);
    }), g.addEventListener("close", (A) => {
      if (!(i || d !== g)) {
        if (d = void 0, A.code === 1008) return E(new Error("the instance refused the token"));
        C();
      }
    });
  }, S = () => {
    i = !0, a !== void 0 && clearTimeout(a), d?.close(), d = void 0;
  };
  return p(), S;
};
export {
  dt as A,
  $r as B,
  xt as C,
  un as D,
  lt as E,
  fn as F,
  le as G,
  mn as H,
  K as I,
  cr as J,
  s as K,
  on as L,
  Qe as M,
  Ut as N,
  ur as O,
  sr as P,
  or as Q,
  Ze as R,
  nn as S,
  z as T,
  Er as U,
  _n as a,
  gn as b,
  yn as c,
  yr as d,
  Tr as e,
  Dn as f,
  Or as g,
  dn as h,
  ln as i,
  On as j,
  Cn as k,
  En as l,
  cn as m,
  gr as n,
  dr as o,
  pn as p,
  hn as q,
  an as r,
  sn as s,
  Sr as t,
  Nt as u,
  qr as v,
  Sn as w,
  lr as x,
  P as y,
  Tn as z
};
