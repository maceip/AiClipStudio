#!/usr/bin/env python3
"""
Pure-stdlib S3 SigV4 single-PUT & Multipart Uploader for DigitalOcean Spaces.
Reads credentials from environment variables (`DO_SPACES_ACCESS_KEY`, `DO_SPACES_SECRET_KEY`)
or an external `--env-file` outside the repository. Never embeds or prints secrets.
"""

from __future__ import annotations

import argparse
import datetime
import hashlib
import hmac
import http.client
import os
import sys
import urllib.parse
import xml.etree.ElementTree as ET


def load_env_file(path: str) -> None:
    if not path or not os.path.isfile(path):
        return
    with open(path, "r", encoding="utf-8") as fh:
        for raw in fh:
            line = raw.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            key, val = line.split("=", 1)
            key = key.strip()
            val = val.strip().strip('"').strip("'")
            if key and key not in os.environ:
                os.environ[key] = val


def _sign(key: bytes, msg: str) -> bytes:
    return hmac.new(key, msg.encode("utf-8"), hashlib.sha256).digest()


def _sigv4_headers(
    method: str,
    host: str,
    region: str,
    object_key: str,
    query_params: list[tuple[str, str]],
    extra_headers: dict[str, str],
    payload_sha256: str,
    access_key: str,
    secret_key: str,
) -> dict[str, str]:
    now = datetime.datetime.now(datetime.timezone.utc)
    amz_date = now.strftime("%Y%m%dT%H%M%SZ")
    date_stamp = now.strftime("%Y%m%d")

    canonical_uri = "/" + urllib.parse.quote(object_key.lstrip("/"), safe="/~_-.")
    sorted_qs = sorted(query_params, key=lambda kv: (kv[0], kv[1]))
    canonical_qs = "&".join(
        f"{urllib.parse.quote(k, safe='~_.')}={urllib.parse.quote(v, safe='~_.')}"
        for k, v in sorted_qs
    )

    headers_lower: dict[str, str] = {
        "host": host,
        "x-amz-content-sha256": payload_sha256,
        "x-amz-date": amz_date,
    }
    for k, v in extra_headers.items():
        if v is not None:
            headers_lower[k.lower()] = str(v).strip()

    signed_keys = sorted(headers_lower.keys())
    canonical_headers = "".join(f"{k}:{headers_lower[k]}\n" for k in signed_keys)
    signed_headers = ";".join(signed_keys)

    canonical_req = (
        f"{method}\n"
        f"{canonical_uri}\n"
        f"{canonical_qs}\n"
        f"{canonical_headers}\n"
        f"{signed_headers}\n"
        f"{payload_sha256}"
    )

    scope = f"{date_stamp}/{region}/s3/aws4_request"
    string_to_sign = (
        f"AWS4-HMAC-SHA256\n"
        f"{amz_date}\n"
        f"{scope}\n"
        f"{hashlib.sha256(canonical_req.encode('utf-8')).hexdigest()}"
    )

    k_date = _sign(("AWS4" + secret_key).encode("utf-8"), date_stamp)
    k_region = _sign(k_date, region)
    k_service = _sign(k_region, "s3")
    k_signing = _sign(k_service, "aws4_request")
    signature = hmac.new(k_signing, string_to_sign.encode("utf-8"), hashlib.sha256).hexdigest()

    out = dict(extra_headers)
    out["Host"] = host
    out["x-amz-date"] = amz_date
    out["x-amz-content-sha256"] = payload_sha256
    out["Authorization"] = (
        f"AWS4-HMAC-SHA256 Credential={access_key}/{scope}, "
        f"SignedHeaders={signed_headers}, Signature={signature}"
    )
    return out


