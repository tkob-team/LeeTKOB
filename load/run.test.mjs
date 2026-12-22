// Unit tests for load/run.mjs: node --test load/run.test.mjs
import assert from 'node:assert/strict';
import { execFile, execFileSync } from 'node:child_process';
import { createHash, createHmac, randomUUID } from 'node:crypto';
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:http';
import { availableParallelism, tmpdir } from 'node:os';
import { join } from 'node:path';
import { performance } from 'node:perf_hooks';
import { promisify } from 'node:util';
import { test } from 'node:test';
import {
  DISTINCT_VARIANTS, SAMPLE_CODE, codeHash, labBody, percentile, readConfig, report, retryAfterMs,
  run, sampleCode, schedule, studentEmail, studentPassword,
} from './run.mjs';

const execFileAsync = promisify(execFile);

const env = {
  BASE_URL: 'https://leetkob.example.org',
  LAB_ID: '3F2B1C9E-8A7D-4E6F-9B0A-1C2D3E4F5A6B',
  LOAD_CLASS_ID: '11111111-2222-4333-8444-555555555555',
  LOAD_SEED_SECRET: 's'.repeat(32),
  TA_EMAIL: 'ta@example.org',
  TA_PASSWORD: 'not-a-real-password',
};

test('80 requests leave within 10 s, evenly spread', () => {
  const times = schedule(80, 10_000);
  assert.equal(times.length, 80);
  assert.equal(times[0], 0);
  assert.equal(times[79], 9875);
  assert.ok(times.every((t, i) => i === 0 || t > times[i - 1]));
});

test('the password is the one LoadAccountSeeder sets', () => {
  const email = studentEmail(env.LOAD_CLASS_ID, 7);
  assert.equal(email, `load-${env.LOAD_CLASS_ID}-7@leetkob.test`);
  const expected = createHmac('sha256', env.LOAD_SEED_SECRET).update(email).digest('hex');
  assert.equal(studentPassword(env.LOAD_SEED_SECRET, email), expected);
  assert.match(expected, /^[0-9a-f]{64}$/);
});

test('Retry-After is honoured in seconds, with a floor and a ceiling', () => {
  assert.equal(retryAfterMs('3'), 3000);
  assert.equal(retryAfterMs(null), 1000);
  assert.equal(retryAfterMs('0'), 1000);
  assert.equal(retryAfterMs('600'), 60_000);
});

test('percentiles use the nearest rank', () => {
  const values = Array.from({ length: 80 }, (_, i) => i + 1);
  assert.equal(percentile(values, 0.5), 40);
  assert.equal(percentile(values, 0.95), 76);
  assert.equal(percentile([], 0.95), null);
});

test('configuration comes from the environment, with the defaults of the rubric', () => {
  const cfg = readConfig(env);
  assert.equal(cfg.api.href, 'https://leetkob.example.org/api/');
  assert.equal(cfg.labId, env.LAB_ID.toLowerCase());
  assert.equal(cfg.students, 80);
  assert.equal(cfg.windowMs, 10_000);
  assert.ok(cfg.deadlineMs < 15 * 60_000);
});

test('a bad setting is refused without echoing a secret', () => {
  for (const [name, value] of [
    ['BASE_URL', 'https://user:pw@leetkob.example.org'],
    ['BASE_URL', 'https://leetkob.example.org/api'],
    ['LAB_ID', 'nope'],
    ['LOAD_SEED_SECRET', 'short-secret'],
    ['TA_PASSWORD', ''],
  ]) {
    assert.throws(() => readConfig({ ...env, [name]: value }), (error) => {
      assert.ok(!error.message.includes(value) || value === '');
      return true;
    });
  }
});

test('the lab body passes its own sample and has a semantic constraint', () => {
  const body = labBody(new Date('2030-01-01T00:00:00Z'));
  assert.equal(body.tests.length, 2);
  assert.ok(body.constraints.some((c) => /wrote yourself/.test(c.text)));
  assert.ok(Date.parse(body.opensAt) < Date.parse(body.dueAt));
});

test('the report holds a Markdown table and the same numbers as JSON', () => {
  const out = report({
    utcStart: 'x', labId: 'l', students: 80, sentInWindow: 80, lastSendMs: 9875, accepted: 80,
    statuses: { 201: 80 }, studentsRetried: 0, judged: 80, checked: 80, verdicts: { AC: 80 },
    duplicates: 0, studentsNotExactlyOne: 0, newSubmissions: 80, p50Ms: 1, p95Ms: 2,
    judgeDrainMs: 3, checkerDrainMs: 4, submissionsSentToModel: 0, modelCalls: 0,
    modelAttempts: 0, modelAttemptsWithoutPrice: 0, modelAttemptCostUsd: 0, modelCallCostUsd: 0,
    passed: true, failures: [],
  });
  assert.match(out, /\| Created twice \(duplicates\) \| 0 \|/);
  assert.match(out, /\| Result \| PASS \|/);
  assert.equal(JSON.parse(out.split('```json\n')[1].split('\n```')[0]).accepted, 80);
});

