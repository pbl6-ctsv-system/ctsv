import { useId, useRef, useState, type FormEvent } from 'react';
import { apiJson } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { kitStyles, ModalDialog, NoticeBanner } from '../../../shared/ui/kit';
import { AUTH_API } from '../api/auth-api';
import { AccountProfileFields, type VerifiedProfileLink } from './AccountProfileFields';
import { accountFormErrors } from './account-model.mjs';
import type { AuthAccountDetail } from './authAdminModel';
import {
  AccountMutationErrorBanner, AuthFormFooter, NewPasswordField, ReasonField,
  accountResult, authEtag, focusFormError, useAccountWrite, useDraftClose,
  type AccountSaved, type EditAccountProps,
} from './AuthFormSupport';
import styles from './AuthAccountForms.module.css';

function profileErrors(links: VerifiedProfileLink[], verified: boolean) {
  const errors: Record<string, string> = { ...accountFormErrors({ profileLinks: links }, false, true) };
  if (links.length && !verified) errors.verified = 'Vui lòng xác nhận đã đối chiếu đúng người và hồ sơ nguồn.';
  return errors;
}

export function CreateAccountModal({ client, onClose, onCreated }: {
  client: AuthClient;
  onClose: () => void;
  onCreated: (account: AuthAccountDetail, etag: string) => void;
}) {
  const formId = useId();
  const usernameId = useId();
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [profileLinks, setProfileLinks] = useState<VerifiedProfileLink[]>([]);
  const [verified, setVerified] = useState(false);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [submitError, setSubmitError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  const inFlight = useRef(false);
  const close = useDraftClose(!!(username || password || profileLinks.length), onClose);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (inFlight.current) return;
    const problems = { ...accountFormErrors({ username, password }), ...profileErrors(profileLinks, verified) };
    setErrors(problems);
    if (Object.keys(problems).length) {
      focusFormError(event.currentTarget);
      return;
    }
    inFlight.current = true;
    setSubmitError(null);
    setBusy(true);
    try {
      const response = await apiJson<Record<string, unknown>>(client, AUTH_API + '/tai-khoan', {
        method: 'POST', body: { username, password, profileLinks },
      });
      onCreated(accountResult(response.data), authEtag(response.etag));
    } catch (error) {
      setSubmitError(error);
    } finally {
      inFlight.current = false;
      setBusy(false);
    }
  }

  return (
    <ModalDialog title="Tạo tài khoản đăng nhập" size="lg" busy={busy} onClose={close}
      footer={<AuthFormFooter formId={formId} busy={busy} submitLabel="Tạo tài khoản" onClose={close} />}>
      <form id={formId} className={styles.formStack} noValidate onSubmit={submit}>
        {submitError != null && <AccountMutationErrorBanner error={submitError} fallbackTitle="Không thể tạo tài khoản" />}
        <div className={styles.credentials}>
          <div className={styles.field}>
            <label htmlFor={usernameId}>Tên đăng nhập</label>
            <input id={usernameId} type="text" required maxLength={128} autoComplete="off" spellCheck={false}
              disabled={busy} value={username} aria-invalid={!!errors.username}
              aria-describedby={errors.username ? usernameId + '-error' : undefined}
              onChange={(event) => {
                setUsername(event.currentTarget.value);
                setErrors((prev) => ({ ...prev, username: '' }));
              }} />
            {errors.username && (
              <span id={usernameId + '-error'} role="alert" className={styles.fieldError}>{errors.username}</span>
            )}
          </div>
          <NewPasswordField label="Mật khẩu" value={password} disabled={busy} error={errors.password}
            onChange={(next) => {
              setPassword(next);
              setErrors((prev) => ({ ...prev, password: '' }));
            }} />
        </div>
        <AccountProfileFields client={client} value={profileLinks} disabled={busy} verified={verified}
          verifiedError={errors.verified} profileError={errors.profileLinks}
          onVerifiedChange={(checked) => {
            setVerified(checked);
            setErrors((prev) => ({ ...prev, verified: '' }));
          }}
          onChange={(next) => {
            setProfileLinks(next);
            setVerified(false);
            setErrors((prev) => ({ ...prev, profileLinks: '', verified: '' }));
          }} />
      </form>
    </ModalDialog>
  );
}