def _request(
    method: str,
    host: str,
    region: str,
    object_key: str,
    query_params: list[tuple[str, str]],
    extra_headers: dict[str, str],
    body: bytes,
    access_key: str,
    secret_key: str,
) -> tuple[int, dict[str, str], bytes]:
    payload_sha256 = hashlib.sha256(body).hexdigest()
    headers = _sigv4_headers(
        method=method,
        host=host,
        region=region,
        object_key=object_key,
        query_params=query_params,
        extra_headers=extra_headers,
        payload_sha256=payload_sha256,
        access_key=access_key,
        secret_key=secret_key,
    )
    headers["Content-Length"] = str(len(body))

    path = "/" + urllib.parse.quote(object_key.lstrip("/"), safe="/~_-.")
    if query_params:
        qs = "&".join(
            f"{urllib.parse.quote(k, safe='~_.')}={urllib.parse.quote(v, safe='~_.')}"
            for k, v in sorted(query_params, key=lambda kv: (kv[0], kv[1]))
        )
        path = f"{path}?{qs}"

    conn = http.client.HTTPSConnection(host, timeout=180)
    try:
        conn.request(method, path, body=body, headers=headers)
        resp = conn.getresponse()
        resp_body = resp.read()
        resp_headers = {k.lower(): v for k, v in resp.getheaders()}
        return resp.status, resp_headers, resp_body
    finally:
        conn.close()


def _fail_if_error(status: int, body: bytes, action: str) -> None:
    if 200 <= status < 300:
        return
    snippet = body.decode("utf-8", errors="replace")[:800]
    raise RuntimeError(f"{action} failed with HTTP {status}: {snippet}")


def upload_file(
    file_path: str,
    bucket: str,
    region: str,
    endpoint: str,
    key: str,
    content_type: str,
    cache_control: str | None,
    acl: str,
    part_size_mb: int,
    access_key: str,
    secret_key: str,
) -> str:
    host = f"{bucket}.{endpoint}"
    object_key = key.lstrip("/")
    file_size = os.path.getsize(file_path)
    part_size = max(5, part_size_mb) * 1024 * 1024

    base_meta_headers: dict[str, str] = {
        "Content-Type": content_type,
        "x-amz-acl": acl,
    }
    if cache_control:
        base_meta_headers["Cache-Control"] = cache_control

    if file_size <= part_size:
        with open(file_path, "rb") as fh:
            data = fh.read()
        print(f"[Spaces] Single PUT {os.path.basename(file_path)} ({file_size} bytes) -> s3://{bucket}/{object_key}")
        status, _, resp_body = _request(
            method="PUT",
            host=host,
            region=region,
            object_key=object_key,
            query_params=[],
            extra_headers=base_meta_headers,
            body=data,
            access_key=access_key,
            secret_key=secret_key,
        )
        _fail_if_error(status, resp_body, f"PUT {object_key}")
    else:
        print(
            f"[Spaces] Multipart upload {os.path.basename(file_path)} "
            f"({file_size / (1024 * 1024):.1f} MB, {part_size_mb} MB parts) -> s3://{bucket}/{object_key}"
        )
        status, _, init_body = _request(
            method="POST",
            host=host,
            region=region,
            object_key=object_key,
            query_params=[("uploads", "")],
            extra_headers=base_meta_headers,
            body=b"",
            access_key=access_key,
            secret_key=secret_key,
        )
        _fail_if_error(status, init_body, f"InitiateMultipartUpload {object_key}")
        root = ET.fromstring(init_body.decode("utf-8"))
        upload_id = None
        for elem in root.iter():
            if elem.tag.endswith("UploadId") and elem.text:
                upload_id = elem.text.strip()
                break
        if not upload_id:
            raise RuntimeError(f"Could not parse UploadId for {object_key}")

        parts: list[tuple[int, str]] = []
        uploaded_bytes = 0
        try:
            with open(file_path, "rb") as fh:
                part_num = 1
                while True:
                    chunk = fh.read(part_size)
                    if not chunk:
                        break
                    p_status, p_headers, p_body = _request(
                        method="PUT",
                        host=host,
                        region=region,
                        object_key=object_key,
                        query_params=[("partNumber", str(part_num)), ("uploadId", upload_id)],
                        extra_headers={},
                        body=chunk,
                        access_key=access_key,
                        secret_key=secret_key,
                    )
                    _fail_if_error(p_status, p_body, f"UploadPart {part_num} of {object_key}")
                    etag = p_headers.get("etag", "").strip()
                    if not etag:
                        raise RuntimeError(f"Missing ETag for part {part_num} of {object_key}")
                    if not etag.startswith('"'):
                        etag = f'"{etag}"'
                    parts.append((part_num, etag))
                    uploaded_bytes += len(chunk)
                    pct = int(uploaded_bytes * 100 / max(1, file_size))
                    print(f"  part {part_num}: {uploaded_bytes / (1024 * 1024):.1f} MB ({pct}%)")
                    part_num += 1

            xml_parts = "".join(
                f"<Part><PartNumber>{num}</PartNumber><ETag>{etag}</ETag></Part>"
                for num, etag in parts
            )
            complete_xml = f"<CompleteMultipartUpload>{xml_parts}</CompleteMultipartUpload>".encode("utf-8")
            c_status, _, c_body = _request(
                method="POST",
                host=host,
                region=region,
                object_key=object_key,
                query_params=[("uploadId", upload_id)],
                extra_headers={"Content-Type": "application/xml"},
                body=complete_xml,
                access_key=access_key,
                secret_key=secret_key,
            )
            _fail_if_error(c_status, c_body, f"CompleteMultipartUpload {object_key}")
        except Exception:
            try:
                _request(
                    method="DELETE",
                    host=host,
                    region=region,
                    object_key=object_key,
                    query_params=[("uploadId", upload_id)],
                    extra_headers={},
                    body=b"",
                    access_key=access_key,
                    secret_key=secret_key,
                )
            except Exception:
                pass
            raise

    public_url = f"https://{host}/{urllib.parse.quote(object_key, safe='/~_-.')}"
    print(f"[Spaces] OK -> {public_url}")
    return public_url


