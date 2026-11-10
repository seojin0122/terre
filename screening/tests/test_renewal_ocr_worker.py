from hashlib import sha256
from pathlib import Path
from types import SimpleNamespace
from uuid import uuid4

import httpx
import pytest

from renewal_ocr_worker import checked_origin, process_one


def test_worker_downloads_only_leased_bytes_and_returns_actual_ocr_result():
    content = b"%PDF-synthetic-test"
    job = {"id": 4, "lease": str(uuid4()), "page": 1, "sha256": sha256(content).hexdigest()}
    requests = []
    paths = []
    def route(request):
        requests.append(request)
        if request.url.path.endswith("/claim"):
            return httpx.Response(200, json=job)
        if request.url.path.endswith("/source"):
            assert request.headers["X-OCR-Lease"] == job["lease"]
            return httpx.Response(200, content=content)
        return httpx.Response(200, json={"ok": True})
    def recognize(req, root):
        paths.append(Path(req.filePath))
        assert paths[-1].read_bytes() == content
        return SimpleNamespace(model_dump=lambda **_: {"blocks": [{"text": "actual OCR", "region": [0, 0, 1, 1], "confidence": 0.9}]})
    with httpx.Client(transport=httpx.MockTransport(route)) as client:
        assert process_one(client, "https://test.invalid", recognize)
    assert b'"ok":true' in requests[-1].content
    assert b"actual OCR" in requests[-1].content
    assert not paths[0].exists()


def test_mismatched_source_never_reaches_recognizer():
    job = {"id": 1, "lease": str(uuid4()), "page": 1, "sha256": "0" * 64}
    def route(request):
        if request.url.path.endswith("/claim"):
            return httpx.Response(200, json=job)
        if request.url.path.endswith("/source"):
            return httpx.Response(200, content=b"different source")
        assert b'"ok":false' in request.content
        return httpx.Response(200, json={"ok": True})
    def forbidden(*_):
        raise AssertionError("changed bytes may not be recognized")
    with httpx.Client(transport=httpx.MockTransport(route)) as client:
        assert process_one(client, "https://test.invalid", forbidden)


@pytest.mark.parametrize("origin", ["http://service.invalid", "https://user:password@service.invalid", "https://service.invalid/path", "https://service.invalid?q=secret"])
def test_worker_refuses_insecure_or_credentialed_origin(origin):
    with pytest.raises(ValueError):
        checked_origin(origin)
