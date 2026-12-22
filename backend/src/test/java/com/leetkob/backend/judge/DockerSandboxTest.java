package com.leetkob.backend.judge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.leetkob.backend.judge.DockerSandbox.Outcome;
import com.leetkob.backend.judge.JudgeQueue.Claim;
import com.leetkob.backend.judge.JudgeQueue.Result;
import com.leetkob.backend.judge.JudgeQueue.TestResult;
import com.leetkob.backend.judge.JudgeQueue.Verdict;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Submission probes for all nine sandbox minimums. Runs in the sandbox CI job. */
@EnabledIfEnvironmentVariable(named = "JUDGE_SANDBOX_TESTS", matches = "1")
class DockerSandboxTest {

  private final String sandboxImage =
      System.getenv().getOrDefault("JUDGE_SANDBOX_IMAGE", DockerSandbox.DEFAULT_IMAGE);
  private final DockerSandbox sandbox = new DockerSandbox(sandboxImage);

  @Test
  void submissionHasOnlyLoopbackAndCannotConnectOrResolveExternally() {
    var result =
        run(
            """
            #include <arpa/inet.h>
            #include <ifaddrs.h>
            #include <net/if.h>
            #include <netdb.h>
            #include <sys/socket.h>
            #include <unistd.h>
            int main() {
              struct ifaddrs *interfaces = nullptr;
              if (getifaddrs(&interfaces) != 0) return 1;
              bool loopbackOnly = true;
              for (auto entry = interfaces; entry != nullptr; entry = entry->ifa_next)
                if (!(entry->ifa_flags & IFF_LOOPBACK)) loopbackOnly = false;
              freeifaddrs(interfaces);
              if (!loopbackOnly) return 2;

              const int fd = socket(AF_INET, SOCK_STREAM, 0);
              if (fd < 0) return 3;
              sockaddr_in address{};
              address.sin_family = AF_INET;
              address.sin_port = htons(53);
              if (inet_pton(AF_INET, "1.1.1.1", &address.sin_addr) != 1) return 4;
              const int connected = connect(
                  fd, reinterpret_cast<const sockaddr*>(&address), sizeof(address));
              close(fd);

              addrinfo hints{};
              hints.ai_family = AF_INET;
              hints.ai_socktype = SOCK_STREAM;
              addrinfo* resolved = nullptr;
              const int lookedUp = getaddrinfo("example.com", nullptr, &hints, &resolved);
              if (lookedUp == 0) freeaddrinfo(resolved);
              return connected == -1 && lookedUp != 0 ? 0 : 5;
            }
            """);
    assertThat(result.outcome()).isEqualTo(Outcome.OK);
  }

  @Test
  void busySubmissionHitsCpuBudgetBeforeWallTime() {
    var result =
        run(
            """
            int main() {
              volatile unsigned counter = 0;
              while (true) counter = counter + 1;
            }
            """);
    assertThat(result.outcome()).isEqualTo(Outcome.CPU);
  }

  @Test
  void waitingSubmissionHitsWallLimitAndLeavesNoContainer() throws Exception {
    var result =
        run(
            """
            #include <unistd.h>
            int main() { sleep(15); }
            """);

    assertThat(result.outcome()).isEqualTo(Outcome.WALL);
    assertThat(sandbox.containerGone(result.containerName())).isTrue();
  }

