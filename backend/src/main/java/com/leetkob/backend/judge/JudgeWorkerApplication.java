package com.leetkob.backend.judge;

import java.time.Duration;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/** Standalone process configuration. The normal HTTP application does not import it. */
@EnableAutoConfiguration
@EnableScheduling
@Import(PostgresJudgeQueue.class)
public class JudgeWorkerApplication {

  private static final Logger LOG = LoggerFactory.getLogger(JudgeWorkerApplication.class);
  private static final Duration LEASE = Duration.ofSeconds(60);
  private static final Duration POLL_DELAY = Duration.ofMillis(250);

  /** Most jobs one worker grades at once: the sandbox proxy serves this many operations. */
  static final int MAX_CONCURRENCY = SandboxProxy.SLOTS;

  /** Starts the non-HTTP worker using the same packaged application and database configuration. */
  public static void start(String... args) {
    new SpringApplicationBuilder(JudgeWorkerApplication.class)
        .web(WebApplicationType.NONE)
        .properties("logging.structured.json.add.service=judge-worker")
        .run(args);
  }

  /**
   * Parses JUDGE_CONCURRENCY: unset or blank is 1 (one job at a time); otherwise 1 to {@link
   * #MAX_CONCURRENCY}. Anything else stops the worker at startup instead of overloading the proxy.
   */
  static int concurrency(String value) {
    if (value == null || value.isBlank()) {
      return 1;
    }
    int parsed;
    try {
      parsed = Integer.parseInt(value.strip());
    } catch (NumberFormatException error) {
      parsed = 0;
    }
    if (parsed < 1 || parsed > MAX_CONCURRENCY) {
      throw new IllegalArgumentException(
          "JUDGE_CONCURRENCY must be a whole number from 1 to " + MAX_CONCURRENCY + ".");
    }
    return parsed;
  }

  @Bean
  JudgeConcurrency judgeConcurrency(@Value("${JUDGE_CONCURRENCY:}") String value) {
    return new JudgeConcurrency(concurrency(value));
  }

  /** One scheduler thread per slot, so the pollers never wait for each other. */
  @Bean
  ThreadPoolTaskScheduler taskScheduler(JudgeConcurrency concurrency) {
    var scheduler = new ThreadPoolTaskScheduler();
    scheduler.setPoolSize(concurrency.slots());
    scheduler.setThreadNamePrefix("judge-");
    scheduler.setWaitForTasksToCompleteOnShutdown(false);
    return scheduler;
  }

  /**
   * Registers one fixed-delay poller per slot. Each claims its own job: the claim query locks the
   * candidate row with FOR UPDATE SKIP LOCKED, so two pollers never receive the same job.
   */
  @Bean
  SchedulingConfigurer judgePollers(
      JudgeQueue queue,
      JdbcClient jdbc,
      JudgeConcurrency concurrency,
      @Value("${JUDGE_SANDBOX_IMAGE:" + DockerSandbox.DEFAULT_IMAGE + "}") String image) {
    var sandbox = new DockerSandbox(image);
    var worker = new JudgeWorker(queue, new DockerJudge(jdbc, queue, sandbox, LEASE), LEASE);
    return registrar -> {
      for (int slot = 0; slot < concurrency.slots(); slot++) {
        var poller = new PollingWorker(worker, sandbox::isReady, System::nanoTime);
        registrar.addFixedDelayTask(poller::poll, POLL_DELAY);
      }
    };
  }

  /** Number of jobs this worker process grades at the same time. */
  record JudgeConcurrency(int slots) {
    @EventListener(ApplicationReadyEvent.class)
    void ready() {
      LOG.info("event=judge_worker_started concurrency={}", slots);
    }
  }

  /** One grading slot. It is not thread-safe: each slot has its own poller and thread. */
  static final class PollingWorker {

    private static final long HEALTHY_NANOS = Duration.ofSeconds(2).toNanos();
    private static final long RETRY_NANOS = Duration.ofSeconds(5).toNanos();

    private final JudgeWorker worker;
    private final BooleanSupplier sandboxReady;
    private final LongSupplier clock;
    private boolean available;
    private long nextProbe;

    PollingWorker(JudgeWorker worker, BooleanSupplier sandboxReady, LongSupplier clock) {
      this.worker = worker;
      this.sandboxReady = sandboxReady;
      this.clock = clock;
      nextProbe = clock.getAsLong();
    }

    void poll() {
      if (clock.getAsLong() - nextProbe >= 0) {
        available = sandboxReady.getAsBoolean();
        nextProbe = clock.getAsLong() + (available ? HEALTHY_NANOS : RETRY_NANOS);
        if (!available) {
          LOG.warn("event=judge_sandbox_unavailable");
        }
      }
      if (!available) {
        return;
      }
      try {
        worker.runOne();
      } catch (RuntimeException e) {
        available = false;
        nextProbe = clock.getAsLong() + RETRY_NANOS;
        // Leave the lease for recovery. Do not log any untrusted source, output or diagnostics.
        LOG.warn("event=judge_worker_retry errorType={}", e.getClass().getSimpleName());
      }
    }
  }
}
