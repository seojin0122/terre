"""백엔드 작업 가드 (PreToolUse 훅).

- 이미 있는 마이그레이션 파일(V*.sql)은 고치지 않아요. 새 번호로 만들어요.
- .env 는 AI 가 쓰지 않아요(키·비밀번호는 사람이 넣어요).
막으면 종료 코드 2 로 이유를 Claude 에게 돌려줘요.
"""
import json
import os
import re
import sys

sys.stderr.reconfigure(encoding="utf-8")
data = json.load(sys.stdin)
path = (data.get("tool_input") or {}).get("file_path") or ""
norm = path.replace("\\", "/")

if re.search(r"/db/migration/V\d+__.*\.sql$", norm) and os.path.exists(path):
    print(
        "이미 있는 마이그레이션은 고치지 않아요(적용된 DB 와 체크섬이 어긋나요). "
        "새 번호 V{다음번호}__{설명}.sql 로 만들어요. 주석만 고치는 거면 사용자에게 알려요.",
        file=sys.stderr,
    )
    sys.exit(2)

if re.search(r"(^|/)\.env($|\.(?!example))", norm):
    print(".env 는 직접 고치지 않아요. 필요한 키 이름만 .env.example 에 적고 사용자에게 알려요.", file=sys.stderr)
    sys.exit(2)