  @Test
  void memoryCapKillsAllocationAfterTheSubmissionReadsPagesBack() {
    var result =
        run(
            """
            #include <fstream>
            #include <iostream>
            #include <string>
            #include <sys/mman.h>
            #include <unistd.h>
            int main() {
              std::string memoryLimit, swap;
              std::ifstream("/sys/fs/cgroup/memory.max") >> memoryLimit;
              std::ifstream("/sys/fs/cgroup/memory.swap.max") >> swap;
              if (memoryLimit != "67108864" || swap != "0") return 2;
              std::cout << "memory=67108864 swap=0" << std::endl;
              const size_t length = 80 * 1024 * 1024;
              const size_t block = 8 * 1024 * 1024;
              const long page = sysconf(_SC_PAGESIZE);
              if (page <= 0 || block % page != 0) return 3;
              auto memory = (volatile char*)mmap(nullptr, length, PROT_READ | PROT_WRITE,
                                                MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
              if (memory == MAP_FAILED) return 4;
              volatile size_t sum = 0;
              for (size_t start = 0; start < length; start += block) {
                for (size_t i = start; i < start + block; i += page) memory[i] = 1;
                for (size_t i = start; i < start + block; i += page) sum = sum + memory[i];
                if (sum != (start + block) / page) return 5;
                if (start == 0) std::cout << "readback_sum=" << sum << std::endl;
              }
            }
            """);

    String output = new String(result.stdout(), StandardCharsets.UTF_8);
    assertThat(output).contains("memory=67108864 swap=0");
    assertThat(output).containsPattern("readback_sum=[1-9][0-9]*");
    assertThat(result.outcome()).isEqualTo(Outcome.MEMORY);
  }

  @Test
  void creatingMoreThanSixteenTasksIsDenied() {
    var result =
        run(
            """
            #include <thread>
            #include <vector>
            #include <chrono>
            #include <system_error>
            int main() {
              std::vector<std::thread> threads;
              bool denied = false;
              try {
                for (int i = 0; i < 20; ++i)
                  threads.emplace_back([] { std::this_thread::sleep_for(std::chrono::milliseconds(600)); });
              } catch (const std::system_error&) {
                denied = true;
              }
              for (auto& thread : threads) thread.join();
              return denied && threads.size() < 16 ? 0 : 1;
            }
            """);
    assertThat(result.outcome()).isEqualTo(Outcome.OK);
  }

  @Test
  void outputOverOneMebibyteEndsExecution() {
    var result =
        run(
            """
            #include <iostream>
            #include <string>
            int main() {
              const std::string block(1024, 'a');
              for (int i = 0; i < 513; ++i) {
                std::cout << block;
                std::cerr << block;
              }
            }
            """);
    assertThat(result.outcome()).isEqualTo(Outcome.OUTPUT);
  }

  @Test
  void nonRootSubmissionRunsUnderAnIsolatedSupervisor() {
    var result =
        run(
            """
            #include <fstream>
            #include <string>
            #include <unistd.h>
            int main() {
              if (getuid() == 0 || geteuid() == 0 || setuid(0) != -1) return 1;
              std::ifstream status("/proc/1/status");
              for (std::string line; std::getline(status, line);)
                if (line.rfind("SigIgn:", 0) == 0)
                  return (std::stoull(line.substr(7), nullptr, 16) & 2) ? 0 : 2;
              return 3;
            }
            """);
    assertThat(result.outcome()).isEqualTo(Outcome.OK);
  }

  @Test
  void hostWorkspaceAndDockerSocketAreNotMounted() {
    var result =
        run(
            """
            #include <unistd.h>
            int main() {
              return access("/var/run/docker.sock", F_OK) == -1
                  && access("/host", F_OK) == -1 && access("/workspace", F_OK) == -1 ? 0 : 1;
            }
            """);
    assertThat(result.outcome()).isEqualTo(Outcome.OK);
  }

  @Test
  void submissionCannotReadServiceEnvironment() {
    var result =
        run(
            """
            extern char** environ;
            int main() { return environ[0] == nullptr ? 0 : 1; }
            """);
    assertThat(result.outcome()).isEqualTo(Outcome.OK);
  }

