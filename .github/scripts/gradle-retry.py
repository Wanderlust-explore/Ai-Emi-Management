#!/usr/bin/env python3
"""
Bounded retry wrapper for Gradle invocations hitting transient network errors
(HTTP 429, 502, 503, 504, socket timeouts, connection resets).

Design invariants:
- Max 3 attempts (configurable via MAX_ATTEMPTS) with exponential backoff (30s, 60s).
- Respects Retry-After headers when present (clamped to 5..180 seconds).
- NEVER retries deterministic Kotlin compilation, Lint, test-assertion, or Gradle variant-selection failures.
- Preserves full output logs for every attempt under LOG_DIR (/tmp/gradle-retry-logs).
- Exits with the exact non-zero exit code if all attempts fail.
- Never adds --refresh-dependencies or weakens TLS validation.
"""

from __future__ import annotations

import email.utils
import os
import re
import subprocess
import sys
import time
from datetime import datetime, timezone
from pathlib import Path

TRANSIENT_PATTERNS = [
    re.compile(r"status code\s+(?:429|502|503|504)\b", re.I),
    re.compile(r"\bHTTP\s+(?:429|502|503|504)\b", re.I),
    re.compile(r"Too Many Requests", re.I),
    re.compile(r"Bad Gateway", re.I),
    re.compile(r"Service Unavailable", re.I),
    re.compile(r"Gateway Timeout", re.I),
    re.compile(r"Read timed out", re.I),
    re.compile(r"Connect timed out", re.I),
    re.compile(r"Connection reset", re.I),
    re.compile(r"Connection refused", re.I),
    re.compile(r"SocketTimeoutException", re.I),
    re.compile(r"UnknownHostException", re.I),
    re.compile(r"No route to host", re.I),
    re.compile(r"Temporary failure in name resolution", re.I),
    re.compile(r"Premature EOF", re.I),
    re.compile(r"Transfer failed", re.I),
    re.compile(r"Could not (?:GET|HEAD)\s+https?://", re.I),
    re.compile(r"Received status code\s+(?:429|502|503|504)", re.I),
    re.compile(r"Could not download\b.*(?:timed out|429|502|503|504|reset|EOF)", re.I),
]

DETERMINISTIC_PATTERNS = [
    re.compile(r"^e:\s+file://", re.M),
    re.compile(r"Unresolved reference:", re.I),
    re.compile(r"Compilation error\. See log for more details", re.I),
    re.compile(r"There were failing tests\.", re.I),
    re.compile(r"Lint found \d+ errors", re.I),
    re.compile(r"Duplicate resources", re.I),
    re.compile(r"java\.lang\.AssertionError", re.I),
    re.compile(r"Cannot choose between the following variants", re.I),
    re.compile(r"No matching variant of", re.I),
    re.compile(r"No variants of .+ match the consumer attributes", re.I),
    re.compile(r"Multiple variants exist", re.I),
    re.compile(r"Could not determine the dependencies of task", re.I),
    re.compile(r"Failed to transform .+\.jar", re.I),
    re.compile(r"incompatible with the consumer attributes", re.I),
]

RETRY_AFTER_RE = re.compile(r"Retry-After\s*[:=]\s*([^\r\n]+)", re.I)


def parse_retry_after(output: str) -> int | None:
    match = RETRY_AFTER_RE.search(output)
    if not match:
        return None
    raw = match.group(1).strip().strip("'\"")
    if raw.isdigit():
        return max(5, min(180, int(raw)))
    try:
        dt = email.utils.parsedate_to_datetime(raw)
        if dt.tzinfo is None:
            dt = dt.replace(tzinfo=timezone.utc)
        delta = int((dt - datetime.now(timezone.utc)).total_seconds())
        return max(5, min(180, delta))
    except Exception:
        return None


def is_transient_failure(output: str) -> tuple[bool, str]:
    for pat in DETERMINISTIC_PATTERNS:
        m = pat.search(output)
        if m:
            return False, f"deterministic failure matched ({m.group(0)!r})"
    for pat in TRANSIENT_PATTERNS:
        m = pat.search(output)
        if m:
            return True, f"transient network pattern matched ({m.group(0)!r})"
    return False, "no transient network failure pattern matched"


def main() -> int:
    args = sys.argv[1:]
    if args and args[0] == "--":
        args = args[1:]
    if not args:
        print("Usage: gradle-retry.py -- <command> [args...]", file=sys.stderr)
        return 2

    max_attempts = max(1, min(3, int(os.environ.get("MAX_ATTEMPTS", "3"))))
    raw_delays = os.environ.get("RETRY_BASE_DELAYS", "30,60")
    delays = [max(0, int(x.strip())) for x in raw_delays.split(",") if x.strip()]
    if not delays:
        delays = [30, 60]

    log_dir = Path(os.environ.get("LOG_DIR", "/tmp/gradle-retry-logs"))
    log_dir.mkdir(parents=True, exist_ok=True)
    run_id = os.environ.get("RETRY_RUN_LABEL", "gradle")

    for attempt in range(1, max_attempts + 1):
        log_path = log_dir / f"{run_id}-attempt-{attempt}.log"
        print(f"[gradle-retry] Attempt {attempt}/{max_attempts}: {' '.join(args)}", flush=True)
        chunks: list[str] = []
        with log_path.open("w", encoding="utf-8", errors="replace") as log_file:
            proc = subprocess.Popen(
                args,
                stdout=subprocess.PIPE,
                stderr=subprocess.STDOUT,
                text=True,
                errors="replace",
                bufsize=1,
            )
            assert proc.stdout is not None
            for line in proc.stdout:
                sys.stdout.write(line)
                sys.stdout.flush()
                log_file.write(line)
                chunks.append(line)
            exit_code = proc.wait()

        if exit_code == 0:
            print(f"[gradle-retry] Succeeded on attempt {attempt}/{max_attempts}.", flush=True)
            return 0

        full_output = "".join(chunks)
        retryable, reason = is_transient_failure(full_output)
        print(
            f"[gradle-retry] Attempt {attempt}/{max_attempts} failed (exit={exit_code}): {reason}. Log saved to {log_path}",
            file=sys.stderr,
            flush=True,
        )

        if attempt >= max_attempts or not retryable:
            if not retryable:
                print("[gradle-retry] Not retrying deterministic/non-network failure.", file=sys.stderr, flush=True)
            else:
                print("[gradle-retry] Exhausted all retry attempts.", file=sys.stderr, flush=True)
            return exit_code

        base_delay = delays[min(attempt - 1, len(delays) - 1)]
        retry_after = parse_retry_after(full_output)
        sleep_s = max(base_delay, retry_after) if retry_after is not None else base_delay
        print(
            f"[gradle-retry] Waiting {sleep_s}s before retry {attempt + 1}/{max_attempts}"
            + (f" (Retry-After={retry_after}s)" if retry_after is not None else "")
            + "...",
            flush=True,
        )
        time.sleep(sleep_s)

    return 1


if __name__ == "__main__":
    raise SystemExit(main())
