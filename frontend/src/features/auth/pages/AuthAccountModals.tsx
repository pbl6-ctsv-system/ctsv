import { useId, useRef, useState, type FormEvent } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import type { AuthClient } from '../../../shared/types/api';
import { ModalDialog, NoticeBanner, kitStyles } from '../../../shared/ui/kit';
import { AUTH_API } from '../api/auth-api';
import { AccountProfileFields, type VerifiedProfileLink } from './AccountProfileFields';
import { accountFormErrors } from './account-model.mjs';
import {
  isEtagConflictError,
  normalizeAccountDetail,
  type AuthAccountDetail,
} from './authAdminModel';
import styles from './AuthAdminPage.module.css';

export function AccountMutationErrorBanner({
  error,
  fallbackTitle,
  onReloadAccount,
}: {
  error: unknown;
  fallbackTitle: string;
  onReloadAccount?: () => void;
}) {
  const isConflict = isEtagConflictError(error);
  return (
    <NoticeBanner
      tone="err"
      title={isConflict ? 'Xung đột phiên bản dữ liệu (412)' : fallbackTitle}
      action={
        isConflict && onReloadAccount ? (
          <button
            type="button"
            className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
            onClick={onReloadAccount}
          >
            Tải lại bản mới nhất
          </button>
        ) : undefined
      }
    >
      <span>{errorMessage(error)}</span>
    </NoticeBanner>
  );
}

export function CreateAccountModal({
  client,
  onClose,
  onCreated,
}: {
  client: AuthClient;
  onClose: () => void;
  onCreated: (account: AuthAccountDetail, etag: string) => void;
}) {
  const formId = useId();
  const usernameId = useId();
  const usernameErrorId = useId();
  const passwordId = useId();
  const passwordHelpId = useId();
  const passwordErrorId = useId();

  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [profileLinks, setProfileLinks] = useState<VerifiedProfileLink[]>([]);
  const [profilesVerified, setProfilesVerified] = useState(false);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [submitError, setSubmitError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  const inFlightRef = useRef(false);

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    if (inFlightRef.current) {
      return;
    }
    const payload = { username, password, profileLinks };
    const problems: Record<string, string> = Object.fromEntries(
      Object.entries(accountFormErrors(payload, true, false)),
    );
    if (profileLinks.length > 0 && !profilesVerified) {
      problems.verified = 'Vui lòng xác nhận đã đối chiếu đúng người và hồ sơ nguồn.';
    }
    setErrors(problems);
    if (Object.keys(problems).length > 0) {
      return;
    }

    inFlightRef.current = true;
    setSubmitError(null);
    setBusy(true);
    try {
      const response = await client.request(AUTH_API + '/tai-khoan', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(payload),
      });
      const data = await response.json();
      const etag = response.headers.get('ETag') ?? '';
      onCreated(normalizeAccountDetail(data), etag);
    } catch (err) {
      setSubmitError(err);
    } finally {
      inFlightRef.current = false;
      setBusy(false);
    }
  }

  return (
    <ModalDialog
      title="Tạo tài khoản đăng nhập"
      size="lg"
      busy={busy}
      onClose={onClose}
      footer={
        <>
          <button
            type="button"
            className={`${kitStyles.btn} ${kitStyles.btnSecondary}`}
            disabled={busy}
            onClick={onClose}
          >
            Hủy
          </button>
          <button
            type="submit"
            form={formId}
            className={`${kitStyles.btn} ${kitStyles.btnPrimary}`}
            disabled={busy}
          >
            {busy ? 'Đang tạo…' : 'Tạo tài khoản'}
          </button>
        </>
      }
    >
      <form id={formId} className={styles.formStack} noValidate onSubmit={handleSubmit}>
        {submitError != null && (
          <AccountMutationErrorBanner
            error={submitError}
            fallbackTitle="Không thể tạo tài khoản"
          />
        )}

        <div className={styles.field}>
          <label htmlFor={usernameId}>Tên đăng nhập</label>
          <input
            id={usernameId}
            type="text"
            required
            maxLength={128}
            autoComplete="off"
            disabled={busy}
            value={username}
            aria-invalid={Boolean(errors.username)}
            aria-describedby={errors.username ? usernameErrorId : undefined}
            placeholder="Ví dụ: nguyenvana"
            onChange={(e) => {
              setUsername(e.currentTarget.value);
              setErrors((prev) => ({ ...prev, username: '' }));
            }}
          />
          {errors.username && (
            <span id={usernameErrorId} role="alert" className={styles.fieldError}>
              {errors.username}
            </span>
          )}
        </div>

        <div className={styles.field}>
          <label htmlFor={passwordId}>Mật khẩu</label>
          <input
            id={passwordId}
            type="password"
            required
            autoComplete="new-password"
            disabled={busy}
            value={password}
            aria-invalid={Boolean(errors.password)}
            aria-describedby={
              errors.password ? `${passwordHelpId} ${passwordErrorId}` : passwordHelpId
            }
            onChange={(e) => {
              setPassword(e.currentTarget.value);
              setErrors((prev) => ({ ...prev, password: '' }));
            }}
          />
          <span id={passwordHelpId} className={styles.fieldHint}>
            Từ 1 đến 1.024 ký tự Unicode, có ít nhất một ký tự khác khoảng trắng.
          </span>
          {errors.password && (
            <span id={passwordErrorId} role="alert" className={styles.fieldError}>
              {errors.password}
            </span>
          )}
        </div>

        <AccountProfileFields
          client={client}
          value={profileLinks}
          disabled={busy}
          verified={profilesVerified}
          verifiedError={errors.verified}
          onVerifiedChange={(checked) => {
            setProfilesVerified(checked);
            setErrors((prev) => ({ ...prev, verified: '' }));
          }}
          onChange={(next) => {
            setProfileLinks(next);
            setProfilesVerified(false);
            setErrors((prev) => ({ ...prev, profileLinks: '', verified: '' }));
          }}
        />
        {errors.profileLinks && (
          <span role="alert" className={styles.fieldError}>
            {errors.profileLinks}
          </span>
        )}
      </form>
    </ModalDialog>
  );
}

