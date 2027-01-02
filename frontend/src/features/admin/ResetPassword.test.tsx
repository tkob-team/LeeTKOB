import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { useState } from 'react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiProblemError, type ApiClient } from '../../api/client';
import type { AdminMember } from './admin-api';
import { ResetPasswordDialog, ResetPasswordForm } from './ResetPasswordDialog';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

const an: AdminMember = {
  id: 'sv-an',
  role: 'STUDENT',
  email: 'an@truong.edu.vn',
  displayName: 'An',
  submissionCount: 2,
};

function Screen() {
  const [member, setMember] = useState<AdminMember>();
  return (
    <>
      <ResetPasswordForm members={[an]} onChosen={setMember} />
      {member ? (
        <ResetPasswordDialog
          member={member}
          onClose={() => {
            setMember(undefined);
          }}
        />
      ) : null}
    </>
  );
}

function choose(id: string) {
  fireEvent.click(screen.getByRole('button', { name: 'Đặt lại mật khẩu cho người trong lớp' }));
  fireEvent.change(screen.getByLabelText('Người cần đặt lại'), { target: { value: id } });
  fireEvent.click(screen.getByRole('button', { name: 'Đặt lại mật khẩu' }));
}

beforeEach(() => {
  request.mockReset();
  render(<Screen />);
});

describe('admin resets a password (T148)', () => {
  it('asks first, then shows the temporary password once', async () => {
    request.mockResolvedValueOnce({ ...an, temporaryPassword: 'temporary-password-00001' });
    choose('sv-an');
    const dialog = await screen.findByRole('dialog');
    expect(dialog).toHaveTextContent('Đặt lại mật khẩu của An?');
    expect(dialog).toHaveTextContent('bị đăng xuất ở mọi thiết bị');
    expect(request).not.toHaveBeenCalled();

    fireEvent.click(within(dialog).getByRole('button', { name: 'Đặt lại mật khẩu' }));
    expect(await screen.findByText('temporary-password-00001')).toBeInTheDocument();
    expect(request).toHaveBeenCalledExactlyOnceWith('/admin/users/sv-an/password-reset', {
      method: 'POST',
    });
    expect(screen.getByText(/phải đổi mật khẩu này ở lần đăng nhập đầu tiên/)).toBeInTheDocument();

    fireEvent.click(within(dialog).getByRole('button', { name: 'Đóng' }));
    await waitFor(() => {
      expect(screen.queryByText('temporary-password-00001')).toBeNull();
    });
  });

  it('sends nothing before somebody is chosen', () => {
    choose('');
    expect(screen.getByText('Chọn một người.')).toBeInTheDocument();
    expect(screen.queryByRole('dialog')).toBeNull();
  });

  it('keeps the dialog open with the error', async () => {
    request.mockRejectedValueOnce(
      new ApiProblemError({
        type: 'urn:leetkob:problem:user-not-found',
        title: 'User not found',
        status: 404,
      }),
    );
    choose('sv-an');
    const dialog = await screen.findByRole('dialog');
    fireEvent.click(within(dialog).getByRole('button', { name: 'Đặt lại mật khẩu' }));
    expect(await within(dialog).findByText('Không tìm thấy tài khoản')).toBeInTheDocument();
  });
});
