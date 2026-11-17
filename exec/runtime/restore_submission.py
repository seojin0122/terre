"""Restore the independent teaching snapshot into an entirely new local project.

No production connection, inherited production Compose file, or cleanup of existing
containers/volumes is supported. External AI, satellite keys, and OCR stay disabled.
Secrets are read by the child processes only and are never printed or recorded.
"""
from __future__ import annotations

import argparse
from datetime import datetime, timezone
import getpass
import hashlib
import json
import os
from pathlib import Path
import re
import socket
import stat
import subprocess
import sys
import time
from urllib.error import HTTPError
from urllib.request import urlopen

HERE = Path(__file__).resolve().parent
EXEC_DIR = HERE.parent
SOURCE_COMMIT = "ed1a4d38e29736fcdf9a1bda4aaa61c397fc0715"
DATABASE = "terre_submission_20261117"
DEMO_ROLES = {
    "admin@demo.terre.test": "ADMIN",
    "consultant@demo.terre.test": "CONSULTANT",
    "corp@demo.terre.test": "CORP",
}
VOLUMES = ("dbdata", "redisdata", "rustfsdata", "files", "tilecache")
INTERPOLATION_NAMES = (
    "TERRE_SOURCE_DIR", "TERRE_IMAGE_PREFIX", "TERRE_SOURCE_TAG", "POSTGRES_DB",
    "POSTGRES_USER", "POSTGRES_PASSWORD", "JWT_SECRET", "STORAGE_ACCESS_KEY",
    "STORAGE_SECRET_KEY", "STORAGE_BUCKET", "DB_PORT", "REDIS_PORT", "STORAGE_PORT", "WEB_PORT",
    "COMPOSE_FILE", "COMPOSE_PROJECT_NAME", "COMPOSE_PROFILES", "COMPOSE_ENV_FILES",
)
PINNED_DOCKER_ENDPOINT: str | None = None


class SafeFailure(Exception):
    """Messages in this class contain no external command output or credentials."""


def note(message: str) -> None:
    print(message, flush=True)


def command(argv: list[str], *, stage: str, stdin: str | None = None) -> str:
    child_env = os.environ.copy()
    # A developer shell's old values must not override the explicit private env-file.
    for name in INTERPOLATION_NAMES:
        child_env.pop(name, None)
    # Resolve a selected context once, then pin every later CLI/plugin invocation
    # to that exact verified endpoint. Context env must never override --host.
    child_env.pop("DOCKER_CONTEXT", None)
    child_env.pop("DOCKER_HOST", None)
    if argv and argv[0] == "docker" and PINNED_DOCKER_ENDPOINT:
        argv = ["docker", "--host", PINNED_DOCKER_ENDPOINT, *argv[1:]]
    try:
        result = subprocess.run(
            argv, input=stdin, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
            text=True, encoding="utf-8", errors="replace", check=False, env=child_env,
        )
    except OSError:
        raise SafeFailure(f"{stage}: executable unavailable. No resources were removed.") from None
    if result.returncode:
        # stderr may contain SQL text or resolved configuration. Do not echo it.
        raise SafeFailure(f"{stage}: command failed (exit {result.returncode}); raw output withheld.")
    return result.stdout.strip()


def inside(path: Path, parent: Path) -> bool:
    return path == parent or parent in path.parents


