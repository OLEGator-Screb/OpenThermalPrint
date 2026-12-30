#!/usr/bin/env python3
"""Anonymous feedback endpoint for OpenThermalPrint.

Python 3 standard library only. Intended to run on 127.0.0.1 behind an nginx
reverse proxy at https://sqroot.tech/api/feedback.

The optional diagnostic ``log`` field is accepted only when ``answer`` is
``"no"`` (failed-print feedback). Logs are expected to be redacted on the client
and are validated (non-empty, no disallowed control characters, UTF-8 byte
length <= ``MAX_LOG_BYTES``) and stored unchanged. Request bodies are capped at
``MAX_BODY_BYTES`` (512 KiB) so a maximum-size log fits inside the JSON body.

Privacy properties:
- Only the validated feedback fields (including the optional client-redacted
  diagnostic log) and a server-generated UTC timestamp are written to the
  JSONL log.
- No IP address, User-Agent, headers, cookies, or device identifiers are
  persisted or logged.
- Rate limiting keeps only a salted SHA-256 hash of the client IP in memory;
  the raw IP is never stored in the rate-limit table and nothing is persisted.
- Per-request access logs are suppressed.
"""

from __future__ import annotations

import hashlib
import hmac
import json
import math
import os
import re
import secrets
import sys
import threading
import time
import unicodedata
from collections import deque
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlsplit

MAX_BODY_BYTES = 512 * 1024
MAX_LOG_BYTES = 128 * 1024
MAX_APP_BUILD = 2_147_483_647

DEFAULT_HOST = "127.0.0.1"
DEFAULT_PORT = 8100
DEFAULT_RATE_LIMIT = 20
DEFAULT_RATE_WINDOW = 600.0  # seconds

TOP_LEVEL_KEYS = frozenset(
    {
        "answer",
        "app_version",
        "app_build",
        "printer_model",
    }
)
ALLOWED_KEYS = TOP_LEVEL_KEYS | frozenset({"log"})

ALLOWED_ANSWERS = frozenset({"yes", "no"})
APP_VERSION_RE = re.compile(r"[A-Za-z0-9._+ -]{1,40}")
LOG_ALLOWED_CONTROL_CHARS = frozenset("\n\r\t")


class ValidationError(ValueError):
    """Raised when a feedback payload does not satisfy the API contract."""


class DuplicateKeyError(ValueError):
    """Raised when a JSON object contains the same key more than once."""


def _has_control_characters(value: str) -> bool:
    return any(unicodedata.category(ch) == "Cc" for ch in value)


def _has_disallowed_log_control_characters(value: str) -> bool:
    return any(
        unicodedata.category(ch) == "Cc"
        and ch not in LOG_ALLOWED_CONTROL_CHARS
        for ch in value
    )


def _validate_log(value: object) -> str:
    if not isinstance(value, str):
        raise ValidationError("log must be a string")
    if not value.strip():
        raise ValidationError("log must not be empty or whitespace-only")
    if _has_disallowed_log_control_characters(value):
        raise ValidationError("log must not contain control characters")
    try:
        encoded = value.encode("utf-8")
    except UnicodeEncodeError:
        raise ValidationError("log must be valid Unicode") from None
    if len(encoded) > MAX_LOG_BYTES:
        raise ValidationError("log is too large")
    return value


def _require_string(
    value: object,
    name: str,
    max_length: int,
    *,
    safe_pattern: re.Pattern[str] | None = None,
    forbid_controls: bool = False,
) -> str:
    if not isinstance(value, str):
        raise ValidationError(f"{name} must be a string")
    if len(value) == 0:
        raise ValidationError(f"{name} must not be empty")
    if len(value) > max_length:
        raise ValidationError(f"{name} is too long")
    if forbid_controls and _has_control_characters(value):
        raise ValidationError(f"{name} must not contain control characters")
    if safe_pattern is not None and safe_pattern.fullmatch(value) is None:
        raise ValidationError(f"{name} contains unsupported characters")
    return value


def validate_payload(payload: object) -> dict[str, object]:
    if not isinstance(payload, dict):
        raise ValidationError("body must be a JSON object")

    keys = set(payload.keys())
    missing = TOP_LEVEL_KEYS - keys
    if missing:
        raise ValidationError("missing field(s): " + ", ".join(sorted(missing)))
    unknown = keys - ALLOWED_KEYS
    if unknown:
        raise ValidationError(
            "unknown field(s): " + ", ".join(sorted(str(key) for key in unknown))
        )

    answer = payload["answer"]
    if not isinstance(answer, str) or answer not in ALLOWED_ANSWERS:
        raise ValidationError("answer must be 'yes' or 'no'")

    app_version = _require_string(
        payload["app_version"],
        "app_version",
        40,
        safe_pattern=APP_VERSION_RE,
    )

    app_build = payload["app_build"]
    if type(app_build) is not int:
        raise ValidationError("app_build must be an integer")
    if app_build < 0 or app_build > MAX_APP_BUILD:
        raise ValidationError("app_build is out of range")

    printer_model = _require_string(
        payload["printer_model"], "printer_model", 120, forbid_controls=True
    )

    clean: dict[str, object] = {
        "answer": answer,
        "app_version": app_version,
        "app_build": app_build,
        "printer_model": printer_model,
    }

    if "log" in payload:
        if answer != "no":
            raise ValidationError("log is only allowed when answer is 'no'")
        clean["log"] = _validate_log(payload["log"])

    return clean


