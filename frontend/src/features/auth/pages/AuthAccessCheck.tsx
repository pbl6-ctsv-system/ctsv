import { useId, useRef, useState, type ReactNode } from 'react';
import { Icon } from '../../../shared/ui/Icon';
import { StatusTag } from '../../../shared/ui/kit';
import type { AuthAccountDetail } from './authAdminModel';
import { AuthProfileLinks } from './AuthLoginControls';
import styles from './AuthAdminPage.module.css';

export type AccountModalKind = 'profiles' | 'roles' | 'reset' | 'status' | null;

function AuthBranchActions({ label, children }: { label: string; children: ReactNode }) {
  const [open, setOpen] = useState(false);
  const trigger = useRef<HTMLButtonElement>(null);
  const menuId = useId();
  return (
    <div className={styles.branchActions}
      onBlur={(event) => {
        if (!event.currentTarget.contains(event.relatedTarget)) setOpen(false);
      }}
      onKeyDown={(event) => {
        if (event.key === 'Escape' && open) {
          event.stopPropagation();
          setOpen(false);
          trigger.current?.focus();
        }
      }}
    >
      <button type="button" className={styles.branchMore} ref={trigger} aria-label={label}
        aria-expanded={open} aria-controls={menuId} onClick={() => setOpen(!open)}>
        <span aria-hidden="true">⋯</span>
      </button>
      <div id={menuId} className={styles.branchMenu} hidden={!open} onClick={() => {
        setOpen(false);
        trigger.current?.focus();
      }}>
        {children}
      </div>
    </div>
  );
}

export function AuthAccessCheck({ account, canWrite, ownAccount, onAction }: {
  account: AuthAccountDetail;
  canWrite: boolean;
  ownAccount: boolean;
  onAction: (action: AccountModalKind) => void;
}) {
  const branchId = useId();
  const [expanded, setExpanded] = useState(!account.active);
  const hasLinks = account.profileLinks.length > 0;

  return (
    <section className={styles.accessCheck} aria-label="Kiểm tra truy cập">
      <h3 className={styles.accessHeading}>
        <button type="button" className={styles.accessToggle} aria-expanded={expanded} aria-controls={branchId}
          onClick={() => setExpanded(!expanded)}>
          <Icon name="shield" size={17} />
          <span>Kiểm tra truy cập</span>
          <Icon name={expanded ? 'chevron-down' : 'chevron'} size={14} />
        </button>
      </h3>
      <div className={styles.accessResult} role="status">
        <StatusTag tone={account.active ? 'ok' : 'err'}
          label={account.active ? 'Đăng nhập đang hoạt động' : 'Đăng nhập đã khóa'} />
      </div>
      <ul className={styles.accessBranches} id={branchId} hidden={!expanded}>
        <li className={styles.accessBranch}>
          <div className={styles.branchContent}>
            <h4 className={styles.branchTitle}>Đăng nhập</h4>
            {!account.active ? (
              <p className={styles.inspectorEmptyText}>Vai trò tạm ngừng hiệu lực do tài khoản bị khóa.</p>
            ) : account.roles.length ? (
              <div className={styles.tagList}>
                {account.roles.map((role) => (
                  <StatusTag key={role.id || role.code} tone={role.active ? 'info' : 'muted'} label={role.name} />
                ))}
              </div>
            ) : <p className={styles.inspectorEmptyText}>Chưa gán vai trò đăng nhập.</p>}
            {!account.active && canWrite && (
              <button type="button" className={styles.checkLink} onClick={() => onAction('status')}>
                Mở khóa tài khoản
              </button>
            )}
          </div>
          {canWrite && (
            <AuthBranchActions label="Thao tác đăng nhập">
              <button type="button" className={styles.branchCommand} onClick={() => onAction('roles')}>
                Quản lý vai trò
              </button>
              <button type="button" className={styles.branchCommand} onClick={() => onAction('reset')}>
                Đặt lại mật khẩu
              </button>
              {account.active && !ownAccount && (
                <button type="button" className={`${styles.branchCommand} ${styles.branchDanger}`}
                  onClick={() => onAction('status')}>
                  Khóa tài khoản
                </button>
              )}
            </AuthBranchActions>
          )}
        </li>
        <li className={styles.accessBranch}>
          <div className={styles.branchContent}>
            <h4 className={styles.branchTitle}>Hồ sơ nguồn</h4>
            {hasLinks ? <AuthProfileLinks account={account} />
              : <p className={styles.inspectorEmptyText}>Chưa liên kết hồ sơ nguồn.</p>}
          </div>
          {canWrite && (
            <AuthBranchActions label="Thao tác hồ sơ liên kết">
              <button type="button" className={styles.branchCommand} onClick={() => onAction('profiles')}>
                Hồ sơ nguồn
              </button>
            </AuthBranchActions>
          )}
        </li>
      </ul>
    </section>
  );
}
