#!/usr/bin/env node
// PA#5 load test (T102): 80 seeded students each submit once to one lab within 10 seconds,
// through the public URL only. Runs as the container in load/Dockerfile; see load/README.md.
//
// Input comes only from environment variables (no files, no mounts):
//   BASE_URL          public origin, e.g. https://leetkob.example.org (the API is BASE_URL/api)
//   LAB_ID            the lab every student submits to
//   LOAD_CLASS_ID     class seeded by `seed-load`; student i is load-<class>-<i>@leetkob.test
//   LOAD_SEED_SECRET  the seed secret; password = hex(HMAC-SHA256(secret, email)), as in
//                     backend LoadAccountSeeder
//   TA_EMAIL, TA_PASSWORD  a TA of the class: reads the review queue and the lab's model use
// Optional: LOAD_STUDENTS (80), LOAD_WINDOW_SECONDS (10), LOAD_DEADLINE_SECONDS (840),
//   LOAD_POLL_SECONDS (1).
// Prints a Markdown report followed by the same numbers as JSON. Never prints a credential.
// Exit code: 0 all checks passed, 1 a check failed, 2 the run could not start.

import { createHash, createHmac, randomUUID } from 'node:crypto';
import { performance } from 'node:perf_hooks';
import { setTimeout as delay } from 'node:timers/promises';

// Reads n numbers and prints them sorted with an insertion sort written by hand, so a lab with a
// semantic constraint such as "sort with a loop you wrote yourself" sends it to the model.
//
// Each student sends a different variant of it: other names for the array, the key and the
// helper function, and another layout (all in main, helper before main, helper declared before
// and defined after main, reading in a helper). The checker reuses an earlier model verdict only
// for the same lab, constraint and SHA-256 of the exact code (checker/src/checker/worker.py,
// _REUSABLE), so different text means a separate model decision for every student. Variant 0 is
// the program the earlier runs sent; variants repeat their names with a numeric suffix after 80.
const ARRAY_NAMES = ['a', 'arr', 'v', 'nums', 'values'];
const KEY_NAMES = ['key', 'cur', 'x', 'pick'];
const HELPER_NAMES = ['insertionSort', 'sortAscending', 'orderValues', 'arrange', 'placeInOrder'];
export const LAYOUTS = 4;
export const DISTINCT_VARIANTS = ARRAY_NAMES.length * KEY_NAMES.length * LAYOUTS;

export function sampleCode(index) {
  if (!Number.isInteger(index) || index < 0) throw new RangeError('variant index');
  const round = Math.floor(index / DISTINCT_VARIANTS);
  const a = ARRAY_NAMES[index % ARRAY_NAMES.length] + (round > 0 ? String(round) : '');
  const k = KEY_NAMES[Math.floor(index / ARRAY_NAMES.length) % KEY_NAMES.length];
  const layout = Math.floor(index / (ARRAY_NAMES.length * KEY_NAMES.length)) % LAYOUTS;
  const f = HELPER_NAMES[index % HELPER_NAMES.length];
  const sortBody = (indent) => [
    `for (int i = 1; i < n; i++) {`,
    `  int ${k} = ${a}[i];`,
    `  int j = i - 1;`,
    `  while (j >= 0 && ${a}[j] > ${k}) {`,
    `    ${a}[j + 1] = ${a}[j];`,
    `    j--;`,
    `  }`,
    `  ${a}[j + 1] = ${k};`,
    `}`,
  ].map((line) => indent + line).join('\n');
  const print = `  for (int i = 0; i < n; i++) std::cout << ${a}[i] << (i + 1 < n ? " " : "\\n");`;
  const helper = `void ${f}(std::vector<int>& ${a}) {\n  int n = ${a}.size();\n${sortBody('  ')}\n}`;
  switch (layout) {
    case 0:
      return `#include <iostream>
#include <vector>

int main() {
  int n;
  std::cin >> n;
  std::vector<int> ${a}(n);
  for (int i = 0; i < n; i++) std::cin >> ${a}[i];
${sortBody('  ')}
${print}
  return 0;
}
`;
    case 1:
      return `#include <iostream>
#include <vector>

${helper}

int main() {
  int n;
  std::cin >> n;
  std::vector<int> ${a}(n);
  for (int i = 0; i < n; i++) std::cin >> ${a}[i];
  ${f}(${a});
${print}
  return 0;
}
`;
    case 2:
      return `#include <vector>
#include <iostream>

void ${f}(std::vector<int>& ${a});

int main() {
  int n;
  std::cin >> n;
  std::vector<int> ${a}(n);
  for (int i = 0; i < n; i++) std::cin >> ${a}[i];
  ${f}(${a});
${print}
  return 0;
}

${helper}
`;
    default:
      return `#include <vector>
#include <iostream>

std::vector<int> read${f[0].toUpperCase()}${f.slice(1)}Input() {
  int n;
  std::cin >> n;
  std::vector<int> ${a}(n);
  for (int i = 0; i < n; i++) std::cin >> ${a}[i];
  return ${a};
}

int main() {
  std::vector<int> ${a} = read${f[0].toUpperCase()}${f.slice(1)}Input();
  int n = ${a}.size();
${sortBody('  ')}
${print}
  return 0;
}
`;
  }
}

