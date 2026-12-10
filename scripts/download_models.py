#!/usr/bin/env python3
"""Targeted, SHA-256-verified, HTTP-Range-resumable model downloader for AiClipStudio.

Downloads ONLY the curated models declared in tools/model-pipeline/models-manifest.json
into artifacts/models/<group>/ from public Hugging Face LFS (or optional S3/issuer mirrors).
"""

from __future__ import annotations

import argparse
from concurrent.futures import ThreadPoolExecutor, as_completed
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import sys
import urllib.error
import urllib.request


DEFAULT_MANIFEST = Path(__file__).resolve().parent.parent / "tools" / "model-pipeline" / "models-manifest.json"
DEFAULT_DEST = Path(__file__).resolve().parent.parent / "artifacts" / "models"


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as fh:
        while True:
            chunk = fh.read(1024 * 1024)
            if not chunk:
                break
            h.update(chunk)
    return h.hexdigest()


def verify_entry(dest_root: Path, group_id: str, entry: dict) -> tuple[bool, str]:
    target = dest_root / group_id / entry["localRelPath"]
    expected_size = int(entry["sizeBytes"])
    expected_sha = entry["sha256"].strip().lower()
    if not target.is_file():
        return False, f"missing: {target}"
    got_size = target.stat().st_size
    if got_size != expected_size:
        return False, f"size mismatch {target.name}: want {expected_size}, got {got_size}"
    got_sha = sha256_file(target)
    if expected_sha and got_sha != expected_sha:
        return False, f"sha256 mismatch {target.name}: want {expected_sha[:16]}…, got {got_sha[:16]}…"
    return True, f"ok ({got_size:,} B · sha256:{got_sha[:12]}…)"


def download_with_resume(url: str, dest: Path, expected_size: int, expected_sha: str) -> str:
    dest.parent.mkdir(parents=True, exist_ok=True)
    part = dest.with_name(dest.name + ".part")

    # Fast-path: already downloaded & verified
    if dest.is_file() and dest.stat().st_size == expected_size:
        got_sha = sha256_file(dest)
        if not expected_sha or got_sha == expected_sha:
            return f"cached ({expected_size:,} B)"
        dest.unlink()

    existing = part.stat().st_size if part.is_file() else 0
    if existing > expected_size:
        part.unlink()
        existing = 0

    for attempt in range(4):
        try:
            existing = part.stat().st_size if part.is_file() else 0
            if existing == expected_size and expected_size > 0:
                break
            req = urllib.request.Request(url, headers={"User-Agent": "AiClipStudio-Downloader/1.0"})
            if existing > 0:
                req.add_header("Range", f"bytes={existing}-")
            with urllib.request.urlopen(req, timeout=60) as resp:
                status = getattr(resp, "status", 200)
                is_resume = status == 206 and existing > 0
                mode = "ab" if is_resume else "wb"
                with part.open(mode) as out:
                    while True:
                        buf = resp.read(1024 * 1024)
                        if not buf:
                            break
                        out.write(buf)
            break
        except (urllib.error.URLError, TimeoutError, OSError) as exc:
            if attempt == 3:
                raise RuntimeError(f"Failed downloading {url}: {exc}") from exc

    got_size = part.stat().st_size
    if got_size != expected_size:
        raise RuntimeError(f"Size mismatch for {dest.name}: expected {expected_size}, got {got_size}")
    got_sha = sha256_file(part)
    if expected_sha and got_sha != expected_sha.lower():
        part.unlink(missing_ok=True)
        raise RuntimeError(f"SHA-256 mismatch for {dest.name}: expected {expected_sha}, got {got_sha}")

    if dest.exists():
        dest.unlink()
    shutil.move(str(part), str(dest))
    return f"downloaded ({got_size:,} B · sha256:{got_sha[:12]}…)"


