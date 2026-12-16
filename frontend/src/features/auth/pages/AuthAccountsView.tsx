import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import {
  DataTable, FilterBar, FilterChips, NoticeBanner, PaginationBar, SearchBox, SideInspector,
  SplitWorkspace, StatePanel, StatusTag, kitStyles as k,
} from '../../../shared/ui/kit';
import { AuthAccessCheck, type AccountModalKind } from './AuthAccessCheck';
import { AccountProfilesModal, CreateAccountModal, ResetPasswordModal, ToggleAccountStatusModal } from './AuthAccountModals';
import { AccountRolesModal } from './AuthAccountRolesModal';
import type { AuthAccountDetail, AuthRoleItem } from './authAdminModel';
import { useAuthAccountDetail, useAuthAccounts } from './useAuthAccounts';
import styles from './AuthAdminPage.module.css';

function displayRole(role: AuthRoleItem) {
  if (role.name && role.name !== role.code) return role.name;
  if (role.code === 'AUTH_ADMIN') return 'Quản trị tài khoản';
  if (role.code === 'CTSV_USER') return 'Người dùng CTSV';
  return 'Vai trò chưa đặt tên';
}

export function AuthAccountsView({ client, currentUrl, isActive, canReadRoles, onNavigate, onActivateCtsv }: {
  client: AuthClient;
  currentUrl: string;
  isActive: boolean;
  canReadRoles: boolean;
  onNavigate: (url: string, replace?: boolean) => void;
  onActivateCtsv?: (accountId: string) => void;
}) {
  const {
    q, keyword, setKeyword, active, roleId, filter, change, accountId, loading,
    loadError, reloadList, items, roleOptions, pageInfo,
  } = useAuthAccounts(client, isActive, currentUrl, canReadRoles, onNavigate);
  const account = useAuthAccountDetail(client, accountId, isActive);
  const { detail, etag } = account;
  const [activeModal, setActiveModal] = useState<AccountModalKind>(null);
  const [creating, setCreating] = useState(false);
  const createSerial = useRef(0);
  const actionSerial = useRef(0);
  const createIntent = createSerial.current;
  const actionIntent = actionSerial.current;
  function setAction(next: AccountModalKind) {
    actionSerial.current++;
    setActiveModal(next);
  }
  function closeCreate() {
    createSerial.current++;
    setCreating(false);
  }
  const [banner, setBanner] = useState('');
  const [createdId, setCreatedId] = useState('');
  const disabled = loading || !!loadError;
  const getRole = roleOptions.find((role) => role.id === roleId);
  const selected = items.find((item) => item.accountId === accountId);
  const title = detail?.username ?? selected?.username;
  const selection = useRef(accountId);
  const activeView = useRef(isActive);
  const rowIntent = useRef('');
  const previous = useRef(currentUrl);

  useLayoutEffect(() => {
    selection.current = accountId;
    activeView.current = isActive;
    if (!isActive || previous.current !== currentUrl) {
      closeCreate();
      if (isActive && rowIntent.current && rowIntent.current === accountId) setAction('roles');
      else setAction(null);
      rowIntent.current = '';
    }
    previous.current = currentUrl;
  }, [accountId, currentUrl, isActive]);
  useLayoutEffect(() => () => {
    activeView.current = false;
    createSerial.current++;
    actionSerial.current++;
  }, []);
  useEffect(() => {
    if (!createdId || !isActive) return;
    setCreatedId('');
    change({ accountId: createdId }, true);
  }, [change, createdId, isActive]);

  function select(id: string, roles = false) {
    if (disabled) return;
    if (roles && id === accountId) {
      setAction('roles');
      return;
    }
    rowIntent.current = roles ? id : '';
    change({ accountId: accountId === id ? null : id }, true);
  }
  function reloadAll() {
    reloadList();
    account.retry();
  }
  function reloadAccount(updated: AuthAccountDetail, tag: string) {
    if (activeView.current && actionSerial.current === actionIntent && selection.current === updated.accountId && tag) {
      account.accept(updated, tag);
    }
  }
  function saved(updated: AuthAccountDetail, tag: string, message: string, options?: { keepOpen?: boolean }) {
    reloadList();
    if (!activeView.current || actionSerial.current !== actionIntent || selection.current !== updated.accountId) return;
    if (!options?.keepOpen) setAction(null);
    if (tag) account.accept(updated, tag);
    else account.retry();
    setBanner(message);
  }

  const inspector = accountId && isActive ? (
    <SideInspector focusKey={accountId} ariaLabel={title ? 'Chi tiết tài khoản ' + title : 'Chi tiết tài khoản'}
      title={title || 'Chi tiết tài khoản'} subtitle="Tài khoản đăng nhập"
      loading={account.loading} error={account.error} onRetry={account.retry}
      onClose={() => change({ accountId: null }, true)}
      footer={detail && onActivateCtsv && (
        <button type="button" className={k.btn + ' ' + k.btnSecondary} onClick={() => onActivateCtsv(accountId)}>
          Mở trong Quản lý người dùng
        </button>
      )}>
      {detail && (
        <>
          {!etag && <NoticeBanner tone="warn" title="Chưa xác minh được phiên bản tài khoản."
            action={<button type="button" className={k.rowTriggerBtn} onClick={account.retry}>Tải lại</button>} />}
          <AuthAccessCheck key={detail.accountId} account={detail} canWrite={!!etag}
            ownAccount={detail.accountId === client.accountId()} onAction={setAction} />
          {detail.active && detail.functions.length > 0 && (
            <section className={styles.inspectorSection} aria-label="Chức năng đăng nhập hiệu lực">
              <h3 className={styles.inspectorSectionTitle}>Chức năng đăng nhập hiệu lực</h3>
              <div className={styles.tagList}>
                {detail.functions.map((item) => (
                  <StatusTag key={item.id || item.code} tone="muted"
                    label={item.name && item.name !== item.code ? item.name : 'Chức năng chưa đặt tên'} />
                ))}
              </div>
            </section>
          )}
        </>
      )}
    </SideInspector>
  ) : null;

  const editor = isActive && detail && etag ? {
    client, account: detail, etag, onReloadAccount: reloadAccount, onClose: () => setAction(null),
  } : null;
  const chips = [];
  if (q) chips.push({ key: 'q', label: q, onRemove: () => filter({ q: null }) });
  if (active) chips.push({ key: 'active', label: active === 'true' ? 'Đang hoạt động' : 'Đã khóa',
    onRemove: () => filter({ active: null }) });
  if (roleId) chips.push({ key: 'role', label: getRole ? displayRole(getRole) : 'Vai trò đã chọn',
    onRemove: () => filter({ roleId: null }) });
  return (
    <>
      <SplitWorkspace wide inspector={inspector} inspectorOpen={!!inspector}>
        <header className={styles.pageHeader}>
          <h1 className={styles.pageTitle}>Quản trị tài khoản</h1>
          <div className={styles.headerActions}>
            <button type="button" className={k.btn + ' ' + k.btnSecondary} disabled={loading} onClick={reloadAll}>
              <Icon name="refresh" size={14} /> Tải lại
            </button>
            <button type="button" className={k.btn + ' ' + k.btnPrimary} onClick={() => { createSerial.current++; setCreating(true); }}>
              <Icon name="plus" size={15} /> Tạo tài khoản
            </button>
          </div>
        </header>
        {banner && <NoticeBanner tone="ok" title={banner}
          action={<button type="button" className={k.rowTriggerBtn} onClick={() => setBanner('')}>Đóng</button>} />}
        <div className={styles.directoryFilters}>
          <FilterBar>
            <SearchBox label="Tìm tài khoản đăng nhập" value={keyword} maxLength={128}
              placeholder="Tìm theo tên đăng nhập…" className={styles.searchGrow} onChange={setKeyword} />
            {canReadRoles && (
              <select aria-label="Vai trò đăng nhập đã gán" className={k.filterSelect} value={roleId}
                onChange={(event) => filter({ roleId: event.currentTarget.value })}>
                <option value="">Tất cả vai trò</option>
                {roleOptions.map((role) => <option key={role.id} value={role.id}>
                  {displayRole(role)}{role.active ? '' : ' (đã tắt)'}
                </option>)}
              </select>
            )}
            <select aria-label="Trạng thái đăng nhập" className={k.filterSelect} value={active}
              onChange={(event) => filter({ active: event.currentTarget.value })}>
              <option value="">Tất cả trạng thái</option>
              <option value="true">Đang hoạt động</option>
              <option value="false">Đã khóa</option>
            </select>
          </FilterBar>
          <FilterChips chips={chips} onClear={() => filter({ q: null, active: null, roleId: null })} />
        </div>

        <StatePanel loading={loading && !items.length} error={loadError} onRetry={reloadList}
          empty={!disabled && !items.length} emptyTitle={chips.length ? 'Không tìm thấy tài khoản phù hợp' : 'Chưa có tài khoản đăng nhập nào'}
          emptyMessage={chips.length ? 'Đổi tên đăng nhập hoặc bỏ bớt điều kiện lọc để tìm lại.' : 'Chọn “Tạo tài khoản” để bắt đầu.'} />
        {items.length > 0 && (
          <>
            <DataTable ariaLabel="Danh sách tài khoản đăng nhập" busy={disabled}>
              <thead>
                <tr>
                  <th scope="col">Tên đăng nhập</th>
                  <th scope="col">Trạng thái</th>
                  <th scope="col">Vai trò</th>
                  <th scope="col">Thao tác</th>
                </tr>
              </thead>
              <tbody className={styles.accountRows}>
                {items.map((row) => {
                  const expanded = row.accountId === accountId;
                  return (
                    <tr key={row.accountId} className={k.tableRowInteractive + (expanded ? ' ' + k.tableRowSelected : '')}
                      onClick={() => select(row.accountId)}>
                      <td data-label="Tên đăng nhập">
                        <button type="button" className={styles.nameBtn} aria-expanded={expanded}
                          disabled={disabled} translate="no" onClick={(event) => { event.stopPropagation(); select(row.accountId); }}>
                          {row.username}
                        </button>
                      </td>
                      <td data-label="Trạng thái">
                        <StatusTag tone={row.active ? 'ok' : 'err'} label={row.active ? 'Đang hoạt động' : 'Đã khóa'} />
                      </td>
                      <td data-label="Vai trò">
                        {canReadRoles && row.assignedRoles ? (
                          <span className={styles.roleNames}>
                            {row.assignedRoles.map((role) => displayRole(role) + (role.active ? '' : ' (đã tắt)')).join(' · ') || 'Chưa gán'}
                          </span>
                        ) : 'Chưa có thông tin'}
                      </td>
                      <td data-label="Thao tác">
                        <div className={styles.rowActions}>
                          <button type="button" className={styles.checkLink} aria-expanded={expanded} disabled={disabled}
                            aria-label={(expanded ? 'Đóng chi tiết' : 'Kiểm tra') + ' · ' + row.username}
                            onClick={(event) => { event.stopPropagation(); select(row.accountId); }}>
                            {expanded ? 'Đóng chi tiết' : 'Kiểm tra'}
                          </button>
                          {canReadRoles && (
                            <button type="button" className={styles.checkLink} disabled={disabled}
                              aria-label={'Vai trò đăng nhập · ' + row.username} aria-haspopup="dialog"
                              onClick={(event) => { event.stopPropagation(); select(row.accountId, true); }}>
                              Vai trò đăng nhập
                            </button>
                          )}
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </DataTable>
            <PaginationBar page={pageInfo} disabled={disabled} pageSizeOptions={[20, 50, 100]}
              onPageSizeChange={(size) => filter({ size })} onPageChange={(page) => change({ page: page || null })} />
          </>
        )}
      </SplitWorkspace>
      {isActive && creating && (
        <CreateAccountModal client={client} onClose={closeCreate} onCreated={(created, tag) => {
          reloadList();
          if (!activeView.current || previous.current !== currentUrl || createSerial.current !== createIntent) return;
          closeCreate();
          if (tag) account.accept(created, tag);
          setBanner('Đã tạo tài khoản ' + created.username + '.');
          setCreatedId(created.accountId);
        }} />
      )}
      {editor && activeModal === 'profiles' && <AccountProfilesModal {...editor} onSaved={saved} />}
      {editor && activeModal === 'roles' && <AccountRolesModal {...editor} onSaved={saved} />}
      {editor && activeModal === 'status' && <ToggleAccountStatusModal {...editor} onSaved={saved} />}
      {editor && activeModal === 'reset' && <ResetPasswordModal {...editor}
        onSaved={(nextEtag, message) => saved(editor.account, nextEtag, message)} />}
    </>
  );
}
