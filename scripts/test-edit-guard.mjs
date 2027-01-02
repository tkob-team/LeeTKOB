// Fails a pull request that edits existing tests or eval data until another person approves it.
// Tested by scripts/test-edit-guard.test.mjs; reasons in docs/decisions/0005-test-edit-guard.md.
//   EVENT BASE_SHA HEAD_SHA PR_AUTHOR node test-edit-guard.mjs CONFIG REVIEWS
// CONFIG is .github/test-edit-guard.json, REVIEWS the JSON list of the pull request's reviews.
import { execFileSync } from 'node:child_process';
import { readFileSync } from 'node:fs';

// A test that one of these switches off still counts as a test in the diff.
const SKIPS = [
  /@(?:[\w.]+\.)?(?:Disabled|EnabledIf|DisabledIf|EnabledOn|DisabledOn)/,
  /\bassum(?:e\w*|ing\w*)\s*\(/,
  /\bpytest\s*\.\s*(?:mark\s*\.\s*(?:skip|skipif|xfail)|skip|xfail|importorskip)\b/,
  /\bunittest\s*\.\s*(?:skip\w*|expectedFailure)\b/,
  /\b(?:it|test|describe|suite)\s*(?:\.\s*\w+\s*)*\.\s*(?:skip|skipIf|runIf|only|todo|fails)\b/,
  /\b(?:xit|xtest|xdescribe|fit|fdescribe)\s*\(/,
];

const git = (...args) =>
  execFileSync('git', args, { encoding: 'utf8', maxBuffer: 1 << 28, stdio: ['ignore', 'pipe', 'pipe'] });

/** The pull request's own edits of guarded files at `commit`: file -> reason and changed lines. */
function guardedEdits(base, commit, { tests, frozen }) {
  // Three dots: what the branch changed since it last met the base, so edits merged from main do
  // not count. Without rename detection a moved test counts as deleted.
  const diff = (...args) =>
    git('-c', 'core.quotePath=false', 'diff', '--no-renames', '--no-ext-diff', '--no-textconv', ...args);
  const range = `${base}...${commit}`;
  const entries = diff('--name-status', '-z', range).split('\0');
  const edits = new Map();
  for (let i = 0; i + 1 < entries.length; i += 2) {
    const [status, file] = [entries[i], entries[i + 1]];
    const isFrozen = frozen.some((p) => p.test(file));
    if (!isFrozen && !tests.some((p) => p.test(file))) continue;
    // No context and no line numbers: an approval must survive a merge of main.
    const body = diff('--text', '-U0', range, '--', file)
      .split('\n')
      .slice(1)
      .filter((line) => !/^(?:index |@@ )/.test(line));
    const at = body.findIndex((line) => line.startsWith('+++ '));
    const changed = at < 0 ? [] : body.slice(at + 1);
    let reason;
    if (status !== 'A' && (isFrozen || changed.some((line) => line.startsWith('-')))) {
      reason = status === 'D' ? 'deleted or moved' : isFrozen ? 'changed' : 'existing lines changed';
    } else if (!isFrozen && changed.some((l) => l.startsWith('+') && SKIPS.some((p) => p.test(l)))) {
      reason = 'a test is skipped or limited';
    } else if (status !== 'A' && changed.length === 0) {
      reason = 'mode or type changed';
    }
    if (reason) edits.set(file, { reason, body: body.join('\n') });
  }
  return edits;
}

const fingerprint = (edits) =>
  JSON.stringify([...edits].map(([file, { body }]) => [file, body]).sort((a, b) => (a[0] < b[0] ? -1 : 1)));

/** The last deciding review of each listed reviewer except the author, when it is an approval. */
function approvals(reviews, reviewers, author) {
  const last = new Map();
  const allowed = new Set(reviewers.map((r) => r.toLowerCase()));
  allowed.delete(author.toLowerCase());
  for (const r of [...reviews].sort((a, b) => Date.parse(a.submitted_at) - Date.parse(b.submitted_at))) {
    const login = r.user?.login?.toLowerCase();
    if (allowed.has(login) && ['APPROVED', 'CHANGES_REQUESTED', 'DISMISSED'].includes(r.state)) last.set(login, r);
  }
  return [...last.values()].filter((r) => r.state === 'APPROVED');
}

function main() {
  const { EVENT, BASE_SHA, HEAD_SHA, PR_AUTHOR } = process.env;
  if (EVENT !== 'pull_request') {
    console.log(`event ${EVENT}: test edits are checked in the pull request`);
    return 0;
  }
  const config = JSON.parse(readFileSync(process.argv[2], 'utf8'));
  const patterns = {
    tests: config.tests.map((p) => new RegExp(p)),
    frozen: config.frozen.map((p) => new RegExp(p)),
  };
  const edits = guardedEdits(BASE_SHA, HEAD_SHA, patterns);
  if (edits.size === 0) {
    console.log('no existing test or eval file is edited, no test is skipped');
    return 0;
  }
  for (const [file, { reason }] of edits) console.log(`${file}: ${reason}`);
  const reviews = JSON.parse(readFileSync(process.argv[3], 'utf8'));
  if (!Array.isArray(reviews)) throw new Error('the reviews are not a list');
  const wanted = fingerprint(edits);
  for (const r of approvals(reviews, config.reviewers, PR_AUTHOR)) {
    let same = false;
    try {
      same = fingerprint(guardedEdits(BASE_SHA, r.commit_id, patterns)) === wanted;
    } catch {
      console.log(`cannot read commit ${r.commit_id}, approved by ${r.user.login}`);
    }
    if (same) {
      console.log(`approved by ${r.user.login} at ${r.commit_id}; these edits have not changed since`);
      return 0;
    }
    console.log(`the edits changed after ${r.user.login} approved ${r.commit_id}`);
  }
  console.log(
    `::error title=test edits::${edits.size} existing test or eval file(s) edited without an approval. ` +
      'Another team member reads these edits and approves the pull request; then re-run the failed jobs.',
  );
  return 1;
}

try {
  process.exitCode = main();
} catch (error) {
  console.log(`::error title=test edits::cannot check the test edits: ${error.message.split('\n')[0]}`);
  process.exitCode = 1;
}
