"""docker-entrypoint.sh: which process starts and whether it receives GEMINI_API_KEY.

The entrypoint runs with sh against fake leetkob-check / leetkob-check-worker scripts that print
their arguments and whether the key reached them. The key value is a placeholder.
"""

import os
import shutil
import subprocess
from pathlib import Path

import pytest

ENTRYPOINT = Path(__file__).resolve().parents[1] / "docker-entrypoint.sh"
FAKE_KEY = "placeholder-not-a-real-key"


@pytest.fixture
def entrypoint(tmp_path: Path) -> Path:
    """A copy of the entrypoint that calls fake programs in tmp_path/bin."""
    bin_dir = tmp_path / "bin"
    bin_dir.mkdir()
    for name in ("leetkob-check", "leetkob-check-worker"):
        fake = bin_dir / name
        fake.write_text(
            "#!/bin/sh\n"
            f'echo "program={name}"\n'
            'echo "args=$*"\n'
            'echo "key=${GEMINI_API_KEY-<unset>}"\n',
            encoding="utf-8",
            newline="\n",
        )
        fake.chmod(0o755)
    script = ENTRYPOINT.read_text(encoding="utf-8").replace("/app/.venv/bin", str(bin_dir))
    copy = tmp_path / "docker-entrypoint.sh"
    copy.write_text(script, encoding="utf-8", newline="\n")
    return copy


def run(entrypoint: Path, *args: str, **env: str) -> dict[str, str]:
    sh = shutil.which("sh")
    assert sh is not None, "sh is required to run docker-entrypoint.sh"
    base = {k: v for k, v in os.environ.items() if k not in ("GEMINI_API_KEY", "MODEL_OFF")}
    result = subprocess.run(
        [sh, str(entrypoint), *args],
        env=base | {"GEMINI_API_KEY": FAKE_KEY} | env,
        capture_output=True,
        text=True,
        check=True,
    )
    lines = dict(line.split("=", 1) for line in result.stdout.splitlines() if "=" in line)
    lines["stderr"] = result.stderr
    return lines


def test_default_runs_the_checker_with_the_key(entrypoint: Path) -> None:
    out = run(entrypoint, "--data", "/data", "--out", "/out/p.jsonl")
    assert out["program"] == "leetkob-check"
    assert out["args"] == "--data /data --out /out/p.jsonl"
    assert out["key"] == FAKE_KEY


def test_check_runs_the_checker_with_the_key(entrypoint: Path) -> None:
    out = run(entrypoint, "check", "--data", "/data", "--out", "/out/p.jsonl")
    assert out["program"] == "leetkob-check"
    assert out["args"] == "--data /data --out /out/p.jsonl"
    assert out["key"] == FAKE_KEY


@pytest.mark.parametrize("first", [[], ["check"]])
def test_model_off_drops_the_key_for_the_checker(entrypoint: Path, first: list[str]) -> None:
    out = run(entrypoint, *first, "--data", "/data", "--out", "/o.jsonl", MODEL_OFF="1")
    assert out["program"] == "leetkob-check"
    assert out["key"] == "<unset>"
    assert FAKE_KEY not in out["stderr"]


@pytest.mark.parametrize("model_off", ["", "1"])
def test_worker_receives_the_key(entrypoint: Path, model_off: str) -> None:
    out = run(entrypoint, "worker", "--once", MODEL_OFF=model_off)
    assert out["program"] == "leetkob-check-worker"
    assert out["args"] == "--once"
    assert out["key"] == FAKE_KEY
