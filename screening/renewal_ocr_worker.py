"""Pull renewal OCR jobs on the existing GPU runtime. No model/LLM requests.

Set RENEWAL_OCR_BASE_URL=https://<backend-origin> and OCR_WORKER_TOKEN on the
approved GPU environment with requirements-ocr.txt installed. Source files are
downloaded only under a live lease, hash checked, and deleted after each job.
"""
from hashlib import sha256
import logging
import os
from pathlib import Path
from tempfile import TemporaryDirectory
import time
from urllib.parse import urlsplit
from uuid import UUID

import httpx

from app.renewal_docai.engine.pdf_ocr import OcrRequest, extract_pdf_region
from app.renewal_docai.image import FORMATS, MAX_BYTES as MAX_IMAGE_BYTES, recognize_image

MAX_BYTES = 500 * 1024 * 1024
PREFIX = "/api/v1/renewal/internal/ocr"
log = logging.getLogger("renewal-ocr-worker")


def checked_origin(value: str) -> str:
    p = urlsplit(value)
    if p.scheme != "https" or not p.hostname or p.username or p.password or p.query or p.fragment or p.path not in ("", "/"):
        raise ValueError("RENEWAL_OCR_BASE_URL must be a credential-free HTTPS origin")
    return value.rstrip("/")


def download(client: httpx.Client, origin: str, job: dict, target: Path):
    job_id = int(job["id"])
    lease = str(UUID(job["lease"]))
    if job_id < 1:
        raise ValueError("invalid job ID")
    limit = MAX_IMAGE_BYTES if job.get('mime') in FORMATS else MAX_BYTES
    digest, size = sha256(), 0
    with client.stream("GET", f"{origin}{PREFIX}/{job_id}/source", headers={"X-OCR-Lease": lease}) as response:
        response.raise_for_status()
        with target.open("xb") as out:
            for block in response.iter_bytes():
                size += len(block)
                if size > limit:
                    raise ValueError("source too large")
                digest.update(block)
                out.write(block)
    if digest.hexdigest() != job["sha256"]:
        raise ValueError("source fingerprint changed")


def process_one(client: httpx.Client, origin: str, recognizer=extract_pdf_region) -> bool:
    claim = client.post(f"{origin}{PREFIX}/claim", headers={"X-OCR-Images": "true"})
    if claim.status_code == 204:
        return False
    claim.raise_for_status()
    job = claim.json()
    result = {"lease": str(UUID(job["lease"])), "ok": False, "errorCode": "OCR_FAILED"}
    try:
        with TemporaryDirectory(prefix="terre-renewal-ocr-") as temp:
            mime = job.get("mime", "application/pdf")
            if mime not in FORMATS and mime != "application/pdf":
                raise ValueError("unsupported MIME")
            path = Path(temp) / ("source.pdf" if mime == "application/pdf" else "source.img")
            download(client, origin, job, path)
            if mime in FORMATS:
                read = recognize_image(path, mime, job["sha256"])
            else:
                read = recognizer(OcrRequest(filePath=str(path), fileName="source.pdf", page=int(job["page"]),
                                             expectedSha256=job["sha256"]), Path(temp))
            result = {"lease": job["lease"], "ok": True, "blocks": read.model_dump(mode="json")["blocks"]}
    except (OSError, ValueError, RuntimeError):
        pass
    except Exception as error:
        # Only the structured engine error code is retained; no document/path/key logging.
        code = getattr(error, "code", None) or getattr(error, "detail", None)
        if code in ("OCR_BUSY", "OCR_UNAVAILABLE", "OCR_FAILED", "FILE_UNAVAILABLE", "INVALID_IMAGE", "IMAGE_LIMIT", "SOURCE_CHANGED"):
            result["errorCode"] = code
    done = client.put(f"{origin}{PREFIX}/{int(job['id'])}", json=result)
    # Archive/cancel/reclaim may invalidate a lease while OCR runs. Never overwrite it.
    if done.status_code != 409:
        done.raise_for_status()
    log.info("OCR job %s: %s", int(job["id"]), "completed" if result["ok"] else "failed")
    return True


def main():
    origin = checked_origin(os.environ.get("RENEWAL_OCR_BASE_URL", ""))
    token = os.environ.get("OCR_WORKER_TOKEN", "")
    if not token:
        raise ValueError("OCR_WORKER_TOKEN is required")
    with httpx.Client(headers={"X-OCR-Worker-Token": token}, timeout=120, follow_redirects=False, trust_env=False) as client:
        while True:
            try:
                if not process_one(client, origin):
                    time.sleep(3)
            except httpx.HTTPError:
                log.warning("OCR transport unavailable; retrying")
                time.sleep(5)


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO)
    main()
