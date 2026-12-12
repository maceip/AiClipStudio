#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "${ROOT_DIR}"

if [[ ! -f "${ROOT_DIR}/debug.keystore" ]]; then
  echo "ERROR: Missing shared ${ROOT_DIR}/debug.keystore — refusing to sign with a mismatched ephemeral key." >&2
  exit 2
fi

# Load credentials from project root .env first (DO_ACCESS_KEY_ID + DO_ACCESS_KEY), then fall back to user env files.
load_do_env() {
  local env_candidate
  for env_candidate in "${ROOT_DIR}/.env" "${HOME}/trap/.env" "${HOME}/.env"; do
    if [[ -f "${env_candidate}" ]]; then
      while IFS='=' read -r k v; do
        k="${k// /}"
        [[ -z "${k}" || "${k}" == \#* ]] && continue
        v="${v%\"}" ; v="${v#\"}" ; v="${v%\'}" ; v="${v#\'}"
        case "${k}" in
          DO_ACCESS_KEY_ID) [[ -z "${DO_ACCESS_KEY_ID:-}" ]] && export DO_ACCESS_KEY_ID="${v}" ;;
          DO_ACCESS_KEY) [[ -z "${DO_ACCESS_KEY:-}" ]] && export DO_ACCESS_KEY="${v}" ;;
          DO_SPACES_WRITE_KEY_ID) [[ -z "${DO_SPACES_WRITE_KEY_ID:-}" ]] && export DO_SPACES_WRITE_KEY_ID="${v}" ;;
          DO_SPACES_ACCESS_KEY) [[ -z "${DO_SPACES_ACCESS_KEY:-}" ]] && export DO_SPACES_ACCESS_KEY="${v}" ;;
          DO_SPACES_SECRET_KEY) [[ -z "${DO_SPACES_SECRET_KEY:-}" ]] && export DO_SPACES_SECRET_KEY="${v}" ;;
        esac
      done < "${env_candidate}"
    fi
  done
}
load_do_env

if [[ -n "${DO_ACCESS_KEY_ID:-}" && -n "${DO_ACCESS_KEY:-}" ]]; then
  export DO_SPACES_ACCESS_KEY="${DO_ACCESS_KEY_ID}"
  export DO_SPACES_SECRET_KEY="${DO_ACCESS_KEY}"
elif [[ -n "${DO_SPACES_WRITE_KEY_ID:-}" && -z "${DO_SPACES_SECRET_KEY:-}" && -n "${DO_SPACES_ACCESS_KEY:-}" ]]; then
  export DO_SPACES_SECRET_KEY="${DO_SPACES_ACCESS_KEY}"
  export DO_SPACES_ACCESS_KEY="${DO_SPACES_WRITE_KEY_ID}"
fi

if [[ -z "${DO_SPACES_ACCESS_KEY:-}" || -z "${DO_SPACES_SECRET_KEY:-}" ]]; then
  echo "ERROR: Set DO_ACCESS_KEY_ID and DO_ACCESS_KEY in ${ROOT_DIR}/.env (or DO_SPACES_ACCESS_KEY / DO_SPACES_SECRET_KEY) before running." >&2
  exit 2
fi

SHORT_SHA="$(git rev-parse --short HEAD)"
SUBJECT="$(git log -1 --pretty=%s)"
PUBLISHED_AT="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
VERSION_NAME="1.0.0"

echo "Building arm64-v8a direct APK for commit ${SHORT_SHA}..."
./gradlew :app:assembleDebug -Pclipstudio.buildCommit="${SHORT_SHA}" --console=plain --max-workers=2

APK_PATH="${ROOT_DIR}/app/build/outputs/apk/debug/app-debug.apk"
if [[ ! -f "${APK_PATH}" ]]; then
  echo "ERROR: APK not found at ${APK_PATH}" >&2
  exit 1
fi

APK_SIZE="$(python3 -c 'import os,sys; print(os.path.getsize(sys.argv[1]))' "${APK_PATH}")"
APK_MB="$(awk "BEGIN {printf \"%.1f\", ${APK_SIZE}/(1024*1024)}")"
APK_SHA256="$(python3 -c 'import hashlib,sys; h=hashlib.sha256(); f=open(sys.argv[1],"rb"); [h.update(b) for b in iter(lambda: f.read(1048576), b"")]; print(h.hexdigest())' "${APK_PATH}")"

TMP_JSON="/tmp/aiclipstudio_latest.json"
TMP_HTML="/tmp/aiclipstudio_install.html"
cleanup() {
  rm -f "${TMP_JSON}" "${TMP_HTML}"
}
trap cleanup EXIT

export PUBLISH_SUBJECT="${SUBJECT}"
python3 - <<PY
import json, os
data = {
    "versionName": "${VERSION_NAME}",
    "versionCode": 1,
    "commitSha": "${SHORT_SHA}",
    "publishedAtIso": "${PUBLISHED_AT}",
    "title": "AiClipStudio Direct Build (${SHORT_SHA})",
    "notes": os.environ.get("PUBLISH_SUBJECT", ""),
    "assetName": "AiClipStudio-debug.apk",
    "downloadUrl": "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/app/AiClipStudio-debug.apk",
    "sizeBytes": int("${APK_SIZE}"),
    "sha256": "${APK_SHA256}",
}
with open("${TMP_JSON}", "w", encoding="utf-8") as fh:
    json.dump(data, fh, indent=2)
