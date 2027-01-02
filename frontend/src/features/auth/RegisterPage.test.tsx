import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AuthProvider } from '../../app/AuthProvider';
import { routes } from '../../app/routes';
import { ToastProvider } from '../../components/ui';

const encode = (value: object) =>
  btoa(JSON.stringify(value)).replace(/=+$/, '').replace(/\+/g, '-').replace(/\//g, '_');
const exp = Math.floor(Date.now() / 1000) + 3600;
const token = `${encode({ alg: 'HS256' })}.${encode({ sub: 'u1', role: 'STUDENT', exp })}.sig`;

function answer(body: unknown, status: number): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': status < 400 ? 'application/json' : 'application/problem+json' },
  });
}
const problem = (type: string, status: number) =>
  answer({ type: `urn:leetkob:problem:${type}`, title: 'x', status }, status);

/** The real routes and session with only fetch replaced; returns the bodies that were sent. */
function open(path: string, register: () => Response) {
  const sent: unknown[] = [];
  vi.stubGlobal(
    'fetch',
    vi.fn((url: string, init?: RequestInit) => {
      if (!url.endsWith('/auth/register')) return Promise.resolve(answer([], 200));
      sent.push(JSON.parse(init?.body as string));
      return Promise.resolve(register());
    }),
  );
  const router = createMemoryRouter(routes, { initialEntries: [path] });
  render(
    <AuthProvider>
      <ToastProvider>
        <RouterProvider router={router} />
      </ToastProvider>
    </AuthProvider>,
  );
  return { router, sent };
}

const type = (label: string, value: string) => {
  fireEvent.change(screen.getByLabelText(label), { target: { value } });
};
function fill() {
  type('Họ tên', ' Nguyễn An ');
  type('MSSV', '23120001 ');
  type('Email', ' an@truong.edu.vn');
  type('Mật khẩu', 'long enough');
}
const submit = () => {
  fireEvent.click(screen.getByRole('button', { name: 'Đăng ký' }));
};

afterEach(() => {
  vi.unstubAllGlobals();
  localStorage.clear();
});

describe('student registration (T147)', () => {
  it('goes from the sign-in page to an account and then to the invite code', async () => {
    const { router, sent } = open('/login', () =>
      answer({ token, role: 'STUDENT', displayName: 'Nguyễn An', mustChangePassword: false }, 201),
    );
    fireEvent.click(screen.getByRole('link', { name: 'Đăng ký' }));
    expect(await screen.findByRole('heading', { name: /Đăng ký tài khoản/ })).toBeVisible();
    fill();
    submit();
    expect(await screen.findByRole('form', { name: 'Vào lớp bằng mã mời' })).toBeVisible();
    expect(router.state.location.pathname).toBe('/student/labs');
    expect(sent).toEqual([
      {
        email: 'an@truong.edu.vn',
        password: 'long enough',
        displayName: 'Nguyễn An',
        studentCode: '23120001',
      },
    ]);
  });

  it('names every wrong field before sending and goes to the first', () => {
    const { sent } = open('/register', () => problem('internal-error', 500));
    submit();
    expect(screen.getByText('Nhập họ tên.')).toBeVisible();
    expect(screen.getByText('MSSV gồm 5 đến 20 chữ cái và chữ số.')).toBeVisible();
    expect(screen.getByText('Nhập email có dạng ten@truong.edu.vn.')).toBeVisible();
    expect(screen.getByText('Mật khẩu cần ít nhất 8 ký tự.')).toBeVisible();
    expect(screen.getByLabelText('Họ tên')).toHaveFocus();
    expect(sent).toHaveLength(0);
  });

  it.each([
    ['email-already-exists', 'Email', /Email này đã có tài khoản/],
    ['student-code-already-exists', 'MSSV', /MSSV này đã có tài khoản/],
  ])('shows %s under its field', async (type_, label, message) => {
    open('/register', () => problem(type_, 409));
    fill();
    submit();
    expect(await screen.findByText(message)).toBeVisible();
    expect(screen.getByLabelText(label)).toHaveFocus();
    expect(screen.queryByRole('alert')).toBeNull();
  });

  it('explains the limit without speaking of signing in', async () => {
    open('/register', () => problem('too-many-attempts', 429));
    fill();
    submit();
    await waitFor(() => {
      expect(screen.getByRole('alert')).toHaveTextContent('Có quá nhiều lượt đăng ký');
    });
  });
});
