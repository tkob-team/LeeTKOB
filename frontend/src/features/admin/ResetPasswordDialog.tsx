import { useState, type SubmitEvent } from 'react';
import { api } from '../../api/client';
import { problemFrom } from '../../api/problem-message';
import type { ProblemDetails } from '../../api/problem';
import { Button, ConfirmDialog, FormField } from '../../components/ui';
import { AccountCredential } from './AccountCredential';
import { personName, taOptionLabel, type AdminMember, type CreatedAccount } from './admin-api';

/**
 * Asks, resets the password of one member, then shows the temporary password in the same dialog.
 * The password lives only in this component's state and is gone once the dialog closes.
 */
export function ResetPasswordDialog({
  member,
  onClose,
}: {
  member: AdminMember;
  onClose: () => void;
}) {
  const [pending, setPending] = useState(false);
  const [problem, setProblem] = useState<ProblemDetails>();
  const [account, setAccount] = useState<CreatedAccount>();
  const name = personName(member);

  async function confirm() {
    setPending(true);
    setProblem(undefined);
    try {
      setAccount(
        await api.request<CreatedAccount>(
          `/admin/users/${encodeURIComponent(member.id)}/password-reset`,
          { method: 'POST' },
        ),
      );
    } catch (cause) {
      setProblem(problemFrom(cause));
    } finally {
      setPending(false);
    }
  }

  return (
    <ConfirmDialog
      open
      title={account ? `Đã đặt lại mật khẩu của ${name}` : `Đặt lại mật khẩu của ${name}?`}
      body={
        account ? (
          <AccountCredential account={account} />
        ) : (
          <p>
            Mật khẩu hiện tại sẽ không dùng được nữa và {name} bị đăng xuất ở mọi thiết bị. Không
            hoàn tác được.
          </p>
        )
      }
      confirmLabel={account ? undefined : 'Đặt lại mật khẩu'}
      pendingLabel="Đang đặt lại…"
      cancelLabel={account ? 'Đóng' : 'Huỷ'}
      pending={pending}
      problem={problem}
      onConfirm={() => void confirm()}
      onCancel={onClose}
    />
  );
}

/** Picks the member who lost their password. A section of its own: it is needed rarely. */
export function ResetPasswordForm({
  members,
  onChosen,
}: {
  members: AdminMember[];
  onChosen: (member: AdminMember) => void;
}) {
  const [open, setOpen] = useState(false);
  const [id, setId] = useState('');
  const [error, setError] = useState<string>();

  function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();
    const member = members.find((m) => m.id === id);
    setError(member ? undefined : 'Chọn một người.');
    if (member) onChosen(member);
  }

  if (!open) {
    return (
      <div>
        <Button
          onClick={() => {
            setOpen(true);
          }}
        >
          Đặt lại mật khẩu cho người trong lớp
        </Button>
      </div>
    );
  }
  return (
    <form className="lk-panel" noValidate aria-labelledby="reset-password-title" onSubmit={submit}>
      <h2 id="reset-password-title" className="lk-panel__title">
        Đặt lại mật khẩu
      </h2>
      <p className="lk-page__note">Cho người trong lớp quên mật khẩu. Hệ thống tạo mật khẩu tạm.</p>
      <FormField label="Người cần đặt lại" error={error}>
        <select
          value={id}
          onChange={(e) => {
            setId(e.target.value);
            setError(undefined);
          }}
        >
          <option value="">Chọn người…</option>
          {members.map((member) => (
            <option key={member.id} value={member.id}>
              {taOptionLabel(member)}
            </option>
          ))}
        </select>
      </FormField>
      <div>
        <Button type="submit">Đặt lại mật khẩu</Button>
      </div>
    </form>
  );
}
