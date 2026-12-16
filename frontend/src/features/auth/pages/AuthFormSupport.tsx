import { useEffect, useId, useRef, useState, type KeyboardEvent } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import { apiJson } from '../../../shared/api/http';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import type { AuthClient } from '../../../shared/types/api';
import { NoticeBanner, kitStyles as k } from '../../../shared/ui/kit';
import { AUTH_API } from '../api/auth-api';
import { isEtagConflictError, normalizeAccountDetail, type AuthAccountDetail } from './authAdminModel';
import styles from './AuthAccountForms.module.css';

export interface EditAccountProps {
  client: AuthClient;
  account: AuthAccountDetail;
  etag: string;
  onReloadAccount: (account: AuthAccountDetail, etag: string) => void;
  onClose: () => void;
}
export type AccountSaved = (updated: AuthAccountDetail, nextEtag: string, message: string) => void;

export function authEtag(value: string | null) {
  return value && /^"[A-Za-z0-9_-]+"$/.test(value) ? value : '';
}

export function accountResult(raw: Record<string, unknown>, expectedId?: string) {
  const detail = normalizeAccountDetail(raw);
  if (!detail.accountId || !detail.username || (expectedId && detail.accountId !== expectedId)) {
    throw new Error('Không xác minh được tài khoản trả về. Hãy kiểm tra lại danh sách trước khi tiếp tục.');
  }
  return detail;
}

export function useDraftClose(dirty: boolean, onClose: () => void) {
  const discard = useDirtyGuard(dirty);
  return () => { if (discard()) onClose(); };
}

export function focusFormError(form: HTMLFormElement) {
  requestAnimationFrame(() => {
    if (form.isConnected) form.querySelector<HTMLElement>('[aria-invalid="true"]:not(:disabled)')?.focus();
  });
}

/** Reload the matching account after a conflict. No read path calls the mutation again. */
export function useAccountWrite({ client, account, etag, onReloadAccount }: EditAccountProps) {
  const [error, setError] = useState<unknown>();
  const [readError, setReadError] = useState<unknown>();
  const [busy, setBusy] = useState(false);
  const [reading, setReading] = useState(false);
  const lock = useRef(false);
  const reloadRef = useRef<AbortController | null>(null);
  const conflict = isEtagConflictError(error);
  const tag = authEtag(etag);
  const blocked = !tag || conflict || reading || busy;
  const path = AUTH_API + '/tai-khoan/' + encodeURIComponent(account.accountId);

  useEffect(() => () => reloadRef.current?.abort(), [account.accountId]);

  async function write(send: (ifMatch: string) => Promise<void>) {
    if (blocked || lock.current) return;
    lock.current = true;
    setError(undefined);
    setBusy(true);
    try {
      await send(tag);
    } catch (failure) {
      setError(failure);
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }

  async function reload() {
    if (lock.current) return;
    lock.current = true;
    const controller = new AbortController();
    reloadRef.current = controller;
    setReading(true);
    setReadError(undefined);
    try {
      const response = await apiJson<Record<string, unknown>>(client, path, { signal: controller.signal });
      if (controller.signal.aborted) return;
      const nextTag = authEtag(response.etag);
      if (!nextTag) throw new Error('Không xác minh được phiên bản tài khoản. Hãy thử tải lại.');
      const latest = accountResult(response.data, account.accountId);
      onReloadAccount(latest, nextTag);
      setError(undefined);
      return latest;
    } catch (failure) {
      if (!controller.signal.aborted) setReadError(failure);
    } finally {
      lock.current = false;
      if (!controller.signal.aborted) setReading(false);
    }
  }

  return { path, write, reload, error, readError, busy, reading, blocked, conflict };
}

export function AccountMutationErrorBanner({ error, fallbackTitle, onReloadAccount, readError, reading }: {
  error: unknown;
  fallbackTitle: string;
  onReloadAccount?: () => void;
  readError?: unknown;
  reading?: boolean;
}) {
  const isConflict = isEtagConflictError(error);
  const notice = useRef<HTMLDivElement>(null);
  useEffect(() => {
    notice.current?.focus();
  }, [error, readError]);
  return (
    <div ref={notice} tabIndex={-1}>
      <NoticeBanner tone="err" title={isConflict ? 'Xung đột phiên bản dữ liệu (412)' : fallbackTitle}
        action={isConflict && onReloadAccount && (
          <button type="button" className={k.btn + ' ' + k.btnSecondary} onClick={onReloadAccount} disabled={reading}>
            {reading ? 'Đang tải…' : 'Tải lại bản mới nhất'}
          </button>
        )}>
        <span>{errorMessage(readError ?? error)}</span>
      </NoticeBanner>
    </div>
  );
}

export function AuthFormFooter({ formId, busy, disabled = false, submitLabel, danger = false, onClose }: {
  formId: string;
  busy: boolean;
  disabled?: boolean;
  submitLabel: string;
  danger?: boolean;
  onClose: () => void;
}) {
  return (
    <>
      <button type="button" className={k.btn + ' ' + k.btnSecondary} disabled={busy} onClick={onClose}>Hủy</button>
      <button type="submit" form={formId} className={k.btn + ' ' + (danger ? k.btnDanger : k.btnPrimary)}
        disabled={busy || disabled}>
        {busy ? 'Đang xử lý…' : submitLabel}
      </button>
    </>
  );
}

interface FieldProps {
  label: string;
  value: string;
  disabled: boolean;
  error?: string;
  onChange: (value: string) => void;
}

export function NewPasswordField({ label, value, disabled, error, onChange }: FieldProps) {
  const id = useId();
  return (
    <div className={styles.field}>
      <label htmlFor={id}>{label}</label>
      <input id={id} type="password" required autoComplete="new-password" value={value} disabled={disabled}
        aria-invalid={!!error} aria-describedby={id + (error ? '-error' : '-help')}
        onChange={(event) => onChange(event.currentTarget.value)} />
      {error ? <span id={id + '-error'} role="alert" className={styles.fieldError}>{error}</span>
        : <span id={id + '-help'} className={styles.fieldHint}>Từ 1 đến 1.024 ký tự, gồm ít nhất một ký tự khác khoảng trắng.</span>}
    </div>
  );
}

export function ReasonField({ label, value, disabled, error, onChange }: FieldProps) {
  const id = useId();
  function submit(event: KeyboardEvent<HTMLTextAreaElement>) {
    if (event.key !== 'Enter' || !(event.ctrlKey || event.metaKey) || event.repeat
      || event.defaultPrevented || event.nativeEvent.isComposing) return;
    event.preventDefault();
    event.currentTarget.form?.requestSubmit();
  }
  return (
    <div className={styles.field}>
      <label htmlFor={id}>{label}</label>
      <textarea id={id} required maxLength={4000} disabled={disabled} value={value}
        aria-invalid={!!error} aria-describedby={error ? id + '-error' : undefined}
        onKeyDown={submit} onChange={(event) => onChange(event.currentTarget.value)} />
      {error && <span id={id + '-error'} role="alert" className={styles.fieldError}>{error}</span>}
    </div>
  );
}