export function AccountProfilesModal({
  client,
  account,
  etag,
  onReloadAccount,
  onClose,
  onSaved,
}: {
  client: AuthClient;
  account: AuthAccountDetail;
  etag: string;
  onReloadAccount: () => void;
  onClose: () => void;
  onSaved: (updated: AuthAccountDetail, nextEtag: string, message: string) => void;
}) {
  const formId = useId();
  const [profileLinks, setProfileLinks] = useState<VerifiedProfileLink[]>(account.profileLinks);
  const [profilesVerified, setProfilesVerified] = useState(false);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [submitError, setSubmitError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  const inFlightRef = useRef(false);

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    if (inFlightRef.current) {
      return;
    }
    const payload = { profileLinks };
    const problems: Record<string, string> = Object.fromEntries(
      Object.entries(accountFormErrors(payload, false, true)),
    );
    if (profileLinks.length > 0 && !profilesVerified) {
      problems.verified = 'Vui lòng xác nhận đã đối chiếu đúng người và hồ sơ nguồn.';
    }
    setErrors(problems);
    if (Object.keys(problems).length > 0) {
      return;
    }

    inFlightRef.current = true;
    setSubmitError(null);
    setBusy(true);
    try {
      const response = await client.request(`${AUTH_API}/tai-khoan/${account.accountId}`, {
        method: 'PATCH',
        headers: {
          'Content-Type': 'application/json',
          'If-Match': etag,
        },
        body: JSON.stringify(payload),
      });
      const data = await response.json();
      const nextEtag = response.headers.get('ETag') ?? '';
      onSaved(
        normalizeAccountDetail(data),
        nextEtag,
        `Đã cập nhật liên kết hồ sơ nguồn cho ${account.username}.`,
      );
    } catch (err) {
      setSubmitError(err);
    } finally {
      inFlightRef.current = false;
      setBusy(false);
    }
  }

  return (
    <ModalDialog
      title={`Hồ sơ nguồn · ${account.username}`}
      size="lg"
      busy={busy}
      onClose={onClose}
      footer={
        <>
          <button
            type="button"
            className={`${kitStyles.btn} ${kitStyles.btnSecondary}`}
            disabled={busy}
            onClick={onClose}
          >
            Hủy
          </button>
          <button
            type="submit"
            form={formId}
            className={`${kitStyles.btn} ${kitStyles.btnPrimary}`}
            disabled={busy || !etag}
          >
            {busy ? 'Đang lưu…' : 'Lưu liên kết hồ sơ'}
          </button>
        </>
      }
    >
      <form id={formId} className={styles.formStack} noValidate onSubmit={handleSubmit}>
        {submitError != null && (
          <AccountMutationErrorBanner
            error={submitError}
            fallbackTitle="Cập nhật hồ sơ nguồn thất bại"
            onReloadAccount={() => {
              onReloadAccount();
              onClose();
            }}
          />
        )}

        <AccountProfileFields
          client={client}
          value={profileLinks}
          disabled={busy}
          verified={profilesVerified}
          verifiedError={errors.verified}
          onVerifiedChange={(checked) => {
            setProfilesVerified(checked);
            setErrors((prev) => ({ ...prev, verified: '' }));
          }}
          onChange={(next) => {
            setProfileLinks(next);
            setProfilesVerified(false);
            setErrors({});
          }}
        />
        {errors.profileLinks && (
          <span role="alert" className={styles.fieldError}>
            {errors.profileLinks}
          </span>
        )}
      </form>
    </ModalDialog>
  );
}