def source_check(source: Path) -> None:
    manifest = json.loads((HERE / "source-build-tree.json").read_text(encoding="utf-8"))
    if manifest["sourceCommit"] != SOURCE_COMMIT:
        raise SafeFailure("Source manifest commit mismatch.")
    expected_files = set(manifest["files"])
    unexpected = links = irregular = 0
    for scope in manifest["scope"]:
        scope_dir = source / scope
        if not scope_dir.is_dir() or scope_dir.is_symlink():
            raise SafeFailure("Each pinned build context must be a real directory.")
        for folder, dirs, names in os.walk(scope_dir, followlinks=False):
            for name in dirs:
                if (Path(folder) / name).is_symlink():
                    links += 1
            for name in names:
                path = Path(folder) / name
                if path.is_symlink():
                    links += 1
                elif not stat.S_ISREG(path.stat().st_mode):
                    irregular += 1
                elif path.relative_to(source).as_posix() not in expected_files:
                    unexpected += 1
    if unexpected or links or irregular:
        raise SafeFailure(f"Use fresh pinned build contexts: unlisted={unexpected}, symlinks={links}, nonRegular={irregular}.")
    missing = changed = windows_line_endings = 0
    for relative, expected in manifest["files"].items():
        path = source / relative
        if not path.is_file() or path.is_symlink():
            missing += 1
            continue
        data = path.read_bytes()
        actual = hashlib.sha1(b"blob " + str(len(data)).encode("ascii") + b"\0" + data).hexdigest()
        if actual != expected and relative == "backend/gradlew.bat":
            # Git's Windows archive/checkout may apply the declared BAT CRLF ending.
            # Only this BAT file gets normalization; every other byte is checked.
            normalized = data.replace(b"\r\n", b"\n")
            actual = hashlib.sha1(b"blob " + str(len(normalized)).encode("ascii") + b"\0" + normalized).hexdigest()
            if actual == expected:
                windows_line_endings += 1
        if actual != expected:
            changed += 1
    if missing or changed:
        raise SafeFailure(f"Pinned build source mismatch: missing={missing}, changed={changed}.")
    note(f"Pinned source verified: {SOURCE_COMMIT[:8]} ({len(manifest['files'])} build-source files; BAT CRLF normalization={windows_line_endings}).")


def dump_check(path: Path) -> str:
    if not path.is_file() or path.is_symlink():
        raise SafeFailure("Submission dump is missing or is a symbolic link.")
    with path.open("rb") as stream:
        if stream.read(5) != b"PGDMP":
            raise SafeFailure("Expected a PostgreSQL custom-format (PGDMP) dump.")
        stream.seek(0)
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    sums = path.parent / "SHA256SUMS"
    if not sums.is_file():
        raise SafeFailure("The dump directory must contain SHA256SUMS.")
    expected = []
    for line in sums.read_text(encoding="utf-8-sig").splitlines():
        match = re.fullmatch(r"([0-9a-fA-F]{64})\s+\*?(.+)", line.strip())
        if match and match[2] == path.name:
            expected.append(match[1].lower())
    if len(expected) != 1 or digest != expected[0]:
        raise SafeFailure("Dump SHA256 verification failed.")
    note(f"Dump SHA256 verified: {digest}")
    return digest


