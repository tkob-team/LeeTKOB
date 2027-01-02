import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { bannedNames, decider, HARD_RULE_TEMPLATE } from './constraint-decider';

/** The same file runs against `banned_names` in checker/tests/test_banned_names_examples.py. */
const examples = JSON.parse(
  readFileSync(join(process.cwd(), '../checker/tests/banned_names_examples.json'), 'utf8'),
) as { text: string; names: string[] | null }[];

describe('bannedNames', () => {
  it.each(examples)('reads $text as the checker does', ({ text, names }) => {
    expect(bannedNames(text)).toEqual(names);
  });
});

describe('decider', () => {
  it('says nothing while nothing is written', () => {
    expect(decider('')).toBeNull();
    expect(decider(' \n')).toBeNull();
  });

  it('lists each banned name once', () => {
    expect(decider('Do not use `a`, `b` or `a`.')).toEqual({ by: 'hard-rule', names: ['a', 'b'] });
  });

  it('accepts its own template as a hard rule', () => {
    expect(decider(HARD_RULE_TEMPLATE)).toEqual({ by: 'hard-rule', names: ['std::sort', 'qsort'] });
  });

  it.each([
    ['Do not use std::sort.', 'có "Do not use" nhưng tên bị cấm chưa nằm trong backtick.'],
    ['Do not call qsort', 'có "Do not call" nhưng tên bị cấm chưa nằm trong backtick.'],
    ['Do not use `std::sort', 'có "Do not use" nhưng chưa có tên nào nằm giữa hai dấu backtick.'],
    ['do not use `a`.', 'luật cứng cần viết đúng "Do not use" ở đầu câu.'],
    ['DO  NOT CALL `a`.', 'luật cứng cần viết đúng "Do not call" ở đầu câu.'],
    ['Please, do not use `a`.', '"Do not use" hoặc "Do not call" phải đứng đầu ràng buộc.'],
    ['Phải tự cài merge sort', 'câu không bắt đầu bằng "Do not use" hoặc "Do not call".'],
  ])('tells for %j what a hard rule would need', (text, reason) => {
    expect(decider(text)).toEqual({ by: 'model', reason });
  });
});
