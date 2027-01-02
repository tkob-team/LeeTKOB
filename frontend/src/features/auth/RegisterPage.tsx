import { useRef, useState, type SubmitEvent } from 'react';
import { Link, Navigate } from 'react-router';
import { localizedFieldErrors, problemFrom } from '../../api/problem-message';
import type { ProblemDetails } from '../../api/problem';
import { homePath, useAuth, type Registration } from '../../app/auth-context';
import { usePageTitle } from '../../app/usePageTitle';
import { Button, Cover, FormField, PasswordInput, ProblemAlert } from '../../components/ui';

type Errors = Partial<Record<string, string>>;

const EMPTY: Registration = { displayName: '', studentCode: '', email: '', password: '' };
/** In the order of the page, so the focus goes to the first wrong field. */
const ORDER: (keyof Registration)[] = ['displayName', 'studentCode', 'email', 'password'];

const CONFLICTS: Partial<Record<string, [keyof Registration, string]>> = {
  'urn:leetkob:problem:email-already-exists': [
    'email',
    'Email này đã có tài khoản. Đăng nhập, hoặc dùng email khác.',
  ],
  'urn:leetkob:problem:student-code-already-exists': [
    'studentCode',
    'MSSV này đã có tài khoản. Nếu đó là MSSV của bạn, liên hệ quản trị viên.',
  ],
};

/** The rules of register.md, checked before anything is sent. */
function formErrors({ email, password, displayName, studentCode }: Registration): Errors {
  const errors: Errors = {};
  const name = displayName.trim();
  if (name === '') errors.displayName = 'Nhập họ tên.';
  else if (name.length > 100) errors.displayName = 'Họ tên tối đa 100 ký tự.';
  if (!/^[0-9A-Za-z]{5,20}$/.test(studentCode.trim())) {
    errors.studentCode = 'MSSV gồm 5 đến 20 chữ cái và chữ số.';
  }
  if (!/^[^\s@]+@[^\s@.]+(\.[^\s@.]+)+$/.test(email.trim())) {
    errors.email = 'Nhập email có dạng ten@truong.edu.vn.';
  }
  if (Array.from(password).length < 8 || password.trim() === '') {
    errors.password = 'Mật khẩu cần ít nhất 8 ký tự.';
  } else if (new TextEncoder().encode(password).length > 72) {
    errors.password = 'Mật khẩu quá dài, tối đa 72 byte.';
  }
  return errors;
}

/** "Đăng ký": a student account, then the page that takes the invite code. */
export function RegisterPage() {
  const { session, register } = useAuth();
  const form = useRef<HTMLFormElement>(null);
  const [values, setValues] = useState(EMPTY);
  const [errors, setErrors] = useState<Errors>({});
  const [problem, setProblem] = useState<ProblemDetails>();
  const [pending, setPending] = useState(false);
  usePageTitle('Đăng ký');

  if (session) {
    const next = session.role === 'student' ? '/student/labs' : homePath(session.role);
    return <Navigate to={next} replace />;
  }

  /** Shows the errors and moves the focus to the first field that has one. */
  function show(next: Errors) {
    setErrors(next);
    const first = ORDER.findIndex((field) => next[field]);
    if (first >= 0) form.current?.querySelectorAll('input')[first]?.focus();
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
      await register?.(values);
    } catch (cause) {
      const failed = problemFrom(cause);
      const conflict = CONFLICTS[failed.type];
      const fields = localizedFieldErrors(failed);
      if (conflict) show({ [conflict[0]]: conflict[1] });
      else if (ORDER.some((field) => fields[field])) show(fields);
      else if (failed.status === 429) {
        setProblem({
          ...failed,
          title: 'Có quá nhiều lượt đăng ký',
          detail: 'Đợi khoảng 15 phút rồi thử lại.',
        });
      } else setProblem(failed);
    } finally {
      setPending(false);
    }
  }

  const control = (field: keyof Registration, autoComplete: string) => ({
    autoComplete,
    value: values[field],
    onChange: (e: { target: { value: string } }) => {
      const value = e.target.value;
      setValues((current) => ({ ...current, [field]: value }));
      setErrors((current) => ({ ...current, [field]: undefined }));
    },
  });

  return (
    <main className="lk-auth">
      <Cover tagline="Bằng chứng trước, điểm sau." />
      <form
        ref={form}
        className="lk-auth__form"
        noValidate
        aria-labelledby="register-title"
        onSubmit={(e) => void submit(e)}
      >
        <h1 id="register-title" className="lk-page__title">
          Đăng ký tài khoản sinh viên
        </h1>
        <FormField label="Họ tên" error={errors.displayName}>
          <input {...control('displayName', 'name')} />
        </FormField>
        <FormField label="MSSV" error={errors.studentCode}>
          <input spellCheck={false} {...control('studentCode', 'off')} />
        </FormField>
        <FormField label="Email" error={errors.email}>
          <input type="email" {...control('email', 'username')} />
        </FormField>
        <FormField label="Mật khẩu" error={errors.password} help="Ít nhất 8 ký tự.">
          <PasswordInput {...control('password', 'new-password')} />
        </FormField>
        {problem ? <ProblemAlert problem={problem} /> : null}
        <div>
          <Button type="submit" variant="primary" disabled={pending} aria-busy={pending}>
            {pending ? 'Đang đăng ký…' : 'Đăng ký'}
          </Button>
        </div>
        <p className="lk-page__note">Sau khi đăng ký, nhập mã mời của lớp để vào lớp.</p>
        <p className="lk-page__note">
          Đã có tài khoản? <Link to="/login">Đăng nhập</Link>. Tài khoản trợ giảng do quản trị viên
          tạo.
        </p>
      </form>
    </main>
  );
}
