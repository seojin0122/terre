"""GMS(SSAFY) Responses API 호출. 키 · 문서 본문 · 외부 오류 본문은 로그에 남기지 않는다.

- https 주소만, 리다이렉트를 따라가지 않는다(인증 헤더가 다른 곳으로 넘어가지 않게)
- store:false, 도구 없이 JSON 스키마 응답만 받는다
- 응답 크기와 전체 시간을 제한한다. 실패를 '후보 없음'으로 바꾸지 않고 오류 코드로 돌려준다
"""
from __future__ import annotations

import base64
import json
import logging
import time
from dataclasses import dataclass
from urllib.parse import urlparse

import httpx

log = logging.getLogger("screening.docai")

MAX_RESPONSE_BYTES = 2 * 1024 * 1024


class GmsError(Exception):
    def __init__(self, code: str):
        super().__init__(code)
        self.code = code


@dataclass
class GmsResult:
    data: dict
    input_tokens: int
    output_tokens: int
    ms: int
    cached_tokens: int = 0        # 입력 중 앞부분이 같아 캐시에서 읽은 토큰(요금이 낮다)
    reasoning_tokens: int = 0     # 출력 중 모델이 속으로 생각하는 데 쓴 토큰


def _endpoint(base: str) -> str:
    base = base.rstrip("/")
    p = urlparse(base)
    if p.scheme != "https" or p.username or p.password or p.query or p.fragment or not p.netloc:
        raise GmsError("ANALYZER_NOT_CONFIGURED")
    return base if base.endswith("/responses") else base + "/responses"


def image_part(jpeg: bytes, label: str) -> list[dict]:
    return [{"type": "input_text", "text": label},
            {"type": "input_image", "detail": "high", "image_url": "data:image/jpeg;base64," + base64.b64encode(jpeg).decode("ascii")}]


def call(*, base: str, key: str, model: str, instructions: str, content: list[dict], schema_name: str, schema: dict,
         timeout_s: float, max_output_tokens: int = 16000) -> GmsResult:
    if not key or not model:
        raise GmsError("ANALYZER_NOT_CONFIGURED")
    url = _endpoint(base)
    payload = {"model": model, "store": False, "instructions": instructions,
               "input": [{"role": "user", "content": content}],
               "text": {"format": {"type": "json_schema", "name": schema_name, "strict": True, "schema": schema}},
               "max_output_tokens": max_output_tokens}
    t0 = time.monotonic()
    data = bytearray()
    try:
        with httpx.Client(timeout=httpx.Timeout(timeout_s, connect=15.0), follow_redirects=False) as client:
            with client.stream("POST", url, headers={"Authorization": "Bearer " + key}, json=payload) as r:
                if r.status_code in (401, 403):
                    raise GmsError("UPSTREAM_REJECTED")
                if r.status_code == 429:
                    raise GmsError("UPSTREAM_BUSY")
                if 300 <= r.status_code < 400:
                    raise GmsError("UPSTREAM_REJECTED")      # 리다이렉트는 따라가지 않는다
                if r.status_code != 200:
                    log.warning("gms status=%s", r.status_code)
                    raise GmsError("ANALYZER_UNAVAILABLE")
                for block in r.iter_bytes():
                    if len(data) + len(block) > MAX_RESPONSE_BYTES:
                        raise GmsError("INVALID_ANALYZER_OUTPUT")
                    data.extend(block)
                    if time.monotonic() - t0 > timeout_s:
                        raise GmsError("ANALYSIS_TIMEOUT")
    except httpx.TimeoutException:
        raise GmsError("ANALYSIS_TIMEOUT") from None
    except httpx.HTTPError:
        raise GmsError("ANALYZER_UNAVAILABLE") from None
    try:
        env = json.loads(bytes(data))
    except ValueError:
        raise GmsError("INVALID_ANALYZER_OUTPUT") from None
    if env.get("status") not in (None, "completed"):
        # 출력 한도에 걸려 잘린 응답 등. 잘린 JSON 을 쓰지 않는다
        raise GmsError("INCOMPLETE_ANALYSIS")
    parts = [c for o in env.get("output", []) if o.get("type") == "message" for c in o.get("content", [])]
    if any(c.get("type") == "refusal" for c in parts):
        raise GmsError("ANALYSIS_REFUSED")
    text = "".join(c.get("text", "") for c in parts if c.get("type") == "output_text")
    try:
        parsed = json.loads(text)
    except ValueError:
        raise GmsError("INVALID_ANALYZER_OUTPUT") from None
    usage = env.get("usage") or {}
    return GmsResult(parsed, int(usage.get("input_tokens") or 0), int(usage.get("output_tokens") or 0),
                     int((time.monotonic() - t0) * 1000),
                     int((usage.get("input_tokens_details") or {}).get("cached_tokens") or 0),
                     int((usage.get("output_tokens_details") or {}).get("reasoning_tokens") or 0))
