"""setup-accounts.js 실패 처리 회귀용 가짜 backend (S15P31C107-126, !138 리뷰). 서버·DB 없이 k6 만 있으면 돈다.

    python scripts/loadtest/tests/setup-stub.py <모드> [포트]
    모드: ok          login 401 → signup 201, sites [] → site 201   (정상 최초 가입)   → k6 종료 코드 0 이어야 함
          signup503   login 401 → signup 503                                            → 0 이 아니어야 함
          sites-bad   login 200, sites 가 JSON 이 아님                                  → 0 이 아니어야 함
          site-fail   login 200, sites [], site 등록 500                                 → 0 이 아니어야 함
    확인: tests/setup-accounts.test.ps1 이 모드마다 이 서버를 띄우고 k6 를 돌려 종료 코드를 비교한다.
"""
import json
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer

MODE = sys.argv[1] if len(sys.argv) > 1 else "ok"
PORT = int(sys.argv[2]) if len(sys.argv) > 2 else 18090


class H(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def send(self, code, body=None, ctype="application/json"):
        data = (json.dumps(body) if not isinstance(body, str) else body).encode() if body is not None else b""
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_POST(self):
        self.rfile.read(int(self.headers.get("Content-Length") or 0))
        p = self.path
        if p.endswith("/auth/login"):
            return self.send(200 if MODE in ("sites-bad", "site-fail") else 401, {"ok": True})
        if p.endswith("/auth/signup"):
            return self.send(503 if MODE == "signup503" else 201, {"id": 1})
        if p.endswith("/sites"):
            return self.send(500 if MODE == "site-fail" else 201, {"id": 1})
        return self.send(404, {})

    def do_GET(self):
        if self.path.startswith("/api/v1/sites"):
            if MODE == "sites-bad":
                return self.send(200, "<html>not json</html>", "text/html")
            return self.send(200, [])
        return self.send(404, {})


if __name__ == "__main__":
    print(f"stub {MODE} on {PORT}", flush=True)
    HTTPServer(("127.0.0.1", PORT), H).serve_forever()
