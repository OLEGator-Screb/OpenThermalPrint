"""Tests for the OpenThermalPrint anonymous feedback server (stdlib only)."""

from __future__ import annotations

import contextlib
import io
import json
import os
import sys
import tempfile
import threading
import unittest
import urllib.error
import urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import otp_feedback


def make_valid_payload() -> dict:
    return {
        "answer": "yes",
        "app_version": "1.0.2",
        "app_build": 102,
        "printer_model": "Xprinter XP-58",
    }


def make_failure_payload(log: object | None = None, *, include_log: bool = False) -> dict:
    payload = make_valid_payload()
    payload["answer"] = "no"
    if include_log:
        payload["log"] = log
    return payload


class FeedbackServerTests(unittest.TestCase):
    rate_limit = 15

    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.log_path = os.path.join(self._tmp.name, "nested", "feedback.jsonl")
        self.server, self.thread, self.base_url = self._start_server(
            self.log_path,
            admin_token="test-token",
            rate_limit=self.rate_limit,
        )
        self.addCleanup(self._stop_server, self.server, self.thread)

    def _start_server(self, log_path: str, admin_token: str, rate_limit):
        server = otp_feedback.create_server(
            "127.0.0.1",
            0,
            log_path=log_path,
            admin_token=admin_token,
            rate_limit=rate_limit,
        )
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        base_url = f"http://127.0.0.1:{server.server_address[1]}"
        return server, thread, base_url

    def _stop_server(self, server, thread) -> None:
        server.shutdown()
        server.server_close()
        thread.join(timeout=5)

    def request(
        self,
        method: str,
        path: str,
        *,
        payload: object | None = None,
        raw_body: bytes | str | None = None,
        headers: dict[str, str] | None = None,
        base_url: str | None = None,
    ):
        url = (base_url or self.base_url) + path
        request_headers = dict(headers or {})
        data: bytes | None = None
        if raw_body is not None:
            data = raw_body.encode("utf-8") if isinstance(raw_body, str) else raw_body
        elif payload is not None:
            data = json.dumps(payload).encode("utf-8")
            request_headers.setdefault("Content-Type", "application/json")
        request = urllib.request.Request(
            url, data=data, headers=request_headers, method=method
        )
        try:
            with urllib.request.urlopen(request, timeout=5) as response:
                response_headers = {
                    key.lower(): value for key, value in response.headers.items()
                }
                return response.status, response_headers, response.read()
        except urllib.error.HTTPError as exc:
            try:
                response_headers = {
                    key.lower(): value for key, value in exc.headers.items()
                }
                body = exc.read()
                return exc.code, response_headers, body
            finally:
                exc.close()

    def test_valid_post_stores_single_anonymous_line(self) -> None:
        payload = make_valid_payload()
        status, headers, body = self.request(
            "POST",
            "/api/feedback",
            payload=payload,
            headers={
                "User-Agent": "secret-test-agent/1.0",
                "X-Real-IP": "203.0.113.7",
                "X-Forwarded-For": "198.51.100.9",
                "Cookie": "session=secret-cookie",
            },
        )

        self.assertEqual(status, 201)
        self.assertEqual(json.loads(body), {"ok": True})
        self.assertEqual(headers.get("content-type"), "application/json; charset=utf-8")
        self.assertEqual(headers.get("cache-control"), "no-store")
        self.assertEqual(headers.get("x-content-type-options"), "nosniff")

        with open(self.log_path, "rb") as handle:
            raw_file = handle.read()
        text = raw_file.decode("utf-8")
        lines = text.splitlines()
        self.assertEqual(len(lines), 1)

        record = json.loads(lines[0])
        self.assertEqual(set(record), set(payload) | {"received_at"})
        self.assertEqual(record["answer"], payload["answer"])
        self.assertEqual(record["app_version"], payload["app_version"])
        self.assertEqual(record["app_build"], payload["app_build"])
        self.assertEqual(record["printer_model"], payload["printer_model"])
        self.assertRegex(
            record["received_at"], r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$"
        )

        forbidden = (
            "127.0.0.1",
            "203.0.113.7",
            "198.51.100.9",
            "secret-test-agent",
            "Python-urllib",
            "secret-cookie",
            "User-Agent",
            "X-Real-IP",
            "X-Forwarded-For",
            "Cookie",
        )
        for marker in forbidden:
            self.assertNotIn(marker, text)

    def test_failure_feedback_with_log_is_stored_and_exported(self) -> None:
        log_value = "connect: ok\r\nwrite: timeout\t(retry)\n"
        payload = make_failure_payload(log_value, include_log=True)
        status, headers, body = self.request(
            "POST",
            "/api/feedback",
            payload=payload,
            headers={
                "User-Agent": "secret-test-agent/1.0",
                "X-Real-IP": "203.0.113.7",
                "X-Forwarded-For": "198.51.100.9",
                "Cookie": "session=secret-cookie",
            },
        )

        self.assertEqual(status, 201)
        self.assertEqual(json.loads(body), {"ok": True})

        with open(self.log_path, "rb") as handle:
            raw_file = handle.read()
        text = raw_file.decode("utf-8")
        lines = text.splitlines()
        self.assertEqual(len(lines), 1)
        record = json.loads(lines[0])
        self.assertEqual(set(record), set(payload) | {"received_at"})
        self.assertEqual(record["answer"], "no")
        self.assertEqual(record["log"], log_value)
        self.assertRegex(
            record["received_at"], r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$"
        )

        status, _, export_body = self.request(
            "GET",
            "/api/feedback/export",
            headers={"Authorization": "Bearer test-token"},
        )
        self.assertEqual(status, 200)
        exported_record = json.loads(export_body.decode("utf-8").splitlines()[0])
        self.assertEqual(exported_record["log"], log_value)

        forbidden = (
            "127.0.0.1",
            "203.0.113.7",
            "198.51.100.9",
            "secret-test-agent",
            "Python-urllib",
            "secret-cookie",
            "User-Agent",
            "X-Real-IP",
            "X-Forwarded-For",
            "Cookie",
        )
        for marker in forbidden:
            self.assertNotIn(marker, text)
            self.assertNotIn(marker, export_body.decode("utf-8"))

    def test_failure_feedback_without_log_is_accepted(self) -> None:
        payload = make_failure_payload()
        status, _, body = self.request("POST", "/api/feedback", payload=payload)
        self.assertEqual(status, 201)
        self.assertEqual(json.loads(body), {"ok": True})
        with open(self.log_path, "r", encoding="utf-8") as handle:
            record = json.loads(handle.read().splitlines()[0])
        self.assertNotIn("log", record)
        self.assertEqual(record["answer"], "no")

    def test_log_rejected_for_answer_yes_and_writes_nothing(self) -> None:
        status, _, _ = self.request("POST", "/api/feedback", payload=make_valid_payload())
        self.assertEqual(status, 201)
        with open(self.log_path, "r", encoding="utf-8") as handle:
            before = handle.read()

        payload = make_valid_payload()
        payload["log"] = "should not be accepted"
        status, _, body = self.request("POST", "/api/feedback", payload=payload)
        self.assertEqual(status, 400)
        parsed = json.loads(body)
        self.assertIs(parsed.get("ok"), False)
        self.assertTrue(parsed.get("error"))

        payload = make_valid_payload()
        payload["log"] = None
        status, _, body = self.request("POST", "/api/feedback", payload=payload)
        self.assertEqual(status, 400)
        self.assertIs(json.loads(body).get("ok"), False)

        with open(self.log_path, "r", encoding="utf-8") as handle:
            after = handle.read()
        self.assertEqual(after, before)
        self.assertEqual(len(after.splitlines()), 1)

    def test_invalid_logs_rejected_and_nothing_written(self) -> None:
        invalid_logs: list[tuple[str, object]] = [
            ("null log", None),
            ("integer log", 123),
            ("list log", ["line"]),
            ("object log", {"line": "text"}),
            ("empty log", ""),
            ("whitespace-only log", " \n\t\r "),
            ("NUL in log", "bad\u0000nul"),
            ("C0 control in log", "bad\u0001ctrl"),
            ("DEL in log", "bad\u007fdel"),
            ("log over ASCII byte limit", "x" * (otp_feedback.MAX_LOG_BYTES + 1)),
            (
                "log over UTF-8 byte limit",
                "\u00e9" * (otp_feedback.MAX_LOG_BYTES // 2 + 1),
            ),
        ]

        for name, invalid_log in invalid_logs:
            with self.subTest(name=name):
                payload = make_failure_payload(invalid_log, include_log=True)
                status, _, body = self.request(
                    "POST", "/api/feedback", payload=payload
                )
                self.assertEqual(status, 400)
                parsed = json.loads(body)
                self.assertIs(parsed.get("ok"), False)
                self.assertIsInstance(parsed.get("error"), str)
                self.assertTrue(parsed["error"])

        self.assertFalse(
            os.path.exists(self.log_path),
            "rejected requests must not create or write the log file",
        )

    def test_max_size_log_is_accepted_at_boundary(self) -> None:
        self.assertEqual(otp_feedback.MAX_LOG_BYTES, 128 * 1024)
        self.assertEqual(otp_feedback.MAX_BODY_BYTES, 512 * 1024)
        log_value = "a" * otp_feedback.MAX_LOG_BYTES
        self.assertEqual(len(log_value.encode("utf-8")), otp_feedback.MAX_LOG_BYTES)
        payload = make_failure_payload(log_value, include_log=True)

        status, _, body = self.request("POST", "/api/feedback", payload=payload)
        self.assertEqual(status, 201)
        self.assertEqual(json.loads(body), {"ok": True})

        with open(self.log_path, "r", encoding="utf-8") as handle:
            record = json.loads(handle.read().splitlines()[0])
        self.assertEqual(record["log"], log_value)

        cleaned = otp_feedback.validate_payload(payload)
        self.assertEqual(cleaned["log"], log_value)

    def test_oversized_body_returns_413_and_writes_nothing(self) -> None:
        big_body = (
            b'{"answer":"no","padding":"'
            + b"x" * (otp_feedback.MAX_BODY_BYTES + 1)
            + b'"}'
        )
        self.assertGreater(len(big_body), otp_feedback.MAX_BODY_BYTES)

        status, headers, body = self.request(
            "POST",
            "/api/feedback",
            raw_body=big_body,
            headers={"Content-Type": "application/json"},
        )
        self.assertEqual(status, 413)
        self.assertEqual(
            json.loads(body), {"ok": False, "error": "payload too large"}
        )
        self.assertFalse(os.path.exists(self.log_path))

    def test_trailing_slash_and_health(self) -> None:
        status, headers, body = self.request(
            "POST",
            "/api/feedback/",
            payload=make_valid_payload(),
            headers={"Content-Type": "application/json; charset=utf-8"},
        )
        self.assertEqual(status, 201)
        self.assertEqual(json.loads(body), {"ok": True})

        for path in ("/api/feedback/health", "/api/feedback/health/"):
            with self.subTest(path=path):
                status, headers, body = self.request("GET", path)
                self.assertEqual(status, 200)
                self.assertEqual(json.loads(body), {"ok": True})
                self.assertEqual(
                    headers.get("content-type"), "application/json; charset=utf-8"
                )
                self.assertEqual(headers.get("cache-control"), "no-store")

    def test_invalid_requests_rejected_and_nothing_written(self) -> None:
        invalid_payloads: list[tuple[str, dict]] = []

        payload = make_valid_payload()
        payload["extra"] = "nope"
        invalid_payloads.append(("unknown top-level key", payload))

        payload = make_valid_payload()
        del payload["answer"]
        invalid_payloads.append(("missing top-level key", payload))

        payload = make_valid_payload()
        payload["answer"] = "maybe"
        invalid_payloads.append(("invalid answer", payload))

        payload = make_valid_payload()
        payload["app_build"] = True
        invalid_payloads.append(("boolean app_build", payload))

        payload = make_valid_payload()
        payload["app_build"] = "102"
        invalid_payloads.append(("string app_build", payload))

        payload = make_valid_payload()
        payload["app_version"] = "1.0/2"
        invalid_payloads.append(("unsafe app_version", payload))

        payload = make_valid_payload()
        payload["printer_model"] = ""
        invalid_payloads.append(("empty printer_model", payload))

        payload = make_valid_payload()
        payload["settings"] = {"theme": "system"}
        invalid_payloads.append(("settings must not be sent", payload))

        payload = make_valid_payload()
        payload["printer_model"] = "Printer\nInjected"
        invalid_payloads.append(("control character in printer_model", payload))

        invalid_payloads.append(("non-object JSON", [1, 2, 3]))

        for name, invalid in invalid_payloads:
            with self.subTest(name=name):
                status, headers, body = self.request(
                    "POST", "/api/feedback", payload=invalid
                )
                self.assertEqual(status, 400)
                parsed = json.loads(body)
                self.assertIs(parsed.get("ok"), False)
                self.assertIsInstance(parsed.get("error"), str)
                self.assertTrue(parsed["error"])

        status, headers, body = self.request(
            "POST",
            "/api/feedback",
            raw_body="{not valid json",
            headers={"Content-Type": "application/json"},
        )
        self.assertEqual(status, 400)
        self.assertIs(json.loads(body).get("ok"), False)

        status, headers, body = self.request(
            "POST",
            "/api/feedback",
            raw_body=json.dumps(make_valid_payload()),
            headers={"Content-Type": "text/plain"},
        )
        self.assertEqual(status, 400)
        self.assertIs(json.loads(body).get("ok"), False)

        self.assertFalse(
            os.path.exists(self.log_path),
            "rejected requests must not create or write the log file",
        )

    def test_oversized_body_rejected(self) -> None:
        big_body = json.dumps(
            {"answer": "yes", "padding": "x" * (otp_feedback.MAX_BODY_BYTES + 1000)}
        ).encode("utf-8")
        self.assertGreater(len(big_body), otp_feedback.MAX_BODY_BYTES)

        status, headers, body = self.request(
            "POST",
            "/api/feedback",
            raw_body=big_body,
            headers={"Content-Type": "application/json"},
        )
        self.assertIn(status, (400, 413))
        parsed = json.loads(body)
        self.assertIs(parsed.get("ok"), False)
        self.assertIsInstance(parsed.get("error"), str)
        self.assertTrue(parsed["error"])
        self.assertFalse(os.path.exists(self.log_path))

    def test_export_requires_token_and_returns_stored_lines(self) -> None:
        status, _, _ = self.request("POST", "/api/feedback", payload=make_valid_payload())
        self.assertEqual(status, 201)
        with open(self.log_path, "rb") as handle:
            stored = handle.read()
        self.assertTrue(stored.endswith(b"\n"))

        for path in ("/api/feedback/export", "/api/feedback/export/"):
            with self.subTest(path=path):
                status, _, body = self.request("GET", path)
                self.assertEqual(status, 401)
                self.assertIs(json.loads(body).get("ok"), False)

                status, _, body = self.request(
                    "GET", path, headers={"Authorization": "Bearer wrong-token"}
                )
                self.assertEqual(status, 401)
                self.assertIs(json.loads(body).get("ok"), False)

        status, headers, body = self.request(
            "GET",
            "/api/feedback/export",
            headers={"Authorization": "Bearer test-token"},
        )
        self.assertEqual(status, 200)
        self.assertEqual(body, stored)
        self.assertEqual(headers.get("content-type"), "text/plain; charset=utf-8")
        self.assertEqual(headers.get("cache-control"), "no-store")
        record = json.loads(body.decode("utf-8").splitlines()[0])
        self.assertEqual(record["answer"], "yes")
        self.assertIn("received_at", record)

    def test_export_disabled_when_token_not_configured(self) -> None:
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        log_path = os.path.join(tmp.name, "feedback.jsonl")
        server, thread, base_url = self._start_server(log_path, "", 5)
        self.addCleanup(self._stop_server, server, thread)

        status, _, body = self.request(
            "GET",
            "/api/feedback/export",
            headers={"Authorization": "Bearer anything"},
            base_url=base_url,
        )
        self.assertEqual(status, 404)
        self.assertIs(json.loads(body).get("ok"), False)

    def test_unknown_paths_and_methods_return_json_errors(self) -> None:
        cases = [
            ("GET", "/api/feedback", 405),
            ("POST", "/api/feedback/health", 405),
            ("POST", "/api/feedback/export", 405),
            ("PUT", "/api/feedback", 405),
            ("GET", "/nonexistent", 404),
            ("POST", "/nonexistent", 404),
        ]
        for method, path, expected in cases:
            with self.subTest(method=method, path=path):
                status, headers, body = self.request(method, path)
                self.assertEqual(status, expected)
                parsed = json.loads(body)
                self.assertIs(parsed.get("ok"), False)
                self.assertTrue(parsed.get("error"))
                self.assertTrue(
                    headers.get("content-type", "").startswith("application/json")
                )

    def test_rate_limit_returns_429(self) -> None:
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        log_path = os.path.join(tmp.name, "feedback.jsonl")
        server, thread, base_url = self._start_server(log_path, "test-token", 3)
        self.addCleanup(self._stop_server, server, thread)

        for attempt in range(3):
            status, _, body = self.request(
                "POST",
                "/api/feedback",
                payload=make_valid_payload(),
                base_url=base_url,
            )
            self.assertEqual(status, 201, f"request {attempt + 1} should be allowed")
            self.assertEqual(json.loads(body), {"ok": True})

        status, headers, body = self.request(
            "POST",
            "/api/feedback",
            payload=make_valid_payload(),
            base_url=base_url,
        )
        self.assertEqual(status, 429)
        self.assertEqual(json.loads(body), {"ok": False, "error": "rate limited"})
        retry_after = headers.get("retry-after")
        self.assertIsNotNone(retry_after)
        self.assertGreaterEqual(int(retry_after), 1)

        with open(log_path, "r", encoding="utf-8") as handle:
            self.assertEqual(len(handle.read().splitlines()), 3)

    def test_access_logs_are_suppressed(self) -> None:
        captured = io.StringIO()
        with contextlib.redirect_stderr(captured):
            status, _, _ = self.request("GET", "/api/feedback/health")
            self.assertEqual(status, 200)
            status, _, _ = self.request("GET", "/does-not-exist")
            self.assertEqual(status, 404)
        self.assertNotIn("127.0.0.1", captured.getvalue())


if __name__ == "__main__":
    unittest.main()
