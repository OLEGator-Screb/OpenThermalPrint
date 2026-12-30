# OpenThermalPrint anonymous feedback server

Small Python 3 standard-library server that collects anonymous feedback from the
OpenThermalPrint Android app. It listens on `127.0.0.1:8100` by default and is
meant to be exposed only through an HTTPS reverse proxy, for example:

- Public endpoint: `https://sqroot.tech/api/feedback`
- Health check: `https://sqroot.tech/api/feedback/health`
- Token-protected export: `https://sqroot.tech/api/feedback/export`

Deploy this service on the `sqroot.tech` host behind its existing web server.
The app should send feedback to `https://sqroot.tech/api/feedback`.

## Requirements

- Python 3 (standard library only, no third-party packages)
- A reverse proxy (nginx example below)
- No external network access is required by the server itself

## Running

From the repository root:

```sh
python3 server/otp_feedback.py
```

The server binds to `127.0.0.1:8100`. To use a different port:

```sh
python3 server/otp_feedback.py 8200
```

Storage defaults to `server/data/feedback.jsonl` (created automatically). Run the
test suite with:

```sh
python3 -m unittest discover -s server -p 'test_*.py' -v
```

## Environment variables

| Variable | Purpose | Default |
| --- | --- | --- |
| `OTP_FEEDBACK_LOG` | Path to the JSONL storage file. Parent directories are created on demand. | `server/data/feedback.jsonl` |
| `OTP_FEEDBACK_TOKEN` | Bearer token required by `GET /api/feedback/export`. If unset or empty, the export endpoint returns `404` and is never exposed. | unset (export disabled) |

Example:

```sh
OTP_FEEDBACK_LOG=/var/lib/otp-feedback/feedback.jsonl \
OTP_FEEDBACK_TOKEN='replace-with-a-long-random-token' \
python3 server/otp_feedback.py
```

Keep the token out of version control, command history where practical, and
world-readable files. Generate it with a password manager or a cryptographically
secure random source.

## API contract

### `POST /api/feedback`

Also accepts `POST /api/feedback/`.

Headers:

- `Content-Type: application/json` (a charset parameter such as
  `application/json; charset=utf-8` is accepted)
- Request body must be at most `524288` bytes (512 KiB), so a maximum-size
  optional diagnostic `log` fits inside the JSON body

Request body: a JSON object with the required fields `answer`, `app_version`,
`app_build`, and `printer_model`, optionally plus `log`, and no extra keys (no
app settings, account, device ID, printer name, address, or label content):

```json
{
  "answer": "yes",
  "app_version": "1.2.2",
  "app_build": 15,
  "printer_model": "Phomemo M220"
}
```

Failed-print feedback (`"answer":"no"`) may include an optional `log` field
with client-redacted diagnostic output:

```json
{
  "answer": "no",
  "app_version": "1.2.2",
  "app_build": 15,
  "printer_model": "Phomemo M220",
  "log": "2026-01-31 12:34:50 INFO connect: ok\n2026-01-31 12:34:55 ERROR write: timeout\n"
}
```

`log` is only allowed when `answer` is `"no"`. Sending `log` with
`"answer":"yes"` is rejected with `400`.

Field rules:

| Field | Type | Rules |
| --- | --- | --- |
| `answer` | string | Exactly `"yes"` or `"no"` |
| `app_version` | string | Non-empty, at most 40 characters; letters, digits, `.`, `_`, `+`, `-`, and space only |
| `app_build` | integer | Not boolean; `0` to `2147483647` |
| `printer_model` | string | Non-empty, at most 120 characters, no control characters |
| `log` | string | Optional; only allowed when `answer` is `"no"`; non-empty and not whitespace-only; no control characters except `\n`, `\r`, `\t`; at most `131072` UTF-8 bytes (128 KiB); stored unchanged |

Responses:

| Status | Body | Meaning |
| --- | --- | --- |
| `201` | `{"ok":true}` | Stored |
| `400` | `{"ok":false,"error":"..."}` | Invalid headers, JSON, fields, or types |
| `413` | `{"ok":false,"error":"payload too large"}` | Body exceeds 524288 bytes (512 KiB) |
| `429` | `{"ok":false,"error":"rate limited"}` | More than 20 requests in 10 minutes from one client; includes `Retry-After` |

All responses are JSON with `Content-Type: application/json; charset=utf-8`,
`Cache-Control: no-store`, and `X-Content-Type-Options: nosniff`.

On success the server appends one UTF-8 JSON line containing the validated
fields (including `log` when present) plus a server-generated `received_at` UTC
timestamp (`YYYY-MM-DDTHH:MM:SSZ`) to the JSONL file. For example:

```json
{"received_at":"2026-01-31T12:34:56Z","answer":"yes","app_version":"1.2.2","app_build":15,"printer_model":"Phomemo M220"}
```

