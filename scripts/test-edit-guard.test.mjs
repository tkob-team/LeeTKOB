// Tests scripts/test-edit-guard.mjs in temporary Git repositories. Run: node --test scripts/test-edit-guard.test.mjs
import assert from 'node:assert/strict';
import { execFileSync, spawnSync } from 'node:child_process';
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { afterEach, beforeEach, test } from 'node:test';
import { fileURLToPath } from 'node:url';

const scripts = dirname(fileURLToPath(import.meta.url));
const guard = join(scripts, 'test-edit-guard.mjs');
const config = join(scripts, '..', '.github', 'test-edit-guard.json');

const JAVA = 'backend/src/test/java/ATest.java';
const PY = 'checker/tests/test_a.py';
const TSX = 'frontend/src/app/a.test.tsx';
const LABELS = 'eval/dev/labels.jsonl';
const SOURCE = 'backend/src/main/java/A.java';
const lines = (name) => Array.from({ length: 9 }, (_, i) => `${name} line ${i}\n`).join('');

let repo;
let base;
const git = (...args) =>
  execFileSync(
    'git',
    ['-c', 'user.name=t', '-c', 'user.email=t@example.invalid', '-c', 'commit.gpgsign=false', ...args],
    { cwd: repo, encoding: 'utf8' },
  ).trim();
function write(file, text) {
  mkdirSync(dirname(join(repo, file)), { recursive: true });
  writeFileSync(join(repo, file), text);
}
function commit(files) {
  for (const [file, text] of Object.entries(files)) {
    if (text === null) git('rm', '-q', '--', file);
    else {
      write(file, text);
      git('add', '--', file);
    }
  }
  git('commit', '-q', '-m', 'change');
  return git('rev-parse', 'HEAD');
}
const review = (commit_id, more = {}) => ({
  user: { login: 'henry-banana' },
  state: 'APPROVED',
  submitted_at: '2027-01-02T01:00:00Z',
  commit_id,
  ...more,
});
function run(reviews = [], { head = 'HEAD', from = base, event = 'pull_request', author = 'nphoang-itus' } = {}) {
  const file = join(repo, '..', `${repo.split('/').pop()}-reviews.json`);
  writeFileSync(file, typeof reviews === 'string' ? reviews : JSON.stringify(reviews));
  const result = spawnSync('node', [guard, config, file], {
    cwd: repo,
    encoding: 'utf8',
    env: { ...process.env, EVENT: event, BASE_SHA: from, HEAD_SHA: head, PR_AUTHOR: author },
  });
  rmSync(file);
  return { code: result.status, out: result.stdout + result.stderr };
}

beforeEach(() => {
  repo = mkdtempSync(join(tmpdir(), 'test-edit-guard-'));
  git('init', '-q', '-b', 'main');
  base = commit(Object.fromEntries([JAVA, PY, TSX, LABELS, SOURCE].map((f) => [f, lines(f)])));
  git('checkout', '-q', '-b', 'topic');
});
afterEach(() => rmSync(repo, { recursive: true }));

test('a change outside the tests passes', () => {
  commit({ [SOURCE]: 'changed\n' });
  assert.equal(run().code, 0);
});

test('a new test file and lines added to an existing test pass', () => {
  commit({ 'checker/tests/test_new.py': 'new\n', [JAVA]: lines(JAVA) + 'one more test\n' });
  assert.equal(run().code, 0);
});

for (const [name, files, file] of [
  ['a changed line', { [JAVA]: lines(JAVA).replace('line 3', 'weaker') }, JAVA],
  ['a removed line', { [PY]: lines(PY).replace(/.*line 3\n/, '') }, PY],
  ['a deleted test', { [TSX]: null }, TSX],
  ['a moved test', { [TSX]: null, 'frontend/src/app/b.test.tsx': lines(TSX) }, TSX],
  ['a line added to the eval labels', { [LABELS]: lines(LABELS) + 'more\n' }, LABELS],
]) {
  test(`${name} fails without an approval and names the file`, () => {
    commit(files);
    const { code, out } = run();
    assert.equal(code, 1);
    assert.match(out, new RegExp(file.replaceAll('.', '\\.')));
  });
}