def preflight(args: argparse.Namespace) -> tuple[list[str], dict, str]:
    global PINNED_DOCKER_ENDPOINT
    PINNED_DOCKER_ENDPOINT = None
    if not re.fullmatch(r"terre-(?:submit|restore)-[a-z0-9][a-z0-9-]{0,44}", args.project_name):
        raise SafeFailure("Use a NEW project name beginning terre-submit- or terre-restore-.")
    args.source_dir = args.source_dir.resolve(strict=True)
    args.env_file = args.env_file.resolve(strict=True)
    args.dump_file = args.dump_file.resolve(strict=True)
    if inside(args.env_file, EXEC_DIR) or inside(args.env_file, args.source_dir):
        raise SafeFailure("Keep runtime secrets outside both exec/ and the source directory.")
    endpoint = os.environ.get("DOCKER_HOST", "").strip()
    context = os.environ.get("DOCKER_CONTEXT", "").strip()
    if endpoint and context:
        raise SafeFailure("DOCKER_HOST and DOCKER_CONTEXT are both set; clear the ambiguity before restoring.")
    if not endpoint:
        context_args = [context] if context else []
        endpoint = command(["docker", "context", "inspect", *context_args,
                            "--format", "{{.Endpoints.docker.Host}}"],
                           stage="Local Docker context check")
    if not (endpoint.startswith("unix:///")
            or endpoint.startswith(("npipe:////./pipe/", "npipe:////localhost/pipe/"))
            or re.match(r"^tcp://(?:127\.0\.0\.1|localhost):[0-9]+$", endpoint)):
        raise SafeFailure("Only a local Docker endpoint is supported; remote Docker contexts are refused.")
    PINNED_DOCKER_ENDPOINT = endpoint
    source_check(args.source_dir)
    digest = dump_check(args.dump_file)
    base = ["docker", "compose", "--project-name", args.project_name,
            "--env-file", str(args.env_file), "--file", str(HERE / "compose.submission.yml")]
    if (args.env_file.parent / (args.project_name + "-restore-report.json")).exists():
        raise SafeFailure("Restore report already exists; choose a new project name.")
    # JSON is captured in memory. It contains resolved secrets and is never printed/saved.
    try:
        # Compose omits inactive profile services from resolved JSON. Resolve the
        # complete app model here; infrastructure startup below still names only
        # db/redis/rustfs and does not activate the app profile before restoration.
        config = json.loads(command(base + ["--profile", "app", "config", "--format", "json"], stage="Compose validation"))
    except json.JSONDecodeError:
        raise SafeFailure("Compose JSON could not be parsed; no configuration was printed.") from None
    if config.get("name") != args.project_name:
        raise SafeFailure("Compose project name mismatch.")
    if not {"db", "redis", "rustfs", "backend", "screening", "web"}.issubset(config.get("services", {})):
        raise SafeFailure("Resolved Compose model must include all six submission services.")
    db_env = config["services"]["db"]["environment"]
    if db_env.get("POSTGRES_DB") != "postgres":
        raise SafeFailure("The database container must initialize only the postgres bootstrap database.")
    backend = config["services"]["backend"]
    if backend["environment"].get("POSTGRES_DB") != DATABASE:
        raise SafeFailure("The backend target must be terre_submission_20261117.")
    if len(backend["environment"].get("JWT_SECRET", "").encode("utf-8")) < 32:
        raise SafeFailure("Submission JWT secret must contain at least 32 UTF-8 bytes.")
    for service, suffix in (("backend", "backend"), ("screening", "screening"), ("web", "frontend")):
        context = Path(config["services"][service]["build"]["context"]).resolve()
        if context != args.source_dir / suffix:
            raise SafeFailure("TERRE_SOURCE_DIR does not match --source-dir.")
    for service in ("backend", "screening"):
        env = config["services"][service]["environment"]
        if env.get("LLM_PROVIDER") != "rules" or str(env.get("DOC_ANALYSIS_ENABLED")).lower() != "false":
            raise SafeFailure("External document AI must remain disabled in this package.")
        if env.get("LLM_API_KEY", "") or env.get("VWORLD_API_KEY", "") or env.get("OCR_WORKER_TOKEN", ""):
            raise SafeFailure("External service credentials must be empty in this package.")
    for volume in config.get("volumes", {}).values():
        if volume.get("external"):
            raise SafeFailure("External volume reuse is not supported.")
        if not volume.get("name", "").startswith(args.project_name + "_"):
            raise SafeFailure("All volumes must be scoped to the new project.")
    fresh_resources(args.project_name, config)
    return base, config, digest


