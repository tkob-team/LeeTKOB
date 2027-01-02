import { CopyButton } from '../../components/ui';
import type { CreatedAccount } from './admin-api';

/** The email and the temporary password of an account, each with its copy button. */
export function AccountCredential({ account }: { account: CreatedAccount }) {
  return (
    <>
      <div className="lk-credential">
        <span>Email:</span>
        <span className="lk-mono">{account.email}</span>
        <CopyButton getText={() => account.email} ariaLabel="Sao chép email" />
      </div>
      <div className="lk-credential">
        <span>Mật khẩu:</span>
        <code className="lk-mono">{account.temporaryPassword}</code>
        <CopyButton getText={() => account.temporaryPassword} ariaLabel="Sao chép mật khẩu" />
      </div>
      <p>
        <strong>Mật khẩu chỉ hiện một lần. Hãy sao chép trước khi đóng.</strong>
      </p>
      <p>Người dùng phải đổi mật khẩu này ở lần đăng nhập đầu tiên.</p>
    </>
  );
}
