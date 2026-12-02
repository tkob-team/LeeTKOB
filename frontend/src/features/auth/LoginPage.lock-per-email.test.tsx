import { act, fireEvent, render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiProblemError } from '../../api/client';
import { AuthContext, type AuthState } from '../../app/auth-context';
import { LoginPage } from './LoginPage';

const LIMIT = { type: 'urn:leetkob:problem:too-many-attempts', title: 'x', status: 429 };
const WRONG = { type: 'urn:leetkob:problem:invalid-credentials', title: 'x', status: 401 };

/** The server locks the pair (email, address): only a@x is locked, for 60 s. */
function renderLogin() {
  const login = vi.fn<AuthState['login']>((credentials) =>
    Promise.reject(
      credentials.email.trim().toLowerCase() === 'a@x.test'
        ? new ApiProblemError(LIMIT, 60)
        : new ApiProblemError(WRONG),
    ),
  );
  render(
    <AuthContext value={{ session: null, login, logout: vi.fn() }}>
      <MemoryRouter initialEntries={['/login']}>
        <LoginPage />
      </MemoryRouter>
    </AuthContext>,
  );
  return login;
}

const button = () => screen.getByRole('button', { name: 'Đăng nhập' });

function setEmail(value: string) {
  fireEvent.change(screen.getByLabelText('Email'), { target: { value } });
}

async function submitWith(email: string) {
  setEmail(email);
  fireEvent.change(screen.getByLabelText('Mật khẩu'), { target: { value: 'secret-123' } });
  fireEvent.click(button());
  await act(async () => {
    await Promise.resolve();
  });
}

describe('the sign-in lock belongs to the email that was locked', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it('another email can sign in, and the lock comes back for the locked email', async () => {
    renderLogin();
    await submitWith('a@x.test');
    expect(button()).toBeDisabled();
    expect(screen.getByRole('alert')).toHaveTextContent('Thử lại sau 1 phút');

    setEmail('b@x.test');
    expect(button()).toBeEnabled();
    expect(screen.queryByRole('alert')).toBeNull();

    act(() => {
      vi.advanceTimersByTime(10_000);
    });
    setEmail('a@x.test');
    expect(button()).toBeDisabled();
    // The time left, not the 60 s of the first answer.
    expect(screen.getByRole('alert')).toHaveTextContent('Thử lại sau 50 giây');
  });

  it('opens by itself when the time of the locked email is over, also while another email shows', async () => {
    renderLogin();
    await submitWith('a@x.test');
    setEmail('b@x.test');
    act(() => {
      vi.advanceTimersByTime(61_000);
    });
    setEmail('a@x.test');
    expect(button()).toBeEnabled();
    expect(screen.queryByRole('alert')).toBeNull();
  });

  it('opens at the end of the wait while the locked email is still typed', async () => {
    renderLogin();
    await submitWith('a@x.test');
    expect(button()).toBeDisabled();
    act(() => {
      vi.advanceTimersByTime(60_000);
    });
    expect(button()).toBeEnabled();
    expect(screen.queryByRole('alert')).toBeNull();
  });

  it('recognises the locked email with other case and spaces', async () => {
    renderLogin();
    await submitWith('a@x.test');
    setEmail('b@x.test');
    setEmail('  A@X.test ');
    expect(button()).toBeDisabled();
  });

  it('a second email can be locked on its own without opening the first', async () => {
    const login = renderLogin();
    await submitWith('a@x.test');
    login.mockImplementation(() => Promise.reject(new ApiProblemError(LIMIT, 120)));
    await submitWith('b@x.test');
    expect(screen.getByRole('alert')).toHaveTextContent('Thử lại sau 2 phút');
    setEmail('a@x.test');
    expect(screen.getByRole('alert')).toHaveTextContent('Thử lại sau 1 phút');
  });
});