export function AccountProfilesModal(props: EditAccountProps & { onSaved: AccountSaved }) {
  const { client, account, onClose, onSaved } = props;
  const formId = useId();
  const [links, setLinks] = useState(account.profileLinks);
  const [verified, setVerified] = useState(false);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [linksChanged, setLinksChanged] = useState(false);
  const editor = useAccountWrite(props);
  const busy = editor.busy || editor.reading;
  const close = useDraftClose(verified || JSON.stringify(links) !== JSON.stringify(account.profileLinks), onClose);

  async function reload() {
    const latest = await editor.reload();
    if (!latest) return;
    // The endpoint replaces the whole list. Never silently remove links added by someone else.
    if (JSON.stringify(latest.profileLinks) !== JSON.stringify(account.profileLinks)) {
      setLinksChanged(true);
    }
    setVerified(false);
  }

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const problems = profileErrors(links, verified);
    setErrors(problems);
    if (Object.keys(problems).length) {
      focusFormError(event.currentTarget);
      return;
    }
    if (linksChanged) return;
    void editor.write(async (ifMatch) => {
      const response = await apiJson<Record<string, unknown>>(client, editor.path, {
        method: 'PATCH', ifMatch, body: { profileLinks: links },
      });
      onSaved(accountResult(response.data, account.accountId), authEtag(response.etag),
        'Đã cập nhật liên kết hồ sơ nguồn cho ' + account.username + '.');
    });
  }

  return (
    <ModalDialog title={'Hồ sơ nguồn · ' + account.username} size="lg" busy={busy} onClose={close}
      footer={<AuthFormFooter formId={formId} busy={busy} disabled={editor.blocked || linksChanged}
        submitLabel="Lưu liên kết hồ sơ" onClose={close} />}>
      <form id={formId} className={styles.formStack} noValidate onSubmit={submit}>
        {editor.error != null && (
          <AccountMutationErrorBanner error={editor.error} readError={editor.readError} reading={editor.reading}
            fallbackTitle="Không thể cập nhật hồ sơ nguồn" onReloadAccount={reload} />
        )}
        {linksChanged && (
          <NoticeBanner tone="warn" title="Liên kết hồ sơ đã thay đổi ở phiên khác.">
            <p>Kiểm tra bản nháp bên dưới trước khi chuyển sang danh sách vừa cập nhật.</p>
            <button type="button" className={kitStyles.rowTriggerBtn} onClick={() => {
              setLinks(account.profileLinks);
              setLinksChanged(false);
              setVerified(false);
              setErrors({});
            }}>Dùng danh sách mới nhất</button>
          </NoticeBanner>
        )}
        <AccountProfileFields client={client} value={links} disabled={busy} verified={verified}
          verifiedError={errors.verified} profileError={errors.profileLinks} onVerifiedChange={(value) => {
            setVerified(value);
            setErrors((prev) => ({ ...prev, verified: '' }));
          }} onChange={(next) => {
            setLinks(next);
            setVerified(false);
            setErrors({});
          }} />
      </form>
    </ModalDialog>
  );
}

