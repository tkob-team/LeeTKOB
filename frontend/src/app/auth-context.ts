import { createContext, useContext } from 'react';

export type Role = 'admin' | 'ta' | 'student';

export interface Session {
  token: string;
  role: Role;
  email: string;
  displayName: string;
  /** The password is temporary: only the page that replaces it works (passwords.md). */
  mustChangePassword?: boolean;
}

export interface Credentials {
  email: string;
  password: string;
}

/** What a student gives to create their account (register.md). */
export interface Registration {
  email: string;
  password: string;
  displayName: string;
  studentCode: string;
}

export interface PasswordChange {
  currentPassword: string;
  newPassword: string;
}

/** The page where a signed-in user of any role replaces their password. */
export const PASSWORD_PATH = '/account/password';

/**
 * Why the session ended: `expired` after a 401 or when the token's exp passed (the login page
 * explains it and returns to `next`), `logout` after the user signed out (no `next`), null while
 * signed in or before any sign-in.
 */
export type SignOutReason = 'expired' | 'logout' | null;

export interface AuthState {
  session: Session | null;
  /** Optional so hand-built test states without it read as null. */
  signOutReason?: SignOutReason;
  login: (credentials: Credentials) => Promise<Session>;
  /** Creates a student account and signs in with it. */
  register?: (registration: Registration) => Promise<Session>;
  logout: () => void;
  /** Changes the own password; the session goes on with the new token. */
  changePassword?: (change: PasswordChange) => Promise<void>;
}

export const AuthContext = createContext<AuthState | null>(null);

export function useAuth(): AuthState {
  const auth = useContext(AuthContext);
  if (!auth) throw new Error('useAuth must be used inside <AuthProvider>');
  return auth;
}

export function homePath(role: Role): string {
  if (role === 'admin') return '/admin/classes';
  return role === 'ta' ? '/ta/classes' : '/student/submit';
}

/** Query parameter of /login that names the page to return to after signing in. */
export const NEXT_PARAM = 'next';

/** `/login?next=<path>` for the page the user was on. */
export function loginPath(next: string): string {
  return `/login?${NEXT_PARAM}=${encodeURIComponent(next)}`;
}

/**
 * The `next` page if it is a path inside the app that belongs to `role`; otherwise the role's
 * home. Never an absolute or protocol-relative URL, so `next` cannot send the user off-site.
 */
export function afterLoginPath(role: Role, next: string | null): string {
  if (next?.startsWith(`/${role}/`) && !next.startsWith('//')) return next;
  return homePath(role);
}