export function ResetPasswordModal({
  client,
  account,
  etag,
  onReloadAccount,
  onClose,
  onSaved,
}: {
  client: AuthClient;
  account: AuthAccountDetail;
  etag: string;
  onReloadAccount: () => void;
  onClose: () => void;
  onSaved: (nextEtag: string, message: string) => void;
}) {
  const formId = useId();
  const passwordId = useId();
  const passwordHelpId = useId();
  const passwordErrorId = useId();
  const reasonId = useId();
  const reasonErrorId = useId();
  const [newPassword, setNewPassword] = useState('');
  const [reason, setReason] = useState('');
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [submitError, setSubmitError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  const inFlightRef = useRef(false);

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    if (inFlightRef.current) {
      return;
    }
    const payload = { newPassword, reason };
    const problems: Record<string, string> = Object.fromEntries(
      Object.entries(accountFormErrors(payload, false, false)),
    );
    setErrors(problems);
    if (Object.keys(problems).length > 0) {
      return;
    }

    inFlightRef.current = true;
    setSubmitError(null);
    setBusy(true);
    try {
      const response = await client.request(`${AUTH_API}/tai-khoan/${account.accountId}/mat-khau`, {
        method: 'PUT',
        headers: {
          'Content-Type': 'application/json',
          'If-Match': etag,
        },
        body: JSON.stringify(payload),
      });
      const nextEtag = response.headers.get('ETag') ?? '';
      onSaved(nextEtag, `Đã đặt lại mật khẩu cho ${account.username}.`);
    } catch (err) {
      setSubmitError(err);
    } finally {
      inFlightRef.current = false;
      setBusy(false);
    }
  }

  return (
    <ModalDialog
      title={`Đặt lại mật khẩu · ${account.username}`}
      busy={busy}
      onClose={onClose}
      footer={
        <>
          <button
            type="button"
            className={`${kitStyles.btn} ${kitStyles.btnSecondary}`}
            disabled={busy}
            onClick={onClose}
          >
            Hủy
          </button>
          <button
            type="submit"
            form={formId}
            className={`${kitStyles.btn} ${kitStyles.btnPrimary}`}
            disabled={busy || !etag}
          >
            {busy ? 'Đang lưu…' : 'Đặt lại mật khẩu'}
          </button>
        </>
      }
    >
      <form id={formId} className={styles.formStack} noValidate onSubmit={handleSubmit}>
        <NoticeBanner tone="warn">
          <span>Thao tác này sẽ thu hồi toàn bộ phiên đăng nhập cũ của tài khoản.</span>
        </NoticeBanner>

        {submitError != null && (
          <AccountMutationErrorBanner
            error={submitError}
            fallbackTitle="Đặt lại mật khẩu thất bại"
            onReloadAccount={() => {
              onReloadAccount();
              onClose();
            }}
          />
        )}

        <div className={styles.field}>
          <label htmlFor={passwordId}>Mật khẩu mới</label>
          <input
            id={passwordId}
            type="password"
            required
            autoComplete="new-password"
            disabled={busy}
            value={newPassword}
            aria-invalid={Boolean(errors.password)}
            aria-describedby={
              errors.password ? `${passwordHelpId} ${passwordErrorId}` : passwordHelpId
            }
            onChange={(e) => {
              setNewPassword(e.currentTarget.value);
              setErrors((prev) => ({ ...prev, password: '' }));
            }}
          />
          <span id={passwordHelpId} className={styles.fieldHint}>
            Từ 1 đến 1.024 ký tự Unicode, có ít nhất một ký tự khác khoảng trắng.
          </span>
          {errors.password && (
            <span id={passwordErrorId} role="alert" className={styles.fieldError}>
              {errors.password}
            </span>
          )}
        </div>

        <div className={styles.field}>
          <label htmlFor={reasonId}>Lý do đặt lại mật khẩu</label>
          <textarea
            id={reasonId}
            required
            maxLength={4000}
            disabled={busy}
            value={reason}
            aria-invalid={Boolean(errors.reason)}
            aria-describedby={errors.reason ? reasonErrorId : undefined}
            placeholder="Nhập lý do nghiệp vụ…"
            onChange={(e) => {
              setReason(e.currentTarget.value);
              setErrors((prev) => ({ ...prev, reason: '' }));
            }}
          />
          {errors.reason && (
            <span id={reasonErrorId} role="alert" className={styles.fieldError}>
              {errors.reason}
            </span>
          )}
        </div>
      </form>
    </ModalDialog>
  );
}

