package com.leetkob.backend.submission;

import com.leetkob.backend.problem.ApiException;
import com.leetkob.backend.problem.ProblemType;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Bounded, authenticated stream of the same snapshots exposed by the status endpoint. */
@Component
class SubmissionEvents {

  private static final Duration STREAM_TIME = Duration.ofSeconds(20);
  private static final int PER_STUDENT = 3;
  private final Semaphore slots = new Semaphore(64);
  private final Map<UUID, Deque<Stream>> open = new HashMap<>();
  private final SubmissionRepository repository;

  SubmissionEvents(SubmissionRepository repository) {
    this.repository = repository;
  }

  /** One open stream: it gives back its slot exactly once, whoever ends it. */
  private final class Stream {
    private final UUID student;
    private final SseEmitter emitter;
    private final AtomicBoolean released = new AtomicBoolean();
    private final AtomicBoolean evicted = new AtomicBoolean();
    private volatile Thread thread;

    Stream(UUID student, SseEmitter emitter) {
      this.student = student;
      this.emitter = emitter;
    }

    void release() {
      if (released.compareAndSet(false, true)) {
        synchronized (open) {
          var streams = open.get(student);
          if (streams != null) {
            streams.remove(this);
            if (streams.isEmpty()) {
              open.remove(student);
            }
          }
        }
        slots.release();
      }
    }

    void abort() {
      evicted.set(true);
      Thread running = thread;
      if (running != null) {
        running.interrupt();
      }
      emitter.complete();
    }
  }

  /** Number of streams this student has open right now. */
  int openStreams(UUID student) {
    synchronized (open) {
      var streams = open.get(student);
      return streams == null ? 0 : streams.size();
    }
  }

  private Stream register(UUID student) {
    Stream stream;
    var emitter = new SseEmitter(STREAM_TIME.plusSeconds(5).toMillis());
    synchronized (open) {
      var streams = open.computeIfAbsent(student, key -> new ArrayDeque<>());
      while (streams.size() >= PER_STUDENT) {
        var oldest = streams.pollFirst();
        if (oldest.released.compareAndSet(false, true)) {
          slots.release(); // it is out of the queue already; only its slot is left to return
        }
        oldest.abort();
      }
      if (!slots.tryAcquire()) {
        if (streams.isEmpty()) {
          open.remove(student);
        }
        throw new ApiException(ProblemType.SUBMISSION_STREAM_BUSY, "Retry the submission stream.");
      }
      stream = new Stream(student, emitter);
      streams.addLast(stream);
    }
    return stream;
  }

  SseEmitter open(
      UUID lab,
      UUID submission,
      UUID student,
      SubmissionRepository.Status initial,
      Instant expiry) {
    var stream = register(student);
    var emitter = stream.emitter;
    var closed = new AtomicBoolean();
    emitter.onCompletion(() -> closed.set(true));
    emitter.onError(error -> closed.set(true));
    emitter.onTimeout(() -> closed.set(true));
    var timeLimit = Instant.now().plus(STREAM_TIME);
    var deadline = expiry.isBefore(timeLimit) ? expiry : timeLimit;
    stream.thread =
        Thread.startVirtualThread(() -> {
          try {
            var current = initial;
            if (Instant.now().isBefore(deadline)) {
              send(emitter, current);
            }
            while (!closed.get()
                && !stream.evicted.get()
                && !"completed".equals(current.status())
                && Instant.now().isBefore(deadline)) {
              Thread.sleep(Duration.ofSeconds(1));
              if (closed.get() || !Instant.now().isBefore(deadline)) {
                break;
              }
              var next = repository.status(lab, submission, student);
              if (closed.get() || !Instant.now().isBefore(deadline) || next.isEmpty()) {
                break;
              }
              if (!current.equals(next.get())) {
                current = next.get();
                send(emitter, current);
              } else {
                emitter.send(SseEmitter.event().comment("keepalive"));
              }
            }
            emitter.complete();
          } catch (IOException | RuntimeException e) {
            emitter.completeWithError(e);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            emitter.complete();
          } finally {
            stream.release();
          }
        });
    return emitter;
  }

  private static void send(SseEmitter emitter, SubmissionRepository.Status status)
      throws IOException {
    emitter.send(SseEmitter.event().name("status").data(status, MediaType.APPLICATION_JSON));
  }
}
