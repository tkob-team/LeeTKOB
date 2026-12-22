package com.leetkob.backend.judge;

import static org.assertj.core.api.Assertions.assertThat;

import com.leetkob.backend.TestcontainersConfiguration;
import com.leetkob.backend.judge.JudgeQueue.Result;
import com.leetkob.backend.judge.JudgeQueue.TestResult;
import com.leetkob.backend.judge.JudgeQueue.Verdict;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

/** Two grading slots share one PostgreSQL queue (JUDGE_CONCURRENCY=2). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class JudgeConcurrencyIntegrationTest {

  private static final Duration LEASE = Duration.ofMinutes(1);
  private static final String CODE = "int main() { return 0; }\n";
  private static final Result AC = new Result(Verdict.AC, List.of(new TestResult(1, Verdict.AC)));
  private static final Result WA = new Result(Verdict.WA, List.of(new TestResult(1, Verdict.WA)));

  @Autowired private JdbcClient jdbc;
  @Autowired private JudgeQueue queue;
  @Autowired private JsonMapper json;

  private UUID student;
  private UUID lab;

  @BeforeEach
  void seed() {
    jdbc.sql("truncate submissions, labs, class_members, classes, users cascade").update();
    student = UUID.randomUUID();
    UUID classId = UUID.randomUUID();
    lab = UUID.randomUUID();
    jdbc.sql("insert into users (id) values (?)").param(student).update();
    jdbc.sql("insert into classes (id, name) values (?, 'Concurrency test')")
        .param(classId)
        .update();
    jdbc.sql(
            """
            insert into labs (id, class_id, opens_at, due_at)
            values (?, ?, now() - interval '1 day', now() + interval '1 day')
            """)
        .params(lab, classId)
        .update();
  }

  @Test
  void twoWorkersGradeEveryJobExactlyOnceAndInParallel() throws Exception {
    int jobs = 40;
    var created = new ArrayList<UUID>();
    for (int i = 0; i < jobs; i++) {
      created.add(job(jobs - i));
    }
    Map<UUID, AtomicInteger> graded = new ConcurrentHashMap<>();
    var inFlight = new AtomicInteger();
    var mostInFlight = new AtomicInteger();
    var bothStarted = new CountDownLatch(2);
    JudgeWorker.Judge judge =
        claim -> {
          int now = inFlight.incrementAndGet();
          mostInFlight.accumulateAndGet(now, Math::max);
          try {
            graded
                .computeIfAbsent(claim.submissionId(), id -> new AtomicInteger())
                .incrementAndGet();
            // Each slot holds its first job until the other has claimed one too.
            bothStarted.countDown();
            assertThat(bothStarted.await(10, TimeUnit.SECONDS)).isTrue();
            Thread.sleep(5);
            return AC;
          } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(error);
          } finally {
            inFlight.decrementAndGet();
          }
        };

    var slots = Executors.newFixedThreadPool(2);
    try {
      var runs = new ArrayList<Future<Integer>>();
      for (int slot = 0; slot < 2; slot++) {
        var worker = new JudgeWorker(queue, judge, LEASE);
        runs.add(
            slots.submit(() -> {
              int completed = 0;
              while (worker.runOne() == JudgeWorker.Outcome.COMPLETED) {
                completed++;
              }
              return completed;
            }));
      }
      int first = runs.get(0).get(60, TimeUnit.SECONDS);
      int second = runs.get(1).get(60, TimeUnit.SECONDS);
      assertThat(first + second).isEqualTo(jobs);
      assertThat(first).isPositive();
      assertThat(second).isPositive();
    } finally {
      slots.shutdownNow();
    }

    assertThat(graded.keySet()).containsExactlyInAnyOrderElementsOf(created);
    assertThat(graded.values()).allSatisfy(count -> assertThat(count.get()).isEqualTo(1));
    assertThat(mostInFlight.get()).isEqualTo(2);
    assertThat(count("select count(*) from judge_jobs where finished_at is not null"))
        .isEqualTo(jobs);
    assertThat(count("select count(distinct submission_id) from check_jobs")).isEqualTo(jobs);
    assertThat(count("select count(*) from check_jobs")).isEqualTo(jobs);
  }

  @Test
  void twoSlotsClaimingTheSameJobAtTheSameInstantNeverBothGetIt() throws Exception {
    var slots = Executors.newFixedThreadPool(2);
    try {
      for (int round = 0; round < 100; round++) {
        UUID only = job(1);
        var together = new CyclicBarrier(2);
        Callable<Optional<JudgeQueue.Claim>> claim =
            () -> {
              together.await(10, TimeUnit.SECONDS);
              return queue.claim(LEASE);
            };
        var first = slots.submit(claim);
        var second = slots.submit(claim);
        var won =
            Stream.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS))
                .flatMap(Optional::stream)
                .toList();
        assertThat(won).as("round %d", round).hasSize(1);
        assertThat(won.getFirst().submissionId()).isEqualTo(only);
        assertThat(queue.complete(won.getFirst(), AC)).isTrue();
      }
    } finally {
      slots.shutdownNow();
    }
    assertThat(count("select count(*) from check_jobs")).isEqualTo(100);
  }

  @Test
  void jobOfDeadSlotIsGradedAgainByTheOtherSlotAfterItsLease() throws Exception {
    UUID abandoned = job(2);
    UUID other = job(1);
    var claimed = new CountDownLatch(1);
    var dead = new CountDownLatch(1);
    // The first slot's lease is short; its judge never returns while the slot is "dead".
    var dying =
        new JudgeWorker(
            queue,
            claim -> {
              claimed.countDown();
              try {
                dead.await();
              } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
              }
              return AC;
            },
            Duration.ofSeconds(1));
    var survivor = new JudgeWorker(queue, claim -> WA, LEASE);

    var slot = Executors.newSingleThreadExecutor();
    try {
      final var late = slot.submit(dying::runOne);
      assertThat(claimed.await(10, TimeUnit.SECONDS)).isTrue();

      // The other slot is not blocked: it takes the next job, then finds nothing it may claim.
      assertThat(survivor.runOne()).isEqualTo(JudgeWorker.Outcome.COMPLETED);
      assertThat(finished(other)).isTrue();
      assertThat(survivor.runOne()).isEqualTo(JudgeWorker.Outcome.IDLE);
      assertThat(finished(abandoned)).isFalse();

      // Once the dead slot's lease expires, the job is claimed and graded again.
      long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
      JudgeWorker.Outcome outcome = JudgeWorker.Outcome.IDLE;
      while (outcome == JudgeWorker.Outcome.IDLE && System.nanoTime() < deadline) {
        Thread.sleep(100);
        outcome = survivor.runOne();
      }
      assertThat(outcome).isEqualTo(JudgeWorker.Outcome.COMPLETED);
      assertThat(finished(abandoned)).isTrue();

      // A late answer from the slot that came back cannot replace the stored verdict.
      dead.countDown();
      assertThat(late.get(10, TimeUnit.SECONDS)).isEqualTo(JudgeWorker.Outcome.CLAIM_LOST);
    } finally {
      dead.countDown();
      slot.shutdownNow();
    }
    assertThat(json.readValue(readResult(abandoned), Result.class)).isEqualTo(WA);
    assertThat(count("select count(*) from check_jobs")).isZero();
  }

  private UUID job(int ageSeconds) {
    UUID submission = UUID.randomUUID();
    jdbc.sql(
            """
            with created as (
              insert into submissions (id, lab_id, student_id, idempotency_key, code, size_bytes,
                                       submitted_at)
              values (?, ?, ?, ?, ?, ?, now() - ? * interval '1 second')
              returning id, submitted_at
            )
            insert into judge_jobs (submission_id, enqueued_at)
            select id, submitted_at from created
            """)
        .params(submission, lab, student, submission.toString(), CODE, CODE.length(), ageSeconds)
        .update();
    return submission;
  }

  private boolean finished(UUID id) {
    return jdbc.sql("select finished_at is not null from judge_jobs where submission_id = ?")
        .param(id)
        .query(Boolean.class)
        .single();
  }

  private int count(String sql) {
    return jdbc.sql(sql).query(Integer.class).single();
  }

  private String readResult(UUID id) {
    return jdbc.sql("select result::text from judge_jobs where submission_id = ?")
        .param(id)
        .query(String.class)
        .single();
  }
}