def _reject_duplicate_keys(pairs: list[tuple[str, object]]) -> dict[str, object]:
    result: dict[str, object] = {}
    for key, value in pairs:
        if key in result:
            raise DuplicateKeyError(f"duplicate field: {key}")
        result[key] = value
    return result


def _reject_json_constant(value: str) -> object:
    raise ValueError(f"invalid JSON constant: {value}")


def parse_json_body(raw: bytes) -> object:
    try:
        text = raw.decode("utf-8")
    except UnicodeDecodeError as exc:
        raise ValidationError("body must be valid UTF-8") from exc
    try:
        return json.loads(
            text,
            object_pairs_hook=_reject_duplicate_keys,
            parse_constant=_reject_json_constant,
        )
    except DuplicateKeyError as exc:
        raise ValidationError(str(exc)) from exc
    except (json.JSONDecodeError, ValueError):
        raise ValidationError("invalid JSON") from None


def utc_now_iso() -> str:
    return (
        datetime.now(timezone.utc)
        .isoformat(timespec="seconds")
        .replace("+00:00", "Z")
    )


def default_log_path() -> Path:
    return Path(__file__).resolve().parent / "data" / "feedback.jsonl"


class RateLimiter:
    """In-memory sliding-window rate limiter keyed by salted IP hashes."""

    def __init__(self, limit: int, window_seconds: float) -> None:
        self.limit = limit
        self.window = float(window_seconds)
        self._salt = secrets.token_bytes(32)
        self._hits: dict[bytes, deque[float]] = {}
        self._lock = threading.Lock()

    def _key(self, client_ip: str) -> bytes:
        return hashlib.sha256(
            self._salt + client_ip.encode("utf-8", "surrogatepass")
        ).digest()

    def check(self, client_ip: str) -> int | None:
        """Record a request. Return None if allowed, else Retry-After seconds."""
        now = time.monotonic()
        key = self._key(client_ip)
        with self._lock:
            hits = self._hits.get(key)
            if hits is None:
                hits = deque()
                self._hits[key] = hits

            cutoff = now - self.window
            while hits and hits[0] <= cutoff:
                hits.popleft()

            if len(hits) >= self.limit:
                retry_after = max(
                    1, int(math.ceil(self.window - (now - hits[0])))
                )
                return retry_after

            hits.append(now)
            if len(self._hits) > 4096:
                self._prune(now)
            return None

    def _prune(self, now: float) -> None:
        cutoff = now - self.window
        stale = [
            key
            for key, hits in self._hits.items()
            if not hits or hits[-1] <= cutoff
        ]
        for key in stale:
            del self._hits[key]


def _coerce_rate_limit(rate_limit: object) -> tuple[int, float]:
    if rate_limit is None:
        return DEFAULT_RATE_LIMIT, DEFAULT_RATE_WINDOW
    if isinstance(rate_limit, (tuple, list)):
        if len(rate_limit) != 2:
            raise ValueError("rate_limit sequence must be (limit, window_seconds)")
        limit, window = rate_limit
    else:
        limit, window = rate_limit, DEFAULT_RATE_WINDOW

    if isinstance(limit, bool) or not isinstance(limit, int) or limit < 1:
        raise ValueError("rate_limit must be a positive integer")
    if (
        isinstance(window, bool)
        or not isinstance(window, (int, float))
        or window <= 0
    ):
        raise ValueError("rate_limit window must be a positive number")
    return limit, float(window)


class FeedbackHTTPServer(ThreadingHTTPServer):
    daemon_threads = True
    allow_reuse_address = True

    def handle_error(self, request, client_address) -> None:
        # Never log request details or client addresses, even on failures.
        return


class FeedbackHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server_version = "OTPFeedback"
    sys_version = ""

    # Suppress per-request access logging (would contain client IPs).
    def log_message(self, format, *args) -> None:  # noqa: A002
        return

    def log_error(self, format, *args) -> None:  # noqa: A002
        return

    # -- Response helpers -------------------------------------------------

    def _respond(
        self,
        status: int,
        body: bytes,
        content_type: str,
        extra_headers: dict[str, str] | None = None,
        *,
        head: bool = False,
        close: bool = False,
    ) -> None:
        if close:
            self.close_connection = True
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        if extra_headers:
            for name, value in extra_headers.items():
                self.send_header(name, value)
        if close:
            self.send_header("Connection", "close")
        self.end_headers()
        if not head and body:
            self.wfile.write(body)

    def _send_json(
        self,
        status: int,
        payload: dict[str, object],
        extra_headers: dict[str, str] | None = None,
        *,
        head: bool = False,
        close: bool = False,
    ) -> None:
        body = json.dumps(
            payload, ensure_ascii=False, separators=(",", ":")
        ).encode("utf-8")
        self._respond(
            status,
            body,
            "application/json; charset=utf-8",
            extra_headers,
            head=head,
            close=close,
        )

    # -- Request helpers --------------------------------------------------

    def _handle_safely(self, handler) -> None:
        try:
            handler()
        except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError):
            self.close_connection = True
        except Exception:
            self.close_connection = True
            try:
                self._send_json(
                    500, {"ok": False, "error": "internal error"}, close=True
                )
            except Exception:
                pass

    def _normalized_path(self) -> str:
        path = urlsplit(self.path).path
        return path.rstrip("/") or "/"

    def _client_ip(self) -> str:
        # Behind nginx, X-Real-IP is set by the reverse proxy to the client
        # address. It is only hashed in memory for rate limiting and is never
        # written to the log or any response.
        real_ip = self.headers.get("X-Real-IP")
        if real_ip:
            candidate = real_ip.strip()
            if (
                candidate
                and len(candidate) <= 64
                and not any(
                    ch.isspace() or unicodedata.category(ch) == "Cc"
                    for ch in candidate
                )
            ):
                return candidate
        if self.client_address:
            return str(self.client_address[0])
        return ""

    def _content_type_is_json(self) -> bool:
        value = self.headers.get("Content-Type")
        if not value:
            return False
        media_type = value.split(";", 1)[0].strip().lower()
        return media_type == "application/json"

    def _read_body(self) -> bytes | None:
        transfer_encoding = (self.headers.get("Transfer-Encoding") or "").strip()
        if transfer_encoding:
            self._send_json(
                400,
                {"ok": False, "error": "unsupported transfer encoding"},
                close=True,
            )
            return None

        raw_length = self.headers.get("Content-Length")
        if raw_length is None:
            self._send_json(
                411, {"ok": False, "error": "content length required"}, close=True
            )
            return None
        try:
            length = int(raw_length.strip())
        except (TypeError, ValueError):
            self._send_json(
                400, {"ok": False, "error": "invalid content length"}, close=True
            )
            return None
        if length < 0:
            self._send_json(
                400, {"ok": False, "error": "invalid content length"}, close=True
            )
            return None
        if length > MAX_BODY_BYTES:
            self._send_json(
                413, {"ok": False, "error": "payload too large"}, close=True
            )
            return None
        if length == 0:
            return b""

        data = self.rfile.read(length)
        if len(data) != length:
            self._send_json(
                400, {"ok": False, "error": "incomplete body"}, close=True
            )
            return None
        return bytes(data)

    def _append_record(self, record: dict[str, object]) -> None:
        line = (
            json.dumps(record, ensure_ascii=False, separators=(",", ":")) + "\n"
        ).encode("utf-8")
        with self.server.append_lock:
            log_path = self.server.log_path
            log_path.parent.mkdir(parents=True, exist_ok=True)
            with open(log_path, "ab") as handle:
                handle.write(line)
                handle.flush()
                os.fsync(handle.fileno())

    # -- Routes -----------------------------------------------------------

    def _handle_feedback_post(self) -> None:
        retry_after = self.server.rate_limiter.check(self._client_ip())
        if retry_after is not None:
            self._send_json(
                429,
                {"ok": False, "error": "rate limited"},
                {"Retry-After": str(retry_after)},
                close=True,
            )
            return

        raw_body = self._read_body()
        if raw_body is None:
            return

        if not self._content_type_is_json():
            self._send_json(
                400,
                {"ok": False, "error": "content type must be application/json"},
                close=True,
            )
            return

        try:
            parsed = parse_json_body(raw_body)
            clean = validate_payload(parsed)
        except ValidationError as exc:
            self._send_json(400, {"ok": False, "error": str(exc)})
            return

        record = {"received_at": utc_now_iso(), **clean}
        self._append_record(record)
        self._send_json(201, {"ok": True})

    def _handle_health(self) -> None:
        self._send_json(200, {"ok": True})

    def _handle_export(self) -> None:
        token = self.server.admin_token
        if not token:
            self._send_json(404, {"ok": False, "error": "not found"})
            return

        authorization = self.headers.get("Authorization") or ""
        scheme, separator, credentials = authorization.partition(" ")
        if (
            not separator
            or scheme.lower() != "bearer"
            or not credentials.strip()
        ):
            self._send_json(
                401,
                {"ok": False, "error": "unauthorized"},
                {"WWW-Authenticate": "Bearer"},
            )
            return

        provided = credentials.strip()
        if not hmac.compare_digest(
            provided.encode("utf-8"), token.encode("utf-8")
        ):
            self._send_json(
                401,
                {"ok": False, "error": "unauthorized"},
                {"WWW-Authenticate": "Bearer"},
            )
            return

        with self.server.append_lock:
            try:
                body = self.server.log_path.read_bytes()
            except FileNotFoundError:
                body = b""
        self._respond(200, body, "text/plain; charset=utf-8")

    def _handle_get(self) -> None:
        path = self._normalized_path()
        if path == "/api/feedback/health":
            self._handle_health()
            return
        if path == "/api/feedback/export":
            self._handle_export()
            return
        if path == "/api/feedback":
            self._send_json(
                405,
                {"ok": False, "error": "method not allowed"},
                {"Allow": "POST"},
            )
            return
        self._send_json(404, {"ok": False, "error": "not found"})

    def _handle_post(self) -> None:
        path = self._normalized_path()
        if path == "/api/feedback":
            self._handle_feedback_post()
            return
        if path in ("/api/feedback/health", "/api/feedback/export"):
            self._send_json(
                405,
                {"ok": False, "error": "method not allowed"},
                {"Allow": "GET"},
            )
            return
        self._send_json(404, {"ok": False, "error": "not found"})

    def _handle_other_method(self, *, head: bool = False) -> None:
        path = self._normalized_path()
        if path == "/api/feedback":
            self._send_json(
                405,
                {"ok": False, "error": "method not allowed"},
                {"Allow": "POST"},
                head=head,
            )
            return
        if path in ("/api/feedback/health", "/api/feedback/export"):
            self._send_json(
                405,
                {"ok": False, "error": "method not allowed"},
                {"Allow": "GET"},
                head=head,
            )
            return
        self._send_json(
            404,
            {"ok": False, "error": "not found"},
            head=head,
        )

    def do_GET(self) -> None:  # noqa: N802
        self._handle_safely(self._handle_get)

    def do_POST(self) -> None:  # noqa: N802
        self._handle_safely(self._handle_post)

    def do_HEAD(self) -> None:  # noqa: N802
        self._handle_safely(lambda: self._handle_other_method(head=True))

    def do_PUT(self) -> None:  # noqa: N802
        self._handle_safely(self._handle_other_method)

    def do_PATCH(self) -> None:  # noqa: N802
        self._handle_safely(self._handle_other_method)

    def do_DELETE(self) -> None:  # noqa: N802
        self._handle_safely(self._handle_other_method)

    def do_OPTIONS(self) -> None:  # noqa: N802
        self._handle_safely(self._handle_other_method)


