import { useId, useRef, useState, type FormEvent } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { errorMessage } from '../../../shared/api/error-message';
import { ModalDialog, kitStyles } from '../../../shared/ui/kit';
import { changePassword } from '../api/auth-api';
import { newPasswordError } from './account-model.mjs';
import { useDraftClose } from './AuthFormSupport';
import styles from './AuthAccountForms.module.css';

const fields = [
  ['currentPassword', 'Mật khẩu hiện tại'],
  ['newPassword', 'Mật khẩu mới'],
  ['confirmation', 'Xác nhận mật khẩu mới'],
] as const;

export function ChangePasswordModal({ client, onClose }: { client: AuthClient; onClose: () => void }) {
  const id = useId();
  const lock = useRef(false);
  const [dirty, setDirty] = useState(false);
  const [busy, setBusy] = useState(false);
  const close = useDraftClose(dirty && !busy, onClose);
  const [errors, setErrors] = useState<Record<string, string>>({});

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (lock.current) {
      return;
    }
    const form = event.currentTarget;
    const data = new FormData(form);
    const current = String(data.get('currentPassword'));
    const next = String(data.get('newPassword'));
    const problems = {
      currentPassword: current ? '' : 'Nhập mật khẩu hiện tại.',
      newPassword: newPasswordError(next),
      confirmation: data.get('confirmation') === next ? '' : 'Mật khẩu xác nhận chưa khớp.',
    };
    setErrors(problems);
    const invalid = fields.find(([key]) => problems[key]);
    if (invalid) {
      form.querySelector<HTMLInputElement>('input[name="' + invalid[0] + '"]')?.focus();
      return;
    }
    lock.current = true;
    setBusy(true);
    try {
      await changePassword(client, current, next);
      form.reset();
      // Auth has revoked the sessions and cleared the cookie. Discard the in-memory access token.
      window.location.replace('/');
    } catch (error) {
      if (error instanceof ApiError && error.code === 'CURRENT_PASSWORD_INVALID') {
        setErrors({ currentPassword: 'Mật khẩu hiện tại chưa đúng.' });
        requestAnimationFrame(() => form.querySelector<HTMLInputElement>('input[name="currentPassword"]')?.focus());
      } else if (error instanceof ApiError && error.code === 'PASSWORD_INVALID') {
        setErrors({ newPassword: 'Mật khẩu mới không hợp lệ.' });
        requestAnimationFrame(() => form.querySelector<HTMLInputElement>('input[name="newPassword"]')?.focus());
      } else {
        setErrors({ request: errorMessage(error) });
      }
      lock.current = false;
      setBusy(false);
    }
  }

  return (
    <ModalDialog
      title="Đổi mật khẩu"
      busy={busy}
      onClose={close}
      footer={
        <button className={kitStyles.btn + ' ' + kitStyles.btnPrimary} type="submit" form={id} disabled={busy}>
          {busy ? 'Đang đổi…' : 'Đổi mật khẩu'}
        </button>
      }
    >
      <form id={id} className={styles.formStack} noValidate onSubmit={submit}
        onInput={(event) => setDirty(Array.from(event.currentTarget.querySelectorAll('input')).some((node) => node.value !== ''))}>
        <p>Sau khi đổi mật khẩu, bạn cần đăng nhập lại trên các thiết bị.</p>
        {errors.request && (
          <p role="alert" className={styles.fieldError}>
            {errors.request}
          </p>
        )}
        {fields.map(([key, label]) => (
          <div key={key} className={styles.field}>
            <label htmlFor={id + key}>{label}</label>
            <input
              id={id + key}
              name={key}
              type="password"
              required
              disabled={busy}
              autoComplete={key === 'currentPassword' ? 'current-password' : 'new-password'}
              aria-invalid={!!errors[key]}
              aria-describedby={errors[key] ? id + key + '-error' : undefined}
              onChange={() => setErrors((old) => ({ ...old, [key]: '', request: '' }))}
            />
            {errors[key] && (
              <span id={id + key + '-error'} className={styles.fieldError} role="alert">
                {errors[key]}
              </span>
            )}
          </div>
        ))}
      </form>
    </ModalDialog>
  );
}