test('prepare builds a dated class, the TA assignment and a lab open until 31 Jan 2027', async () => {
  const { prepareRequests, PREPARE_DUE_AT } = await import('./run.mjs');
  const now = new Date('2026-12-22T03:04:05Z');
  const r = prepareRequests(now, 'ta-id', 'class-id');
  assert.deepEqual(r.createClass, { method: 'POST', path: 'classes', body: { name: 'load-2026-12-22 03:04' } });
  assert.deepEqual(r.assignTa, { method: 'POST', path: 'classes/class-id/tas', body: { userId: 'ta-id' } });
  assert.equal(r.createLab.path, 'classes/class-id/labs');
  assert.equal(r.createLab.body.dueAt, '2027-01-31T23:59:00+07:00');
  assert.equal(PREPARE_DUE_AT, r.createLab.body.dueAt);
  assert.ok(Date.parse(r.createLab.body.opensAt) < Date.parse(r.createLab.body.dueAt));
  assert.deepEqual(r.createLab.body.tests, labBody(now).tests);
});

test('prepare refuses to build a lab that would close within the hour', async () => {
  const { prepareRequests } = await import('./run.mjs');
  assert.throws(() => prepareRequests(new Date('2027-01-31T16:30:00Z'), 't', 'c'), /closes at/);
});

test('prepare finds the TA by email and needs admin and TA credentials', async () => {
  const { findTa, readPrepareConfig } = await import('./run.mjs');
  const id = '11111111-2222-4333-8444-555555555555';
  assert.equal(findTa([{ id, email: 'TA1@leetkob.test' }], 'ta1@leetkob.test'), id);
  assert.throws(() => findTa([{ id, email: 'other@x' }], 'ta1@leetkob.test'), /not a TA/);
  const env = { BASE_URL: 'https://x.example', ADMIN_EMAIL: 'a@x', ADMIN_PASSWORD: 'pw-a', TA_EMAIL: 't@x', TA_PASSWORD: 'pw-t' };
  const cfg = readPrepareConfig(env);
  assert.equal(cfg.api.href, 'https://x.example/api/');
  assert.equal(cfg.adminEmail, 'a@x');
  for (const name of ['ADMIN_EMAIL', 'ADMIN_PASSWORD', 'TA_EMAIL', 'TA_PASSWORD', 'BASE_URL']) {
    assert.throws(() => readPrepareConfig({ ...env, [name]: '' }), new RegExp(`Set ${name}`));
  }
});

test('the 80 students send 80 programs with 80 different SHA-256 hashes', () => {
  assert.equal(DISTINCT_VARIANTS, 80);
  const codes = Array.from({ length: 80 }, (_, i) => sampleCode(i));
  assert.equal(new Set(codes.map(codeHash)).size, 80);
  assert.equal(codeHash('x'), createHash('sha256').update('x', 'utf8').digest('hex'));
  // Past 80 the names get a numeric suffix, so a larger run stays distinct too.
  const more = Array.from({ length: 240 }, (_, i) => sampleCode(i));
  assert.equal(new Set(more.map(codeHash)).size, 240);
});