export const SAMPLE_CODE = sampleCode(0);

export function codeHash(code) {
  return createHash('sha256').update(code, 'utf8').digest('hex');
}

// A lab whose tests SAMPLE_CODE passes. `node run.mjs lab-json` prints it for the TA to create.
export function labBody(now = new Date(), dueAt = null) {
  const hours = (h) => new Date(now.getTime() + h * 3_600_000).toISOString();
  return {
    title: 'PA5 load test',
    statementMd: 'Read n, then n integers. Print them in ascending order, separated by spaces.',
    opensAt: hours(-1),
    dueAt: dueAt ?? hours(24),
    cpuTimeMs: 1000,
    memoryMb: 256,
    tests: [
      { input: '5\n3 1 4 1 5\n', expectedOutput: '1 1 3 4 5\n' },
      { input: '1\n7\n', expectedOutput: '7\n' },
    ],
    constraints: [
      { code: 'C1', text: 'Do not call a library sort function: `std::sort`.', deduction: 2 },
      {
        code: 'C2',
        text: 'Sort the numbers with a sorting loop you wrote yourself, not a library call.',
        deduction: 3,
      },
    ],
  };
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

class ConfigError extends Error {}

export function readConfig(env) {
  const need = (name) => {
    const value = env[name]?.trim();
    if (!value) throw new ConfigError(`Set ${name}.`);
    return value;
  };
  const integer = (name, fallback, min, max) => {
    const raw = env[name]?.trim();
    if (!raw) return fallback;
    if (!/^\d+$/.test(raw) || Number(raw) < min || Number(raw) > max) {
      throw new ConfigError(`${name} must be an integer from ${min} to ${max}.`);
    }
    return Number(raw);
  };
  let base;
  try {
    base = new URL(need('BASE_URL'));
  } catch (error) {
    if (error instanceof ConfigError) throw error;
    throw new ConfigError('BASE_URL is not a valid URL.'); // never echo the value
  }
  if (!['http:', 'https:'].includes(base.protocol) || base.username || base.password
      || base.pathname !== '/' || base.search || base.hash) {
    throw new ConfigError('BASE_URL must be an http(s) origin without credentials or a path.');
  }
  const labId = need('LAB_ID').toLowerCase();
  const classId = need('LOAD_CLASS_ID').toLowerCase();
  if (!UUID.test(labId)) throw new ConfigError('LAB_ID must be a UUID.');
  if (!UUID.test(classId)) throw new ConfigError('LOAD_CLASS_ID must be a UUID.');
  const secret = need('LOAD_SEED_SECRET');
  if (secret.length < 32) throw new ConfigError('LOAD_SEED_SECRET must have at least 32 characters.');
  return {
    api: new URL('/api/', base),
    labId,
    classId,
    secret,
    taEmail: need('TA_EMAIL'),
    taPassword: need('TA_PASSWORD'),
    students: integer('LOAD_STUDENTS', 80, 1, 80),
    windowMs: integer('LOAD_WINDOW_SECONDS', 10, 1, 60) * 1000,
    deadlineMs: integer('LOAD_DEADLINE_SECONDS', 840, 60, 900) * 1000,
    pollMs: integer('LOAD_POLL_SECONDS', 1, 1, 30) * 1000,
  };
}

export function studentEmail(classId, number) {
  return `load-${classId}-${number}@leetkob.test`;
}

export function studentPassword(secret, email) {
  return createHmac('sha256', secret).update(email).digest('hex');
}

/** Milliseconds to wait for a 429, from Retry-After in seconds (at least 1 s, at most 60 s). */
export function retryAfterMs(header) {
  const seconds = Number(header);
  return Number.isFinite(seconds) && seconds > 0 ? Math.min(seconds, 60) * 1000 : 1000;
}

/** Sending times for n requests spread evenly over the window: 0, w/n, 2w/n, … (all < w). */
export function schedule(count, windowMs) {
  return Array.from({ length: count }, (_, i) => Math.floor((i * windowMs) / count));
}

export function percentile(values, fraction) {
  if (values.length === 0) return null;
  const sorted = [...values].sort((a, b) => a - b);
  return Math.round(sorted[Math.max(0, Math.ceil(sorted.length * fraction) - 1)]);
}

const clock = { start: 0, now: () => performance.now() };

function bump(counts, key) {
  counts[key] = (counts[key] ?? 0) + 1;
}

async function call(cfg, path, { token, method = 'GET', body, headers = {}, timeoutMs = 15_000 } = {}) {
  const response = await fetch(new URL(path, cfg.api), {
    method,
    headers: {
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...(body ? { 'Content-Type': 'application/json' } : {}),
      ...headers,
    },
    body: body ? JSON.stringify(body) : undefined,
    redirect: 'error',
    signal: AbortSignal.timeout(timeoutMs),
  });
  const text = await response.text();
  let json = null;
  try {
    json = text ? JSON.parse(text) : null;
  } catch {
    json = null;
  }
  return { status: response.status, headers: response.headers, json };
}

async function login(cfg, email, password, until) {
  for (;;) {
    const res = await call(cfg, 'auth/login', { method: 'POST', body: { email, password } });
    if (res.status === 200 && typeof res.json?.token === 'string') return res.json.token;
    if (res.status === 429 && clock.now() < until) {
      await delay(retryAfterMs(res.headers.get('retry-after')));
      continue;
    }
    // The address is synthetic; the password is never part of the message.
    throw new ConfigError(`Sign-in failed with HTTP ${res.status} for ${email}.`);
  }
}

async function getJson(cfg, path, token, until) {
  for (;;) {
    try {
      const res = await call(cfg, path, { token });
      if (res.status === 200) return res.json;
      if (res.status !== 429 && res.status < 500) {
        throw new ConfigError(`GET ${path.split('?')[0]} returned HTTP ${res.status}.`);
      }
      await delay(res.status === 429 ? retryAfterMs(res.headers.get('retry-after')) : 1000);
    } catch (error) {
      if (error instanceof ConfigError) throw error;
      await delay(1000);
    }
    if (clock.now() >= until) throw new ConfigError(`GET ${path.split('?')[0]} did not answer.`);
  }
}

/** Every item of the TA review queue for the lab, earlier AC submissions included. */
async function queueItems(cfg, taToken, until) {
  const items = [];
  for (let page = 0; ; page++) {
    const body = await getJson(
      cfg, `labs/${cfg.labId}/review-queue?page=${page}&size=100&includeEarlier=true`, taToken, until,
    );
    items.push(...body.items);
    if (items.length >= body.totalItems || body.items.length === 0) return items;
  }
}

function countByStudent(items) {
  const counts = new Map();
  for (const item of items) counts.set(item.student.id, (counts.get(item.student.id) ?? 0) + 1);
  return counts;
}

async function submitOnce(cfg, student, statuses, until) {
  const key = randomUUID(); // one key per student: a retry can only replay, never add
  student.sentAt = clock.now();
  for (;;) {
    let res;
    try {
      res = await call(cfg, `labs/${cfg.labId}/submissions`, {
        token: student.token,
        method: 'POST',
        body: { code: student.code },
        headers: { 'Idempotency-Key': key },
      });
    } catch {
      bump(statuses, 'network-error');
      if (clock.now() >= until) return;
      await delay(1000);
      continue;
    }
    bump(statuses, String(res.status));
    if (res.status === 201 || res.status === 200) {
      student.receipt = res.json;
      student.acceptedAt = clock.now();
      student.replayed = res.status === 200;
      return;
    }
    if (clock.now() >= until) return;
    if (res.status === 429) {
      student.retries += 1;
      await delay(retryAfterMs(res.headers.get('retry-after')));
    } else if (res.status >= 500) {
      student.retries += 1;
      await delay(1000);
    } else {
      return; // 4xx other than 429: a retry would get the same answer
    }
  }
}

async function pollResults(cfg, students, until) {
  const pending = new Set(students.filter((s) => s.receipt?.id));
  while (pending.size > 0 && clock.now() < until) {
    const round = [...pending];
    for (let i = 0; i < round.length; i += 16) {
      await Promise.all(round.slice(i, i + 16).map(async (student) => {
        try {
          const res = await call(cfg, `labs/${cfg.labId}/submissions/${student.receipt.id}`, {
            token: student.token,
          });
          if (res.status === 200 && res.json?.status === 'completed') {
            student.verdict = res.json.verdict;
            student.completedAt = clock.now();
            pending.delete(student);
          }
        } catch {
          // a missed poll is retried in the next round
        }
      }));
    }
    if (pending.size > 0) await delay(cfg.pollMs);
  }
}

async function waitForChecker(cfg, taToken, ids, until) {
  for (;;) {
    const items = (await queueItems(cfg, taToken, until)).filter((i) => ids.has(i.submissionId));
    const done = items.filter((i) => i.judgeStatus === 'completed' && i.reviewStatus !== 'reviewing');
    if (done.length === ids.size) return { checked: done.length, at: clock.now() };
    if (clock.now() >= until) return { checked: done.length, at: null };
    await delay(3000);
  }
}

function delta(after, before, field) {
  return Math.round((Number(after[field]) - Number(before[field])) * 1e6) / 1e6;
}

export function report(r) {
  const rows = [
    ['Students (distinct accounts)', r.students],
    ['Requests sent within the window', `${r.sentInWindow}/${r.students} (last sent at ${r.lastSendMs} ms)`],
    ['Submissions accepted (201, or 200 replay)', r.accepted],
    ['Different code variants / distinct SHA-256 among accepted', `${r.codeVariants} / ${r.codeHashes}`],
    ['Responses by status', JSON.stringify(r.statuses)],
    ['Students who retried after 429 or 5xx', r.studentsRetried],
    ['Final judge result (verdict) received', `${r.judged}/${r.accepted}`],
    ['Checker finished (TA queue no longer "reviewing")', `${r.checked}/${r.accepted}`],
    ['Verdicts', JSON.stringify(r.verdicts)],
    ['Created twice (duplicates)', r.duplicates],
    ['Students whose count changed by other than 1', r.studentsNotExactlyOne],
    ['New submissions in the lab (model-usage)', r.newSubmissions],
    ['Submit → verdict p50 / p95', `${r.p50Ms} ms / ${r.p95Ms} ms`],
    ['Queue drained (first send → last verdict)', r.judgeDrainMs === null ? 'not within the deadline' : `${r.judgeDrainMs} ms`],
    ['Queue drained incl. checker (first send → last checked)', r.checkerDrainMs === null ? 'not within the deadline' : `${r.checkerDrainMs} ms`],
    ['Submissions sent to the model', r.submissionsSentToModel],
    ['Model calls / provider attempts', `${r.modelCalls} / ${r.modelAttempts} (${r.modelAttemptsWithoutPrice} without price)`],
    ['Cost of those calls (USD, attempts / calls)', `${r.modelAttemptCostUsd} / ${r.modelCallCostUsd}`],
    ['Result', r.passed ? 'PASS' : `FAIL (${r.failures.join('; ')})`],
  ];
  return [
    '# T102 load run',
    '',
    `UTC start ${r.utcStart}, lab ${r.labId}.`,
    '',
    '| Measure | Value |',
    '| --- | --- |',
    ...rows.map(([k, v]) => `| ${k} | ${String(v).replaceAll('|', '\\|')} |`),
    '',
    '```json',
    JSON.stringify(r, null, 2),
    '```',
    '',
  ].join('\n');
}

export async function run(cfg) {
  clock.start = clock.now();
  const until = clock.start + cfg.deadlineMs;
  const utcStart = new Date().toISOString();

  // 1. Sign everyone in before the timed window (4 at a time, as the earlier driver did).
  const taToken = await login(cfg, cfg.taEmail, cfg.taPassword, until);
  const students = [];
  for (let first = 1; first <= cfg.students; first += 4) {
    const batch = [];
    for (let n = first; n < first + 4 && n <= cfg.students; n++) {
      const email = studentEmail(cfg.classId, n);
      batch.push(login(cfg, email, studentPassword(cfg.secret, email), until)
        .then((token) => ({ number: n, token, retries: 0, code: sampleCode(n - 1) })));
    }
    students.push(...await Promise.all(batch));
  }

  // 2. Baseline, so a second run on the same lab is measured on its own.
  const usageBefore = await getJson(cfg, `labs/${cfg.labId}/model-usage`, taToken, until);
  const countsBefore = countByStudent(await queueItems(cfg, taToken, until));

  // 3. The timed window: request i leaves at i * window / n.
  const statuses = {};
  const windowStart = clock.now();
  const times = schedule(students.length, cfg.windowMs);
  await Promise.all(students.map(async (student, i) => {
    await delay(Math.max(0, windowStart + times[i] - clock.now()));
    await submitOnce(cfg, student, statuses, until);
  }));
  const sendOffsets = students.map((s) => s.sentAt - windowStart);

  // 4. Poll each student's status until it has a verdict, then wait for the checker.
  await pollResults(cfg, students, until);
  const accepted = students.filter((s) => s.receipt?.id);
  const ids = new Set(accepted.map((s) => s.receipt.id));
  const checker = await waitForChecker(cfg, taToken, ids, until).catch(() => ({ checked: 0, at: null }));

  // 5. Reconcile through the API: receipt ids, each student's latest submission, per-student
  //    counts in the TA queue and the lab's submission total.
  const afterItems = await queueItems(cfg, taToken, until).catch(() => []);
  const countsAfter = countByStudent(afterItems);
  const usageAfter = await getJson(cfg, `labs/${cfg.labId}/model-usage`, taToken, until);
  let latestMismatch = 0;
  for (const student of accepted) {
    const labs = await getJson(cfg, 'student/labs', student.token, until).catch(() => []);
    const lab = labs.find((l) => l.id === cfg.labId);
    if (lab?.latestSubmissionId !== student.receipt.id) latestMismatch += 1;
  }
  const studentIds = new Set(accepted.map((s) => s.receipt.studentId));
  let notExactlyOne = 0;
  for (const id of studentIds) {
    if ((countsAfter.get(id) ?? 0) - (countsBefore.get(id) ?? 0) !== 1) notExactlyOne += 1;
  }
  const newSubmissions = delta(usageAfter, usageBefore, 'submissions');
  const duplicates = Math.max(0, newSubmissions - ids.size) + (accepted.length - ids.size);

  const judged = accepted.filter((s) => s.completedAt !== undefined);
  const latencies = judged.map((s) => s.completedAt - s.sentAt);
  const verdicts = {};
  for (const s of judged) bump(verdicts, s.verdict);
  const codeVariants = new Set(accepted.map((s) => s.code)).size;
  const codeHashes = new Set(accepted.map((s) => codeHash(s.code))).size;
  const lastVerdict = judged.length ? Math.max(...judged.map((s) => s.completedAt)) : null;

  const r = {
    utcStart,
    labId: cfg.labId,
    students: students.length,
    windowMs: cfg.windowMs,
    sentInWindow: sendOffsets.filter((t) => t < cfg.windowMs).length,
    lastSendMs: Math.round(Math.max(...sendOffsets)),
    accepted: accepted.length,
    codeVariants,
    codeHashes,
    statuses,
    studentsRetried: students.filter((s) => s.retries > 0).length,
    judged: judged.length,
    checked: checker.checked,
    verdicts,
    duplicates,
    studentsNotExactlyOne: notExactlyOne,
    latestSubmissionMismatches: latestMismatch,
    newSubmissions,
    p50Ms: percentile(latencies, 0.5),
    p95Ms: percentile(latencies, 0.95),
    judgeDrainMs: judged.length === accepted.length && lastVerdict !== null
      ? Math.round(lastVerdict - windowStart) : null,
    checkerDrainMs: checker.at === null ? null : Math.round(checker.at - windowStart),
    submissionsSentToModel: delta(usageAfter, usageBefore, 'submissionsSentToModel'),
    modelCalls: delta(usageAfter, usageBefore, 'modelCalls'),
    modelCallCostUsd: delta(usageAfter, usageBefore, 'modelCallCostUsd'),
    modelAttempts: delta(usageAfter, usageBefore, 'modelAttempts'),
    modelAttemptsWithoutPrice: delta(usageAfter, usageBefore, 'modelAttemptsWithoutPrice'),
    modelAttemptCostUsd: delta(usageAfter, usageBefore, 'modelAttemptCostUsd'),
    pollIntervalMs: cfg.pollMs,
  };
  const failures = [];
  if (r.sentInWindow !== r.students) failures.push('not every request left within the window');
  if (r.accepted !== r.students) failures.push('not every student has a submission');
  if (r.judged !== r.accepted) failures.push('not every submission has a verdict');
  if (r.duplicates !== 0 || r.studentsNotExactlyOne !== 0 || r.latestSubmissionMismatches !== 0) {
    failures.push('a student does not have exactly one new submission');
  }
  if (r.codeHashes !== r.accepted) failures.push('two students sent the same code');
  if (r.checked !== r.accepted) failures.push('the checker did not finish every submission');
  r.failures = failures;
  r.passed = failures.length === 0;
  return r;
}

// `prepare`: the admin creates a class, assigns the TA, and the TA creates the lab. The lab stays
// open until the end of the marking period so the run can be repeated.
export const PREPARE_DUE_AT = '2027-01-31T23:59:00+07:00';

export function readPrepareConfig(env) {
  const need = (name) => {
    const value = env[name]?.trim();
    if (!value) throw new ConfigError(`Set ${name}.`);
    return value;
  };
  const cfg = readConfig({
    ...env,
    LAB_ID: '00000000-0000-4000-8000-000000000000',
    LOAD_CLASS_ID: '00000000-0000-4000-8000-000000000000',
    LOAD_SEED_SECRET: 'x'.repeat(32),
  });
  return {
    api: cfg.api,
    adminEmail: need('ADMIN_EMAIL'),
    adminPassword: need('ADMIN_PASSWORD'),
    taEmail: need('TA_EMAIL'),
    taPassword: need('TA_PASSWORD'),
  };
}

/** The three requests of `prepare`, in order; ids not known yet are filled in by the caller. */
export function prepareRequests(now, taId, classId) {
  if (now.getTime() >= Date.parse(PREPARE_DUE_AT) - 3_600_000) {
    throw new ConfigError(`The load lab closes at ${PREPARE_DUE_AT}; change PREPARE_DUE_AT.`);
  }
  const stamp = now.toISOString().slice(0, 16).replace('T', ' ');
  return {
    createClass: { method: 'POST', path: 'classes', body: { name: `load-${stamp}` } },
    assignTa: { method: 'POST', path: `classes/${classId}/tas`, body: { userId: taId } },
    createLab: {
      method: 'POST',
      path: `classes/${classId}/labs`,
      body: labBody(now, PREPARE_DUE_AT),
    },
  };
}

export function findTa(tas, email) {
  const wanted = email.trim().toLowerCase();
  const ta = Array.isArray(tas) ? tas.find((t) => t.email?.toLowerCase() === wanted) : undefined;
  if (!ta || !UUID.test(ta.id)) throw new ConfigError('TA_EMAIL is not a TA account.');
  return ta.id;
}

async function send(cfg, token, request, expected) {
  const res = await call(cfg, request.path, { token, method: request.method, body: request.body });
  if (!expected.includes(res.status)) {
    const type = typeof res.json?.type === 'string' ? ` (${res.json.type})` : '';
    throw new ConfigError(`${request.method} ${request.path} returned HTTP ${res.status}${type}.`);
  }
  return res.json;
}

async function prepare(cfg) {
  const until = performance.now() + 120_000;
  clock.start = performance.now();
  const now = new Date();
  prepareRequests(now, null, null); // refuse early when the fixed deadline is too close
  const admin = await login(cfg, cfg.adminEmail, cfg.adminPassword, until);
  const created = await send(cfg, admin, prepareRequests(now, null, null).createClass, [201]);
  const taId = findTa(await getJson(cfg, 'admin/tas', admin, until), cfg.taEmail);
  const requests = prepareRequests(now, taId, created.id);
  await send(cfg, admin, requests.assignTa, [204]);
  const ta = await login(cfg, cfg.taEmail, cfg.taPassword, until);
  const lab = await send(cfg, ta, requests.createLab, [201]);
  console.log(`CLASS_ID=${created.id}`);
  console.log(`LAB_ID=${lab.id}`);
}

async function main() {
  if (process.argv[2] === 'lab-json') {
    console.log(JSON.stringify(labBody(), null, 2));
    return;
  }
  if (process.argv[2] === 'prepare') {
    await prepare(readPrepareConfig(process.env));
    return;
  }
  const r = await run(readConfig(process.env));
  console.log(report(r));
  process.exitCode = r.passed ? 0 : 1;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  main().catch((error) => {
    console.error(error instanceof ConfigError ? error.message : `Run failed: ${error.name}`);
    process.exitCode = 2;
  });
}