def main() -> int:
    parser = argparse.ArgumentParser(description="Upload file to DigitalOcean Spaces using AWS SigV4")
    parser.add_argument("--env-file", default="", help="Optional env file outside git with DO_SPACES_* keys")
    parser.add_argument("--bucket", default="tensor")
    parser.add_argument("--region", default="sfo3")
    parser.add_argument("--endpoint", default="sfo3.digitaloceanspaces.com")
    parser.add_argument("--key", required=True)
    parser.add_argument("--file", required=True)
    parser.add_argument("--content-type", default="application/octet-stream")
    parser.add_argument("--cache-control", default="")
    parser.add_argument("--acl", default="public-read")
    parser.add_argument("--part-size-mb", type=int, default=32)
    args = parser.parse_args()

    if args.env_file:
        load_env_file(args.env_file)
    else:
        repo_env = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".env"))
        if os.path.isfile(repo_env):
            load_env_file(repo_env)

    access_key = (
        os.environ.get("DO_ACCESS_KEY_ID", "").strip()
        or os.environ.get("DO_SPACES_WRITE_KEY_ID", "").strip()
        or os.environ.get("DO_SPACES_ACCESS_KEY", "").strip()
    )
    secret_key = (
        os.environ.get("DO_ACCESS_KEY", "").strip()
        or os.environ.get("DO_SPACES_SECRET_KEY", "").strip()
        or (
            os.environ.get("DO_SPACES_ACCESS_KEY", "").strip()
            if os.environ.get("DO_SPACES_WRITE_KEY_ID", "").strip()
            else ""
        )
    )
    if not access_key or not secret_key:
        print(
            "ERROR: Missing DigitalOcean Spaces credentials "
            "(set DO_ACCESS_KEY_ID + DO_ACCESS_KEY in .env, or DO_SPACES_ACCESS_KEY + DO_SPACES_SECRET_KEY)",
            file=sys.stderr,
        )
        return 2

    if not os.path.isfile(args.file):
        print(f"ERROR: File not found: {args.file}", file=sys.stderr)
        return 2

    upload_file(
        file_path=args.file,
        bucket=args.bucket,
        region=args.region,
        endpoint=args.endpoint,
        key=args.key,
        content_type=args.content_type,
        cache_control=args.cache_control or None,
        acl=args.acl,
        part_size_mb=args.part_size_mb,
        access_key=access_key,
        secret_key=secret_key,
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