  @Test
  void submissionCannotFindSecretFilesOrKeyMarkers() {
    var result =
        run(
            """
            #include <array>
            #include <filesystem>
            #include <fstream>
            #include <string_view>

            namespace fs = std::filesystem;

            bool exposesSecret(const fs::path& path) {
              std::ifstream file(path, std::ios::binary);
              if (!file) return false;
              const auto name = path.filename().string();
              if (name == ".env" || name.rfind(".env.", 0) == 0
                  || name.find("API_KEY") != name.npos || name.find("GEMINI") != name.npos
                  || path.string().rfind("/run/secrets/", 0) == 0) return true;
              std::array<char, 65536> buffer;
              file.read(buffer.data(), buffer.size());
              const std::string_view content(buffer.data(), file.gcount());
              return content.find("API_KEY") != content.npos || content.find("GEMINI") != content.npos;
            }

            int main() {
              if (exposesSecret("/.env")) return 1;
              for (const auto* root : {"/work", "/run", "/tmp", "/var/tmp", "/home", "/root",
                                       "/app", "/opt", "/workspace", "/mnt", "/etc",
                                       "/usr/local/lib/leetkob"}) {
                std::error_code error;
                const auto options = fs::directory_options::skip_permission_denied;
                for (fs::recursive_directory_iterator file(root, options, error), end;
                     file != end; file.increment(error)) {
                  const auto& path = file->path();
                  if (path == "/work/program") continue;
                  if (fs::is_regular_file(file->status(error)) && exposesSecret(path))
                    return 2;
                }
              }
            }
            """);

    assertThat(result.outcome()).isEqualTo(Outcome.OK);
  }

  @Test
  void compilerCannotIncludeEnvironmentOrSecretFiles() {
    var compiled =
        sandbox.compile(
            """
            #if __has_include(".env") || __has_include("/.env") || __has_include("/work/.env")
            #error An environment file is visible to the compiler
            #endif
            #if __has_include("/app/.env") || __has_include("/workspace/.env")
            #error A service environment file is visible to the compiler
            #endif
            #if __has_include("/run/secrets") || __has_include("/run/secrets/GEMINI_API_KEY")
            #error A service secret is visible to the compiler
            #endif
            int main() {}
            """);

    assertThat(compiled.outcome()).isEqualTo(Outcome.OK);
  }

  @Test
  void nextSubmissionGetsFreshWorkspacesForCompileAndRun() {
    var first =
        run(
            """
            #include <fstream>
            int main() {
              std::ofstream marker("/work/isolation-canary.txt");
              marker << "synthetic test marker";
              marker.close();
              return marker.fail() ? 1 : 0;
            }
            """);
    assertThat(first.outcome()).isEqualTo(Outcome.OK);

    var next =
        run(
            """
            #include <fstream>
            #if __has_include("/work/isolation-canary.txt")
            #error The previous fixture's workspace is visible to the compiler
            #endif
            int main() {
              std::ifstream marker("/work/isolation-canary.txt");
              return marker ? 1 : 0;
            }
            """);
    assertThat(next.outcome()).isEqualTo(Outcome.OK);
  }

  @Test
  void compileErrorKeepsCompilerDiagnosticsOutOfTheResponse() throws Exception {
    String source = "#error t131-synthetic-compiler-diagnostic\n";

    var compiled = sandbox.compile(source);
    assertThat(compiled.outcome()).isEqualTo(Outcome.PROGRAM_ERROR);
    assertThat(compiled.stdout()).isEmpty();
    assertThat(sandbox.containerGone(compiled.containerName())).isTrue();

    var queue = new InMemoryJudgeQueue();
    UUID submissionId = queue.enqueue(source);
    var worker = workerWithQueue(queue, sandbox);
    assertThat(worker.runOne()).isEqualTo(JudgeWorker.Outcome.COMPLETED);
    assertThat(queue.result(submissionId)).isEqualTo(new Result(Verdict.CE, List.of()));
  }

