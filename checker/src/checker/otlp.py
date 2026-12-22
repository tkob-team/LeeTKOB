"""Bounded, best-effort OTLP/HTTP trace export with allowlisted attributes."""

from __future__ import annotations

import json
import os
import threading
import time
import uuid
from collections.abc import Iterator
from concurrent.futures import ThreadPoolExecutor
from contextlib import contextmanager
from contextvars import ContextVar
from urllib.request import Request, urlopen

_PARENT: ContextVar[str | None] = ContextVar("otlp_parent", default=None)
_SLOTS = threading.BoundedSemaphore(32)
_EXECUTOR = ThreadPoolExecutor(max_workers=2, thread_name_prefix="otlp")


def _send(endpoint: str, payload: bytes) -> None:
    try:
        request = Request(endpoint, data=payload, headers={"Content-Type": "application/json"})
        with urlopen(request, timeout=2):  # noqa: S310 - deployment-provided private OTLP URL
            pass
    except OSError:
        pass
    finally:
        _SLOTS.release()


def _emit(
    submission: str,
    name: str,
    span_id: str,
    parent: str,
    start: int,
    attributes: dict[str, str | float | int] | None = None,
) -> None:
    endpoint = os.getenv("LEETKOB_OTLP_HTTP_ENDPOINT")
    if not endpoint or not _SLOTS.acquire(blocking=False):
        return
    try:
        trace_id = uuid.UUID(submission).hex
        values = {"submission_id": submission, **(attributes or {})}
        span_attributes = [
            {"key": key, "value": {"stringValue": str(value)}} for key, value in values.items()
        ]
        payload = {
            "resourceSpans": [
                {
                    "resource": {
                        "attributes": [
                            {"key": "service.name", "value": {"stringValue": "checker-worker"}}
                        ]
                    },
                    "scopeSpans": [
                        {
                            "spans": [
                                {
                                    "traceId": trace_id,
                                    "spanId": span_id,
                                    "parentSpanId": parent,
                                    "name": name,
                                    "kind": 1,
                                    "startTimeUnixNano": str(start),
                                    "endTimeUnixNano": str(max(time.time_ns(), start)),
                                    "attributes": span_attributes,
                                }
                            ]
                        }
                    ],
                }
            ]
        }
        _EXECUTOR.submit(_send, endpoint, json.dumps(payload).encode())
    except (RuntimeError, ValueError):
        _SLOTS.release()


@contextmanager
def step(submission: str, name: str) -> Iterator[None]:
    if not os.getenv("LEETKOB_OTLP_HTTP_ENDPOINT"):
        yield
        return
    parent = _PARENT.get() or uuid.UUID(submission).hex[:16]
    span_id = uuid.uuid4().hex[:16]
    token = _PARENT.set(span_id)
    started = time.time_ns()
    try:
        yield
    finally:
        _PARENT.reset(token)
        _emit(submission, name, span_id, parent, started)


def model_attempt(submission: str, fields: dict[str, object]) -> None:
    parent = _PARENT.get()
    latency = fields.get("latency_ms")
    if parent is None or not isinstance(latency, int):
        return
    # Model names are configuration values. No prompts, code, free-form provider text or keys.
    values: dict[str, str | float | int] = {"latency_ms": latency}
    for key in ("model", "outcome", "cost_usd", "attempt"):
        value = fields.get(key)
        if isinstance(value, (str, float, int)):
            values[key] = value
    _emit(
        submission,
        "model.attempt",
        uuid.uuid4().hex[:16],
        parent,
        time.time_ns() - latency * 1_000_000,
        values,
    )
