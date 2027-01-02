import { describe, expect, it } from 'vitest';
import { reasonText } from './review-queue';

/** Every `unsure` reason of checker/src/checker/hard_rules.py added by T190 and T191. */
const HARD_RULE_REASONS: [reason: string, expected: string][] = [
  [
    'the source needs too many steps to decide',
    'Mã nguồn quá phức tạp để luật cứng kết luận, cần trợ giảng xem.',
  ],
  [
    'the source is nested too deeply to decide',
    'Mã nguồn lồng quá sâu để luật cứng kết luận, cần trợ giảng xem.',
  ],
  [
    'cannot check `<algorithm>`: not a C++ identifier',
    'Luật cứng không kiểm được `<algorithm>` vì không phải tên hợp lệ trong C++, cần trợ giảng xem.',
  ],
  [
    'cannot check `<algorithm>`, `a + b`: not a C++ identifier',
    'Luật cứng không kiểm được `<algorithm>`, `a + b` vì không phải tên hợp lệ trong C++, cần trợ giảng xem.',
  ],
  [
    'uses only `new`, which the constraint allows or recommends',
    'Chỉ dùng `new`, là tên mà ràng buộc cho phép hoặc khuyên dùng, cần trợ giảng xem.',
  ],
  [
    'uses only `new`, `std::sort`, which the constraint allows or recommends',
    'Chỉ dùng `new`, `std::sort`, là tên mà ràng buộc cho phép hoặc khuyên dùng, cần trợ giảng xem.',
  ],
  [
    'a macro may stand for a banned name',
    'Có macro có thể thay cho tên bị cấm, cần trợ giảng xem.',
  ],
  [
    "the banned name may be the student's own or the library's",
    'Chưa rõ tên bị cấm là của sinh viên hay của thư viện, cần trợ giảng xem.',
  ],
  [
    'an alias that is never used names a banned type',
    'Có bí danh (alias) trỏ tới kiểu bị cấm nhưng không được dùng, cần trợ giảng xem.',
  ],
  [
    'a macro uses `do { } while (0)`, which never repeats',
    'Macro dùng `do { } while (0)`, vòng này không lặp, cần trợ giảng xem.',
  ],
  [
    '`break` ends a case of a `switch`',
    '`break` dùng để kết thúc một case của `switch`, cần trợ giảng xem.',
  ],
];

const FAILED = 'hard rule failed: ValueError';

describe('reasonText: unsure reasons of the hard rules', () => {
  it.each(HARD_RULE_REASONS)('hard rule "%s" reads "%s"', (reason, expected) => {
    expect(reasonText({ source: 'hard_rule', reason })).toBe(expected);
  });

  it.each([
    'cannot check <algorithm>: not a C++ identifier',
    'cannot check `a` `b`: not a C++ identifier',
    'cannot check `a`, : not a C++ identifier',
    'uses only `new`, which the constraint allows',
    'uses only new, which the constraint allows or recommends',
  ])('keeps the near miss "%s" as sent', (reason) => {
    expect(reasonText({ source: 'hard_rule', reason })).toBe(reason);
  });

  it.each(HARD_RULE_REASONS)('matches "%s" as a whole sentence only', (reason) => {
    for (const near of [`${reason}.`, `so ${reason}`, `${reason}\n`]) {
      expect(reasonText({ source: 'hard_rule', reason: near })).toBe(near);
    }
  });

  it.each(HARD_RULE_REASONS)('keeps "%s" as sent from the model or a guardrail', (reason) => {
    expect(reasonText({ source: 'model', reason })).toBe(reason);
    expect(reasonText({ source: 'guardrail', reason })).toBe(reason);
  });
});

describe('reasonText: a hard rule that raised an error', () => {
  it('is translated with the type of the error, from the guardrail source', () => {
    expect(reasonText({ source: 'guardrail', reason: FAILED })).toBe(
      'Luật cứng gặp lỗi khi chạy (ValueError), cần trợ giảng xem.',
    );
  });

  it('is kept as sent from any other source', () => {
    expect(reasonText({ source: 'model', reason: FAILED })).toBe(FAILED);
    expect(reasonText({ source: 'hard_rule', reason: FAILED })).toBe(FAILED);
  });

  it.each([
    'hard rule failed: ',
    'hard rule failed: ValueError: bad input',
    'the hard rule failed: ValueError',
    'judge failed: ValueError',
    'no answer within 30 s',
  ])('keeps the guardrail reason "%s" as sent', (reason) => {
    expect(reasonText({ source: 'guardrail', reason })).toBe(reason);
  });
});