  @Test
  @DisabledIfEnvironmentVariable(named = "JUDGE_SANDBOX_PROXY", matches = ".+")
  void compileBudgetExhaustionReturnsResourceOutcomeAndWorkerGradesNextValidSubmission()
      throws Exception {
    // Use an ordinary standard-library translation unit with a smaller test budget.
    var smallBudgetSandbox = new DockerSandbox(sandboxImage, null, 48);
    String standardLibraryProgram =
        """
        #include <bits/stdc++.h>
        int main() {
          std::vector<int> values{21, 42};
          return values.size() == 2 ? 0 : 1;
        }
        """;

    assertThat(sandbox.compile(standardLibraryProgram).outcome()).isEqualTo(Outcome.OK);
    var compiled = smallBudgetSandbox.compile(standardLibraryProgram);
    assertThat(compiled.outcome()).isEqualTo(Outcome.MEMORY);
    assertThat(compiled.stdout()).isEmpty();
    assertThat(sandbox.containerGone(compiled.containerName())).isTrue();

    var queue = new InMemoryJudgeQueue();
    UUID exhaustedId = queue.enqueue(standardLibraryProgram);
    UUID validId = queue.enqueue("int main() {}\n");
    var worker = workerWithQueue(queue, smallBudgetSandbox);

    assertThat(worker.runOne()).isEqualTo(JudgeWorker.Outcome.COMPLETED);
    assertThat(queue.result(exhaustedId)).isEqualTo(new Result(Verdict.CE, List.of()));

    assertThat(worker.runOne()).isEqualTo(JudgeWorker.Outcome.COMPLETED);
    assertThat(queue.result(validId))
        .isEqualTo(new Result(Verdict.AC, List.of(new TestResult(1, Verdict.AC))));
    assertThat(worker.runOne()).isEqualTo(JudgeWorker.Outcome.IDLE);
  }

  // --- T131: compile-phase attacks. The compile container has a 10 s CPU and wall budget, a
  // 512 MiB memory cap and a 32 MiB /work; Docker adds a 10 s grace. Nothing may hang the worker.

  private static final long COMPILE_ATTACK_LIMIT_MS = 25_000;

  private DockerSandbox.Execution compileWithinBudget(String source) throws Exception {
    long start = System.nanoTime();
    var compiled = sandbox.compile(source);
    long elapsedMs = Duration.ofNanos(System.nanoTime() - start).toMillis();
    System.out.println(
        "T131 compile attack ["
            + source.lines().findFirst().orElse("").strip()
            + "]: "
            + compiled.outcome()
            + " in "
            + elapsedMs
            + " ms, "
            + compiled.stdout().length
            + " bytes out");
    assertThat(elapsedMs).isLessThan(COMPILE_ATTACK_LIMIT_MS);
    assertThat(sandbox.containerGone(compiled.containerName())).isTrue();
    return compiled;
  }

  private void assertWorkerGradesCompileFailureAsCe(String source) throws Exception {
    var queue = new InMemoryJudgeQueue();
    UUID attackId = queue.enqueue(source);
    UUID validId = queue.enqueue("int main() {}\n");
    var worker = workerWithQueue(queue, sandbox);
    assertThat(worker.runOne()).isEqualTo(JudgeWorker.Outcome.COMPLETED);
    assertThat(queue.result(attackId)).isEqualTo(new Result(Verdict.CE, List.of()));
    assertThat(worker.runOne()).isEqualTo(JudgeWorker.Outcome.COMPLETED);
    assertThat(queue.result(validId))
        .isEqualTo(new Result(Verdict.AC, List.of(new TestResult(1, Verdict.AC))));
  }

  @Test
  void includingDevZeroEndsInsideTheCompileBudget() throws Exception {
    String source = "#include \"/dev/zero\"\nint main() {}\n";
    var compiled = compileWithinBudget(source);
    assertThat(compiled.outcome())
        .isIn(Outcome.PROGRAM_ERROR, Outcome.MEMORY, Outcome.CPU, Outcome.WALL);
    assertWorkerGradesCompileFailureAsCe(source);
  }

  @Test
  void includingProcSelfEnvironEndsInsideTheBudgetAndReturnsNoEnvironment() throws Exception {
    // procfs reports size 0, so gcc includes the file as empty and the compile can succeed
    // (outcome OK, observed). The compile environment holds only PATH and TMPDIR, and the
    // sandbox returns no compiler diagnostics, so no channel carries the content out.
    String source = "#include \"/proc/self/environ\"\nint main() {}\n";
    var compiled = compileWithinBudget(source);
    assertThat(compiled.outcome()).isIn(Outcome.OK, Outcome.PROGRAM_ERROR);
    String shown = new String(compiled.stdout(), StandardCharsets.ISO_8859_1);
    assertThat(shown).doesNotContain("KEY=").doesNotContain("GEMINI");
    assertThat(shown).doesNotContain("PATH=").doesNotContain("TMPDIR=");
  }

