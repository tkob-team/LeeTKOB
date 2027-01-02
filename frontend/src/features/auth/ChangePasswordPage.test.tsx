import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AuthProvider } from '../../app/AuthProvider';
import { routes } from '../../app/routes';
import { ToastProvider } from '../../components/ui';

/** The real routes, session and API client, with only fetch replaced. */
const encode = (value: object) =>
  btoa(JSON.stringify(value)).replace(/=+$/, '').replace(/\+/g, '-').replace(/\//g, '_');
const exp = Math.floor(Date.now() / 1000) + 3600;
const token = (id: string) =>
  `${encode({ alg: 'HS256' })}.${encode({ sub: id, role: 'TA', exp })}.sig`;

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': status < 400 ? 'application/json' : 'application/problem+json' },
  });
}

const session = (mustChangePassword: boolean) => ({
  token: token('old'),
  role: 'TA',
  displayName: 'An',
  mustChangePassword,
});

interface Sent {
  path: string;
  body: unknown;
  authorization: string | null;
}

/** Answers the sign-in, the change and the class list; returns the changes that were sent. */
function serve(mustChangePassword: boolean, change: () => Response): Sent[] {
  const sent: Sent[] = [];
  vi.stubGlobal(
    'fetch',
    vi.fn((url: string, init?: RequestInit) => {
      if (url.endsWith('/auth/login')) return Promise.resolve(json(session(mustChangePassword)));
      if (url.endsWith('/auth/password')) {
        sent.push({
          path: url,
          body: JSON.parse(init?.body as string) as unknown,
          authorization: new Headers(init?.headers).get('Authorization'),
        });
        return Promise.resolve(change());
      }
      return Promise.resolve(json([]));
    }),
  );
  return sent;
}

function open(path: string) {
  const router = createMemoryRouter(routes, { initialEntries: [path] });
  render(
    <AuthProvider>
      <ToastProvider>
        <RouterProvider router={router} />
      </ToastProvider>
    </AuthProvider>,
  );
  return router;
}

const type = (label: string, value: string) => {
  fireEvent.change(screen.getByLabelText(label), { target: { value } });
};

async function signIn() {
  type('Email', 'an@truong.edu.vn');
  type('Mật khẩu', 'temporary');
  fireEvent.click(screen.getByRole('button', { name: 'Đăng nhập' }));
  return screen.findByRole('link', { name: 'Đổi mật khẩu' });
}

function change(current: string, next: string, repeated = next) {
  type('Mật khẩu hiện tại', current);
  type('Mật khẩu mới', next);
  type('Nhập lại mật khẩu mới', repeated);
  fireEvent.click(screen.getByRole('button', { name: 'Lưu mật khẩu mới' }));
}

const changed = () => json({ ...session(false), token: token('new') });

afterEach(() => {
  vi.unstubAllGlobals();
  localStorage.clear();
});

describe('changing the password (T148)', () => {
  it('holds an account with a temporary password until it is replaced', async () => {
    const sent = serve(true, changed);
    const router = open('/login');
    type('Email', 'an@truong.edu.vn');
    type('Mật khẩu', 'temporary');
    fireEvent.click(screen.getByRole('button', { name: 'Đăng nhập' }));
    expect(await screen.findByText(/Bạn đang dùng mật khẩu tạm/)).toBeVisible();
    await router.navigate('/ta/classes');
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/account/password');
    });

    change('temporary', 'my own password');
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/ta/classes');
    });
    expect(sent).toHaveLength(1);
    expect(sent[0]?.body).toEqual({
      currentPassword: 'temporary',
      newPassword: 'my own password',
    });
    expect(sent[0]?.authorization).toBe(`Bearer ${token('old')}`);
    expect(localStorage.getItem('leetkob.session')).toContain(token('new'));
    expect(screen.getByText('Đã đổi mật khẩu.')).toBeInTheDocument();
  });

  it('is reachable from the header for everybody else', async () => {
    serve(false, changed);
    const router = open('/login');
    fireEvent.click(await signIn());
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/account/password');
    });
    expect(screen.getByText(/các thiết bị khác đang đăng nhập/)).toBeVisible();
    expect(screen.getByRole('link', { name: 'Quay lại' })).toHaveAttribute('href', '/ta/classes');
  });

  it('checks the fields before sending and goes to the first wrong one', async () => {
    const sent = serve(false, changed);
    open('/login');
    fireEvent.click(await signIn());
    await screen.findByLabelText('Mật khẩu hiện tại');
    change('temporary', 'short');
    expect(screen.getByText('Mật khẩu mới cần ít nhất 8 ký tự.')).toBeVisible();
    expect(screen.getByLabelText('Mật khẩu mới')).toHaveFocus();
    change('temporary', 'temporary');
    expect(screen.getByText('Mật khẩu mới phải khác mật khẩu hiện tại.')).toBeVisible();
    change('temporary', 'my own password', 'my own passwort');
    expect(screen.getByText('Hai lần nhập mật khẩu mới chưa giống nhau.')).toBeVisible();
    expect(sent).toHaveLength(0);
  });

  it('shows a wrong current password under its field and keeps the session', async () => {
    serve(false, () =>
      json(
        {
          type: 'urn:leetkob:problem:invalid-request',
          title: 'Invalid request',
          status: 400,
          errors: [{ field: 'currentPassword', detail: 'The current password is incorrect.' }],
        },
        400,
      ),
    );
    const router = open('/login');
    fireEvent.click(await signIn());
    await screen.findByLabelText('Mật khẩu hiện tại');
    change('wrong', 'my own password');
    expect(await screen.findByText('Mật khẩu hiện tại không đúng.')).toBeVisible();
    expect(screen.getByLabelText('Mật khẩu hiện tại')).toHaveFocus();
    expect(router.state.location.pathname).toBe('/account/password');
  });

  it('sends a signed-out visitor to the sign-in page', async () => {
    serve(false, changed);
    const router = open('/account/password');
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/login');
    });
  });
});
