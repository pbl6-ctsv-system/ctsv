import { useEffect, useRef, useState, type ComponentType, type FormEvent, type ReactNode } from 'react';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { SideInspector, StatusTag } from '../../../shared/ui/kit';
import { EditIdentityModal } from '../authz/EditIdentityModal';
import { BusinessGrantsLink } from '../authz/BusinessGrants';
import { getIdentity, updateIdentity } from '../authz/authzAdminApi';
import { validateIdentityFields, validateReason } from '../authz/authzAdminModel';
import { account, changeAccount, createAccount, sourceError } from './userAdminApi';
import {
  completeProfiles,
  resolveCreateIdempotencyKey,
  retainCreateIdempotencyKey,
  statuses,
  tones,
  type IdempotencySlot,
  type Row,
  type Detail,
} from './userAdminModel';
import { UserAccountForm } from './UserAccountForm';
import { actions, UserAccountAccess, type Action, type AuthParts } from './UserAccountAccess';
import accessStyles from './UserAccountAccess.module.css';

export type AuthControls = ComponentType<{
  client: AuthClient;
  accountId: string;
  rootAdmin: boolean;
  renderParts?: (parts: AuthParts) => ReactNode;
  onCommitted: () => void;
  onWritten: (message: string) => void;
}>;
export type AuthCreate = ComponentType<{ client: AuthClient; onClose: () => void; onCreated: () => void }>;
export type Target = { row: Row } | { id: string };

export function UserAccountDialog({
  client,
  target,
  onClose,
  onWritten,
  onNavigate,
  returnTo,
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
  returnTo?: string;
  refresh: () => void;
  reloadTarget: (signal: AbortSignal) => Promise<void>;
  passwordError: (value: string) => string;
  authControls?: AuthControls;
  authCreate?: AuthCreate;
  canManageRoles: boolean;
}) {
  const row = 'row' in target ? target.row : undefined;
  const uuid = 'id' in target ? target.id : undefined;
  const [authOnly, setAuthOnly] = useState(false);
  const [tick, reload] = useState(0);
  const [loaded, setLoaded] = useState<{ detail: Detail; etag: string; tick: number }>();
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
  const accountFresh = loaded?.tick === tick;
  const identityChange = action === 'lockIdentity' || action === 'unlockIdentity';
  const create = action === 'create';
  const complete = action === 'completeAccount';
  const needsName = (create && row?.tab === 'system') || (complete && detail?.identityActive === null);
  const canUseSourceName = complete && detail?.profiles?.some((p) => p.authVerified && p.sourcePresent);
  const passwordField = create ? 'initialPassword' : 'newPassword';
  const dirty = Object.entries(values).some(([name, value]) =>
    (value ?? '') !== (create && name === 'email' ? row?.suggestedEmail ?? '' : ''));
  const mayDiscard = useDirtyGuard(!!action && !authOnly && !busy && dirty);
  function closeForm() {
    if (busy || !mayDiscard()) return;
    if (create) onClose();
    else select();
  }
  const blocked = error instanceof ApiError && [401, 403, 409, 412].includes(error.status);

  useEffect(() => {
    if (!uuid) {
      return;
    }
    const abort = new AbortController();
    setReadError(undefined);
    queueMicrotask(() => {
      if (abort.signal.aborted) {
        return;
      }
      account(client, uuid, abort.signal)
        .then((data) => {
          if (!abort.signal.aborted) {
            setLoaded({ ...data, tick });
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
    } else if (detail && loaded && accountFresh && !detail.rootAdmin && detail.allowedActions.includes(action)) {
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
        accountId={detail.accountId}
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
  function renderAccess(parts?: AuthParts) {
    return detail && (
      <UserAccountAccess detail={detail} accountFresh={accountFresh} readError={readError}
        retry={retry} select={select} authEnabled={!!AuthControls} parts={parts} />
    );
  }

  const inspector = uuid && (
    <SideInspector
      ariaLabel="Chi tiết tài khoản"
      className={accessStyles.accountInspector}
      focusKey={uuid}
      title={detail?.fullName || detail?.username || 'Chi tiết tài khoản'}
      subtitle={detail?.fullName ? detail.username : undefined}
      statusBadge={detail && accountFresh && <StatusTag tone={tones[detail.status]} label={statuses[detail.status]} />}
      loading={!detail && !readError}
      error={detail ? undefined : sourceError(readError)}
      onRetry={retry}
      onClose={onClose}
    >
      {detail && (
        <div className={accessStyles.inspection}>
          {AuthControls ? (
            <AuthControls
              client={client}
              accountId={uuid}
              rootAdmin={detail.rootAdmin}
              renderParts={renderAccess}
              onCommitted={() => {
                refresh();
                reload((n) => n + 1);
              }}
              onWritten={finish}
            />
          ) : renderAccess()}
          {canManageRoles && accountFresh && detail.userId && !detail.rootAdmin && returnTo && (
            <BusinessGrantsLink userId={detail.userId} returnTo={returnTo} onNavigate={onNavigate} />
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
      <UserAccountForm action={action} row={row} detail={detail}
        values={values} errors={fields} busy={busy} error={reloadError ?? error}
        blocked={blocked || (!create && !accountFresh) || (identityChange && !identityTag)}
        retry={blocked || identityChange ? retry : undefined}
        onClose={closeForm} submit={submit}
        change={(name, value) => {
          setValues((prev) => ({ ...prev, [name]: value }));
          setFields((prev) => ({ ...prev, [name]: '' }));
        }}
        authOnly={AuthCreate && create && row?.tab === 'system' ? () => {
          if (!mayDiscard()) return;
          setValues({});
          setAuthOnly(true);
        } : undefined}
      />
    </>
  );
}
