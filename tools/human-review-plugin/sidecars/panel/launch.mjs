// Official Antigravity Sidecar Launcher for Human Review Panel (Node stdlib only).
// Automatically spawned and supervised by Antigravity with ANTIGRAVITY_SIDECAR_WEB_PORT.

import { spawn } from "node:child_process";
import { randomUUID } from "node:crypto";
import { existsSync, readFileSync } from "node:fs";
import { createServer } from "node:http";
import { homedir } from "node:os";
import { join } from "node:path";

const WEB_PORT_ENV_VAR = "ANTIGRAVITY_SIDECAR_WEB_PORT";
const REPO_ROOT = process.env.HUMAN_REVIEW_ENGINE_ROOT || join(homedir(), "AiClipStudio");
const VENV_PYTHON = join(REPO_ROOT, ".venv-review", "bin", "python");
const SERVER_SCRIPT = join(REPO_ROOT, "tools", "journey-review", "server.py");

let child = null;
let pageServer = null;
let stopping = false;

for (const signal of ["SIGINT", "SIGTERM", "SIGHUP"]) {
  process.on(signal, () => {
    stopping = true;
    if (child) {
      child.kill(signal);
    } else {
      process.exit(0);
    }
  });
}

function loadOptionalEnvFile(filePath, targetEnv) {
  if (!existsSync(filePath)) return;
  try {
    const lines = readFileSync(filePath, "utf8").split(/\r?\n/);
    for (const raw of lines) {
      const line = raw.trim();
      if (!line || line.startsWith("#") || !line.includes("=")) continue;
      const eq = line.indexOf("=");
      const key = line.slice(0, eq).trim();
      const val = line.slice(eq + 1).trim().replace(/^['"]|['"]$/g, "");
      if (key && !(key in targetEnv)) {
        targetEnv[key] = val;
      }
    }
  } catch {}
}

function runPythonServer(port) {
  return new Promise((resolve) => {
    if (!existsSync(VENV_PYTHON) || !existsSync(SERVER_SCRIPT)) {
      resolve({
        exitCode: -1,
        output: `Missing runtime at ${VENV_PYTHON} or ${SERVER_SCRIPT}`,
      });
      return;
    }
    const env = { ...process.env, PORT: String(port), ANTIGRAVITY_SIDECAR_WEB_PORT: String(port) };
    loadOptionalEnvFile(join(homedir(), "trap", ".env"), env);
    loadOptionalEnvFile(join(REPO_ROOT, ".env"), env);

    let output = "";
    const keep = (chunk) => {
      output = (output + chunk.toString()).slice(-4000);
    };

    const proc = spawn(VENV_PYTHON, [SERVER_SCRIPT, "--port", String(port), "--sidecar"], {
      cwd: REPO_ROOT,
      env,
      stdio: ["ignore", "pipe", "pipe"],
    });
    child = proc;
    proc.stdout.on("data", (c) => { process.stdout.write(c); keep(c); });
    proc.stderr.on("data", (c) => { process.stderr.write(c); keep(c); });
    proc.on("error", (err) => {
      child = null;
      resolve({ exitCode: -1, output: `${output}\n${err.message}` });
    });
    proc.on("close", (code, signal) => {
      child = null;
      resolve({ exitCode: code ?? -1, signal, output });
    });
  });
}

function escapeHtml(s) {
  return String(s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);
}

function showRetryPage(port, details) {
  const marker = `<meta name="hrp-launcher" content="${randomUUID()}">`;
  const html = `<!doctype html><html><head><meta charset="utf-8">${marker}<script src="/preload.js"></script>
<style>body{margin:0;padding:20px;background:var(--background,#0b0d0f);color:var(--foreground,#eef2f5);font:13px/1.5 system-ui,sans-serif}
pre{padding:10px;border-radius:8px;background:rgba(127,127,127,0.15);overflow:auto;max-height:240px;white-space:pre-wrap}
button{font:inherit;font-weight:600;padding:6px 16px;border-radius:999px;border:none;background:var(--primary,#c4f82a);color:var(--primary-foreground,#101800);cursor:pointer}</style></head>
<body><h3>Human Review Panel paused</h3><pre>${escapeHtml(details.output || "Exited unexpectedly")}</pre>
<button id="retryBtn">Retry</button>
<script>
document.getElementById("retryBtn").onclick = async (e) => {
  e.target.disabled = true;
  try { await fetch("__launcher/retry", { method: "POST" }); } catch {}
  const poll = async () => {
    try {
      const r = await fetch(location.href, { cache: "no-store" });
      if (r.ok && !(await r.text()).includes(${JSON.stringify(marker)})) { location.reload(); return; }
    } catch {}
    setTimeout(poll, 500);
  };
  setTimeout(poll, 500);
};
</script></body></html>`;

  return new Promise((resolve) => {
    pageServer = createServer((req, res) => {
      if (req.method === "POST" && req.url && req.url.endsWith("__launcher/retry")) {
        res.writeHead(204).end();
        pageServer.close(() => resolve());
        pageServer.closeAllConnections?.();
        pageServer = null;
        return;
      }
      res.writeHead(200, { "Content-Type": "text/html; charset=utf-8", "Cache-Control": "no-store" }).end(html);
    });
    pageServer.on("error", () => process.exit(1));
    pageServer.listen(port, "127.0.0.1");
  });
}

async function main() {
  const port = Number(process.env[WEB_PORT_ENV_VAR] || process.env.PORT || 8787);
  for (;;) {
    const res = await runPythonServer(port);
    if (stopping) {
      process.exit(0);
    }
    if (res.signal || res.exitCode === 0) {
      continue;
    }
    await showRetryPage(port, res);
  }
}

main();
