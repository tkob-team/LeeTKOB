package com.leetkob.backend.judge;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Only trusted code constructs commands for the Docker CLI. Untrusted bytes travel over stdio. */
final class DockerSandbox {

  static final String DEFAULT_IMAGE = "leetkob-sandbox:pa3";
  private static final Logger LOG = LoggerFactory.getLogger(DockerSandbox.class);
  private static final int DEFAULT_COMPILE_MEMORY_MB = 512;
  private static final int MIB = 1024 * 1024;
  private static final int DOCKER_GRACE_MS = 10000;
  private static final long[] OOM_RECHECK_DELAYS_MS = {50L, 100L, 150L};
  private static final String STATE_FORMAT =
      "{{.State.Status}}\t{{.State.ExitCode}}\t{{.State.OOMKilled}}"
          + "\t{{.State.StartedAt}}\t{{.State.FinishedAt}}\t{{.State.Error}}";

  enum Outcome {
    OK,
    CPU,
    WALL,
    MEMORY,
    OUTPUT,
    PROGRAM_ERROR
  }

  record Execution(Outcome outcome, byte[] stdout, String containerName) {}

  record ContainerState(
      String status,
      String exitCode,
      boolean oomKilled,
      String startedAt,
      String finishedAt,
      String error) {}

  record OomInspection(ContainerState state, int attempts) {
    boolean oomKilled() {
      return state.oomKilled();
    }
  }

  @FunctionalInterface
  interface StateInspector {
    ContainerState inspect(String containerName);
  }

  @FunctionalInterface
  interface Sleeper {
    void sleep(long millis) throws InterruptedException;
  }

  private final String image;
  private final URI proxy;
  private final HttpClient client;
  private final int compileMemoryMb;

  DockerSandbox(String image) {
    this(image, System.getenv("JUDGE_SANDBOX_PROXY"));
  }

  DockerSandbox(String image, String proxyAddress) {
    this(image, proxyAddress, DEFAULT_COMPILE_MEMORY_MB);
  }

  DockerSandbox(String image, String proxyAddress, int compileMemoryMb) {
    if (image.isBlank() || image.startsWith("-")) {
      throw new IllegalArgumentException("A trusted local sandbox image is required.");
    }
    this.image = image;
    this.compileMemoryMb = compileMemoryMb;
    proxy = proxyAddress == null ? null : URI.create(proxyAddress);
    client =
        proxy == null
            ? null
            : HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
  }

  boolean isReady() {
    if (proxy == null) {
      return true;
    }
    var probe =
        HttpRequest.newBuilder(proxy.resolve("/health")).timeout(Duration.ofSeconds(3)).build();
    try {
      return client.send(probe, HttpResponse.BodyHandlers.discarding()).statusCode() == 204;
    } catch (InterruptedException error) {
      Thread.currentThread().interrupt();
      return false;
    } catch (IOException error) {
      return false;
    }
  }

  Execution compile(String source) {
    byte[] code = source.getBytes(StandardCharsets.UTF_8);
    if (proxy != null) {
      return call("/compile", code, 16 * MIB);
    }
    return execute(
        List.of("compile", Integer.toString(code.length)),
        compileMemoryMb,
        10_000,
        16 * MIB,
        List.of(code));
  }

  Execution run(byte[] program, String input, int cpuMs, int memoryMb) {
    byte[] stdin = input.getBytes(StandardCharsets.UTF_8);
    if (proxy != null) {
      byte[] payload =
          ByteBuffer.allocate(Integer.BYTES + program.length + stdin.length)
              .putInt(program.length)
              .put(program)
              .put(stdin)
              .array();
      return call("/run/" + cpuMs + "/" + memoryMb, payload, MIB);
    }
    return execute(
        List.of("run", Integer.toString(cpuMs), Integer.toString(program.length)),
        memoryMb,
        3 * cpuMs,
        MIB,
        List.of(program, stdin));
  }

