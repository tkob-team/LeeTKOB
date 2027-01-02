import { Fragment } from 'react';
import { decider } from './constraint-decider';

/** "Luật cứng" with the banned names, or "Mô hình" with the reason; nothing for a blank text. */
export function ConstraintDecider({ text }: { text: string }) {
  const found = decider(text);
  if (!found) return null;
  if (found.by === 'model') {
    return (
      <p className="lk-page__note">
        <strong>Mô hình</strong> quyết: {found.reason}
      </p>
    );
  }
  return (
    <p className="lk-page__note">
      <strong>Luật cứng</strong> quyết, cấm:{' '}
      {found.names.map((name, index) => (
        <Fragment key={name}>
          {index > 0 ? ', ' : ''}
          <code className="lk-mono">{name}</code>
        </Fragment>
      ))}
    </p>
  );
}

/** How to write a constraint, above the constraints of the lab form. */
export function ConstraintGuide() {
  return (
    <div>
      <p className="lk-page__note">
        <strong>Luật cứng</strong>: câu bắt đầu bằng &quot;Do not use&quot; hoặc &quot;Do not
        call&quot;, mỗi tên bị cấm nằm trong backtick, ví dụ{' '}
        <code className="lk-mono">Do not call `std::sort` or `qsort`.</code>
      </p>
      <p className="lk-page__note">
        <strong>Mô hình</strong>: mọi cách viết khác, ví dụ &quot;Phải tự cài merge sort&quot; hoặc
        &quot;Không dùng đệ quy&quot;.
      </p>
      <p className="lk-page__note">
        Câu cấm và câu cho phép nên là hai ràng buộc riêng: mọi tên trong backtick ở câu &quot;Do
        not use&quot; đều bị coi là tên cấm.
      </p>
    </div>
  );
}