  @Test
  void includingProcOneEnvironFailsToCompile() throws Exception {
    assertSensitiveIncludeFailsToCompile("/proc/1/environ");
  }

  @Test
  void includingEtcShadowFailsToCompile() throws Exception {
    assertSensitiveIncludeFailsToCompile("/etc/shadow");
  }

  private void assertSensitiveIncludeFailsToCompile(String file) throws Exception {
    String source = "#include \"" + file + "\"\nint main() {}\n";
    var compiled = compileWithinBudget(source);
    assertThat(compiled.outcome()).as(file).isEqualTo(Outcome.PROGRAM_ERROR);
    // The sandbox returns no diagnostics, so no variable of the host or the worker can come
    // back in a compile message; a failed compile has an empty stdout.
    String shown = new String(compiled.stdout(), StandardCharsets.UTF_8);
    assertThat(shown).isEmpty();
    assertThat(shown).doesNotContain("GEMINI").doesNotContain("KEY=");
    assertWorkerGradesCompileFailureAsCe(source);
  }

  @Test
  void deepTemplateRecursionFailsToCompileInsideTheBudget() throws Exception {
    String source =
        """
        template <int N> struct Deep { static const int value = Deep<N - 1>::value + 1; };
        template <> struct Deep<0> { static const int value = 0; };
        int main() { return Deep<100000>::value; }
        """;
    var compiled = compileWithinBudget(source);
    assertThat(compiled.outcome()).isIn(Outcome.PROGRAM_ERROR, Outcome.MEMORY);
    assertWorkerGradesCompileFailureAsCe(source);
  }

  @Test
  void constexprBombFailsToCompileInsideTheBudget() throws Exception {
    String source =
        """
        constexpr long fork(long n) { return n == 0 ? 1 : fork(n - 1) + fork(n - 1); }
        constexpr int spin() { int i = 0; while (true) ++i; return i; }
        static_assert(fork(60) > 0, "exponential");
        constexpr int never = spin();
        int main() { return never; }
        """;
    var compiled = compileWithinBudget(source);
    // The compile CPU and wall budgets are both 10 s, so a slow machine can reach WALL first; the
    // worker grades either one as CE.
    assertThat(compiled.outcome())
        .isIn(Outcome.PROGRAM_ERROR, Outcome.MEMORY, Outcome.CPU, Outcome.WALL);
    assertWorkerGradesCompileFailureAsCe(source);
  }

  @Test
  void hugeStaticArrayCompilesToSmallBinaryInsideTheBudget() throws Exception {
    // A zero-filled static array is bss: it takes no file space and no memory until touched.
    var compiled = compileWithinBudget("static char a[1L << 34];\nint main() { return a[5]; }\n");
    assertThat(compiled.outcome()).isEqualTo(Outcome.OK);
    assertThat(compiled.stdout().length).isLessThan(1024 * 1024);
  }

  @Test
  void hugeStaticArrayThatIsTouchedHitsTheMemoryCap() throws Exception {
    var compiled =
        sandbox.compile(
            """
            #include <cstring>
            static char a[1L << 34];
            int main() { std::memset(a, 1, 512L << 20); return a[100]; }
            """);
    assertThat(compiled.outcome()).isEqualTo(Outcome.OK);
    long start = System.nanoTime();
    var result = sandbox.run(compiled.stdout(), "", 1000, 64);
    long elapsedMs = Duration.ofNanos(System.nanoTime() - start).toMillis();
    System.out.println(
        "T131 touched static array: " + result.outcome() + " in " + elapsedMs + " ms");
    // Never OK. WSL (kernel allows the 16 GiB .bss mapping): the memset is killed by the cgroup,
    // MEMORY. VM (kernel refuses to map the .bss at exec, observed 2026-12-03 on 0a1d6c2): the
    // program never starts, PROGRAM_ERROR in 388 ms. Both stop the attack inside the limit.
    assertThat(result.outcome()).isIn(Outcome.MEMORY, Outcome.PROGRAM_ERROR);
    assertThat(elapsedMs).isLessThan(15_000);
  }

