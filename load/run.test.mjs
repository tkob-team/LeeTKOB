// Unit tests for load/run.mjs: node --test load/
import assert from 'node:assert/strict';
import { createHmac } from 'node:crypto';
import { test } from 'node:test';
import {
  labBody, percentile, readConfig, report, retryAfterMs, schedule, studentEmail, studentPassword,
} from './run.mjs';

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
