import { useEffect, useId, useMemo, useRef, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { apiJson } from '../../../shared/api/http';
import { ModalDialog, NoticeBanner, StatePanel, StatusTag, kitStyles as k } from '../../../shared/ui/kit';
import { AUTH_API } from '../api/auth-api';
import {
  AccountMutationErrorBanner, accountResult, authEtag, useAccountWrite, useDraftClose, type EditAccountProps,
} from './AuthFormSupport';
import {
  isValidNumericRoleId, normalizeRbacCatalog, resolveAssignedAccountRoles,
  type AuthAccountDetail, type AuthRbacCatalog, type AuthRoleItem,
} from './authAdminModel';
import styles from './AuthAccountForms.module.css';

type Action = { grant: boolean; role: AuthRoleItem };

export function AccountRolesModal(props: EditAccountProps & {
  onSaved: (updated: AuthAccountDetail, nextEtag: string, message: string, options?: { keepOpen?: boolean }) => void;
}) {
  const { client, account, onClose, onSaved } = props;
  const roleSelectId = useId();
  const select = useRef<HTMLSelectElement>(null);
  const confirm = useRef<HTMLButtonElement>(null);
  const trigger = useRef<HTMLButtonElement | null>(null);
  const [catalog, setCatalog] = useState<AuthRbacCatalog | null>(null);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<unknown>(null);
  const [reloadTick, setReloadTick] = useState(0);
  const [selectedRoleId, setSelectedRoleId] = useState('');
  const [selectionError, setSelectionError] = useState(false);
  const [pendingAction, setPendingAction] = useState<Action | null>(null);
  const [statusMessage, setStatusMessage] = useState('');
  const editor = useAccountWrite(props);
  const close = useDraftClose(!!(pendingAction || selectedRoleId), onClose);
  const forbidden = loadError instanceof ApiError && loadError.status === 403;
  const busy = editor.busy || editor.reading;
  const blocked = editor.blocked || loading || (loadError != null && !forbidden);

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    setLoading(true);
    setLoadError(null);
    const params = new URLSearchParams({ accountId: account.accountId });
    queueMicrotask(() => {
      if (signal.aborted) return;
      void apiJson<Record<string, unknown>>(client, AUTH_API + '/phan-quyen?' + params, { signal })
        .then(({ data }) => {
          if (!signal.aborted) setCatalog(normalizeRbacCatalog(data));
        })
        .catch((error: unknown) => {
          if (signal.aborted) return;
          setLoadError(error);
          setCatalog(null);
        })
        .finally(() => {
          if (!signal.aborted) setLoading(false);
        });
    });
    return () => controller.abort();
  }, [client, account.accountId, reloadTick]);

  useEffect(() => {
    if (pendingAction) confirm.current?.focus();
  }, [pendingAction]);

  const assignedRoles = useMemo(
    () => resolveAssignedAccountRoles(account, catalog),
    [account, catalog],
  );
  const assignedIds = useMemo(() => new Set(assignedRoles.map((r) => r.id)), [assignedRoles]);
  const assignedCodes = useMemo(() => new Set(assignedRoles.map((r) => r.code)), [assignedRoles]);
  const grantableRoles = useMemo(
    () =>
      (catalog?.roles ?? []).filter(
        (r) => r.active && !assignedIds.has(r.id) && !assignedCodes.has(r.code),
      ),
    [catalog, assignedIds, assignedCodes],
  );
  const selectedRole = grantableRoles.find((r) => r.id === selectedRoleId) ?? null;

  function prompt(action: Action, button: HTMLButtonElement) {
    trigger.current = button;
    setPendingAction(action);
    setStatusMessage('');
  }

  function submit({ grant, role }: Action) {
    if (blocked || !isValidNumericRoleId(role.id)) return;
    void editor.write(async (ifMatch) => {
      const response = await apiJson<Record<string, unknown>>(client, editor.path + '/vai-tro/' + role.id, {
        method: grant ? 'PUT' : 'DELETE', ifMatch,
      });
      const updated = accountResult(response.data, account.accountId);
      const message = grant
        ? 'Đã cấp vai trò ' + role.name + ' cho ' + account.username + '.'
        : 'Đã thu hồi vai trò ' + role.name + ' của ' + account.username + '.';
      setPendingAction(null);
      setSelectedRoleId('');
      setStatusMessage(message);
      setLoading(true);
      onSaved(updated, authEtag(response.etag), message, { keepOpen: true });
      setReloadTick((n) => n + 1);
    });
  }

  async function reload() {
    if (!await editor.reload()) return;
    setPendingAction(null);
    setLoading(true);
    setReloadTick((n) => n + 1);
  }

  return (
    <ModalDialog title={'Vai trò đăng nhập · ' + account.username} busy={busy} onClose={close}
      footer={<button type="button" className={k.btn + ' ' + k.btnSecondary} disabled={busy} onClick={close}>Đóng</button>}>
      <div className={styles.formStack}>
        {account.active
          ? <p>Vai trò đăng nhập quyết định quyền vào cổng. Để cấp quyền nghiệp vụ, vào Phân quyền CTSV.</p>
          : <NoticeBanner tone="warn"><span>Tài khoản đang bị khóa. Bạn vẫn có thể kiểm tra các vai trò đã gán trước khi mở khóa.</span></NoticeBanner>}
        {statusMessage && <NoticeBanner tone="ok" title={statusMessage} />}
        {editor.error != null && (
          <AccountMutationErrorBanner error={editor.error} readError={editor.readError} reading={editor.reading}
            fallbackTitle="Không thể cập nhật vai trò" onReloadAccount={reload} />
        )}
        {pendingAction && (
          <section className={styles.confirmBox} aria-label="Xác nhận thay đổi vai trò">
            <p>{pendingAction.grant
              ? 'Xác nhận cấp vai trò “' + pendingAction.role.name + '” cho ' + account.username + '?'
              : 'Xác nhận thu hồi vai trò “' + pendingAction.role.name + '” của ' + account.username
                + '? Các phiên đăng nhập hiện tại sẽ bị thu hồi.'}</p>
            <div className={styles.confirmBoxActions}>
              <button type="button" className={k.btn + ' ' + k.btnSecondary} disabled={busy} onClick={() => {
                setPendingAction(null);
                requestAnimationFrame(() => trigger.current?.focus());
              }}>Hủy</button>
              <button type="button" ref={confirm} className={k.btn + ' ' + (pendingAction.grant ? k.btnPrimary : k.btnDanger)}
                disabled={blocked} onClick={() => submit(pendingAction)}>
                {editor.busy ? 'Đang xử lý…' : pendingAction.grant ? 'Xác nhận cấp vai trò' : 'Xác nhận thu hồi'}
              </button>
            </div>
          </section>
        )}
        {forbidden && (
          <NoticeBanner tone="warn" title="Không có quyền đọc danh mục vai trò Auth">
            <span>Không thể cấp thêm vai trò hoặc tra cứu vai trò đã gán cho tài khoản bị khóa.</span>
          </NoticeBanner>
        )}
        {!forbidden && <StatePanel loading={loading && !catalog} error={loadError}
          onRetry={() => setReloadTick((n) => n + 1)} />}
        {(catalog || (forbidden && account.active)) && (
          <section className={styles.formSection} aria-label="Vai trò đang có" aria-busy={loading}>
            <h3 className={styles.formSectionTitle}>Vai trò đang gán ({assignedRoles.length.toLocaleString('vi-VN')})</h3>
            {!assignedRoles.length && <p className={styles.fieldHint}>Tài khoản chưa được gán vai trò nào.</p>}
            {assignedRoles.map((role) => {
              const selfAdmin = account.accountId === client.accountId() && role.code === 'AUTH_ADMIN';
              return (
                <div key={role.id || role.code} className={styles.roleRow}>
                  <div className={styles.roleName}>
                    {role.name}
                    {!role.active && <StatusTag tone="muted" label="Ngừng sử dụng" />}
                  </div>
                  {selfAdmin ? <span className={styles.fieldHint}>Không thể tự thu hồi</span> : (
                    <button type="button" className={k.btn + ' ' + k.btnDangerGhost + ' ' + k.btnCompact}
                      disabled={blocked || !!pendingAction || !isValidNumericRoleId(role.id)}
                      onClick={(event) => prompt({ grant: false, role }, event.currentTarget)}>Thu hồi</button>
                  )}
                </div>
              );
            })}
          </section>
        )}
        {catalog && !forbidden && (
          <section className={styles.formSection} aria-label="Cấp thêm vai trò">
            <h3 className={styles.formSectionTitle}>Cấp thêm vai trò</h3>
            {!grantableRoles.length ? (
              <p className={styles.fieldHint}>Không còn vai trò khả dụng nào để cấp thêm.</p>
            ) : (
              <div className={styles.roleGrantRow}>
                <div className={styles.field + ' ' + styles.roleGrantSelect}>
                  <label htmlFor={roleSelectId}>Vai trò hệ thống</label>
                  <select id={roleSelectId} ref={select} value={selectedRoleId} disabled={blocked || !!pendingAction}
                    aria-invalid={selectionError} aria-describedby={selectionError ? roleSelectId + '-error' : undefined}
                    onChange={(event) => {
                      setSelectedRoleId(event.currentTarget.value);
                      setSelectionError(false);
                    }}>
                    <option value="">Chọn vai trò cần cấp</option>
                    {grantableRoles.map((role) => <option key={role.id} value={role.id}>{role.name}</option>)}
                  </select>
                  {selectionError && <span role="alert" className={styles.fieldError} id={roleSelectId + '-error'}>
                    Chọn một vai trò để cấp cho tài khoản.
                  </span>}
                </div>
                <button type="button" className={k.btn + ' ' + (pendingAction ? k.btnSecondary : k.btnPrimary)}
                  disabled={blocked || !!pendingAction} onClick={(event) => {
                    if (selectedRole) prompt({ grant: true, role: selectedRole }, event.currentTarget);
                    else { setSelectionError(true); select.current?.focus(); }
                  }}>Cấp vai trò</button>
              </div>
            )}
          </section>
        )}
      </div>
    </ModalDialog>
  );
}