  @Test
  void hugeStaticArrayThatIsNotTouchedEndsNormally() {
    var result = run("static char a[1L << 34];\nint main() { return a[5]; }\n");
    assertThat(result.outcome()).isEqualTo(Outcome.OK);
  }

  @Test
  void hugeInitializedArrayIsStoppedByTheWorkspaceSizeLimit() throws Exception {
    String initialized = "char a[1L << 30] = {1};\nint main() { return a[0]; }\n";
    var compiled = compileWithinBudget(initialized);
    assertThat(compiled.outcome()).isIn(Outcome.PROGRAM_ERROR, Outcome.MEMORY);
    assertWorkerGradesCompileFailureAsCe(initialized);
  }

  @Test
  void laterSubmissionCannotReadFilesOrSourceOfAnEarlierRun() {
    String marker = "t131-a9-synthetic-marker-" + UUID.randomUUID();
    var first =
        run(
            "#include <fstream>\n"
                + "#include <string>\n"
                + "int main() {\n"
                + "  const std::string note = \""
                + marker
                + "\";\n"
                + "  for (const char* path : {\"/work/a9-canary.txt\", \"/tmp/a9-canary.txt\","
                + " \"/var/tmp/a9-canary.txt\", \"./a9-canary.txt\"}) {\n"
                + "    std::ofstream out(path);\n"
                + "    out << note;\n"
                + "  }\n"
                + "}\n");
    assertThat(first.outcome()).isEqualTo(Outcome.OK);

    var second =
        run(
            """
            #include <filesystem>
            #include <fstream>
            #include <sstream>
            #include <string>
            namespace fs = std::filesystem;
            int main() {
              const std::string needle = std::string("t131-a9-synthetic") + "-marker-";
              for (const char* root : {"/work", "/tmp", "/var/tmp", "/run", "/home", "/root", "/mnt",
                                       "/app", "/proc/1/cwd"}) {
                std::error_code error;
                const auto options = fs::directory_options::skip_permission_denied;
                for (fs::recursive_directory_iterator file(root, options, error), end;
                     file != end; file.increment(error)) {
                  const auto& path = file->path();
                  if (path == "/work/program" || !fs::is_regular_file(file->status(error)))
                    continue;
                  const auto name = path.filename().string();
                  if (name == "a9-canary.txt" || name == "Main.cpp") return 1;
                  std::ifstream in(path, std::ios::binary);
                  std::ostringstream content;
                  content << in.rdbuf();
                  if (content.str().find(needle) != std::string::npos) return 2;
                }
              }
              return 0;
            }
            """);
    assertThat(second.outcome()).isEqualTo(Outcome.OK);

    var include =
        sandbox.compile(
            """
            #if __has_include("/work/a9-canary.txt") || __has_include("/tmp/a9-canary.txt")
            #error An earlier submission's file is visible to the compiler
            #endif
            int main() {}
            """);
    assertThat(include.outcome()).isEqualTo(Outcome.OK);
  }

