from concurrent.futures import ThreadPoolExecutor
from hashlib import sha256
from http.client import HTTPConnection
from http.server import ThreadingHTTPServer
import json
from threading import Thread
from types import SimpleNamespace
from uuid import uuid4

import ocr_bridge


def test_expired_job_can_be_claimed_once_and_old_lease_cannot_finish(tmp_path, monkeypatch):
    clock = [100.0]
    monkeypatch.setattr(ocr_bridge, "time", SimpleNamespace(time=lambda: clock[0]))
    queue = ocr_bridge.Queue(tmp_path / "jobs.db")
    job = uuid4().hex
    pdf = b"%PDF-synthetic"
    assert queue.submit(job, pdf, 1, "[0, 0, 1, 1]")
    first = queue.claim()
    assert queue.claim() is None
    clock[0] += ocr_bridge.LEASE_SECONDS + 1
    assert queue.status(job) == {"status": "queued"}
    with ThreadPoolExecutor(max_workers=2) as pool:
        claims = list(pool.map(lambda _: queue.claim(), range(2)))
    second, = [claim for claim in claims if claim is not None]
    failure = {"status": "failed", "error": "OCR_UNAVAILABLE"}
    assert queue.finish(job, first["lease"], failure) == 409
    assert queue.finish(job, second["lease"], failure) == 200
    assert queue.finish(job, second["lease"], failure) == 200
    assert queue.status(job) == failure
    assert queue.claim() is None


def test_job_http_contract_keeps_client_and_worker_roles_separate(tmp_path):
    with ThreadingHTTPServer(("127.0.0.1", 0), ocr_bridge.Handler) as server:
        server_errors = []
        server.handle_error = lambda *_: server_errors.append(True)
        server.queue = ocr_bridge.Queue(tmp_path / "jobs.db")
        server.tokens = {role: sha256(role.encode()).hexdigest() for role in ("client", "worker")}
        thread = Thread(target=server.serve_forever, daemon=True)
        thread.start()

        def call(method, path, role=None, body=b"", headers=None):
            values = dict(headers or {})
            if role:
                values["Authorization"] = "Bearer " + role
            conn = HTTPConnection("127.0.0.1", server.server_port, timeout=3)
            try:
                conn.request(method, path, body, values)
                response = conn.getresponse()
                return response.status, response.headers, response.read()
            finally:
                conn.close()

        try:
            job = uuid4().hex
            path = "/jobs/" + job
            pdf = b"%PDF-synthetic"
            pdf_headers = {"Content-Type": "application/pdf", "X-OCR-Page": "2"}
            assert call("PUT", path, body=pdf, headers=pdf_headers)[0] == 401
            assert call("PUT", path, "worker", pdf, pdf_headers)[0] == 401
            assert call("PUT", path, "client", pdf, pdf_headers)[0] == 202
            assert call("PUT", path, "client", pdf, pdf_headers)[0] == 202
            assert call("PUT", path, "client", pdf + b"changed", pdf_headers)[0] == 409
            assert call("POST", "/worker/claim", "client")[0] == 401
            status, headers, payload = call("POST", "/worker/claim", "worker")
            assert (status, headers["X-OCR-Job"], headers["X-OCR-Page"], payload) == (200, job, "2", pdf)
            assert json.loads(call("GET", path, "client")[2]) == {"status": "running"}
            result = {"status": "completed", "result": {
                "fileSha256": "wrong", "page": 2, "source": "OCR", "blocks": [],
            }}
            lease_header = {"X-OCR-Lease": headers["X-OCR-Lease"]}
            assert call("PUT", "/worker/" + job, "worker", json.dumps(result).encode(), lease_header)[0] == 422
            result["result"]["fileSha256"] = sha256(pdf).hexdigest()
            assert call("PUT", "/worker/" + job, "worker", json.dumps(result).encode(), lease_header)[0] == 200
            assert call("GET", path, "worker")[0] == 401
            assert json.loads(call("GET", path, "client")[2]) == result
            assert call("POST", "/worker/claim", "worker")[0] == 204
        finally:
            server.shutdown()
            thread.join()
        assert not server_errors