export function ResetPasswordModal(props: EditAccountProps & { onSaved: (etag: string, message: string) => void }) {
  const { client, account, onClose, onSaved } = props;
  const formId = useId();
  const [newPassword, setNewPassword] = useState('');
  const [reason, setReason] = useState('');
  const [errors, setErrors] = useState<Record<string, string>>({});
  const editor = useAccountWrite(props);
  const busy = editor.busy || editor.reading;
  const close = useDraftClose(!!(newPassword || reason), onClose);

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const problems = { ...accountFormErrors({ newPassword, reason }, false) };
    setErrors(problems);
    if (Object.keys(problems).length) {
      focusFormError(event.currentTarget);
      return;
    }
    void editor.write(async (ifMatch) => {
      const response = await apiJson<void>(client, editor.path + '/mat-khau', {
        method: 'PUT', ifMatch, body: { newPassword, reason },
      });
      onSaved(authEtag(response.etag), 'Đã đặt lại mật khẩu cho ' + account.username + '.');
    });
  }

  return (
    <ModalDialog title={'Đặt lại mật khẩu · ' + account.username} busy={busy} onClose={close}
      footer={<AuthFormFooter formId={formId} busy={busy} disabled={editor.blocked}
        submitLabel="Đặt lại mật khẩu" onClose={close} />}>
      <form id={formId} className={styles.formStack} noValidate onSubmit={submit}>
        <NoticeBanner tone="warn"><span>Thao tác này sẽ thu hồi toàn bộ phiên đăng nhập cũ của tài khoản.</span></NoticeBanner>
        {editor.error != null && (
          <AccountMutationErrorBanner error={editor.error} readError={editor.readError} reading={editor.reading}
            fallbackTitle="Không thể đặt lại mật khẩu" onReloadAccount={() => void editor.reload()} />
        )}
        <NewPasswordField label="Mật khẩu mới" value={newPassword} disabled={busy} error={errors.password}
          onChange={(value) => { setNewPassword(value); setErrors((prev) => ({ ...prev, password: '' })); }} />
        <ReasonField label="Lý do đặt lại mật khẩu" value={reason} disabled={busy} error={errors.reason}
          onChange={(value) => { setReason(value); setErrors((prev) => ({ ...prev, reason: '' })); }} />
      </form>
    </ModalDialog>
  );
}

export function ToggleAccountStatusModal(props: EditAccountProps & { onSaved: AccountSaved }) {
  const { client, account, onClose, onSaved } = props;
  const formId = useId();
  const [nextActive] = useState(!account.active);
  const [reason, setReason] = useState('');
  const [reasonError, setReasonError] = useState('');
  const editor = useAccountWrite(props);
  const busy = editor.busy || editor.reading;
  const close = useDraftClose(!!reason, onClose);
  const done = account.active === nextActive;

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (done || (!nextActive && client.accountId() === account.accountId)) return;
    if (!reason.trim()) {
      setReasonError('Vui lòng nhập lý do thay đổi trạng thái tài khoản.');
      focusFormError(event.currentTarget);
      return;
    }
    void editor.write(async (ifMatch) => {
      const response = await apiJson<Record<string, unknown>>(client, editor.path + '/trang-thai', {
        method: 'PUT', ifMatch, body: { active: nextActive, reason: reason.trim() },
      });
      onSaved(accountResult(response.data, account.accountId), authEtag(response.etag),
        (nextActive ? 'Đã mở khóa tài khoản ' : 'Đã khóa tài khoản ') + account.username + '.');
    });
  }

  return (
    <ModalDialog title={(nextActive ? 'Mở khóa tài khoản · ' : 'Khóa tài khoản · ') + account.username}
      busy={busy} onClose={close}
      footer={<AuthFormFooter formId={formId} busy={busy} disabled={editor.blocked || done}
        submitLabel={nextActive ? 'Xác nhận mở khóa' : 'Xác nhận khóa'} danger={!nextActive} onClose={close} />}>
      <form id={formId} className={styles.formStack} noValidate onSubmit={submit}>
        <NoticeBanner tone={nextActive || done ? 'info' : 'warn'}>
          <span>{done ? 'Tài khoản đã ở trạng thái yêu cầu. Bạn có thể đóng hộp thoại.'
            : nextActive ? 'Mở khóa cho phép tài khoản đăng nhập lại vào hệ thống.'
              : 'Khóa tài khoản sẽ thu hồi ngay các phiên đăng nhập hiện tại và chặn đăng nhập mới.'}</span>
        </NoticeBanner>
        {editor.error != null && (
          <AccountMutationErrorBanner error={editor.error} readError={editor.readError} reading={editor.reading}
            fallbackTitle="Không thể thay đổi trạng thái" onReloadAccount={() => void editor.reload()} />
        )}
        <ReasonField label="Lý do thay đổi trạng thái" value={reason} disabled={busy || done} error={reasonError}
          onChange={(value) => { setReason(value); setReasonError(''); }} />
      </form>
    </ModalDialog>
  );
}