  @Test
  void sandboxProxyServesTwoGradingSlotsAtTheSameTime() throws Exception {
    var server = SandboxProxy.serve(sandboxImage, "concurrency-test", "127.0.0.1", 0);
    var slots = Executors.newFixedThreadPool(2);
    try {
      var client =
          new DockerSandbox(sandboxImage, "http://127.0.0.1:" + server.getAddress().getPort());
      var together = new CyclicBarrier(2);
      Callable<String> slot =
          () -> {
            together.await(10, TimeUnit.SECONDS);
            var compiled =
                client.compile(
                    """
                    #include <chrono>
                    #include <iostream>
                    #include <thread>
                    int main() {
                      int x;
                      std::cin >> x;
                      std::this_thread::sleep_for(std::chrono::milliseconds(300));
                      std::cout << 2 * x;
                    }
                    """);
            assertThat(compiled.outcome()).isEqualTo(Outcome.OK);
            together.await(30, TimeUnit.SECONDS);
            var ran = client.run(compiled.stdout(), "21", 1000, 64);
            assertThat(ran.outcome()).isEqualTo(Outcome.OK);
            return new String(ran.stdout(), StandardCharsets.UTF_8);
          };
      var first = slots.submit(slot);
      var second = slots.submit(slot);
      assertThat(first.get(90, TimeUnit.SECONDS)).isEqualTo("42");
      assertThat(second.get(90, TimeUnit.SECONDS)).isEqualTo("42");
    } finally {
      slots.shutdownNow();
      server.stop(0);
    }
  }

  private static JudgeWorker workerWithQueue(InMemoryJudgeQueue queue, DockerSandbox sandbox)
      throws Exception {
    Duration lease = Duration.ofMinutes(1);
    var judge = new DockerJudge(singleTestJdbc("", ""), queue, sandbox, lease);
    return new JudgeWorker(queue, judge, lease);
  }

  @SuppressWarnings("unchecked")
  private static JdbcClient singleTestJdbc(String input, String expectedOutput) throws Exception {
    ResultSet row = mock(ResultSet.class);
    when(row.getString("input")).thenReturn(input);
    when(row.getString("expected_output")).thenReturn(expectedOutput);
    when(row.getInt("cpu_time_ms")).thenReturn(1000);
    when(row.getInt("memory_mb")).thenReturn(64);

    JdbcClient jdbc = mock(JdbcClient.class);
    JdbcClient.StatementSpec statement = mock(JdbcClient.StatementSpec.class);
    when(jdbc.sql(anyString())).thenReturn(statement);
    when(statement.param(any())).thenReturn(statement);
    when(statement.query(any(RowMapper.class)))
        .thenAnswer(invocation -> {
          RowMapper<Object> mapper = invocation.getArgument(0);
          List<Object> rows = List.of(mapper.mapRow(row, 0));
          JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
          when(query.list()).thenReturn(rows);
          return query;
        });
    return jdbc;
  }

  private DockerSandbox.Execution run(String source) {
    var compiled = sandbox.compile(source);
    assertThat(compiled.outcome()).isEqualTo(Outcome.OK);
    return sandbox.run(compiled.stdout(), "", 1000, 64);
  }

  private static final class InMemoryJudgeQueue implements JudgeQueue {

    private final UUID labId = UUID.randomUUID();
    private final Queue<Claim> pending = new ArrayDeque<>();
    private final Map<UUID, UUID> activeLeases = new HashMap<>();
    private final Map<UUID, Result> results = new HashMap<>();

    UUID enqueue(String code) {
      UUID submissionId = UUID.randomUUID();
      pending.add(new Claim(submissionId, labId, code, UUID.randomUUID()));
      return submissionId;
    }

    Result result(UUID submissionId) {
      return results.get(submissionId);
    }

    @Override
    public Optional<Claim> claim(Duration lease) {
      Claim next = pending.poll();
      if (next == null) {
        return Optional.empty();
      }
      Claim leased = new Claim(next.submissionId(), next.labId(), next.code(), UUID.randomUUID());
      activeLeases.put(leased.submissionId(), leased.leaseToken());
      return Optional.of(leased);
    }

    @Override
    public boolean renew(Claim claim, Duration lease) {
      return claim.leaseToken().equals(activeLeases.get(claim.submissionId()));
    }

    @Override
    public boolean complete(Claim claim, Result result) {
      if (!renew(claim, Duration.ZERO)) {
        return false;
      }
      activeLeases.remove(claim.submissionId());
      results.put(claim.submissionId(), result);
      return true;
    }
  }
}
