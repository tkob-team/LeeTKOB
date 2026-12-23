import { useLayoutEffect, useRef, useState, type SubmitEvent } from 'react';
import { api } from '../../api/client';
import { localizedFieldErrors, problemFrom } from '../../api/problem-message';
import type { ProblemDetails } from '../../api/problem';
import { Button, CopyButton, FormField, ProblemAlert } from '../../components/ui';
import { accountErrors, EMAIL_EXISTS, type AccountForm, type CreatedAccount } from './admin-api';

const EMPTY: AccountForm = { email: '', displayName: '', role: '' };

/**
 * "Tạo tài khoản": email, display name and role, then the account with its temporary password.
 * The password lives only in this component's state: closing the panel unmounts it, and it is
 * never put in a toast, the URL or storage.
 */
export function CreateAccountPanel({ onClose }: { onClose: () => void }) {
  const [form, setForm] = useState(EMPTY);
  const [errors, setErrors] = useState<Partial<Record<string, string>>>({});
  const [problem, setProblem] = useState<ProblemDetails>();
  const [pending, setPending] = useState(false);
  const [account, setAccount] = useState<CreatedAccount>();
  /** Set before the request, so a second press in the same moment sends nothing. */
  const busy = useRef(false);
  const email = useRef<HTMLInputElement>(null);
  const heading = useRef<HTMLHeadingElement>(null);

  useLayoutEffect(() => {
    if (account) heading.current?.focus();
    else email.current?.focus();
  }, [account]);

  function update(change: Partial<AccountForm>) {
    setForm((current) => ({ ...current, ...change }));
    setErrors((current) => {
      const next = { ...current };
      for (const field of Object.keys(change)) next[field] = undefined;
      return next;
    });
    setProblem(undefined);
  }

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy.current) return;
    const invalid = accountErrors(form);
    setErrors(invalid);
    setProblem(undefined);
    if (Object.keys(invalid).length > 0) return;
    busy.current = true;
    setPending(true);
    try {
      const created = await api.request<CreatedAccount>('/admin/users', {
        method: 'POST',
        body: JSON.stringify({
          email: form.email.trim(),
          displayName: form.displayName.trim(),
          role: form.role,
        }),
      });
      setAccount(created);
    } catch (cause) {
      const failure = problemFrom(cause);
      if (failure.type === EMAIL_EXISTS) {
        setErrors({ email: 'Email này đã có tài khoản. Dùng email khác.' });
      } else {
        setErrors(localizedFieldErrors(failure));
        setProblem(failure);
      }
    } finally {
      busy.current = false;
      setPending(false);
    }
  }

  if (account) {
    return (
      <section className="lk-panel" aria-labelledby="account-title">
        <h2 id="account-title" className="lk-panel__title" ref={heading} tabIndex={-1}>
          Đã tạo tài khoản {account.role === 'TA' ? 'trợ giảng' : 'sinh viên'}
        </h2>
        <div className="lk-credential">
          <span>Email:</span>
          <span className="lk-mono">{account.email}</span>
          <CopyButton getText={() => account.email} ariaLabel="Sao chép email" />
        </div>
        <div className="lk-credential">
          <span>Mật khẩu:</span>
          <code className="lk-mono">{account.temporaryPassword}</code>
          <CopyButton getText={() => account.temporaryPassword} ariaLabel="Sao chép mật khẩu" />
        </div>
        <p>
          <strong>Mật khẩu chỉ hiện một lần. Hãy sao chép trước khi đóng.</strong>
        </p>
        <p>
          {account.role === 'TA'
            ? 'Bước tiếp: mở trang của lớp và gán trợ giảng này vào lớp.'
            : 'Bước tiếp: gửi mã mời của lớp để sinh viên tự vào lớp.'}
        </p>
        <div>
          <Button onClick={onClose}>Đóng</Button>
        </div>
      </section>
    );
  }

  return (
    <form
      className="lk-panel lk-form-panel"
      noValidate
      autoComplete="off"
      aria-labelledby="account-title"
      onSubmit={(e) => void submit(e)}
    >
      <h2 id="account-title" className="lk-panel__title">
        Tạo tài khoản
      </h2>
      {problem ? <ProblemAlert problem={problem} /> : null}
      <FormField label="Email" error={errors.email}>
        <input
          ref={email}
          type="email"
          autoComplete="off"
          spellCheck={false}
          value={form.email}
          onChange={(e) => {
            update({ email: e.target.value });
          }}
        />
      </FormField>
      <FormField label="Tên hiển thị" error={errors.displayName}>
        <input
          autoComplete="off"
          value={form.displayName}
          onChange={(e) => {
            update({ displayName: e.target.value });
          }}
        />
      </FormField>
      <FormField label="Vai trò" error={errors.role}>
        <select
          value={form.role}
          onChange={(e) => {
            update({ role: e.target.value as AccountForm['role'] });
          }}
        >
          <option value="">Chọn vai trò…</option>
          <option value="TA">Trợ giảng</option>
          <option value="STUDENT">Sinh viên</option>
        </select>
      </FormField>
      <p className="lk-page__note">Hệ thống tự tạo mật khẩu và chỉ hiện một lần.</p>
      <div className="lk-credential">
        <Button
          type="submit"
          variant="primary"
          disabled={pending}
          disabledReason="Đang tạo tài khoản…"
        >
          Lưu tài khoản
        </Button>
        <Button disabled={pending} onClick={onClose}>
          Huỷ
        </Button>
      </div>
    </form>
  );
}
