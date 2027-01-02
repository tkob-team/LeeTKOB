import { useRef, useState, type SubmitEvent } from 'react';
import { Link, Navigate, useNavigate } from 'react-router';
import { localizedFieldErrors, problemFrom } from '../../api/problem-message';
import type { ProblemDetails } from '../../api/problem';
import { homePath, loginPath, PASSWORD_PATH, useAuth } from '../../app/auth-context';
import { usePageTitle } from '../../app/usePageTitle';
import { Button, FormField, PasswordInput, ProblemAlert, useToast } from '../../components/ui';

type Field = 'currentPassword' | 'newPassword' | 'repeated';
type Form = Record<Field, string>;
type Errors = Partial<Record<string, string>>;

const EMPTY: Form = { currentPassword: '', newPassword: '', repeated: '' };
const ORDER: Field[] = ['currentPassword', 'newPassword', 'repeated'];

/** The rules of passwords.md, checked before anything is sent. */
function formErrors({ currentPassword, newPassword, repeated }: Form): Errors {
  const errors: Errors = {};
  if (currentPassword === '') errors.currentPassword = 'Nhập mật khẩu hiện tại.';
  if (Array.from(newPassword).length < 8 || newPassword.trim() === '') {
    errors.newPassword = 'Mật khẩu mới cần ít nhất 8 ký tự.';
  } else if (new TextEncoder().encode(newPassword).length > 72) {
    errors.newPassword = 'Mật khẩu mới quá dài, tối đa 72 byte.';
  } else if (newPassword === currentPassword) {
    errors.newPassword = 'Mật khẩu mới phải khác mật khẩu hiện tại.';
  }
  if (repeated !== newPassword) errors.repeated = 'Hai lần nhập mật khẩu mới chưa giống nhau.';
  return errors;
}

/** "Đổi mật khẩu" for every role; the only page of an account with a temporary password. */
export function ChangePasswordPage() {
  const { session, signOutReason, changePassword, logout } = useAuth();
  const navigate = useNavigate();
  const toast = useToast();
  const form = useRef<HTMLFormElement>(null);
  const [values, setValues] = useState(EMPTY);
  const [errors, setErrors] = useState<Errors>({});
  const [problem, setProblem] = useState<ProblemDetails>();
  const [pending, setPending] = useState(false);
  usePageTitle('Đổi mật khẩu');

  if (!session) {
    return (
      <Navigate to={signOutReason === 'logout' ? '/login' : loginPath(PASSWORD_PATH)} replace />
    );
  }
  const home = homePath(session.role);

  /** Shows the errors and moves the focus to the first field that has one. */
  function show(next: Errors) {
    setErrors(next);
    const first = ORDER.findIndex((field) => next[field]);
    if (first >= 0)
      form.current?.querySelectorAll<HTMLInputElement>('input:not([hidden])')[first]?.focus();
  }

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending) return;
    setProblem(undefined);
    const invalid = formErrors(values);
    show(invalid);
    if (Object.keys(invalid).length > 0) return;
    setPending(true);
    try {
      await changePassword?.({
        currentPassword: values.currentPassword,
        newPassword: values.newPassword,
      });
      toast.show('Đã đổi mật khẩu.');
      void navigate(home, { replace: true });
    } catch (cause) {
      const failed = problemFrom(cause);
      const fields = localizedFieldErrors(failed);
      if (fields.currentPassword ?? fields.newPassword) show(fields);
      else setProblem(failed);
    } finally {
      setPending(false);
    }
  }

  const input = (field: Field, autoComplete: string) => (
    <PasswordInput
      autoComplete={autoComplete}
      value={values[field]}
      onChange={(e) => {
        const value = e.target.value;
        setValues((current) => ({ ...current, [field]: value }));
        setErrors((current) => ({ ...current, [field]: undefined }));
      }}
    />
  );

  return (
    <main className="lk-page lk-page--narrow">
      <form
        ref={form}
        className="lk-panel lk-form-panel"
        noValidate
        aria-labelledby="password-title"
        onSubmit={(e) => void submit(e)}
      >
        <h1 id="password-title" className="lk-page__title">
          Đổi mật khẩu
        </h1>
        <p className="lk-page__note">
          {session.mustChangePassword
            ? 'Bạn đang dùng mật khẩu tạm. Đặt mật khẩu của riêng bạn để tiếp tục.'
            : 'Sau khi đổi, các thiết bị khác đang đăng nhập tài khoản này sẽ bị đăng xuất.'}
        </p>
        {/* Lets a password manager save the new password for the right account. */}
        <input type="email" autoComplete="username" value={session.email} readOnly hidden />
        <FormField label="Mật khẩu hiện tại" error={errors.currentPassword}>
          {input('currentPassword', 'current-password')}
        </FormField>
        <FormField label="Mật khẩu mới" error={errors.newPassword} help="Ít nhất 8 ký tự.">
          {input('newPassword', 'new-password')}
        </FormField>
        <FormField label="Nhập lại mật khẩu mới" error={errors.repeated}>
          {input('repeated', 'new-password')}
        </FormField>
        {problem ? <ProblemAlert problem={problem} /> : null}
        <div className="lk-credential">
          <Button type="submit" variant="primary" disabled={pending} aria-busy={pending}>
            {pending ? 'Đang đổi…' : 'Lưu mật khẩu mới'}
          </Button>
          {session.mustChangePassword ? (
            <Button onClick={logout}>Đăng xuất</Button>
          ) : (
            <Link to={home}>Quay lại</Link>
          )}
        </div>
      </form>
    </main>
  );
}