def select_entries(manifest: dict, only_groups: set[str], include_optional: bool) -> list[tuple[str, dict]]:
    selected: list[tuple[str, dict]] = []
    for group in manifest["groups"]:
        gid = group["id"]
        if only_groups and gid not in only_groups:
            continue
        for f in group["files"]:
            if not include_optional and not f.get("downloadByDefault", True):
                continue
            selected.append((gid, f))
    return selected


def push_to_adb(serial: str | None, dest_root: Path, selected: list[tuple[str, dict]]) -> None:
    adb_base = ["adb"] + (["-s", serial] if serial else [])
    remote_root = "/data/local/tmp/clipstudio/models"
    subprocess.run(adb_base + ["shell", f"mkdir -p {remote_root}"], check=True)
    for gid, f in selected:
        if not f["localRelPath"].endswith((".litertlm", ".tflite", ".bin", ".json", ".txt")):
            continue
        local = dest_root / gid / f["localRelPath"]
        if not local.is_file():
            continue
        remote = f"{remote_root}/{gid}/{f['localRelPath']}"
        remote_dir = str(Path(remote).parent)
        subprocess.run(adb_base + ["shell", f"mkdir -p '{remote_dir}'"], check=True)
        print(f"[adb push] {local.name} -> {remote}")
        subprocess.run(adb_base + ["push", str(local), remote], check=True)


def main() -> int:
    parser = argparse.ArgumentParser(description="Download & verify AiClipStudio curated models")
    parser.add_argument("--manifest", type=Path, default=DEFAULT_MANIFEST)
    parser.add_argument("--dest", type=Path, default=DEFAULT_DEST)
    parser.add_argument("--only", default="", help="Comma-separated group IDs (e.g. text-llm,audio-tts-ming)")
    parser.add_argument("--include-optional", action="store_true")
    parser.add_argument("--verify-only", action="store_true")
    parser.add_argument("--concurrency", type=int, default=4)
    parser.add_argument("--push-adb", nargs="?", const="", default=None, help="Push LiteRT runtime files via adb")
    args = parser.parse_args()

    manifest = json.loads(args.manifest.read_text())
    only_groups = {g.strip() for g in args.only.split(",") if g.strip()}
    entries = select_entries(manifest, only_groups, args.include_optional)
    if not entries:
        print("No model entries matched selection.", file=sys.stderr)
        return 2

    total_bytes = sum(int(f["sizeBytes"]) for _, f in entries)
    print(f"Selected {len(entries)} files ({total_bytes / (1024**3):.2f} GiB) -> {args.dest}")

    if args.verify_only:
        failures = 0
        for gid, f in entries:
            ok, msg = verify_entry(args.dest, gid, f)
            status = "PASS" if ok else "FAIL"
            print(f"  [{status}] {gid}/{f['localRelPath']}: {msg}")
            if not ok:
                failures += 1
        print(f"Verification summary: {len(entries) - failures}/{len(entries)} valid")
        return 1 if failures else 0

    errors = []
    with ThreadPoolExecutor(max_workers=max(1, args.concurrency)) as pool:
        futs = {
            pool.submit(
                download_with_resume,
                f["url"],
                args.dest / gid / f["localRelPath"],
                int(f["sizeBytes"]),
                f["sha256"],
            ): (gid, f)
            for gid, f in entries
        }
        for fut in as_completed(futs):
            gid, f = futs[fut]
            try:
                msg = fut.result()
                print(f"  [OK] {gid}/{f['localRelPath']} — {msg}")
            except Exception as exc:
                print(f"  [ERR] {gid}/{f['localRelPath']} — {exc}", file=sys.stderr)
                errors.append((gid, f["localRelPath"], str(exc)))

    if errors:
        print(f"Completed with {len(errors)} error(s).", file=sys.stderr)
        return 1

    if args.push_adb is not None:
        serial = args.push_adb.strip() or None
        push_to_adb(serial, args.dest, entries)

    return 0


if __name__ == "__main__":
    sys.exit(main())