def fresh_resources(project_name: str, config: dict) -> None:
    """Recheck under the daemon-wide project reservation immediately before writes."""
    label = "label=com.docker.compose.project=" + project_name
    existing = command(["docker", "ps", "-aq", "--filter", label], stage="Existing container check")
    if existing:
        raise SafeFailure("This project already has containers; choose a fresh project name. Nothing was deleted.")
    volumes = set(command(["docker", "volume", "ls", "--format", "{{.Name}}"], stage="Existing volume check").splitlines())
    if any(f"{project_name}_{name}" in volumes for name in VOLUMES):
        raise SafeFailure("This project's volumes already exist; refusing to reuse or overwrite them.")
    networks = command(["docker", "network", "ls", "-q", "--filter", label], stage="Existing network check")
    if networks:
        raise SafeFailure("This project's network already exists; choose a fresh project name.")
    sockets = []
    ports = []
    try:
        for service in ("db", "redis", "rustfs", "web"):
            bindings = config["services"][service].get("ports", [])
            if len(bindings) != 1 or bindings[0].get("host_ip") != "127.0.0.1":
                raise SafeFailure("All published ports must bind to 127.0.0.1 only.")
            port = int(bindings[0]["published"])
            if not 1024 <= port <= 65535 or port in ports:
                raise SafeFailure("Use distinct unprivileged submission ports.")
            sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
            if os.name == "nt":
                sock.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
            sockets.append(sock)
            sock.bind(("127.0.0.1", port))
            ports.append(port)
    except OSError:
        raise SafeFailure("A requested loopback port is already in use; no processes were stopped.") from None
    finally:
        for sock in sockets:
            sock.close()
    note(f"Fresh project/resources/ports verified: {project_name}.")


def reserve_project(project_name: str) -> str:
    """Docker enforces unique names atomically, also across shells/users/env-files."""
    image = "alpine:3.22"
    try:
        command(["docker", "image", "inspect", image], stage="Reservation image check")
    except SafeFailure:
        command(["docker", "pull", image], stage="Official reservation image download")
    ident = command([
        "docker", "container", "create", "--name", "terre-submission-lock-" + project_name,
        "--label", "terre.submission.purpose=project-reservation",
        "--label", "terre.submission.project=" + project_name,
        "--entrypoint", "/bin/true", image,
    ], stage="Exclusive project reservation (another restore may already hold this project)")
    if not re.fullmatch(r"[0-9a-f]{64}", ident):
        raise SafeFailure("Reservation did not return an exact container ID; refusing to continue.")
    note("Exclusive project reservation acquired; the reservation container is never started.")
    return ident


def release_project(ident: str) -> None:
    # Full, daemon-issued ID cannot refer to a replacement with the same name.
    if not re.fullmatch(r"[0-9a-f]{64}", ident):
        raise SafeFailure("Refusing to release an invalid reservation ID.")
    command(["docker", "container", "rm", ident], stage="Own project reservation release")
    note("Own project reservation released. Application resources were preserved.")


def healthy(base: list[str], services: tuple[str, ...], seconds: int = 300) -> None:
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        ready = True
        for name in services:
            ident = command(base + ["ps", "-q", name], stage="Container lookup")
            if not ident:
                ready = False
                continue
            state = command(["docker", "inspect", "--format",
                             "{{.State.Status}} {{if .State.Health}}{{.State.Health.Status}}{{end}}", ident],
                            stage="Container health check")
            if state not in ("running healthy", "running"):
                ready = False
        if ready:
            return
        time.sleep(3)
    raise SafeFailure("Service health wait expired. New resources remain for inspection; nothing was deleted.")


def sql(base: list[str], body: str, *, database: str = DATABASE) -> str:
    if database not in ("postgres", DATABASE):
        raise SafeFailure("Only the bootstrap or guarded submission database is allowed.")
    return command(base + ["exec", "-T", "db", "sh", "-c",
                           'exec psql -X -q -t -A -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d ' + database],
                   stage="Submission database operation", stdin=body)


def create_empty_target(base: list[str]) -> None:
    target_exists = sql(base, "SELECT count(*) FROM pg_database WHERE datname='terre_submission_20261117';",
                        database="postgres")
    if target_exists != "0":
        raise SafeFailure("The target database already exists; refusing to overwrite or drop it.")
    # PostGIS's initialized DB/template1 can already contain tiger/topology.
    # template0 is the clean base required for transactional pg_restore.
    sql(base, "CREATE DATABASE terre_submission_20261117 TEMPLATE template0;", database="postgres")
    empty = sql(base, "SELECT count(*) FROM pg_tables WHERE schemaname='public';")
    if empty != "0":
        raise SafeFailure("The newly created template0 target has public tables; refusing restore.")


