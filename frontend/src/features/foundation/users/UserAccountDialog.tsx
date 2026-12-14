import { ROLES_PATH } from '../../../shared/authz/adminPaths.mjs';
import { useEffect, useId, useRef, useState, type ComponentType, type FormEvent } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { errorMessage } from '../../../shared/api/error-message';
import type { AuthClient } from '../../../shared/types/api';
import { kitStyles as k, ModalDialog, NoticeBanner, SideInspector, StatusTag } from '../../../shared/ui/kit';
import { EditIdentityModal } from '../authz/EditIdentityModal';
import { getIdentity, updateIdentity } from '../authz/authzAdminApi';
import { validateIdentityFields, validateReason } from '../authz/authzAdminModel';
import { account, changeAccount, createAccount, sourceError } from './userAdminApi';
import {
  completeProfiles,
  resolveCreateIdempotencyKey,
  retainCreateIdempotencyKey,
  statuses,
  tones,
  reasonText,
  type IdempotencySlot,
  type Row,
  type Detail,
} from './userAdminModel';
import s from './UserAdmin.module.css';

export type AuthControls = ComponentType<{
  client: AuthClient;
  accountId: string;
  rootAdmin: boolean;
  onCommitted: () => void;
  onWritten: (message: string) => void;
}>;
export type AuthCreate = ComponentType<{ client: AuthClient; onClose: () => void; onCreated: () => void }>;
export type Target = { row: Row } | { id: string };
const actions = {
  create: 'Tạo tài khoản',
  completeAccount: 'Hoàn tất',
  update: 'Sửa danh tính',
  lockAccount: 'Khóa đăng nhập',
  unlockAccount: 'Mở khóa đăng nhập',
  lockIdentity: 'Khóa danh tính CTSV',
  unlockIdentity: 'Mở khóa danh tính CTSV',
  resetPassword: 'Đặt lại mật khẩu',
};
type Action = keyof typeof actions;
const secondary = k.btn + ' ' + k.btnSecondary;

