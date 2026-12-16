import { useEffect, useState, type ReactNode } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { kitStyles as k, StatePanel, StatusTag } from '../../../shared/ui/kit';
import { AUTH_API } from '../api/auth-api';
import { AccountProfilesModal, ResetPasswordModal, ToggleAccountStatusModal } from './AuthAccountModals';
import { authEtag } from './AuthFormSupport';
import { AccountRolesModal } from './AuthAccountRolesModal';
import { normalizeAccountDetail, type AuthAccountDetail } from './authAdminModel';
import styles from './AuthAdminPage.module.css';

const button = k.btn + ' ' + k.btnSecondary + ' ' + k.btnCompact;
type Action = 'roles' | 'profiles' | 'reset' | 'status';
type AuthControlParts = {
  login: ReactNode;
  loginFacts: ReactNode;
  loginFix: ReactNode;
  profiles: ReactNode;
  profileFacts: ReactNode;
};

export function AuthProfileLinks({ account }: { account: AuthAccountDetail }) {
  return (
    <ul className={styles.inspectorProfileList} aria-label="Hồ sơ nguồn đã xác minh">
      {account.profileLinks.map((link) => (
        <li key={`${link.sourceSystem}-${link.profileType}-${link.sourceId}`}>
          <span>{link.profileType === 'staff' ? 'Cán bộ' : link.profileType === 'student' ? 'Sinh viên' : 'Hồ sơ'}</span>{' · '}
          <span className={styles.monoCell} translate="no">{link.sourceSystem}:{link.sourceId}</span>
        </li>
      ))}
    </ul>
  );
}

// The embedding page supplies only a login ID. Auth reads its own version and owns every Auth write.
export function AuthLoginControls({
  client,
  accountId,
  rootAdmin,
  onCommitted,
  onWritten,
  renderParts,
}: {
  client: AuthClient;
  accountId: string;
  rootAdmin: boolean;
  onCommitted: () => void;
  onWritten: (message: string) => void;
  renderParts?: (parts: AuthControlParts) => ReactNode;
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
          const etag = authEtag(response.headers.get('ETag'));
          if (account.accountId !== accountId || !etag) {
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

  useEffect(() => {
    setAction(undefined);
    setSaved('');
  }, [accountId]);

  function close() {
    setAction(undefined);
    if (saved) {
      setSaved('');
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
      setSaved('');
      onWritten(message);
    }
  }
  function layout(parts: AuthControlParts) {
    return renderParts ? renderParts(parts) : (
      <>
        {parts.loginFacts}
        <div className={styles.inspectorActionGrid}>{parts.login}{parts.loginFix}{parts.profiles}</div>
      </>
    );
  }
  if (!loaded || loaded.account.accountId !== accountId) {
    return layout({
      login: undefined,
      loginFacts: error != null ? <StatePanel error={error} onRetry={retry} />
        : <p className={styles.inspectorEmptyText} role="status">Đang tải vai trò đăng nhập…</p>,
      loginFix: undefined,
      profiles: undefined,
      profileFacts: undefined,
    });
  }
  const { account, etag } = loaded;
  function onReloadAccount(account: AuthAccountDetail, etag: string) {
    if (account.accountId === accountId && authEtag(etag)) setLoaded({ account, etag });
  }
  const props = { client, account, etag, onReloadAccount, onClose: close };
  const loginFacts = (
    <>
      {rootAdmin && <p>Đăng nhập · {account.active ? 'Đang hoạt động' : 'Đã khóa'}</p>}
      <div className={styles.tagList}>
        {account.active && (!account.roles.length
            ? 'Chưa gán vai trò đăng nhập.'
            : account.roles.map((role) => <StatusTag key={role.id || role.code} label={role.name} tone="info" />))}
      </div>
    </>
  );
  const login = (
    <>
      <button type="button" className={button} onClick={() => setAction('roles')}>
        Quản lý vai trò
      </button>
      {rootAdmin && (
        <button type="button" className={button} onClick={() => setAction('reset')}>
          Đặt lại mật khẩu
        </button>
      )}
      {rootAdmin && account.active && accountId !== client.accountId() && (
        <button type="button" className={button} onClick={() => setAction('status')}>
          Khóa đăng nhập
        </button>
      )}
    </>
  );
  const profiles = (
    <button type="button" className={button} onClick={() => setAction('profiles')}>
      Hồ sơ nguồn
    </button>
  );
  return (
    <>
      {layout({
        login,
        loginFacts,
        loginFix: rootAdmin && !account.active ? (
          <button type="button" className={button} onClick={() => setAction('status')}>
            Mở khóa đăng nhập
          </button>
        ) : undefined,
        profiles,
        profileFacts: account.profileLinks.length ? <AuthProfileLinks account={account} />
          : <p className={styles.inspectorEmptyText}>Chưa liên kết hồ sơ nguồn.</p>,
      })}
      {action === 'roles' && <AccountRolesModal {...props} onSaved={mutated} />}
      {action === 'profiles' && <AccountProfilesModal {...props} onSaved={mutated} />}
      {action === 'status' && <ToggleAccountStatusModal {...props} onSaved={mutated} />}
      {action === 'reset' && <ResetPasswordModal {...props} onSaved={(nextEtag, message) => {
        setAction(undefined);
        if (nextEtag) setLoaded({ account, etag: nextEtag });
        else retry();
        onWritten(message);
      }} />}
    </>
  );
}