def metadata(base: list[str]) -> dict:
    query = """SELECT json_build_object(
      'database',current_database(),
      'members',(SELECT count(*) FROM member),
      'organizations',(SELECT count(*) FROM organization),
      'sites',(SELECT count(*) FROM site),
      'roles',(SELECT json_object_agg(role,n) FROM (SELECT role,count(*) n FROM member GROUP BY role) x),
      'flywayVersion',(SELECT max(version::int) FROM flyway_schema_history WHERE success));"""
    try:
        result = json.loads(sql(base, query))
    except json.JSONDecodeError:
        raise SafeFailure("Restored database metadata is not valid JSON.") from None
    if (result.get("database") != DATABASE or result.get("members") != 3
            or result.get("organizations") != 1 or result.get("sites") != 2
            or result.get("roles") != {"ADMIN": 1, "CONSULTANT": 1, "CORP": 1}):
        raise SafeFailure("The restored teaching dataset does not match the expected 3 roles / 1 org / 2 sites.")
    return result


def password_input(args: argparse.Namespace) -> str:
    if args.demo_access_file:
        path = args.demo_access_file.resolve(strict=True)
        if inside(path, EXEC_DIR) or inside(path, args.source_dir):
            raise SafeFailure("Keep demo access files outside the submission package and source.")
        try:
            value = json.loads(path.read_text(encoding="utf-8-sig"))
            password = value["password"]
            if value.get("accounts") != {role: email for email, role in DEMO_ROLES.items()}:
                raise SafeFailure("Demo access file must name exactly the three submission teaching accounts.")
        except (ValueError, KeyError, TypeError):
            raise SafeFailure("Demo access JSON requires a string field named password; values were withheld.") from None
    else:
        if not sys.stdin.isatty():
            raise SafeFailure("Hidden input requires a terminal; use a private --demo-access-file for automation.")
        password = getpass.getpass("New password for the THREE teaching accounts (hidden): ")
        if password != getpass.getpass("Repeat new teaching password (hidden): "):
            raise SafeFailure("The two passwords did not match.")
    if not isinstance(password, str) or not 12 <= len(password.encode("utf-8")) <= 72 or "\0" in password:
        raise SafeFailure("Use a new teaching password of 12-72 UTF-8 bytes.")
    return password


def reset_passwords(base: list[str], password: str) -> None:
    # Secret exists only in process memory and psql stdin, never CLI/log/report.
    encoded = password.encode("utf-8").hex()
    statement = """BEGIN;
SET LOCAL client_min_messages=warning;
CREATE EXTENSION IF NOT EXISTS pgcrypto;
DO $guard$ BEGIN
 IF current_database() <> 'terre_submission_20261117'
 OR (SELECT count(*) FROM member) <> 3
 OR (SELECT count(*) FROM member WHERE status='ACTIVE' AND
   ((email='admin@demo.terre.test' AND role='ADMIN') OR
    (email='consultant@demo.terre.test' AND role='CONSULTANT') OR
    (email='corp@demo.terre.test' AND role='CORP'))) <> 3
 THEN RAISE EXCEPTION 'Teaching-account guard failed'; END IF;
END $guard$;
UPDATE member SET password_hash=crypt(convert_from(decode('""" + encoded + """','hex'),'UTF8'),gen_salt('bf',12))
WHERE email IN ('admin@demo.terre.test','consultant@demo.terre.test','corp@demo.terre.test');
COMMIT;
"""
    sql(base, statement)
    note("Only the three guarded teaching-account password hashes were reset; no password was printed.")