export function ToggleAccountStatusModal({
  client,
  account,
  etag,
  onReloadAccount,
  onClose,
  onSaved,
}: {
  client: AuthClient;
  account: AuthAccountDetail;
  etag: string;
  onReloadAccount: () => void;
  onClose: () => void;
  onSaved: (updated: AuthAccountDetail, nextEtag: string, message: string) => void;
}) {
  const formId = useId();
  const reasonId = useId();
  const reasonErrorId = useId();
  const [reason, setReason] = useState('');
  const [reasonError, setReasonError] = useState('');
  const [submitError, setSubmitError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  const inFlightRef = useRef(false);
  const nextActive = !account.active;

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    if (inFlightRef.current) {
      return;
    }
    if (!reason.trim()) {
      setReasonError('Vui lòng nhập lý do thay đổi trạng thái tài khoản.');
      return;
    }

    inFlightRef.current = true;
    setReasonError('');
    setSubmitError(null);
    setBusy(true);
    try {
      const response = await client.request(
        `${AUTH_API}/tai-khoan/${account.accountId}/trang-thai`,
        {
          method: 'PUT',
          headers: {
            'Content-Type': 'application/json',
            'If-Match': etag,
          },
          body: JSON.stringify({ active: nextActive, reason: reason.trim() }),
        },
      );
      const data = await response.json();
      const nextEtag = response.headers.get('ETag') ?? '';
      onSaved(
        normalizeAccountDetail(data),
        nextEtag,
        nextActive
          ? `Đã mở khóa tài khoản ${account.username}.`
          : `Đã khóa tài khoản ${account.username}.`,
      );
    } catch (err) {
      setSubmitError(err);
    } finally {
      inFlightRef.current = false;
      setBusy(false);
    }
  }

  return (
    <ModalDialog
      title={
        nextActive
          ? `Mở khóa tài khoản · ${account.username}`
          : `Khóa tài khoản · ${account.username}`
      }
      busy={busy}
      onClose={onClose}
      footer={
        <>
          <button
            type="button"
            className={`${kitStyles.btn} ${kitStyles.btnSecondary}`}
            disabled={busy}
            onClick={onClose}
          >
            Hủy
          </button>
          <button
            type="submit"
            form={formId}
            className={`${kitStyles.btn} ${nextActive ? kitStyles.btnPrimary : kitStyles.btnDanger}`}
            disabled={busy || !etag}
          >
            {busy ? 'Đang xử lý…' : nextActive ? 'Xác nhận mở khóa' : 'Xác nhận khóa'}
          </button>
        </>
      }
    >
      <form id={formId} className={styles.formStack} noValidate onSubmit={handleSubmit}>
        <NoticeBanner tone={nextActive ? 'info' : 'warn'}>
          <span>
            {nextActive
              ? 'Mở khóa cho phép tài khoản đăng nhập lại vào hệ thống.'
              : 'Khóa tài khoản sẽ thu hồi ngay các phiên đăng nhập hiện tại và chặn đăng nhập mới.'}
          </span>
        </NoticeBanner>

        {submitError != null && (
          <AccountMutationErrorBanner
            error={submitError}
            fallbackTitle="Thay đổi trạng thái thất bại"
            onReloadAccount={() => {
              onReloadAccount();
              onClose();
            }}
          />
        )}

        <div className={styles.field}>
          <label htmlFor={reasonId}>Lý do thay đổi trạng thái</label>
          <textarea
            id={reasonId}
            required
            maxLength={4000}
            disabled={busy}
            value={reason}
            aria-invalid={Boolean(reasonError)}
            aria-describedby={reasonError ? reasonErrorId : undefined}
            placeholder="Nhập lý do nghiệp vụ…"
            onChange={(e) => {
              setReason(e.currentTarget.value);
              if (reasonError) {
                setReasonError('');
              }
            }}
          />
          {reasonError && (
            <span id={reasonErrorId} role="alert" className={styles.fieldError}>
              {reasonError}
            </span>
          )}
        </div>
      </form>
    </ModalDialog>
  );
}
