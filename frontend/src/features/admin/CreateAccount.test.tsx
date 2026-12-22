import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiProblemError, type ApiClient } from '../../api/client';
import { ToastProvider } from '../../components/ui';
import { AdminClassesPage } from './AdminClassesPage';
import { AdminClassPage } from './AdminClassPage';
import type { AdminMember, CreatedAccount, TaAccount } from './admin-api';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

const password = 'fake-password-for-tests_';
const warning = 'Mật khẩu chỉ hiện một lần. Hãy sao chép trước khi đóng.';

/** A small backend: POST /admin/users adds a TA to GET /admin/tas, POST …/tas to the class. */
function serve(create?: () => Promise<unknown>) {
  const tas: TaAccount[] = [];
  const members: AdminMember[] = [];
  request.mockImplementation((path: string, init?: RequestInit) => {
    const body = init?.body as string | undefined;
    switch (`${init?.method ?? 'GET'} ${path}`) {
      case 'GET /admin/classes':
        return Promise.resolve([
          { id: 'c1', name: 'Web', inviteCode: null, tas: [], studentCount: 0 },
        ]);
      case 'GET /classes/c1':
        return Promise.resolve({ id: 'c1', name: 'Web', inviteCode: null });
      case 'GET /admin/classes/c1/members':
        return Promise.resolve([...members]);
      case 'GET /admin/tas':
        return Promise.resolve([...tas]);
      case 'POST /classes/c1/tas': {
        const { userId } = JSON.parse(body ?? '') as { userId: string };
        const ta = tas.find((t) => t.id === userId);
        if (ta) members.push({ ...ta, role: 'TA', submissionCount: 0 });
        return Promise.resolve(undefined);
      }
      case 'POST /admin/users': {
        if (create) return create();
        const sent = JSON.parse(body ?? '') as Omit<CreatedAccount, 'id' | 'temporaryPassword'>;
        if (sent.role === 'TA') tas.push({ id: 'new', ...sent });
        return Promise.resolve({ id: 'new', ...sent, temporaryPassword: password });
      }
      default:
        return Promise.reject(new Error(`unexpected ${path}`));
    }
  });
}

function renderPage() {
  render(
    <ToastProvider>
      <MemoryRouter initialEntries={['/admin/classes']}>
        <Routes>
          <Route path="/admin/classes" element={<AdminClassesPage />} />
          <Route path="/admin/classes/:classId" element={<AdminClassPage />} />
        </Routes>
      </MemoryRouter>
    </ToastProvider>,
  );
}

const openButton = () => screen.getByRole('button', { name: 'Tạo tài khoản' });
const save = () => screen.getByRole('button', { name: 'Lưu tài khoản' });
const posts = () => request.mock.calls.filter(([path]) => path === '/admin/users');

function fill(email: string, name: string, role: string) {
  fireEvent.change(screen.getByLabelText('Email'), { target: { value: email } });
  fireEvent.change(screen.getByLabelText('Tên hiển thị'), { target: { value: name } });
  fireEvent.change(screen.getByLabelText('Vai trò'), { target: { value: role } });
}

async function openForm() {
  renderPage();
  await screen.findByRole('link', { name: 'Web' });
  fireEvent.click(openButton());
}

