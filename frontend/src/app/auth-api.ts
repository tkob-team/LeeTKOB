import { ApiProblemError, api, type ApiClient } from '../api/client';
import type { ProblemFieldError } from '../api/problem';
import { CLIENT_PREFIX } from '../api/problem-message';
import type { Credentials, PasswordChange, Registration, Role, Session } from './auth-context';

/** 200 body of POST /auth/login (docs/contract/post-auth-login.md). */
interface LoginResponse {
  token: string;
  role: 'ADMIN' | 'TA' | 'STUDENT';
  displayName: string | null;
  /** Absent from a server older than post-auth-login.md 1.2.0. */
  mustChangePassword?: boolean;
}

const ROLES: Partial<Record<string, Role>> = { ADMIN: 'admin', TA: 'ta', STUDENT: 'student' };

function invalid(errors: ProblemFieldError[]): ApiProblemError {
  return new ApiProblemError({
    type: 'urn:leetkob:problem:invalid-request',
    title: 'Chưa đăng nhập được',
    status: 400,
    detail: 'Kiểm tra lại các ô bên dưới.',
    errors,
  });
}

/** Input mistakes the login form reports under each field before sending anything. */
export function credentialErrors({ email, password }: Credentials): ProblemFieldError[] {
  const trimmed = email.trim();
  const errors: ProblemFieldError[] = [];
  if (trimmed.length === 0) {
    errors.push({ field: 'email', detail: 'Nhập email.' });
  } else if (!/^[^\s@]+@[^\s@]+$/.test(trimmed)) {
    errors.push({ field: 'email', detail: 'Nhập email có dạng ten@truong.edu.vn.' });
  }
  if (password.length === 0) {
    errors.push({ field: 'password', detail: 'Nhập mật khẩu.' });
  }
  return errors;
}

/** Signs in with POST /auth/login. Obvious input mistakes are reported before any request. */
export async function apiLogin(
  { email, password }: Credentials,
  client: ApiClient = api,
): Promise<Session> {
  const trimmed = email.trim();
  const errors = credentialErrors({ email, password });
  if (errors.length > 0) throw invalid(errors);

  let response: LoginResponse;
  try {
    response = await client.request<LoginResponse>('/auth/login', {
      method: 'POST',
      body: JSON.stringify({ email: trimmed, password }),
    });
  } catch (error) {
    if (!(error instanceof ApiProblemError)) throw error;
    const { type, status } = error.problem;
    if (type === 'urn:leetkob:problem:invalid-credentials') {
      throw new ApiProblemError({
        type,
        title: 'Sai email hoặc mật khẩu',
        status,
        detail: 'Kiểm tra lại email và mật khẩu rồi thử lại.',
      });
    }
    if (type === 'urn:leetkob:problem:too-many-attempts') {
      throw new ApiProblemError(
        {
          type,
          title: 'Thử sai quá nhiều lần',
          status,
          detail: 'Tạm khoá đăng nhập. Đợi khoảng 15 phút rồi thử lại.',
        },
        error.retryAfterSeconds,
      );
    }
    throw error;
  }

  const role = ROLES[response.role];
  if (!role) {
    throw new ApiProblemError({
      type: `${CLIENT_PREFIX}role-not-supported`,
      title: 'Chưa có giao diện cho vai trò này',
      status: 403,
      detail: 'Tài khoản này chưa dùng được trên giao diện web.',
    });
  }
  return {
    token: response.token,
    role,
    email: trimmed,
    displayName: response.displayName ?? trimmed.split('@')[0] ?? trimmed,
    ...(response.mustChangePassword ? { mustChangePassword: true } : {}),
  };
}

/** POST /auth/register (register.md): the new account is signed in at once. */
export async function apiRegister(
  registration: Registration,
  client: ApiClient = api,
): Promise<Session> {
  const email = registration.email.trim();
  const { token, displayName } = await client.request<LoginResponse>('/auth/register', {
    method: 'POST',
    body: JSON.stringify({
      email,
      password: registration.password,
      displayName: registration.displayName.trim(),
      studentCode: registration.studentCode.trim(),
    }),
  });
  return { token, role: 'student', email, displayName: displayName ?? email };
}

/** POST /auth/password (passwords.md): the session with its new token. */
export async function apiChangePassword(
  session: Session,
  change: PasswordChange,
  client: ApiClient = api,
): Promise<Session> {
  const { token } = await client.request<LoginResponse>('/auth/password', {
    method: 'POST',
    body: JSON.stringify(change),
  });
  return { ...session, token, mustChangePassword: false };
}

/** Reads `exp` (milliseconds since the epoch) from a JWT payload, or null when absent. */
export function tokenExpiry(token: string): number | null {
  const payload = token.split('.')[1];
  if (!payload) return null;
  try {
    const base64 = payload.replace(/-/g, '+').replace(/_/g, '/');
    const claims = JSON.parse(atob(base64.padEnd(Math.ceil(base64.length / 4) * 4, '='))) as {
      exp?: unknown;
    };
    return typeof claims.exp === 'number' ? claims.exp * 1000 : null;
  } catch {
    return null;
  }
}
