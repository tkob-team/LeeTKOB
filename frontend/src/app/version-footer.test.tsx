import { render, screen, waitFor } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AuthProvider } from './AuthProvider';
import { routes } from './routes';
import { VersionProvider } from './version';
import { fetchCommit } from './version-api';

const SHA = '9f8e7d6c5b4a39281706f5e4d3c2b1a098765432';

function base64url(value: object): string {
  return btoa(JSON.stringify(value)).replace(/=+$/, '').replace(/\+/g, '-').replace(/\//g, '_');
}

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

/** GET /version answers the commit; every other path answers an empty list. */
function stubBackend(
  version: () => Promise<Response> = () =>
    Promise.resolve(json({ commit: SHA, builtAt: '2026-12-21T03:04:05Z' })),
) {
  const fetchMock = vi.fn((input: string) =>
    input.endsWith('/version') ? version() : Promise.resolve(json([])),
  );
  vi.stubGlobal('fetch', fetchMock);
  return fetchMock;
}

function signInAsStudent() {
  const exp = Math.floor(Date.now() / 1000) + 3600;
  const token = `${base64url({ alg: 'HS256' })}.${base64url({ sub: 'u1', role: 'STUDENT', exp })}.sig`;
  localStorage.setItem(
    'leetkob.session',
    JSON.stringify({ token, role: 'student', email: 'sv1@leetkob.test', displayName: 'SV' }),
  );
}

function renderApp(path: string) {
  const router = createMemoryRouter(routes, { initialEntries: [path] });
  render(
    <VersionProvider>
      <AuthProvider>
        <RouterProvider router={router} />
      </AuthProvider>
    </VersionProvider>,
  );
  return router;
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('the footer shows the running commit', () => {
  it.each(['/login', '/no-such-page'])(
    'signed out, %s: 7 characters of the commit',
    async (path) => {
      stubBackend();
      renderApp(path);
      const footer = await screen.findByRole('contentinfo');
      expect(footer).toHaveTextContent(`Phiên bản ${SHA.slice(0, 7)}`);
      expect(footer).not.toHaveTextContent(SHA);
      expect(screen.getByTitle(SHA)).toHaveTextContent(SHA.slice(0, 7));
    },
  );

  it.each(['/student/labs', '/student/submit', '/student/nothing-here'])(
    'signed in, %s: the same footer',
    async (path) => {
      stubBackend();
      signInAsStudent();
      renderApp(path);
      expect(await screen.findByRole('contentinfo')).toHaveTextContent(
        `Phiên bản ${SHA.slice(0, 7)}`,
      );
    },
  );

  it('asks once per page load, without the session token', async () => {
    const fetchMock = stubBackend();
    signInAsStudent();
    const router = renderApp('/student/labs');
    await screen.findByRole('contentinfo');
    await router.navigate('/student/submit');
    await screen.findByRole('contentinfo');
    const versionCalls = fetchMock.mock.calls.filter(([url]) => url.endsWith('/version'));
    expect(versionCalls).toHaveLength(1);
    const init = (versionCalls[0] as unknown[])[1] as RequestInit | undefined;
    expect(new Headers(init?.headers).get('Authorization')).toBeNull();
  });

  it('shows no footer and keeps the session when /version fails', async () => {
    stubBackend(() => Promise.resolve(json({ title: 'x' }, 401)));
    signInAsStudent();
    renderApp('/student/labs');
    await screen.findByRole('button', { name: 'Đăng xuất' });
    await waitFor(() => {
      expect(localStorage.getItem('leetkob.session')).not.toBeNull();
    });
    expect(screen.queryByRole('contentinfo')).toBeNull();
  });
});

describe('fetchCommit', () => {
  it('reads the commit from {baseUrl}/version', async () => {
    const fetchImpl = vi.fn(() => Promise.resolve(json({ commit: SHA, builtAt: 'x' })));
    await expect(fetchCommit('/api', fetchImpl)).resolves.toBe(SHA);
    expect(fetchImpl).toHaveBeenCalledWith('/api/version', expect.anything());
  });

  it.each([
    ['a network error', () => Promise.reject(new TypeError('offline'))],
    ['a 502', () => Promise.resolve(new Response('bad gateway', { status: 502 }))],
    ['an HTML page', () => Promise.resolve(new Response('<!doctype html>', { status: 200 }))],
    ['an unknown commit', () => Promise.resolve(json({ commit: 'unknown' }))],
  ])('gives null for %s', async (_, answer) => {
    await expect(fetchCommit('', vi.fn(answer) as unknown as typeof fetch)).resolves.toBeNull();
  });
});
