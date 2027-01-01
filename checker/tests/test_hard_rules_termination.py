"""The hard rules always answer: no input may keep them busy for ever (T191).

Every source runs in a child process with a time and a memory limit, so a rule that loops again
fails its test instead of blocking the whole run.
"""

import resource
import subprocess
import sys

import pytest

from checker import hard_rules
from checker.hard_rules import check

SORT = "Do not call a library sort function: `std::sort`, `qsort`."
SECONDS = 20  # far above the normal few milliseconds, also on a busy CI machine
MEMORY = 1 << 30

CHILD = """
import sys
from checker.hard_rules import check
result = check(sys.stdin.read(), sys.argv[1])
print(result.verdict, [e.line for e in result.evidence])
"""


def answer(source: str) -> str:
    """``verdict [lines]`` from a child process that is killed when it does not finish."""
    try:
        done = subprocess.run(
            [sys.executable, "-c", CHILD, SORT],
            input=source,
            capture_output=True,
            text=True,
            timeout=SECONDS,
            preexec_fn=lambda: resource.setrlimit(resource.RLIMIT_AS, (MEMORY, MEMORY)),
        )
    except subprocess.TimeoutExpired:
        pytest.fail(f"no answer after {SECONDS} s")
    assert done.returncode == 0, done.stderr[-500:]
    return done.stdout.strip()


APP_IO = """\
#include <algorithm>
namespace app {
namespace io { void out(int) {} }
using namespace app::io;
}
int main() {
  app::out(0);
"""


def test_a_namespace_opened_by_its_full_name_in_its_parent_is_answered() -> None:
    assert answer(APP_IO + "}\n") == "pass []"


def test_the_library_call_in_such_a_file_is_still_found() -> None:
    source = APP_IO + "  int a[2] = {2, 1};\n  std::sort(a, a + 2);\n}\n"
    assert answer(source) == "violation [9]"


def test_the_same_namespace_written_in_the_short_form_is_answered() -> None:
    source = """\
namespace app::io { void out(int) {} }
namespace app { using namespace app::io; }
int main() { app::out(0); }
"""
    # Whether this is decided or given up on, it must end and must not deduct points.
    assert answer(source) in ("pass []", "unsure []")


def test_namespaces_that_use_each_other_are_answered() -> None:
    source = """\
namespace a { int f(int x) { return x; } }
namespace b { using namespace a; }
namespace a { using namespace b; }
int main() { return b::f(0) + a::f(0); }
"""
    assert answer(source) == "pass []"


def test_a_long_chain_of_using_directives_is_followed_to_its_end() -> None:
    chain = "namespace n0 { using namespace std; }\n" + "".join(
        f"namespace n{i} {{ using namespace n{i - 1}; }}\n" for i in range(1, 200)
    )
    source = "#include <algorithm>\n" + chain + "int main() { int a[2]; n199::sort(a, a + 2); }\n"
    assert answer(source) == "violation [202]"


def test_a_condition_made_of_nested_macros_is_answered() -> None:
    # Every level repeats the one before 60 times: 60**8 terms when written out.
    levels = "#define A0 1\n" + "".join(
        f"#define A{i} " + "+".join([f"A{i - 1}"] * 60) + "\n" for i in range(1, 9)
    )
    source = levels + "#if A8\nint x;\n#endif\nint main() { return 0; }\n"
    assert answer(source) in ("pass []", "unsure []")


def test_a_long_macro_used_on_every_line_is_answered() -> None:
    # 64 KB that expand into about 80 MB; the parser needs gigabytes for such a text.
    head = "#define B " + "x " * 1900 + "\nint main() {\n"
    source = head + "B;\n" * 20000 + "}\n"
    assert answer(source) in ("pass []", "unsure []")


def test_reaching_the_step_limit_is_unsure(monkeypatch: pytest.MonkeyPatch) -> None:
    source = "#include <algorithm>\n" + APP_IO + "  int a[2];\n  std::sort(a, a + 2);\n}\n"
    monkeypatch.setattr(hard_rules, "MAX_STEPS", 0)
    result = check(source, SORT)
    assert result is not None
    assert (result.verdict, result.evidence) == ("unsure", ())
    assert "too many steps" in result.reason