def create_server(
    host: str = DEFAULT_HOST,
    port: int = DEFAULT_PORT,
    log_path: str | os.PathLike[str] | None = None,
    admin_token: str | None = None,
    rate_limit: object = DEFAULT_RATE_LIMIT,
) -> FeedbackHTTPServer:
    """Create and bind a feedback server without starting its event loop."""
    if log_path is None:
        env_log_path = (os.environ.get("OTP_FEEDBACK_LOG") or "").strip()
        resolved_log_path = (
            Path(env_log_path) if env_log_path else default_log_path()
        )
    else:
        resolved_log_path = Path(log_path)

    if admin_token is None:
        token = (os.environ.get("OTP_FEEDBACK_TOKEN") or "").strip()
    else:
        token = str(admin_token).strip() if admin_token else ""

    limit, window = _coerce_rate_limit(rate_limit)
    resolved_log_path.parent.mkdir(parents=True, exist_ok=True)

    server = FeedbackHTTPServer((host, int(port)), FeedbackHandler)
    server.log_path = resolved_log_path
    server.admin_token = token
    server.append_lock = threading.Lock()
    server.rate_limiter = RateLimiter(limit, window)
    return server


def _parse_port(argv: list[str]) -> int:
    if len(argv) > 2:
        raise SystemExit("usage: otp_feedback.py [port]")
    if len(argv) == 1:
        return DEFAULT_PORT
    try:
        port = int(argv[1])
    except ValueError:
        raise SystemExit("usage: otp_feedback.py [port]") from None
    if not 1 <= port <= 65535:
        raise SystemExit("port must be between 1 and 65535")
    return port


def main(argv: list[str] | None = None) -> int:
    args = sys.argv if argv is None else argv
    port = _parse_port(args)
    server = create_server(DEFAULT_HOST, port)
    bound_port = server.server_address[1]
    print(
        f"OpenThermalPrint feedback server listening on "
        f"http://{DEFAULT_HOST}:{bound_port}",
        flush=True,
    )
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
