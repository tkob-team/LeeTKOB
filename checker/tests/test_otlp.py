"""The submission trace shares one ID across checker stages and model attempts."""

import json
from typing import Any

import pytest

from checker import otlp


def test_checker_trace_parent_ids_and_no_prompt_data(monkeypatch: pytest.MonkeyPatch) -> None:
    submission = "12345678-1234-1234-9234-123456789abc"
    monkeypatch.setenv("LEETKOB_OTLP_HTTP_ENDPOINT", "http://127.0.0.1:4318/v1/traces")
    spans: list[dict[str, Any]] = []

    def capture(_send: Any, _endpoint: str, data: bytes) -> None:
        payload = json.loads(data)
        spans.extend(payload["resourceSpans"][0]["scopeSpans"][0]["spans"])
        otlp._SLOTS.release()

    monkeypatch.setattr(otlp._EXECUTOR, "submit", capture)
    with otlp.step(submission, "checker.grade"), otlp.step(submission, "checker.constraint"):
        otlp.model_attempt(
            submission,
            {
                "latency_ms": 10,
                "model": "test-model",
                "cost_usd": 0.001,
                "prompt": "private student code",
                "api_key": "test-secret",
            },
        )
    model, constraint, checker = spans
    assert all(span["traceId"] == submission.replace("-", "") for span in spans)
    assert checker["parentSpanId"] == submission.replace("-", "")[:16]
    assert constraint["parentSpanId"] == checker["spanId"]
    assert model["parentSpanId"] == constraint["spanId"]
    serialized = json.dumps(spans)
    assert "test-model" in serialized and "0.001" in serialized
    assert "private student code" not in serialized and "test-secret" not in serialized