describe('creating an account (admin)', () => {
  beforeEach(() => {
    request.mockReset();
  });
  afterEach(() => {
    Reflect.deleteProperty(navigator, 'clipboard');
  });

  it('creates a TA, shows the password once, then the TA can be assigned on the class page', async () => {
    const writeText = vi.fn<(text: string) => Promise<void>>(() => Promise.resolve());
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true });
    serve();
    await openForm();
    expect(screen.getByLabelText('Email')).toHaveFocus();
    fill('  an.ta@truong.edu.vn ', ' An ', 'TA');
    fireEvent.click(save());

    expect(
      await screen.findByRole('heading', { name: 'Đã tạo tài khoản trợ giảng' }),
    ).toHaveFocus();
    expect(JSON.parse(posts()[0]?.[1]?.body as string)).toEqual({
      email: 'an.ta@truong.edu.vn',
      displayName: 'An',
      role: 'TA',
    });
    expect(screen.getByText(warning)).toBeVisible();
    expect(screen.getByText('an.ta@truong.edu.vn')).toBeVisible();
    expect(screen.getByText(/gán trợ giảng này vào lớp/)).toBeVisible();
    fireEvent.click(screen.getByRole('button', { name: 'Sao chép mật khẩu' }));
    expect(await screen.findByText('Đã sao chép')).toBeVisible();
    expect(writeText).toHaveBeenCalledWith(password);

    // The password is on the page only: not in a toast, the address or the storage.
    expect(screen.getByRole('status', { name: 'Thông báo' })).not.toHaveTextContent(password);
    expect(window.location.href).not.toContain(password);
    expect(JSON.stringify([localStorage, sessionStorage])).not.toContain(password);

    fireEvent.click(screen.getByRole('button', { name: 'Đóng' }));
    expect(document.body).not.toHaveTextContent(password);
    expect(openButton()).toHaveFocus();
    fireEvent.click(openButton());
    expect(screen.getByLabelText('Email')).toHaveValue('');
    expect(document.body).not.toHaveTextContent(password);

    fireEvent.click(screen.getByRole('link', { name: 'Web' }));
    const picker = await screen.findByLabelText('Gán thêm trợ giảng');
    expect(
      within(picker).getByRole('option', { name: 'An — an.ta@truong.edu.vn' }),
    ).toBeInTheDocument();
    fireEvent.change(picker, { target: { value: 'new' } });
    fireEvent.click(screen.getByRole('button', { name: 'Gán' }));
    expect(await screen.findByRole('heading', { name: 'Trợ giảng (1)' })).toBeVisible();
  });

  it('tells the administrator to send the invite code for a student', async () => {
    serve();
    await openForm();
    fill('sv@truong.edu.vn', 'Bình', 'STUDENT');
    fireEvent.click(save());
    expect(
      await screen.findByRole('heading', { name: 'Đã tạo tài khoản sinh viên' }),
    ).toBeVisible();
    expect(screen.getByText(/gửi mã mời của lớp/)).toBeVisible();
  });

  it('sends one request when the button is pressed quickly several times', async () => {
    let finish: (value: unknown) => void = () => undefined;
    serve(() => new Promise((resolve) => (finish = resolve)));
    await openForm();
    fill('an@truong.edu.vn', 'An', 'TA');
    const form = screen.getByRole('form', { name: 'Tạo tài khoản' });
    // In one batch, so no render has disabled the button between the presses.
    act(() => {
      fireEvent.submit(form);
      fireEvent.submit(form);
      fireEvent.submit(form);
    });
    fireEvent.click(save());
    expect(posts()).toHaveLength(1);
    expect(save()).toBeDisabled();
    // Closing now would lose the password that is on its way.
    expect(screen.getByRole('button', { name: 'Huỷ' })).toBeDisabled();
    act(() => {
      finish({
        id: 'new',
        email: 'an@truong.edu.vn',
        displayName: 'An',
        role: 'TA',
        temporaryPassword: password,
      });
    });
    expect(await screen.findByText(password)).toBeVisible();
    expect(posts()).toHaveLength(1);
  });

  it('shows a taken email under the email field and keeps what was typed', async () => {
    serve(() =>
      Promise.reject(
        new ApiProblemError({
          type: 'urn:leetkob:problem:email-already-exists',
          title: 'Email already has an account',
          status: 409,
        }),
      ),
    );
    await openForm();
    fill('an@truong.edu.vn', 'An', 'TA');
    fireEvent.click(save());
    const email = screen.getByLabelText('Email');
    await waitFor(() => {
      expect(email).toHaveAccessibleDescription('Email này đã có tài khoản. Dùng email khác.');
    });
    expect(screen.queryByRole('alert')).toBeNull();
    expect(screen.getByLabelText('Tên hiển thị')).toHaveValue('An');
    fireEvent.change(email, { target: { value: 'an2@truong.edu.vn' } });
    expect(email).not.toHaveAttribute('aria-invalid');
    expect(save()).toBeEnabled();
  });

  it('reports each invalid field before sending anything', async () => {
    serve();
    await openForm();
    fireEvent.click(save());
    expect(screen.getByLabelText('Email')).toHaveAccessibleDescription('Nhập email.');
    expect(screen.getByLabelText('Tên hiển thị')).toHaveAccessibleDescription('Nhập tên hiển thị.');
    expect(screen.getByLabelText('Vai trò')).toHaveAccessibleDescription('Chọn vai trò.');
    fill('khong-phai-email', 'x'.repeat(101), 'TA');
    fireEvent.click(save());
    expect(screen.getByLabelText('Email')).toHaveAccessibleDescription(
      'Nhập email có dạng ten@truong.edu.vn.',
    );
    expect(screen.getByLabelText('Tên hiển thị')).toHaveAccessibleDescription(
      'Tên hiển thị tối đa 100 ký tự.',
    );
    expect(posts()).toHaveLength(0);
  });

  it('shows another failure in Vietnamese and lets the administrator try again', async () => {
    serve(() =>
      Promise.reject(
        new ApiProblemError({
          type: 'urn:leetkob:problem:internal-error',
          title: 'Internal error',
          status: 500,
        }),
      ),
    );
    await openForm();
    fill('an@truong.edu.vn', 'An', 'TA');
    fireEvent.click(save());
    expect(await screen.findByRole('alert')).toHaveTextContent('Máy chủ đang gặp sự cố');
    expect(save()).toBeEnabled();
  });
});
