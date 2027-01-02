/**
 * Who will decide a constraint: the hard rules of the checker or the model. This repeats
 * `banned_names` of checker/src/checker/hard_rules.py; both run the examples of
 * checker/tests/banned_names_examples.json, so the label of the form cannot drift from the checker.
 */

/** What "Chèn mẫu luật cứng" inserts: the spelling the hard rules read. */
export const HARD_RULE_TEMPLATE = 'Do not call `std::sort` or `qsort`.';

const BAN = /^Do not (?:use|call)/;
// JavaScript counts U+FEFF as white space, Python does not.
const SPACE_AT_START = /^[^\S\uFEFF]+/;
const SPACE_AROUND = /^[^\S\uFEFF]+|[^\S\uFEFF]+$/g;

/** Banned names of a ban-list constraint, or null for one the model reads. */
export function bannedNames(text: string): string[] | null {
  if (!BAN.test(text.replace(SPACE_AT_START, ''))) return null;
  const names = [...text.matchAll(/`([^`]+)`/g)]
    .map((match) => (match[1] ?? '').replace(SPACE_AROUND, ''))
    .filter((name) => name !== '');
  return names.length > 0 ? names : null;
}

export type Decider = { by: 'hard-rule'; names: string[] } | { by: 'model'; reason: string };

/** The decider with what the TA needs to know, or null while nothing is written. */
export function decider(text: string): Decider | null {
  const written = text.trim();
  if (written === '') return null;
  const names = bannedNames(text);
  if (names) return { by: 'hard-rule', names: [...new Set(names)] };
  return { by: 'model', reason: modelReason(written) };
}

function modelReason(text: string): string {
  const ban = /^do\s+not\s+(use|call)/i.exec(text);
  if (BAN.test(text)) {
    const start = `có "${(ban?.[0] ?? '').trim()}" nhưng`;
    return text.includes('`')
      ? `${start} chưa có tên nào nằm giữa hai dấu backtick.`
      : `${start} tên bị cấm chưa nằm trong backtick.`;
  }
  if (ban) return `luật cứng cần viết đúng "Do not ${(ban[1] ?? 'use').toLowerCase()}" ở đầu câu.`;
  if (/do not (?:use|call)/i.test(text)) {
    return '"Do not use" hoặc "Do not call" phải đứng đầu ràng buộc.';
  }
  return 'câu không bắt đầu bằng "Do not use" hoặc "Do not call".';
}