A failed-print record with a log looks like:

```json
{"received_at":"2026-01-31T12:36:02Z","answer":"no","app_version":"1.2.2","app_build":15,"printer_model":"Phomemo M220","log":"2026-01-31 12:34:50 INFO connect: ok\n2026-01-31 12:34:55 ERROR write: timeout\n"}
```

### `GET /api/feedback/health`

Also accepts `/api/feedback/health/`. Returns `200` with `{"ok":true}`.

### `GET /api/feedback/export`

Also accepts `/api/feedback/export/`. Requires the header:

```http
Authorization: Bearer <OTP_FEEDBACK_TOKEN>
```

- If `OTP_FEEDBACK_TOKEN` is unset or empty: `404` with
  `{"ok":false,"error":"not found"}`.
- If the token is missing or wrong: `401` with
  `{"ok":false,"error":"unauthorized"}`.
- If authorized: `200` with the stored JSONL content as
  `text/plain; charset=utf-8` and `Cache-Control: no-store`.

Extract failed-print logs from the export with `jq`:

```sh
curl -fsS -H "Authorization: Bearer $OTP_FEEDBACK_TOKEN" \
  https://sqroot.tech/api/feedback/export \
  | jq -r 'select(.answer == "no" and has("log")) | .log' > diagnostic-logs.txt
```

## Privacy guarantees

- The JSONL file stores only the validated feedback fields (including the
  optional `log` when present) and the server-generated `received_at`
  timestamp. It never stores IP addresses, `User-Agent`, request headers,
  cookies, or device identifiers.
- Diagnostic logs are redacted on the client before upload and are stored
  unchanged by the server; the server does not inspect or augment their
  contents. Treat stored logs as potentially sensitive and apply the same
  retention/access controls as other feedback.
- The server does not write per-request access logs. Malformed requests and
  handler errors are also not logged with client addresses.
- Rate limiting is in memory only. Each client IP is hashed with a random
  per-process salt before being used as a dictionary key; the raw IP is not kept
  in the rate-limit table, and rate-limit state is never written to disk.
- The export endpoint is disabled unless `OTP_FEEDBACK_TOKEN` is configured, and
  its response is marked `no-store`.
- The storage file should be readable only by the service account running the
  server. Back up or rotate it according to your data-retention policy; deleting
  old lines is sufficient to discard old feedback.

Because the server runs behind nginx, configure the proxy not to write access
logs for the feedback locations (or otherwise ensure client IPs are not logged
with the request body). The example below sets `access_log off;` for both exact
and prefix feedback locations.

## nginx reverse-proxy example

Place inside the `server { listen 443 ssl; server_name sqroot.tech; ... }` block
(the exact location handles `/api/feedback` and the prefix location handles
`/api/feedback/...` including health and export):

```nginx
location = /api/feedback {
    access_log off;
    client_max_body_size 512k;
    proxy_pass http://127.0.0.1:8100;
    proxy_http_version 1.1;
    proxy_set_header Host $host;
    proxy_set_header X-Real-IP $remote_addr;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_set_header Authorization $http_authorization;
}

location /api/feedback/ {
    access_log off;
    client_max_body_size 512k;
    proxy_pass http://127.0.0.1:8100;
    proxy_http_version 1.1;
    proxy_set_header Host $host;
    proxy_set_header X-Real-IP $remote_addr;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_set_header Authorization $http_authorization;
}
```

`X-Real-IP` is used only to distinguish clients for the in-memory rate limit; it
is hashed in memory and never persisted. Make sure nginx overwrites `X-Real-IP`
with `$remote_addr` so clients cannot spoof it. Do not enable nginx request-body
logging for these locations.

## systemd unit example

Adjust the paths, user, and token file location for the deployment on
`sqroot.tech`. Keep the environment file readable only by root/service account.

```ini
[Unit]
Description=OpenThermalPrint anonymous feedback server
After=network.target

[Service]
Type=simple
User=otp-feedback
Group=otp-feedback
WorkingDirectory=/opt/otp-feedback
EnvironmentFile=-/etc/otp-feedback/otp-feedback.env
ExecStart=/usr/bin/python3 /opt/otp-feedback/otp_feedback.py 8100
Restart=on-failure
RestartSec=5
NoNewPrivileges=yes
PrivateTmp=yes
ProtectSystem=strict
ProtectHome=yes
ReadWritePaths=/var/lib/otp-feedback

[Install]
WantedBy=multi-user.target
```

Example environment file content (use a real random token in production):

```sh
OTP_FEEDBACK_LOG=/var/lib/otp-feedback/feedback.jsonl
OTP_FEEDBACK_TOKEN=replace-with-a-long-random-token
```
