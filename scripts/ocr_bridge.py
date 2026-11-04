"""Pull-based HTTPS bridge from Terre to the GPU's Screening OCR runtime."""

import argparse
from contextlib import closing
import hashlib
import hmac
import http.client
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import re
import secrets
import sqlite3
import ssl
import sys
import tempfile
import time
from urllib.parse import urlsplit

PDF_LIMIT = 30 * 1024 * 1024
RESULT_LIMIT = 1024 * 1024
LEASE_SECONDS = 300
FULL_PAGE = [0, 0, 1, 1]
JOB_ID = r"[0-9a-f]{32}"
TRANSPORT_ERRORS = (OSError, http.client.HTTPException)


def json_bytes(value):
    return json.dumps(value, ensure_ascii=False, separators=(",", ":")).encode("utf-8")


class Queue:
    def __init__(self, path):
        self.path = path
        with closing(self.connect()) as db:
            db.execute("""CREATE TABLE IF NOT EXISTS jobs (
                id TEXT PRIMARY KEY, pdf BLOB, sha TEXT NOT NULL, page INTEGER NOT NULL,
                region TEXT NOT NULL, lease TEXT, expires REAL, result TEXT
            )""")
            db.commit()

    def connect(self):
        db = sqlite3.connect(self.path)
        db.row_factory = sqlite3.Row
        db.execute("PRAGMA secure_delete=ON")
        return db

    def submit(self, job, pdf, page, region):
        digest = hashlib.sha256(pdf).hexdigest()
        with closing(self.connect()) as db, db:
            db.execute("INSERT OR IGNORE INTO jobs (id, pdf, sha, page, region) VALUES (?, ?, ?, ?, ?)",
                       (job, pdf, digest, page, region))
            row = db.execute("SELECT sha, page, region FROM jobs WHERE id=?", (job,)).fetchone()
            return tuple(row) == (digest, page, region)

    def claim(self):
        now = time.time()
        with closing(self.connect()) as db, db:
            db.execute("BEGIN IMMEDIATE")
            row = db.execute("SELECT * FROM jobs WHERE result IS NULL AND (expires IS NULL OR expires<=?) "
                             "ORDER BY rowid LIMIT 1", (now,)).fetchone()
            if row is None:
                return None
            lease = secrets.token_hex(16)
            db.execute("UPDATE jobs SET lease=?, expires=? WHERE id=?", (lease, now + LEASE_SECONDS, row["id"]))
            return dict(row, lease=lease)

    def status(self, job):
        with closing(self.connect()) as db:
            row = db.execute("SELECT expires, result FROM jobs WHERE id=?", (job,)).fetchone()
        if row is None:
            return None
        if row["result"] is not None:
            return json.loads(row["result"])
        return {"status": "running" if (row["expires"] or 0) > time.time() else "queued"}

    def finish(self, job, lease, response):
        with closing(self.connect()) as db, db:
            db.execute("BEGIN IMMEDIATE")
            row = db.execute("SELECT sha, page, lease, expires, result FROM jobs WHERE id=?", (job,)).fetchone()
            if row is None or not hmac.compare_digest(row["lease"] or "", lease):
                return 409
            encoded = json.dumps(response, ensure_ascii=False, sort_keys=True)
            if row["result"] is not None:
                return 200 if row["result"] == encoded else 409
            if row["expires"] <= time.time():
                return 409
            if response["status"] == "completed":
                result = response["result"]
                if result.get("fileSha256") != row["sha"] or result.get("page") != row["page"]:
                    return 422
            db.execute("UPDATE jobs SET pdf=NULL, result=? WHERE id=?", (encoded, job))
            return 200