  private Execution call(String path, byte[] body, int outputLimit) {
    var request =
        HttpRequest.newBuilder(proxy.resolve(path))
            .timeout(Duration.ofSeconds(45))
            .POST(HttpRequest.BodyPublishers.ofByteArray(body))
            .build();
    try {
      var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
      try (var output = response.body()) {
        if (response.statusCode() != 200) {
          throw new IllegalStateException("Sandbox proxy rejected the operation.");
        }
        byte[] stdout = output.readNBytes(outputLimit + 1);
        if (stdout.length > outputLimit) {
          throw new IllegalStateException("Sandbox proxy response exceeded its output limit.");
        }
        return new Execution(
            Outcome.valueOf(response.headers().firstValue("X-Sandbox-Outcome").orElseThrow()),
            stdout,
            response.headers().firstValue("X-Sandbox-Container").orElseThrow());
      }
    } catch (InterruptedException error) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Sandbox proxy call was interrupted.", error);
    } catch (IOException error) {
      throw new IllegalStateException("Sandbox proxy is unavailable.", error);
    }
  }

  boolean containerGone(String name) throws IOException, InterruptedException {
    if (proxy == null) {
      var inspection = new ProcessBuilder("docker", "inspect", name).start();
      return inspection.waitFor() != 0;
    }
    var request =
        HttpRequest.newBuilder(proxy.resolve("/status/" + name))
            .timeout(Duration.ofSeconds(15))
            .GET()
            .build();
    return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == 404;
  }

  private Execution execute(
      List<String> args, int memoryMb, int wallMs, int outputLimit, List<byte[]> input) {
    String name = "leetkob-judge-" + UUID.randomUUID();
    var labels = System.getenv("JUDGE_SANDBOX_SCOPE");
    var command =
        new ArrayList<>(
            List.of(
                "docker",
                "run",
                "--pull=never",
                "--name",
                name,
                "--interactive",
                "--network=none",
                "--read-only",
                "--cap-drop=ALL",
                "--security-opt=no-new-privileges",
                "--user=65534:65534",
                "--ipc=none",
                "--cgroupns=private",
                "--ulimit=core=0:0",
                "--cpus=1",
                "--pids-limit=16",
                "--memory=" + memoryMb + "m",
                "--memory-swap=" + memoryMb + "m",
                "--log-driver=none",
                "--tmpfs=/work:rw,exec,nosuid,nodev,size=32m,mode=1777",
                image));
    if (labels != null) {
      command.addAll(2, List.of("--label", "org.leetkob.sandbox-scope=" + labels));
    }
    command.addAll(args);
    Process process = null;
    var io = Executors.newVirtualThreadPerTaskExecutor();
    boolean compiling = args.getFirst().equals("compile");
    try {
      process = new ProcessBuilder(command).start();
      final Process attached = process;
      var written = io.submit(() -> writeInput(attached, input));
      var observed = new AtomicLong();
      var stdout =
          io.submit(() -> readOutput(attached.getInputStream(), observed, outputLimit, true));
      var stderr =
          io.submit(() -> readOutput(attached.getErrorStream(), observed, outputLimit, false));
      long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(wallMs + DOCKER_GRACE_MS);
      while (!process.waitFor(20, TimeUnit.MILLISECONDS)) {
        if (observed.get() > outputLimit) {
          return new Execution(Outcome.OUTPUT, new byte[0], name);
        }
        if (System.nanoTime() >= deadline) {
          throw new IllegalStateException("Docker sandbox exceeded its cleanup deadline.");
        }
      }
      byte[] output = stdout.get(DOCKER_GRACE_MS, TimeUnit.MILLISECONDS);
      stderr.get(DOCKER_GRACE_MS, TimeUnit.MILLISECONDS);
      written.get(DOCKER_GRACE_MS, TimeUnit.MILLISECONDS);
      int exitCode = process.exitValue();
      boolean outputExceeded = observed.get() > outputLimit;
      Outcome outcome =
          resolveOutcome(
              exitCode,
              compiling,
              outputExceeded,
              name,
              DockerSandbox::inspectContainerState,
              Thread::sleep);
      return new Execution(outcome, output, name);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Docker sandbox was interrupted.", e);
    } catch (IOException | ExecutionException | TimeoutException e) {
      throw new IllegalStateException("Docker sandbox did not finish normally.", e);
    } finally {
      try {
        if (process != null) {
          // Keep the stopped container long enough to inspect OOMKilled, then always remove it.
          try {
            remove(name);
          } finally {
            if (process.isAlive()) {
              process.destroyForcibly();
            }
          }
        }
      } finally {
        io.shutdownNow();
      }
    }
  }

  private static void writeInput(Process attached, List<byte[]> input) {
    try (var stdin = attached.getOutputStream()) {
      for (byte[] bytes : input) {
        stdin.write(bytes);
      }
    } catch (IOException ignored) {
      // A submission may exit before it reads all the input. Its exit determines the outcome.
    }
  }

  private static byte[] readOutput(InputStream stream, AtomicLong observed, int limit, boolean keep)
      throws IOException {
    try (stream;
        var captured = new ByteArrayOutputStream()) {
      byte[] buffer = new byte[8192];
      int length;
      while ((length = stream.read(buffer)) != -1) {
        if (observed.addAndGet(length) > limit) {
          break;
        }
        if (keep) {
          captured.write(buffer, 0, length);
        }
      }
      return captured.toByteArray();
    }
  }

  static Outcome decode(int exitCode, boolean compiling) {
    return decode(exitCode, compiling, false);
  }

  static Outcome decode(int exitCode, boolean compiling, boolean oomKilled) {
    // The supervisor can be killed before it reports the cgroup memory event. Compile has no
    // untrusted executable yet; run requires Docker's independent OOM evidence.
    if (exitCode == 137 && (compiling || oomKilled)) {
      return Outcome.MEMORY;
    }
    return switch (exitCode) {
      case 0 -> Outcome.OK;
      case 10 -> Outcome.CPU;
      case 11 -> Outcome.WALL;
      case 12 -> Outcome.MEMORY;
      case 13 -> Outcome.PROGRAM_ERROR;
      default -> throw new IllegalStateException("Sandbox infrastructure exit code: " + exitCode);
    };
  }

  static Outcome resolveOutcome(
      int exitCode,
      boolean compiling,
      boolean outputExceeded,
      String containerName,
      StateInspector inspector,
      Sleeper sleeper) {
    if (outputExceeded) {
      return Outcome.OUTPUT;
    }
    if (exitCode == 137 && !compiling) {
      OomInspection inspection =
          inspectOomState(containerName, inspector, sleeper, OOM_RECHECK_DELAYS_MS);
      if (inspection.oomKilled()) {
        return decode(exitCode, false, true);
      }
      ContainerState state = inspection.state();
      LOG.atWarn()
          .addKeyValue("event", "sandbox_exit_137_without_oom")
          .addKeyValue("container", containerName)
          .addKeyValue("exit_code", exitCode)
          .addKeyValue("attempts", inspection.attempts())
          .addKeyValue("container_status", state.status())
          .addKeyValue("docker_exit_code", state.exitCode())
          .addKeyValue("oom_killed", state.oomKilled())
          .addKeyValue("started_at", state.startedAt())
          .addKeyValue("finished_at", state.finishedAt())
          .addKeyValue("docker_error", state.error())
          .log("Sandbox exited with 137 without Docker OOMKilled evidence");
      throw new IllegalStateException(formatUnexplainedExit137(state, inspection.attempts()));
    }
    return decode(exitCode, compiling, false);
  }

  static OomInspection inspectOomState(
      String name, StateInspector inspector, Sleeper sleeper, long[] retryDelaysMs) {
    int attempts = 1;
    ContainerState state = inspector.inspect(name);
    if (state.oomKilled()) {
      return new OomInspection(state, attempts);
    }
    for (long delayMs : retryDelaysMs) {
      try {
        sleeper.sleep(delayMs);
      } catch (InterruptedException error) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException("Docker OOM inspection was interrupted.", error);
      }
      attempts++;
      state = inspector.inspect(name);
      if (state.oomKilled()) {
        LOG.atInfo()
            .addKeyValue("event", "sandbox_oom_delayed")
            .addKeyValue("container", name)
            .addKeyValue("attempts", attempts)
            .addKeyValue("container_status", state.status())
            .addKeyValue("docker_exit_code", state.exitCode())
            .addKeyValue("started_at", state.startedAt())
            .addKeyValue("finished_at", state.finishedAt())
            .log("Docker reported OOMKilled on a subsequent inspect");
        return new OomInspection(state, attempts);
      }
    }
    return new OomInspection(state, attempts);
  }

  static ContainerState parseContainerState(String raw) {
    String trimmed = raw.replaceFirst("[\\r\\n]+$", "");
    String[] parts = trimmed.split("\t", 6);
    if (parts.length != 6) {
      throw new IllegalStateException("Docker returned an invalid sandbox OOM state.");
    }
    boolean oomKilled =
        switch (parts[2]) {
          case "true" -> true;
          case "false" -> false;
          default ->
              throw new IllegalStateException("Docker returned an invalid sandbox OOM state.");
        };
    return new ContainerState(parts[0], parts[1], oomKilled, parts[3], parts[4], parts[5]);
  }

  private static String formatUnexplainedExit137(ContainerState state, int attempts) {
    String errorSuffix = state.error().isEmpty() ? "" : ", error=" + state.error();
    return "Sandbox infrastructure exit code: 137 (status="
        + state.status()
        + ", dockerExitCode="
        + state.exitCode()
        + ", oomKilled=false, attempts="
        + attempts
        + errorSuffix
        + ")";
  }

  private static ContainerState inspectContainerState(String name) {
    Process inspect = null;
    try {
      inspect =
          new ProcessBuilder(
                  "docker", "inspect", "--type=container", "--format", STATE_FORMAT, name)
              .redirectErrorStream(true)
              .start();
      if (!inspect.waitFor(DOCKER_GRACE_MS, TimeUnit.MILLISECONDS)) {
        inspect.destroyForcibly();
        throw new IllegalStateException("Docker did not report the sandbox OOM state.");
      }
      String state;
      try (var output = inspect.getInputStream()) {
        state = new String(output.readNBytes(4096), StandardCharsets.UTF_8);
      }
      if (inspect.exitValue() != 0) {
        throw new IllegalStateException("Docker could not inspect the sandbox OOM state.");
      }
      return parseContainerState(state);
    } catch (InterruptedException error) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Docker OOM inspection was interrupted.", error);
    } catch (IOException error) {
      throw new IllegalStateException("Could not inspect the sandbox OOM state.", error);
    } finally {
      if (inspect != null && inspect.isAlive()) {
        inspect.destroyForcibly();
      }
    }
  }

  private static void remove(String name) {
    // Preserve an interrupt for the worker after the cleanup request has completed.
    boolean interrupted = Thread.interrupted();
    try {
      long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(DOCKER_GRACE_MS);
      do {
        var cleanup =
            new ProcessBuilder("docker", "rm", "-f", name).redirectErrorStream(true).start();
        if (!cleanup.waitFor(DOCKER_GRACE_MS, TimeUnit.MILLISECONDS)) {
          cleanup.destroyForcibly();
          break;
        }
        String response;
        try (var output = cleanup.getInputStream()) {
          response = new String(output.readNBytes(4096), StandardCharsets.UTF_8);
        }
        if (cleanup.exitValue() == 0 || response.contains("No such container: " + name)) {
          return;
        }
        if (!response.contains("is already in progress")) {
          break;
        }
        // Docker may already be performing --rm after the sandbox exited.
        Thread.sleep(50);
      } while (System.nanoTime() < deadline);
      throw new IllegalStateException("Could not remove sandbox container " + name);
    } catch (InterruptedException e) {
      interrupted = true;
      throw new IllegalStateException("Sandbox cleanup was interrupted.", e);
    } catch (IOException e) {
      throw new IllegalStateException("Could not run sandbox cleanup.", e);
    } finally {
      if (interrupted) {
        Thread.currentThread().interrupt();
      }
    }
  }
}
