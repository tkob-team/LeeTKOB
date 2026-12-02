import { act, fireEvent, render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiProblemError } from '../../api/client';
import { AuthContext, type AuthState } from '../../app/auth-context';
import { LoginPage } from './LoginPage';

const LIMIT = { type: 'urn:leetkob:problem:too-many-attempts', title: 'x', status: 429 };

function renderLogin(error: ApiProblemError) {
  const login = vi.fn<AuthState['login']>(() => Promise.reject(error));
  render(
    <AuthContext value={{ session: null, login, logout: vi.fn() }}>
      <MemoryRouter initialEntries={['/login']}>
        <LoginPage />
      </MemoryRouter>
    </AuthContext>,
  );
}

async function submitWrong() {
  fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'sv1@leetkob.test' } });
  fireEvent.change(screen.getByLabelText('Mật khẩu'), { target: { value: 'secret-123' } });
  fireEvent.click(screen.getByRole('button', { name: 'Đăng nhập' }));
  await act(async () => {
    await Promise.resolve();
  });
}

describe('a locked sign-in says how long to wait', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it.each([
    [754, '12 phút 34 giây'],
    [900, '15 phút'],
    [61, '1 phút 1 giây'],
    [45, '45 giây'],
  ])('Retry-After %i s is shown as "%s"', async (seconds, text) => {
    renderLogin(new ApiProblemError(LIMIT, seconds));
    await submitWrong();
    const alert = screen.getByRole('alert');
    expect(alert).toHaveTextContent('Thử sai quá nhiều lần');
    expect(alert).toHaveTextContent(`Thử lại sau ${text}`);
  });

  it('disables the button for the wait and opens it again when the wait is over', async () => {
    renderLogin(new ApiProblemError(LIMIT, 30));
    await submitWrong();
    expect(screen.getByRole('button', { name: 'Đăng nhập' })).toBeDisabled();
    act(() => {
      vi.advanceTimersByTime(29_000);
    });
    expect(screen.getByRole('button', { name: 'Đăng nhập' })).toBeDisabled();
    act(() => {
      vi.advanceTimersByTime(1_000);
    });
    expect(screen.getByRole('button', { name: 'Đăng nhập' })).toBeEnabled();
    expect(screen.queryByRole('alert')).toBeNull();
    // What was typed is still there.
    expect(screen.getByLabelText('Email')).toHaveValue('sv1@leetkob.test');
    expect(screen.getByLabelText('Mật khẩu')).toHaveValue('secret-123');
  });

  it('without Retry-After keeps the general message and the button usable', async () => {
    renderLogin(new ApiProblemError(LIMIT));
    await submitWrong();
    expect(screen.getByRole('alert')).toHaveTextContent('Thử sai quá nhiều lần');
    expect(screen.getByRole('alert')).not.toHaveTextContent('Thử lại sau');
    expect(screen.getByRole('button', { name: 'Đăng nhập' })).toBeEnabled();
  });

  it('a wrong password (401) does not lock the button', async () => {
    renderLogin(
      new ApiProblemError({
        type: 'urn:leetkob:problem:invalid-credentials',
        title: 'x',
        status: 401,
      }),
    );
    await submitWrong();
    expect(screen.getByRole('button', { name: 'Đăng nhập' })).toBeEnabled();
  });
});