class BridgeServer(ThreadingHTTPServer):
    allow_reuse_address = False

    def get_request(self):
        conn, address = super().get_request()
        try:
            if address[0] not in self.allowed_ips:
                raise PermissionError("source outside allowlist")
            conn.settimeout(8)
            return self.tls.wrap_socket(conn, server_side=True), address
        except OSError:
            conn.close()
            raise


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *_args):
        pass

    def reply(self, status, value=None, *, headers=None):
        body = value if isinstance(value, bytes) else (json_bytes(value) if value is not None else b"")
        self.send_response(status)
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(body)))
        if value is not None:
            self.send_header("Content-Type", "application/pdf" if isinstance(value, bytes) else "application/json")
        if status == 401:
            self.send_header("WWW-Authenticate", "Bearer")
        for key, item in (headers or {}).items():
            self.send_header(key, item)
        self.end_headers()
        self.wfile.write(body)

    def authorized(self, role):
        value = self.headers.get("Authorization", "")
        if value.startswith("Bearer "):
            digest = hashlib.sha256(value[7:].encode()).hexdigest()
            if hmac.compare_digest(digest, self.server.tokens[role]):
                return True
        self.reply(401)
        return False

    def body(self, limit):
        length = int(self.headers.get("Content-Length", "0"))
        if not 0 < length <= limit:
            raise ValueError("invalid body length")
        body = self.rfile.read(length)
        if len(body) != length:
            raise ValueError("incomplete body")
        return body

    def do_GET(self):
        match = re.fullmatch(f"/jobs/({JOB_ID})", self.path)
        if match is None:
            self.reply(404)
        elif self.authorized("client"):
            result = self.server.queue.status(match[1])
            self.reply(404 if result is None else 200, result)

    def do_POST(self):
        if self.path != "/worker/claim":
            self.reply(404)
        elif self.authorized("worker"):
            job = self.server.queue.claim()
            if job is None:
                self.reply(204)
                return
            self.reply(200, job["pdf"], headers={
                "X-OCR-Job": job["id"], "X-OCR-Lease": job["lease"], "X-OCR-Sha256": job["sha"],
                "X-OCR-Page": str(job["page"]), "X-OCR-Region": job["region"],
            })

    def do_PUT(self):
        match = re.fullmatch(f"/(jobs|worker)/({JOB_ID})", self.path)
        if match is None:
            self.reply(404)
            return
        role = "client" if match[1] == "jobs" else "worker"
        if not self.authorized(role):
            return
        try:
            status = self.submit(match[2]) if role == "client" else self.submit_result(match[2])
        except (TypeError, ValueError):
            status = 422
        self.reply(status)

    def submit(self, job):
        if self.headers.get_content_type() != "application/pdf":
            return 415
        page = int(self.headers.get("X-OCR-Page", "1"))
        region = json.loads(self.headers.get("X-OCR-Region", json.dumps(FULL_PAGE)))
        if not isinstance(region, list) or len(region) != 4 or not all(type(x) in (int, float) for x in region):
            return 422
        left, top, right, bottom = region
        if not (0 < page <= 2**31 - 1 and 0 <= left < right <= 1 and 0 <= top < bottom <= 1):
            return 422
        pdf = self.body(PDF_LIMIT)
        if not pdf.startswith(b"%PDF-"):
            return 422
        return 202 if self.server.queue.submit(job, pdf, page, json.dumps(list(map(float, region)))) else 409

    def submit_result(self, job):
        lease = self.headers.get("X-OCR-Lease", "")
        if re.fullmatch(JOB_ID, lease) is None:
            return 422
        data = json.loads(self.body(RESULT_LIMIT))
        if not isinstance(data, dict):
            return 422
        if data.get("status") == "completed" and isinstance(data.get("result"), dict):
            result = data["result"]
            if result.get("source") not in ("PDF_TEXT", "OCR", "MIXED") or not isinstance(result.get("blocks"), list):
                return 422
        elif data.get("status") != "failed" or re.fullmatch(r"[A-Z_]{1,64}", str(data.get("error"))) is None:
            return 422
        return self.server.queue.finish(job, lease, data)


def serve(args):
    if not all(re.fullmatch(r"[0-9a-f]{64}", token) for token in (args.client_sha256, args.worker_sha256)):
        raise SystemExit("Token verifiers must be SHA-256 hex digests.")
    if args.client_sha256 == args.worker_sha256:
        raise SystemExit("Use different client and worker tokens.")
    os.umask(0o077)
    tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    tls.minimum_version = ssl.TLSVersion.TLSv1_2
    tls.load_cert_chain(args.cert, args.key)
    with BridgeServer((args.bind, args.port), Handler) as server:
        if hasattr(os, "geteuid") and os.geteuid() == 0:
            uid, gid = int(os.environ.get("SUDO_UID", "0")), int(os.environ.get("SUDO_GID", "0"))
            if not uid or not gid:
                raise SystemExit("Run unprivileged, or use sudo only to bind the port.")
            os.setgroups([])
            os.setgid(gid)
            os.setuid(uid)
        server.tls = tls
        server.allowed_ips = set(args.allow_ip)
        server.queue = Queue(args.db)
        server.tokens = {"client": args.client_sha256, "worker": args.worker_sha256}
        print(f"OCR_BRIDGE_READY port={args.port}", flush=True)
        server.serve_forever()


