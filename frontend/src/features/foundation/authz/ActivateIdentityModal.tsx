import { useEffect, useId, useRef, useState } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import type { AuthClient } from '../../../shared/types/api';
import { StatusTag, kitStyles } from '../../../shared/ui/kit';
import { createIdentity, listUnboundProfiles } from './authzAdminApi';
import { AdminDialog, InlineBanner, ReasonField, StatePanel } from './AuthzAdminComponents';
import {
  createIdempotencyKey,
  extractConflictDetail,
  extractFieldErrorMap,
  formatUnboundProfileOption,
  validateIdentityFields,
  validateReason,
} from './authzAdminModel';
import type {
  CreateIdentityPayload,
  IdentityDetailResponse,
  ProfileAttachmentPayload,
  UnactivatedAccountResponse,
  UnboundProfileResponse,
} from './authzAdminTypes';
import styles from './AuthzAdmin.module.css';

export function ActivateIdentityModal({
  client,
  account,
  onClose,
  onCreated,
}: {
  client: AuthClient;
  account: UnactivatedAccountResponse;
  onClose: () => void;
  onCreated: (created: IdentityDetailResponse) => void;
}) {
  const formId = useId();
  const fullNameId = useId();
  const fullNameErrorId = useId();
  const emailId = useId();
  const emailErrorId = useId();
  const staffSelectId = useId();
  const studentSelectId = useId();

  const [fullName, setFullName] = useState('');
  const [email, setEmail] = useState('');
  const [selectedStaffId, setSelectedStaffId] = useState('');
  const [selectedStudentId, setSelectedStudentId] = useState('');
  const [reason, setReason] = useState('');

  const hasStaffLink = account.verifiedProfileLinks.some((l) => l.profileType === 'staff');
  const hasStudentLink = account.verifiedProfileLinks.some((l) => l.profileType === 'student');
  const [staffOptions, setStaffOptions] = useState<UnboundProfileResponse[]>([]);
  const [studentOptions, setStudentOptions] = useState<UnboundProfileResponse[]>([]);
  const [profilesLoading, setProfilesLoading] = useState(hasStaffLink || hasStudentLink);
  const [profilesError, setProfilesError] = useState<unknown>(null);
  const [profilesReloadTick, setProfilesReloadTick] = useState(0);

  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [submitError, setSubmitError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  const inFlightRef = useRef(false);
  const intentRef = useRef<{ fingerprint: string; key: string } | null>(null);

  const profilesUnavailable = profilesLoading || Boolean(profilesError);

  useEffect(() => {
    if (!hasStaffLink && !hasStudentLink) {
      return;
    }
    const controller = new AbortController();
    setProfilesLoading(true);
    setProfilesError(null);
    const load = async (profileType: 'staff' | 'student') => {
      const result = await listUnboundProfiles(
        client, { accountId: account.accountId, profileType, page: 0, size: 50 }, controller.signal,
      );
      return result.items;
    };
    Promise.all([hasStaffLink ? load('staff') : [], hasStudentLink ? load('student') : []])
      .then(([staff, students]) => {
        if (controller.signal.aborted) {
          return;
        }
        setStaffOptions(staff);
        setStudentOptions(students);
        const onlyStaff = staff.length === 1 ? staff[0] : null;
        const onlyStudent = students.length === 1 ? students[0] : null;
        setSelectedStaffId(onlyStaff?.profileId ?? '');
        setSelectedStudentId(onlyStudent?.profileId ?? '');
        setFullName((current) => current || onlyStaff?.fullName || onlyStudent?.fullName || '');
      })
      .catch((err) => {
        if (!controller.signal.aborted) {
          setProfilesError(err);
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setProfilesLoading(false);
        }
      });
    return () => controller.abort();
  }, [client, account.accountId, hasStaffLink, hasStudentLink, profilesReloadTick]);

  async function handleSubmit(event: React.FormEvent) {
    event.preventDefault();
    if (inFlightRef.current || profilesUnavailable) {
      return;
    }
    const nextErrors: Record<string, string> = {
      ...validateIdentityFields({ fullName, email }),
    };
    const reasonErr = validateReason(reason);
    if (reasonErr) {
      nextErrors.reason = reasonErr;
    }
    setFieldErrors(nextErrors);
    if (Object.keys(nextErrors).length > 0) {
      return;
    }

    const profiles: ProfileAttachmentPayload[] = [];
    if (selectedStaffId) {
      profiles.push({ profileType: 'staff', profileId: selectedStaffId });
    }
    if (selectedStudentId) {
      profiles.push({ profileType: 'student', profileId: selectedStudentId });
    }
    const payload: CreateIdentityPayload = {
      accountId: account.accountId,
      fullName: fullName.trim(),
      email: email.trim(),
      profiles,
      reason: reason.trim(),
    };
    const fingerprint = JSON.stringify(payload);
    if (intentRef.current?.fingerprint !== fingerprint) {
      intentRef.current = { fingerprint, key: createIdempotencyKey() };
    }

    inFlightRef.current = true;
    setSubmitError(null);
    setBusy(true);
    try {
      const res = await createIdentity(client, payload, intentRef.current.key);
      onCreated(res.data);
    } catch (err) {
      setSubmitError(err);
      const serverFields = extractFieldErrorMap(err);
      if (Object.keys(serverFields).length > 0) {
        setFieldErrors((prev) => ({ ...prev, ...serverFields }));
      }
    } finally {
      inFlightRef.current = false;
      setBusy(false);
    }
  }

  return (
    <AdminDialog
      title={`Kích hoạt tài khoản CTSV · ${account.username}`}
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
            Quay lại
          </button>
          <button
            type="submit"
            form={formId}
            className={`${kitStyles.btn} ${kitStyles.btnPrimary}`}
            disabled={busy || profilesUnavailable}
          >
            {busy ? 'Đang kích hoạt…' : 'Xác nhận kích hoạt'}
          </button>
        </>
      }
    >
      <form id={formId} className={styles.modalStack} noValidate onSubmit={handleSubmit}>
        <div className={styles.inlineSummaryRow}>
          <StatusTag tone="info" label="Tài khoản đăng nhập" />
          <strong className={styles.cellPrimary}>{account.username}</strong>
          <details className={styles.fieldHint}>
            <summary>Mã tài khoản</summary>
            <span className={styles.mono} translate="no">{account.accountId}</span>
          </details>
        </div>

        <span className={styles.fieldHint}>Kích hoạt tạo hồ sơ CTSV. Bạn có thể cấp vai trò sau khi hoàn tất.</span>
        {submitError != null && (
          <InlineBanner tone="danger" title="Kích hoạt tài khoản thất bại">
            <span>{extractConflictDetail(submitError) || errorMessage(submitError)}</span>
          </InlineBanner>
        )}

        <div className={styles.formGrid}>
          <div className={styles.filterField}>
            <label htmlFor={fullNameId}>Họ và tên</label>
            <input
              id={fullNameId}
              type="text"
              value={fullName}
              disabled={busy}
              aria-invalid={Boolean(fieldErrors.fullName)}
              aria-describedby={fieldErrors.fullName ? fullNameErrorId : undefined}
              placeholder="Nhập họ tên đầy đủ…"
              onChange={(e) => {
                setFullName(e.currentTarget.value);
                setFieldErrors((prev) => ({ ...prev, fullName: '' }));
              }}
            />
            {fieldErrors.fullName && (
              <span id={fullNameErrorId} role="alert" className={styles.fieldError}>
                {fieldErrors.fullName}
              </span>
            )}
          </div>

          <div className={styles.filterField}>
            <label htmlFor={emailId}>Địa chỉ email</label>
            <input
              id={emailId}
              type="email"
              value={email}
              disabled={busy}
              aria-invalid={Boolean(fieldErrors.email)}
              aria-describedby={fieldErrors.email ? emailErrorId : undefined}
              placeholder="vi.du@dut.udn.vn"
              onChange={(e) => {
                setEmail(e.currentTarget.value);
                setFieldErrors((prev) => ({ ...prev, email: '' }));
              }}
            />
            {fieldErrors.email && (
              <span id={emailErrorId} role="alert" className={styles.fieldError}>
                {fieldErrors.email}
              </span>
            )}
          </div>
        </div>

        {(hasStaffLink || hasStudentLink) && (
          <section className={styles.modalSection} aria-label="Gắn hồ sơ nguồn đã xác minh">
            <div className={styles.modalSectionHead}>
              <h3 className={styles.modalSectionTitle}>Gắn hồ sơ nguồn đã xác minh</h3>
              <span className={styles.modalSectionMeta}>Tùy chọn · gắn lần đầu</span>
            </div>
            {profilesLoading || profilesError ? (
              <StatePanel
                loading={profilesLoading}
                error={profilesError}
                onRetry={() => setProfilesReloadTick((t) => t + 1)}
              />
            ) : (
              <div className={styles.formGrid}>
                {hasStaffLink && (
                  <div className={styles.filterField}>
                    <label htmlFor={staffSelectId}>Hồ sơ cán bộ</label>
                    <select
                      id={staffSelectId}
                      value={selectedStaffId}
                      disabled={busy}
                      onChange={(e) => setSelectedStaffId(e.currentTarget.value)}
                    >
                      <option value="">Không gắn hồ sơ cán bộ</option>
                      {staffOptions.map((opt) => (
                        <option key={opt.profileId} value={opt.profileId}>
                          {formatUnboundProfileOption(opt)}
                        </option>
                      ))}
                    </select>
                  </div>
                )}
                {hasStudentLink && (
                  <div className={styles.filterField}>
                    <label htmlFor={studentSelectId}>Hồ sơ sinh viên</label>
                    <select
                      id={studentSelectId}
                      value={selectedStudentId}
                      disabled={busy}
                      onChange={(e) => setSelectedStudentId(e.currentTarget.value)}
                    >
                      <option value="">Không gắn hồ sơ sinh viên</option>
                      {studentOptions.map((opt) => (
                        <option key={opt.profileId} value={opt.profileId}>
                          {formatUnboundProfileOption(opt)}
                        </option>
                      ))}
                    </select>
                  </div>
                )}
              </div>
            )}
            {fieldErrors.profiles && (
              <span role="alert" className={styles.fieldError}>
                {fieldErrors.profiles}
              </span>
            )}
          </section>
        )}

        <div className={styles.modalSection}>
          <ReasonField
            label="Lý do kích hoạt"
            value={reason}
            disabled={busy}
            error={fieldErrors.reason}
            placeholder="Ví dụ: Kích hoạt tài khoản CTSV cho chuyên viên mới tiếp nhận công tác…"
            onChange={(nextValue) => {
              setReason(nextValue);
              setFieldErrors((prev) => ({ ...prev, reason: '' }));
            }}
          />
        </div>
      </form>
    </AdminDialog>
  );
}