test('variant 0 is the earlier sample, and no variant calls a library sort', () => {
  assert.equal(sampleCode(0), SAMPLE_CODE);
  assert.match(SAMPLE_CODE, /int key = a\[i\];/);
  for (let i = 0; i < 80; i++) {
    const code = sampleCode(i);
    assert.doesNotMatch(code, /std::sort|qsort|stable_sort|#include <algorithm>/);
    assert.match(code, /while \(j >= 0 && \w+\[j\] > \w+\)/);
  }
  assert.throws(() => sampleCode(-1), RangeError);
});

test('each variant compiles and passes the lab tests', { skip: !hasCompiler() }, async () => {
  const dir = mkdtempSync(join(tmpdir(), 'load-variants-'));
  try {
    const lab = labBody(new Date('2030-01-01T00:00:00Z'));
    const indexes = Array.from({ length: DISTINCT_VARIANTS }, (_, i) => i);
    // Compile in parallel, one g++ per CPU, so the 80 variants take seconds, not a minute.
    const width = availableParallelism();
    for (let first = 0; first < indexes.length; first += width) {
      await Promise.all(indexes.slice(first, first + width).map(async (i) => {
        const source = join(dir, `v${i}.cpp`);
        writeFileSync(source, sampleCode(i));
        await execFileAsync('g++', ['-std=c++17', '-O2', source, '-o', join(dir, `v${i}`)]);
      }));
    }
    for (const i of indexes) {
      for (const t of lab.tests) {
        const out = execFileSync(join(dir, `v${i}`), { input: t.input }).toString();
        assert.equal(out.trim(), t.expectedOutput.trim(), `variant ${i}`);
      }
    }
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
});

function hasCompiler() {
  try {
    execFileSync('g++', ['--version'], { stdio: 'ignore' });
    return true;
  } catch {
    return false;
  }
}

// A fake public API for run(): 429 with Retry-After on some first sends, and one submission that
// is stored before the server answers 5xx, so only the same Idempotency-Key can replay it.
function fakeApi({ labId, rateLimited, storedThen5xx }) {
  const byKey = new Map(); // Idempotency-Key -> receipt
  const submissions = []; // { id, studentId, key }
  const sends = new Map(); // studentId -> [{ key, at }]
  const studentOf = (req) => (req.headers.authorization ?? '').replace('Bearer ', '');
  const server = createServer((req, res) => {
    const url = new URL(req.url, 'http://fake');
    const send = (status, body, headers = {}) => {
      res.writeHead(status, { 'Content-Type': 'application/json', ...headers });
      res.end(body === undefined ? '' : JSON.stringify(body));
    };
    let raw = '';
    req.on('data', (chunk) => { raw += chunk; });
    req.on('end', () => {
      const path = url.pathname;
      if (req.method === 'POST' && path === '/api/auth/login') {
        return send(200, { token: JSON.parse(raw).email });
      }
      if (path === `/api/labs/${labId}/model-usage`) {
        return send(200, {
          submissions: submissions.length, submissionsSentToModel: 0, modelCalls: 0,
          modelCallCostUsd: 0, modelAttempts: 0, modelAttemptsWithoutPrice: 0, modelAttemptCostUsd: 0,
        });
      }
      if (path === `/api/labs/${labId}/review-queue`) {
        const items = submissions.map((s) => ({
          submissionId: s.id, student: { id: s.studentId }, judgeStatus: 'completed',
          reviewStatus: 'reviewed',
        }));
        return send(200, { items: url.searchParams.get('page') === '0' ? items : [], totalItems: items.length });
      }
      if (req.method === 'POST' && path === `/api/labs/${labId}/submissions`) {
        const student = studentOf(req);
        const key = req.headers['idempotency-key'];
        const log = sends.get(student) ?? [];
        log.push({ key, at: performance.now() });
        sends.set(student, log);
        if (byKey.has(key)) return send(200, byKey.get(key));
        if (rateLimited.has(student) && log.length === 1) {
          return send(429, { error: 'slow down' }, { 'Retry-After': '1' });
        }
        const receipt = { id: randomUUID(), studentId: student };
        byKey.set(key, receipt);
        submissions.push({ ...receipt, key });
        if (storedThen5xx.has(student) && log.length === 1) return send(503, { error: 'lost' });
        return send(201, receipt);
      }
      const status = path.match(new RegExp(`^/api/labs/${labId}/submissions/([^/]+)$`));
      if (status) return send(200, { status: 'completed', verdict: 'AC' });
      if (path === '/api/student/labs') {
        const mine = submissions.filter((s) => s.studentId === studentOf(req)).at(-1);
        return send(200, [{ id: labId, latestSubmissionId: mine?.id ?? null }]);
      }
      return send(404, { error: 'unknown' });
    });
  });
  return { server, submissions, sends };
}

test('run(): 429 and a stored-then-5xx send are retried with the same key, one submission each', async () => {
  const labId = '3f2b1c9e-8a7d-4e6f-9b0a-1c2d3e4f5a6b';
  const classId = '11111111-2222-4333-8444-555555555555';
  const email = (n) => studentEmail(classId, n);
  const rateLimited = new Set([email(2), email(5)]);
  const storedThen5xx = new Set([email(3)]);
  const api = fakeApi({ labId, rateLimited, storedThen5xx });
  await new Promise((resolve) => api.server.listen(0, '127.0.0.1', resolve));
  try {
    const r = await run({
      api: new URL(`http://127.0.0.1:${api.server.address().port}/api/`),
      labId, classId, secret: 's'.repeat(32), taEmail: 'ta@example.org', taPassword: 'x',
      students: 6, windowMs: 600, deadlineMs: 30_000, pollMs: 50,
    });

    // Exactly one stored submission per student, and the report agrees.
    const perStudent = Map.groupBy(api.submissions, (s) => s.studentId);
    assert.equal(perStudent.size, 6);
    for (const [student, rows] of perStudent) assert.equal(rows.length, 1, student);
    assert.equal(r.passed, true, r.failures.join('; '));
    assert.equal(r.accepted, 6);
    assert.equal(r.duplicates, 0);
    assert.equal(r.studentsNotExactlyOne, 0);
    assert.equal(r.newSubmissions, 6);
    assert.equal(r.studentsRetried, 3);
    assert.deepEqual(r.statuses, { 201: 5, 429: 2, 503: 1, 200: 1 });

    // Every send of a student carries the same key; each retry waited at least 1 s.
    for (const [student, log] of api.sends) {
      assert.equal(new Set(log.map((s) => s.key)).size, 1, student);
      const retried = rateLimited.has(student) || storedThen5xx.has(student);
      assert.equal(log.length, retried ? 2 : 1, student);
      if (retried) assert.ok(log[1].at - log[0].at >= 1000, `${student} waited ${log[1].at - log[0].at} ms`);
    }
  } finally {
    await new Promise((resolve) => api.server.close(resolve));
  }
});