def http_status(url: str) -> int:
    try:
        with urlopen(url, timeout=15) as response:
            return response.status
    except HTTPError as error:
        return error.code


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source-dir", required=True, type=Path)
    parser.add_argument("--env-file", required=True, type=Path,
                        help="Existing submission-only environment file OUTSIDE exec/ and source")
    parser.add_argument("--project-name", required=True)
    parser.add_argument("--dump-file", type=Path, default=EXEC_DIR / "db" / "terre_submission_20261117.dump")
    parser.add_argument("--preflight-only", action="store_true", help="Read-only validation; create no Docker resources")
    parser.add_argument("--demo-access-file", type=Path,
                        help="Optional private JSON with password field, outside package; otherwise prompt without echo")
    args = parser.parse_args()
    reservation_id = None
    try:
        base, config, digest = preflight(args)
        if args.preflight_only:
            note("Preflight passed. No containers, networks, volumes, or databases were created.")
            return 0
        reservation_id = reserve_project(args.project_name)
        fresh_resources(args.project_name, config)
        password = password_input(args)
        note("Starting ONLY this new project's database/Redis/object storage.")
        command(base + ["up", "-d", "db", "redis", "rustfs"], stage="New infrastructure startup")
        healthy(base, ("db", "redis", "rustfs"))
        create_empty_target(base)
        ident = command(base + ["ps", "-q", "db"], stage="New database lookup")
        target = ident + ":/tmp/terre-submission.dump"
        command(["docker", "cp", str(args.dump_file), target], stage="Dump copy to new database container")
        try:
            command(base + ["exec", "-T", "db", "sh", "-c",
                            'exec pg_restore --exit-on-error --single-transaction --no-owner --no-privileges '
                            '-U "$POSTGRES_USER" -d terre_submission_20261117 /tmp/terre-submission.dump'],
                    stage="Transactional custom-format restore")
        finally:
            command(["docker", "exec", ident, "rm", "-f", "/tmp/terre-submission.dump"], stage="Temporary dump removal")
        before = metadata(base)
        note("Custom dump restored into fresh resources; expected teaching row counts verified.")
        reset_passwords(base, password)
        password = ""
        note("Building the three app images from the verified source (may download public base images).")
        command(base + ["--profile", "app", "build", "backend", "screening", "web"], stage="Pinned application image build")
        command(base + ["--profile", "app", "up", "-d", "--no-build"], stage="Restored application startup")
        healthy(base, ("db", "redis", "rustfs", "backend", "screening", "web"))
        port = config["services"]["web"]["ports"][0]["published"]
        origin = f"http://127.0.0.1:{port}"
        statuses = {"login": http_status(origin + "/login"), "anonymousMe": http_status(origin + "/api/v1/renewal/me")}
        if statuses != {"login": 200, "anonymousMe": 401}:
            raise SafeFailure("Application HTTP checks failed; new resources remain for inspection.")
        after = metadata(base)
        if before != after:
            raise SafeFailure("Teaching row counts or migration version changed during app startup.")
        report = {
            "atUtc": datetime.now(timezone.utc).isoformat(), "project": args.project_name,
            "sourceCommit": SOURCE_COMMIT, "dumpSha256": digest, "metadata": after,
            "http": statuses, "origin": origin, "demoPasswordHashesReset": 3,
            "externalAiEnabled": False, "satelliteEnabled": False, "ocrEnabled": False,
            "productionConnected": False,
            "projectReservation": "Docker daemon atomic container name; held until the final cleanup",
            "imagesBuiltFromVerifiedSource": True,
        }
        report_path = args.env_file.parent / (args.project_name + "-restore-report.json")
        if report_path.exists():
            raise SafeFailure("Restore report already exists; refusing to overwrite it.")
        report_path.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        note(f"Restore/application check passed: {origin}; report={report_path}")
        note("Use the newly entered teaching password; existing production data and credentials were never used.")
        return 0
    except (SafeFailure, FileNotFoundError, PermissionError) as error:
        note("STOP: " + (str(error) if isinstance(error, SafeFailure) else "A required local path is unavailable."))
        return 1
    except KeyboardInterrupt:
        note("Stopped by user. Existing/new Docker resources were not automatically removed.")
        return 130
    finally:
        if reservation_id:
            try:
                release_project(reservation_id)
            except SafeFailure:
                note("WARNING: own reservation could not be released. Inspect it before choosing this project name again.")


if __name__ == "__main__":
    raise SystemExit(main())