PY

python3 - <<PY
import html, os
subject = html.escape(os.environ.get("PUBLISH_SUBJECT", ""))
sha_short = "${APK_SHA256}"[:16]
doc = f"""<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>AiClipStudio Direct Install</title>
  <style>
    :root {{
      --bg: #0b0d0f;
      --surface: #14181d;
      --border: #262c34;
      --accent: #c4f82a;
      --text: #f3f6f8;
      --muted: #9aa6b2;
    }}
    * {{ box-sizing: border-box; }}
    body {{
      margin: 0;
      padding: 20px 16px 40px;
      background: var(--bg);
      color: var(--text);
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
      line-height: 1.5;
    }}
    .wrap {{ max-width: 520px; margin: 0 auto; }}
    .card {{
      background: var(--surface);
      border: 1px solid var(--border);
      border-radius: 18px;
      padding: 20px;
      margin-bottom: 16px;
    }}
    .pill {{
      display: inline-block;
      background: rgba(196, 248, 42, 0.14);
      color: var(--accent);
      border: 1px solid rgba(196, 248, 42, 0.35);
      border-radius: 999px;
      padding: 4px 10px;
      font-size: 12px;
      font-weight: 600;
    }}
    h1 {{ margin: 12px 0 6px; font-size: 24px; }}
    .muted {{ color: var(--muted); font-size: 14px; margin: 0 0 16px; }}
    .btn {{
      display: block;
      width: 100%;
      text-align: center;
      background: var(--accent);
      color: #0b0d0f;
      text-decoration: none;
      font-weight: 700;
      font-size: 16px;
      padding: 15px 18px;
      border-radius: 14px;
      margin-top: 10px;
    }}
    .meta {{
      font-size: 13px;
      color: var(--muted);
      margin-top: 14px;
      display: grid;
      gap: 4px;
    }}
    code {{ color: var(--text); font-family: ui-monospace, monospace; }}
    ol {{ margin: 8px 0 0; padding-left: 20px; font-size: 14px; color: var(--muted); }}
    li {{ margin-bottom: 8px; }}
    strong {{ color: var(--text); }}
  </style>
</head>
<body>
  <div class="wrap">
    <div class="card">
      <span class="pill">DIRECT ANDROID APK &middot; ARM64</span>
      <h1>AiClipStudio</h1>
      <p class="muted">Zero Drive. Zero Play Store. Zero 3.4 GB AAB uploads. Install straight to your phone.</p>
      <a class="btn" href="https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/app/AiClipStudio-debug.apk">
        Download &amp; Install AiClipStudio APK (${APK_MB} MB)
      </a>
      <div class="meta">
        <div>Commit: <code>${SHORT_SHA}</code> &mdash; {subject}</div>
        <div>Published: <code>${PUBLISHED_AT}</code></div>
        <div>SHA-256: <code>{sha_short}...</code></div>
      </div>
    </div>
    <div class="card">
      <strong>3-Step Phone Setup</strong>
      <ol>
        <li>Tap <strong>Download &amp; Install AiClipStudio APK</strong> above and approve browser install if prompted.</li>
        <li>Open <strong>Settings &rarr; On-Device Model Manager &rarr; Download All AI Models</strong> to pull Qwen3-0.6B, Ming-3.0 TTS, and all 6 Ditto .tflite models over HTTPS.</li>
        <li>For every future release, just open <strong>Settings &rarr; Direct App Updates &rarr; Check for Updates &rarr; Download &amp; Install</strong> inside the app.</li>
      </ol>
    </div>
  </div>
</body>
</html>
"""
with open("${TMP_HTML}", "w", encoding="utf-8") as fh:
    fh.write(doc)
PY

python3 scripts/upload_to_spaces.py \
  --file "${APK_PATH}" \
  --key "aiclipstudio/app/AiClipStudio-debug.apk" \
  --content-type "application/vnd.android.package-archive" \
  --cache-control "no-cache" \
  --acl "public-read"

python3 scripts/upload_to_spaces.py \
  --file "${TMP_JSON}" \
  --key "aiclipstudio/app/latest.json" \
  --content-type "application/json" \
  --cache-control "no-cache" \
  --acl "public-read"

python3 scripts/upload_to_spaces.py \
  --file "${TMP_HTML}" \
  --key "aiclipstudio/install.html" \
  --content-type "text/html; charset=utf-8" \
  --cache-control "no-cache" \
  --acl "public-read"

echo ""
echo "=== Smoke-testing public direct-install URLs ==="
curl -fsI "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/install.html" | grep -iE "^(http/|content-type:)"
curl -fsS "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/app/latest.json"
echo ""
curl -fsI "https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/app/AiClipStudio-debug.apk" | grep -iE "^(http/|content-type:|content-length:)"
echo ""
echo "Install Page: https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/install.html"
echo "Direct APK:   https://tensor.sfo3.digitaloceanspaces.com/aiclipstudio/app/AiClipStudio-debug.apk"