export function UserAccountDialog({
  client,
  target,
  onClose,
  onWritten,
  onNavigate,
  refresh,
  reloadTarget,
  passwordError,
  authControls: AuthControls,
  authCreate: AuthCreate,
  canManageRoles,
}: {
  client: AuthClient;
  target: Target;
  onClose: () => void;
  onWritten: (message: string) => void;
  onNavigate: (url: string, replace?: boolean) => void;
  refresh: () => void;
  reloadTarget: (signal: AbortSignal) => Promise<void>;
  passwordError: (value: string) => string;
  authControls?: AuthControls;
  authCreate?: AuthCreate;
  canManageRoles: boolean;
}) {
  const id = useId();
  const row = 'row' in target ? target.row : undefined;
  const uuid = 'id' in target ? target.id : undefined;
  const [authOnly, setAuthOnly] = useState(false);
  const [tick, reload] = useState(0);
  const [loaded, setLoaded] = useState<{ detail: Detail; etag: string }>();
  const [identityTag, setIdentityTag] = useState('');
  const [readError, setReadError] = useState<unknown>();
  const [action, setAction] = useState<Action | undefined>(row ? 'create' : undefined);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>();
  const [fields, setFields] = useState<Record<string, string>>({});
  const [values, setValues] = useState<Record<string, string>>({ email: row?.suggestedEmail ?? '' });
  const lock = useRef(false);
  const reread = useRef<AbortController | undefined>(undefined);
  const [reloadError, setReloadError] = useState<unknown>();
  const completionDraft = useRef<Record<string, string> | undefined>(undefined);
  const mounted = useRef(true);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      reread.current?.abort();
    };
  }, []);
  function finish(message: string) {
    if (mounted.current) {
      if (uuid) {
        select();
        setLoaded(undefined);
        reload((n) => n + 1);
      }
      onWritten(message);
    } else {
      refresh();
    }
  }
  const keySlot = useRef<IdempotencySlot | undefined>(undefined);
  const detail = loaded?.detail;
  const identityChange = action === 'lockIdentity' || action === 'unlockIdentity';
  const create = action === 'create';
  const complete = action === 'completeAccount';
  const needsName = (create && row?.tab === 'system') || (complete && detail?.identityActive === null);
  const canUseSourceName = complete && detail?.profiles?.some((p) => p.authVerified && p.sourcePresent);
  const passwordField = create ? 'initialPassword' : 'newPassword';
  const blocked = error instanceof ApiError && [401, 403, 409, 412].includes(error.status);

  useEffect(() => {
    if (!uuid) {
      return;
    }
    const abort = new AbortController();
    setReadError(undefined);
    setLoaded(undefined);
    queueMicrotask(() => {
      if (abort.signal.aborted) {
        return;
      }
      account(client, uuid, abort.signal)
        .then((data) => {
          if (!abort.signal.aborted) {
            setLoaded(data);
          }
        })
        .catch((err) => {
          if (!abort.signal.aborted) {
            setReadError(err);
          }
        });
    });
    return () => abort.abort();
  }, [client, uuid, tick]);

  useEffect(() => {
    if (!identityChange || !detail?.userId) {
      return;
    }
    const abort = new AbortController();
    const userId = detail.userId;
    getIdentity(client, userId, abort.signal)
      .then((res) => {
        if (abort.signal.aborted) {
          return;
        }
        if (
          res.data.userId !== userId ||
          !res.data.accountIds.includes(detail.accountId) ||
          res.data.active !== detail.identityActive
        ) {
          setError(new ApiError(412, 'ETAG_MISMATCH'));
        } else {
          setIdentityTag(res.etag);
        }
      })
      .catch((err) => {
        if (!abort.signal.aborted) {
          setError(err);
        }
      });
    return () => abort.abort();
  }, [client, detail, identityChange]);

  function select(next?: Action) {
    setAction(next);
    setValues(next === 'completeAccount' ? (completionDraft.current ?? {}) : {});
    completionDraft.current = undefined;
    setFields({});
    setIdentityTag('');
    setError(undefined);
  }
  function field(name: string, label: string, type = 'text') {
    const message = fields[name];
    const attrs = {
      id: id + name,
      name,
      value: values[name] ?? '',
      disabled: busy,
      'aria-invalid': !!message,
      'aria-describedby': message ? id + name + '-error' : undefined,
      onChange: (event: React.ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) => {
        const value = event.currentTarget.value;
        setValues((prev) => ({ ...prev, [name]: value }));
        setFields((prev) => ({ ...prev, [name]: '' }));
      },
    };
    return (
      <div className={s.field}>
        <label htmlFor={id + name}>{label}</label>
        {name === 'reason' ? (
          <textarea {...attrs} rows={2} />
        ) : (
          <input
            {...attrs}
            type={type}
            spellCheck={false}
            autoComplete={type === 'password' ? 'new-password' : 'off'}
          />
        )}
        {message && (
          <span role="alert" className={s.problem} id={id + name + '-error'}>
            {message}
          </span>
        )}
      </div>
    );
  }

  function validateForm(reason: string, email: string | null, fullName?: string) {
    const problems: Record<string, string> = { reason: validateReason(reason) };
    if (create || needsName) {
      Object.assign(
        problems,
        validateIdentityFields({
          fullName,
          email,
          allowEmptyFullName: !needsName || canUseSourceName,
          allowEmptyEmail: true,
        }),
      );
    }
    if (create && row?.tab === 'system' && (!values.username?.trim() || values.username.length > 128)) {
      problems.username = 'Nhập tên đăng nhập từ 1 đến 128 ký tự.';
    }
    if (create || action === 'resetPassword') {
      problems[passwordField] = passwordError(values[passwordField] ?? '');
    }
    return problems;
  }

  async function applyAction(action: Action, reason: string, email: string | null, fullName?: string) {
    let message = actions[action] + ' thành công.';
    if (create && row) {
      const targetFields =
        row.tab === 'system' ? { username: values.username, fullName } : { profileId: row.profileId };
      const nextSlot = resolveCreateIdempotencyKey(keySlot.current, {
        tab: row.tab,
        ...targetFields,
        email,
        reason,
      });
      keySlot.current = nextSlot;
      const result = await createAccount(
        client,
        { tab: row.tab, ...targetFields, email, initialPassword: values.initialPassword, reason },
        nextSlot.key,
      );
      if (result.idempotencyReplayed) {
        message = 'Tài khoản đã được tạo ở lần gửi trước. Mật khẩu nhập lại không được áp dụng.';
      }
    } else if (detail && loaded && !detail.rootAdmin && detail.allowedActions.includes(action)) {
      if (identityChange && detail.userId) {
        await updateIdentity(client, detail.userId, identityTag, { active: action === 'unlockIdentity', reason });
      } else if (complete) {
        await changeAccount(client, detail.accountId, loaded.etag, 'hoan-tat', {
          profiles: completeProfiles(detail),
          ...(needsName ? { fullName: fullName || undefined, email } : {}),
          reason,
        });
      } else if (action === 'resetPassword') {
        await changeAccount(client, detail.accountId, loaded.etag, 'mat-khau', {
          newPassword: values.newPassword,
          reason,
        });
      } else if (action === 'lockAccount' || action === 'unlockAccount') {
        const result = await changeAccount(client, detail.accountId, loaded.etag, 'trang-thai', {
          active: action === 'unlockAccount',
          reason,
        });
        if (action === 'unlockAccount' && result.data?.identityActive === false) {
          message = 'Đã mở khóa đăng nhập. Danh tính CTSV vẫn bị khóa.';
        }
      } else {
        return;
      }
    } else {
      return;
    }
    return message;
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!action || lock.current || blocked || (identityChange && !identityTag)) {
      return;
    }
    const form = event.currentTarget;
    const reason = values.reason?.trim() ?? '';
    const email = values.email?.trim() || null;
    const fullName = values.fullName?.trim();
    const problems = validateForm(reason, email, fullName);
    setFields(problems);
    if (Object.values(problems).some(Boolean)) {
      requestAnimationFrame(() => form.querySelector<HTMLElement>('[aria-invalid=true]')?.focus());
      return;
    }
    lock.current = true;
    setBusy(true);
    setError(undefined);
    try {
      const message = await applyAction(action, reason, email, fullName);
      if (message) {
        finish(message);
      }
    } catch (err) {
      setError(err);
      if (err instanceof ApiError) {
        keySlot.current = retainCreateIdempotencyKey(keySlot.current, err.status);
        const mapped: Record<string, string> = {};
        for (const item of err.fieldErrors) {
          const name = item.field === 'password' ? passwordField : item.field;
          mapped[name] = 'Kiểm tra lại giá trị đã nhập.';
        }
        setFields(mapped);
      }
    } finally {
      setBusy(false);
      lock.current = false;
    }
  }

  if (create && authOnly && AuthCreate) {
    return (
      <AuthCreate client={client} onClose={onClose} onCreated={() => finish('Đã tạo tài khoản đăng nhập Auth.')} />
    );
  }
  const edit =
    action === 'update' && detail?.userId && detail.allowedActions.includes('update') ? (
      <EditIdentityModal
        key={detail.userId}
        client={client}
        userId={detail.userId}
        allowStatusChange={false}
        onClose={() => select()}
        onUpdated={() => finish('Đã cập nhật danh tính CTSV.')}
      />
    ) : null;

  const retry = async () => {
    if (lock.current) {
      return;
    }
    const { username, fullName, email, reason } = values;
    if (!row) {
      const draft = complete ? { fullName, email, reason } : completionDraft.current;
      select();
      completionDraft.current = draft;
      reload((n) => n + 1);
      return;
    }
    lock.current = true;
    setBusy(true);
    setValues({ username, fullName, email, reason });
    setReloadError(undefined);
    const controller = new AbortController();
    reread.current = controller;
    try {
      await reloadTarget(controller.signal);
      if (controller.signal.aborted) {
        return;
      }
      keySlot.current = undefined;
      setFields({});
      setError(undefined);
    } catch (err) {
      if (!controller.signal.aborted) {
        setReloadError(err);
      }
    } finally {
      lock.current = false;
      setBusy(false);
    }
  };
  function buttons(codes: Action[]) {
    return (
      <div className={s.actions}>
        {codes
          .filter((code) => detail?.allowedActions.includes(code))
          .map((code) => (
            <button
              type="button"
              key={code}
              className={
                k.btn +
                ' ' +
                k.btnCompact +
                ' ' +
                (code === 'completeAccount'
                  ? k.btnPrimary
                  : code.startsWith('lock')
                    ? k.btnDangerGhost
                    : k.btnSecondary)
              }
              onClick={() => select(code)}
            >
              {actions[code]}
            </button>
          ))}
      </div>
    );
  }
  const inspector = uuid && (
    <SideInspector
      ariaLabel="Chi tiết tài khoản"
      focusKey={uuid}
      title={detail?.fullName || detail?.username || 'Chi tiết tài khoản'}
      subtitle={detail?.fullName ? detail.username : undefined}
      statusBadge={detail && <StatusTag tone={tones[detail.status]} label={statuses[detail.status]} />}
      loading={!detail && !readError}
      error={sourceError(readError)}
      onRetry={retry}
      onClose={onClose}
    >
      {detail && (
        <div className={s.inspection}>
          {detail.rootAdmin ? (
            <NoticeBanner tone="info" title="Quản trị Auth gốc" />
          ) : (
            <>
              <section>
                <h3>Đăng nhập</h3>
                <dl className={s.facts}>
                  <dt>Tài khoản</dt>
                  <dd>{detail.authActive ? 'Đang hoạt động' : 'Đã khóa'}</dd>
                  <dt>Quyền vào cổng</dt>
                  <dd>{detail.ctsvAccess ? 'Đã cấp' : 'Chưa cấp'}</dd>
                </dl>
                {buttons(['resetPassword', 'lockAccount', 'unlockAccount'])}
              </section>
              <section>
                <h3>Danh tính CTSV</h3>
                <dl className={s.facts}>
                  <dt>Trạng thái</dt>
                  <dd>
                    {detail.identityActive == null ? 'Chưa tạo' : detail.identityActive ? 'Đang hoạt động' : 'Đã khóa'}
                  </dd>
                  {detail.email && (
                    <>
                      <dt>Email</dt>
                      <dd translate="no">{detail.email}</dd>
                    </>
                  )}
                </dl>
                {(detail.linkedAccountCount ?? 0) > 1 && (
                  <NoticeBanner
                    tone="warn"
                    title={'Danh tính dùng chung cho ' + detail.linkedAccountCount + ' tài khoản.'}
                  >
                    Thay đổi danh tính ảnh hưởng tất cả tài khoản liên kết.
                  </NoticeBanner>
                )}
                {detail.profiles?.map((p) => (
                  <div key={p.profileType + p.profileId} className={s.hint}>
                    {p.profileType === 'student' ? 'Sinh viên' : 'Cán bộ'}{' '}
                    <span className={k.mono} translate="no">
                      {p.code}
                    </span>
                    {' · '}
                    {p.authVerified ? 'Auth đã xác minh' : 'Auth chưa xác minh'}
                    {' · '}
                    {p.identityLinked ? 'Đã gắn danh tính' : 'Chưa gắn danh tính'}
                    {!p.sourcePresent && ' · Không còn ở nguồn'}
                  </div>
                ))}
                {detail.issues?.map((code) => (
                  <div key={code} className={s.problem}>
                    {reasonText(code)}
                  </div>
                ))}

                {buttons(['completeAccount', 'update', 'lockIdentity', 'unlockIdentity'])}
                {canManageRoles && detail.userId && (
                  <a
                    className={s.link}
                    href={ROLES_PATH + '?tab=grants'}
                    onClick={(event) => {
                      if (!event.ctrlKey && !event.metaKey && !event.shiftKey && !event.altKey && event.button === 0) {
                        event.preventDefault();
                        onNavigate(ROLES_PATH + '?tab=grants');
                      }
                    }}
                  >
                    Mở Phân quyền CTSV
                  </a>
                )}
              </section>
            </>
          )}
          {AuthControls && (
            <section>
              <h3>{detail.rootAdmin ? 'Quản trị đăng nhập Auth' : 'Quyền đăng nhập'}</h3>
              <AuthControls
                client={client}
                accountId={uuid}
                rootAdmin={detail.rootAdmin}
                onCommitted={refresh}
                onWritten={finish}
              />
            </section>
          )}
        </div>
      )}
    </SideInspector>
  );
  if (!action || edit) {
    return (
      <>
        {inspector}
        {edit}
      </>
    );
  }
  return (
    <>
      {inspector}
      <ModalDialog
        title={actions[action]}
        busy={busy}
        onClose={create ? onClose : () => select()}
        footer={
          <>
            <button type="button" className={secondary} disabled={busy} onClick={create ? onClose : () => select()}>
              Hủy
            </button>
            <button
              type="submit"
              form={id}
              className={k.btn + ' ' + (action.startsWith('lock') ? k.btnDanger : k.btnPrimary)}
              disabled={busy || blocked || (identityChange && !identityTag)}
            >
              {busy ? 'Đang lưu…' : actions[action]}
            </button>
          </>
        }
      >
        <div className={s.stack}>
          {row && row.tab !== 'system' && (
            <div>
              <strong>{row.fullName}</strong> ·{' '}
              <span translate="no" className={k.mono}>
                {row.code}
              </span>
              {row.issues?.map((code) => (
                <div className={s.problem} key={code}>
                  {reasonText(code)}
                </div>
              ))}
            </div>
          )}

          {create && row?.tab === 'system' && (
            <div>
              <p>Tạo tài khoản độc lập kèm danh tính CTSV. Với sinh viên hoặc cán bộ, hãy chọn Cấp từ hồ sơ.</p>
              {AuthCreate && (
                <button type="button" disabled={busy} className={s.link} onClick={() => setAuthOnly(true)}>
                  Chỉ tạo đăng nhập Auth
                </button>
              )}
            </div>
          )}
          {detail && (
            <>
              <div className={s.line}>
                <strong translate="no">{detail.username}</strong>
                {detail.fullName}
              </div>
              {identityChange && (detail.linkedAccountCount ?? 0) > 1 && (
                <NoticeBanner
                  tone="warn"
                  title={'Thay đổi này ảnh hưởng tới ' + detail.linkedAccountCount + ' tài khoản.'}
                />
              )}
              {complete &&
                detail.profiles?.map((p) => (
                  <div key={p.profileType + p.profileId}>
                    {p.profileType === 'student' ? 'Sinh viên' : 'Cán bộ'} · {p.code} ·{' '}
                    {p.authVerified ? 'Auth đã xác minh' : 'Auth chưa xác minh'} ·{' '}
                    {p.identityLinked ? 'Đã gắn' : 'Sẽ gắn'}
                  </div>
                ))}
            </>
          )}
          {action && (
            <form id={id} noValidate className={s.stack} onSubmit={submit}>
              {complete && <p>Gắn các hồ sơ đã xác minh còn thiếu và cấp quyền vào cổng. Mật khẩu được giữ nguyên.</p>}
              {action.startsWith('lock') && (
                <p>
                  {identityChange
                    ? 'Ngừng quyền vào CTSV của danh tính này.'
                    : 'Thu hồi phiên và ngăn đăng nhập của tài khoản này.'}
                </p>
              )}
              {action === 'resetPassword' && <p>Thu hồi các phiên hiện tại của tài khoản này.</p>}
              {create && row?.tab === 'system' && field('username', 'Tên đăng nhập')}
              {needsName && field('fullName', 'Họ và tên')}
              {needsName && canUseSourceName && <p className={s.hint}>Để trống để dùng họ tên từ hồ sơ đã xác minh.</p>}
              {(create || needsName) && field('email', 'Email (không bắt buộc)', 'email')}
              {(create || action === 'resetPassword') &&
                field(passwordField, create ? 'Mật khẩu ban đầu' : 'Mật khẩu mới', 'password')}
              {field('reason', 'Lý do (5–500 ký tự)')}
              {error != null && (
                <NoticeBanner
                  tone="err"
                  title={errorMessage(sourceError(reloadError ?? error))}
                  action={
                    (blocked || identityChange) && (
                      <button className={secondary} type="button" disabled={busy} onClick={retry}>
                        {row ? 'Tải lại danh sách' : 'Tải lại chi tiết'}
                      </button>
                    )
                  }
                />
              )}
            </form>
          )}
        </div>
      </ModalDialog>
    </>
  );
}
