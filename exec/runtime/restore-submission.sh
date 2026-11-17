#!/usr/bin/env bash
# Linux Bash. Use the same flags as restore_submission.py --help.
# Requires Python 3.12 and Docker Compose. No passwords belong in command arguments.
set -euo pipefail
set +x
submission_script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
command -v python3 >/dev/null 2>&1 || { printf '%s\n' 'Python 3.12 is required.' >&2; exit 1; }
exec python3 "$submission_script_dir/restore_submission.py" "$@"
