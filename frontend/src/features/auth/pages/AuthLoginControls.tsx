import { useEffect, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { kitStyles as k, StatePanel, StatusTag } from '../../../shared/ui/kit';
import { AUTH_API } from '../api/auth-api';
import { AccountProfilesModal, ResetPasswordModal, ToggleAccountStatusModal } from './AuthAccountModals';
import { AccountRolesModal } from './AuthAccountRolesModal';
import { normalizeAccountDetail, type AuthAccountDetail } from './authAdminModel';
import styles from './AuthAdminPage.module.css';

const button = k.btn + ' ' + k.btnSecondary + ' ' + k.btnCompact;
type Action = 'roles' | 'profiles' | 'reset' | 'status';

// The embedding page supplies only a login ID. Auth reads its own version and owns every Auth write.
export function AuthLoginControls({
  client,
  accountId,
  rootAdmin,
  onCommitted,
  onWritten,
}: {
  client: AuthClient;
  accountId: string;
  rootAdmin: boolean;
  onCommitted: () => void;
  onWritten: (message: string) => void;
}) {
  const [loaded, setLoaded] = useState<{ account: AuthAccountDetail; etag: string }>();
  const [error, setError] = useState<unknown>();
  const [version, setVersion] = useState(0);
  const [action, setAction] = useState<Action>();
  const [saved, setSaved] = useState('');
  const retry = () => setVersion((v) => v + 1);
  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    setError(undefined);
    setLoaded(undefined);
    queueMicrotask(() => {
      if (signal.aborted) {
        return;
      }
      client
        .request(AUTH_API + '/tai-khoan/' + encodeURIComponent(accountId), { signal })
        .then(async (response) => {
          const account = normalizeAccountDetail(await response.json());
          const etag = response.headers.get('ETag');
          if (account.accountId !== accountId || !etag || etag.startsWith('W/')) {
            throw new Error('Không thể xác minh phiên bản đăng nhập.');
          }
          if (!signal.aborted) {
            setLoaded({ account, etag });
          }
        })
        .catch((reason) => {
          if (!signal.aborted) {
            setError(reason);
          }
        });
    });
    return () => controller.abort();
  }, [client, accountId, version]);

  function close() {
    setAction(undefined);
    if (saved) {
      onWritten(saved);
    }
  }
  function mutated(account: AuthAccountDetail, etag: string, message: string, options?: { keepOpen?: boolean }) {
    if (options?.keepOpen && etag && account.accountId === accountId) {
      setLoaded({ account, etag });
      setSaved(message);
      onCommitted();
    } else {
      setAction(undefined);
      onWritten(message);
    }
  }
  if (!loaded || loaded.account.accountId !== accountId) {
    return <StatePanel loading={!error} error={error} onRetry={retry} />;
  }
  const { account, etag } = loaded;
  const props = { client, account, etag, onReloadAccount: retry, onClose: close };
  return (
    <>
      {rootAdmin && <p>Đăng nhập · {account.active ? 'Đang hoạt động' : 'Đã khóa'}</p>}
      <div className={styles.tagList}>
        {!account.active
          ? 'Quyền đăng nhập đang tạm ngừng.'
          : !account.roles.length
            ? 'Chưa gán vai trò đăng nhập.'
            : account.roles.map((role) => <StatusTag key={role.id} label={role.name} tone="info" />)}
      </div>
      <div className={styles.inspectorActionGrid}>
        <button type="button" className={button} onClick={() => setAction('roles')}>
          Quản lý vai trò
        </button>
        <button type="button" className={button} onClick={() => setAction('profiles')}>
          Hồ sơ nguồn
        </button>
        {rootAdmin && (
          <>
            <button type="button" className={button} onClick={() => setAction('reset')}>
              Đặt lại mật khẩu
            </button>
            <button type="button" className={button} onClick={() => setAction('status')}>
              {account.active ? 'Khóa đăng nhập' : 'Mở khóa đăng nhập'}
            </button>
          </>
        )}
      </div>
      {action === 'roles' && <AccountRolesModal {...props} onSaved={mutated} />}
      {action === 'profiles' && <AccountProfilesModal {...props} onSaved={mutated} />}
      {action === 'status' && <ToggleAccountStatusModal {...props} onSaved={mutated} />}
      {action === 'reset' && <ResetPasswordModal {...props} onSaved={(_, message) => onWritten(message)} />}
    </>
  );
}