for (const [marker, file] of [
  ['@Disabled', JAVA],
  ['@org.junit.jupiter.api.Disabled("later")', JAVA],
  ['    assumeTrue(false);', JAVA],
  ['@pytest.mark.skip(reason="x")', PY],
  ['@pytest.mark.xfail', PY],
  ['    pytest.skip("x")', PY],
  ["it.skip('a', () => {});", TSX],
  ["describe.only('a', () => {});", TSX],
  ["it.todo('a');", TSX],
]) {
  test(`an added ${marker.trim()} fails, in an old and in a new file`, () => {
    commit({ [file]: `${lines(file)}${marker}\n` });
    assert.equal(run().code, 1);
    git('checkout', '-q', '-b', 'new-file', base);
    commit({ [file.replace(/(\.test)?\.(\w+)$/, 'New$1.$2')]: `${marker}\n` });
    assert.equal(run().code, 1);
  });
}

test('an approval of the change passes, also in lower or upper case of the login', () => {
  const head = commit({ [JAVA]: 'changed\n' });
  assert.equal(run([review(head)]).code, 0);
  assert.equal(run([review(head, { user: { login: 'Henry-Banana' } })]).code, 0);
});

test('the author, a stranger and a comment do not approve', () => {
  const head = commit({ [JAVA]: 'changed\n' });
  assert.equal(run([review(head, { user: { login: 'nphoang-itus' } })]).code, 1);
  assert.equal(run([review(head, { user: { login: 'someone' } })]).code, 1);
  assert.equal(run([review(head, { user: null })]).code, 1);
  assert.equal(run([review(head, { state: 'COMMENTED' })]).code, 1);
});

test('a later request for changes withdraws the approval, a later comment does not', () => {
  const head = commit({ [JAVA]: 'changed\n' });
  const later = { submitted_at: '2027-01-02T02:00:00Z' };
  assert.equal(run([review(head), review(head, { ...later, state: 'CHANGES_REQUESTED' })]).code, 1);
  assert.equal(run([review(head), review(head, { ...later, state: 'COMMENTED' })]).code, 0);
  assert.equal(run([review(head, { state: 'DISMISSED' })]).code, 1);
});

test('an approval ends when the test edits change, not when other files do', () => {
  const approved = commit({ [JAVA]: lines(JAVA).replace('line 3', 'weaker') });
  commit({ [SOURCE]: 'changed\n' });
  assert.equal(run([review(approved)]).code, 0);
  commit({ [JAVA]: lines(JAVA).replace('line 3', 'weaker still') });
  assert.equal(run([review(approved)]).code, 1);
});

test('a whitespace change after the approval needs a new one', () => {
  const approved = commit({ [PY]: lines(PY).replace('line 3', 'weaker') });
  commit({ [PY]: lines(PY).replace('line 3', '    weaker') });
  assert.equal(run([review(approved)]).code, 1);
});

test('an approval survives a merge of main', () => {
  const approved = commit({ [JAVA]: lines(JAVA).replace('line 7', 'weaker') });
  git('checkout', '-q', 'main');
  const main = commit({ [SOURCE]: 'main moved\n', [JAVA]: 'first\n' + lines(JAVA) });
  git('checkout', '-q', 'topic');
  git('merge', '-q', '--no-edit', 'main');
  assert.equal(run([review(approved)], { from: main }).code, 0);
  assert.equal(run([], { from: main }).code, 1);
});

test('test edits that came from main need no approval here', () => {
  commit({ [SOURCE]: 'changed\n' });
  git('checkout', '-q', 'main');
  const main = commit({ [JAVA]: 'rewritten on main\n' });
  git('checkout', '-q', 'topic');
  git('merge', '-q', '--no-edit', 'main');
  assert.equal(run([], { from: main }).code, 0);
});

test('every doubt fails: unknown commit, unreadable reviews', () => {
  const head = commit({ [JAVA]: 'changed\n' });
  assert.equal(run([review(head)], { from: '0'.repeat(40) }).code, 1);
  assert.equal(run([review('1'.repeat(40))]).code, 1);
  assert.equal(run('not json').code, 1);
  assert.equal(run({ message: 'Not Found' }).code, 1);
});

test('the guard and this file, which names the switches, count only once they exist', () => {
  const own = 'scripts/test-edit-guard.test.mjs';
  const added = commit({ [own]: "it.skip('a')\n" });
  assert.equal(run().code, 0);
  commit({ [own]: "it.skip('a')\nmore\n" });
  assert.equal(run([], { from: added }).code, 1);
});

test('other events than a pull request pass: the pull request was checked', () => {
  commit({ [JAVA]: 'changed\n' });
  assert.equal(run([], { event: 'push' }).code, 0);
});
