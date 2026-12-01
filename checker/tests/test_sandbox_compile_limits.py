# Runs under checker's pytest suite because sandbox/ has no separate test runner.
"""Exercise the trusted compile supervisor using controlled resource readings."""

import importlib.util
import sys
from pathlib import Path
from types import ModuleType, SimpleNamespace
from unittest.mock import Mock

import pytest

SUPERVISOR_PATH = Path(__file__).resolve().parents[2] / "sandbox" / "supervise.py"


@pytest.fixture
def supervisor(monkeypatch: pytest.MonkeyPatch) -> ModuleType:
    spec = importlib.util.spec_from_file_location("sandbox_supervise", SUPERVISOR_PATH)
    assert spec is not None and spec.loader is not None
    module = importlib.util.module_from_spec(spec)
    with monkeypatch.context() as import_settings:
        import_settings.setattr(sys, "dont_write_bytecode", True)
        spec.loader.exec_module(module)
    return module


@pytest.mark.parametrize(
    ("elapsed", "cpu_used", "oom_kills", "expected"),
    [
        pytest.param(10.0, 0, 0, 11, id="wall-budget"),
        pytest.param(0.0, 10_000_000, 0, 10, id="cpu-budget"),
        pytest.param(0.0, 0, 1, 12, id="cgroup-oom"),
        pytest.param(9.999, 9_999_999, 0, 13, id="below-compile-budgets"),
    ],
)
def test_compile_maps_resource_limits_to_sandbox_outcomes(
    supervisor: ModuleType,
    monkeypatch: pytest.MonkeyPatch,
    tmp_path: Path,
    elapsed: float,
    cpu_used: int,
    oom_kills: int,
    expected: int,
) -> None:
    (tmp_path / "memory.swap.max").write_text("0", encoding="ascii")
    counters = {"usage_usec": iter((0, cpu_used)), "oom_kill": iter((0, oom_kills))}
    child = SimpleNamespace(poll=Mock(return_value=1))
    process = Mock(return_value=child)

    monkeypatch.setattr(supervisor, "CGROUP", tmp_path)
    monkeypatch.setattr(supervisor, "stage_file", Mock())
    monkeypatch.setattr(supervisor, "sys", SimpleNamespace(argv=["supervise.py", "compile", "0"]))
    monkeypatch.setattr(supervisor, "counter", lambda _file, key: next(counters[key]))
    monkeypatch.setattr(supervisor, "subprocess", SimpleNamespace(Popen=process))
    monkeypatch.setattr(
        supervisor,
        "ctypes",
        SimpleNamespace(CDLL=Mock(return_value=SimpleNamespace(prctl=Mock(return_value=0)))),
    )
    monkeypatch.setattr(supervisor, "signal", SimpleNamespace(signal=Mock(), SIGINT=2, SIG_IGN=1))
    monkeypatch.setattr(
        supervisor, "time", SimpleNamespace(monotonic=Mock(side_effect=[0.0, elapsed]))
    )

    assert supervisor.main() == expected
    assert process.call_args.args[0][0] == "/usr/local/bin/g++"