def bounded_result(response):
    payload = json_bytes(response)
    if len(payload) > RESULT_LIMIT:
        response = {"status": "failed", "error": "OCR_RESULT_TOO_LARGE"}
        payload = json_bytes(response)
    return response, payload


def send_result(call, job, lease, payload):
    for attempt in range(3):
        try:
            status, _, _ = call("PUT", f"/worker/{job}", payload,
                                **{"X-OCR-Lease": lease, "Content-Type": "application/json"})
            return status
        except TRANSPORT_ERRORS:
            if attempt == 2:
                raise
            time.sleep(1)


def worker(args):
    if not re.fullmatch(r"GPU-[0-9a-fA-F-]+", os.environ.get("CUDA_VISIBLE_DEVICES", "")):
        raise SystemExit("Set CUDA_VISIBLE_DEVICES to the assigned GPU UUID.")
    os.environ["OCR_DEVICE"] = "gpu:0"
    from fastapi import HTTPException
    from app.pdf_ocr import OcrRequest, extract_pdf_region

    url = urlsplit(args.url)
    if url.scheme != "https" or not url.hostname or url.username or url.path or url.query or url.fragment:
        raise SystemExit("Provide an HTTPS origin without a path or credentials.")
    context = ssl.create_default_context(cafile=args.ca_file)
    authorization = "Bearer " + Path(args.token_file).read_text(encoding="ascii").strip()

    def call(method, path, body=b"", **headers):
        with closing(http.client.HTTPSConnection(url.hostname, url.port, context=context, timeout=15)) as conn:
            conn.request(method, path, body, headers={"Authorization": authorization, **headers})
            response = conn.getresponse()
            data = response.read(PDF_LIMIT + 1)
            if len(data) > PDF_LIMIT:
                raise ValueError("Job exceeds PDF limit")
            return response.status, response.headers, data

    while True:
        try:
            status, headers, pdf = call("POST", "/worker/claim")
            if status == 204:
                if args.once:
                    raise SystemExit("No queued OCR job.")
                time.sleep(3)
                continue
            if status != 200:
                raise SystemExit(f"Claim returned HTTP {status}.")
            job, lease = headers["X-OCR-Job"], headers["X-OCR-Lease"]
            with tempfile.TemporaryDirectory(prefix="terre-ocr-job-") as folder:
                base = Path(folder)
                (base / "input.pdf").write_bytes(pdf)
                request = OcrRequest(filePath="input.pdf", fileName="input.pdf", page=int(headers["X-OCR-Page"]),
                                     region=json.loads(headers["X-OCR-Region"]), expectedSha256=headers["X-OCR-Sha256"])
                try:
                    result = extract_pdf_region(request, base)
                    response = {"status": "completed", "result": result.model_dump(mode="json")}
                except HTTPException as error:
                    response = {"status": "failed", "error": error.detail}
            response, payload = bounded_result(response)
            status = send_result(call, job, lease, payload)
            print(f"OCR_JOB {job} {response['status']} HTTP={status}", flush=True)
            if status not in (200, 409):
                raise SystemExit(f"Result returned HTTP {status}.")
            if args.once:
                if status == 409:
                    raise SystemExit("Result rejected because the job lease is stale.")
                return 0 if response["status"] == "completed" else 2
        except TRANSPORT_ERRORS as error:
            if args.once:
                raise SystemExit(f"Bridge connection failed: {type(error).__name__}") from None
            print(f"Bridge connection failed: {type(error).__name__}", file=sys.stderr, flush=True)
            time.sleep(3)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(required=True)
    server = commands.add_parser("serve")
    server.set_defaults(run=serve)
    server.add_argument("--bind", default="127.0.0.1")
    server.add_argument("--port", type=int, default=443)
    server.add_argument("--allow-ip", action="append", required=True)
    for option in ("db", "cert", "key", "client-sha256", "worker-sha256"):
        server.add_argument(f"--{option}", required=True)
    agent = commands.add_parser("worker")
    agent.set_defaults(run=worker)
    agent.add_argument("--url", required=True)
    agent.add_argument("--token-file", required=True)
    agent.add_argument("--ca-file")
    agent.add_argument("--once", action="store_true")
    args = parser.parse_args()
    return args.run(args)


if __name__ == "__main__":
    raise SystemExit(main())
