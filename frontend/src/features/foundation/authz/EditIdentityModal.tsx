import { useEffect, useId, useRef, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { errorMessage } from '../../../shared/api/error-message';
import type { AuthClient } from '../../../shared/types/api';
import { StatusTag, kitStyles } from '../../../shared/ui/kit';
import { getIdentity, listUnboundProfiles, updateIdentity } from './authzAdminApi';
import { AdminDialog, InlineBanner, ReasonField, StatePanel } from './AuthzAdminComponents';
import {
  buildUpdateIdentityPayload,
  extractConflictDetail,
  extractFieldErrorMap,
  formatUnboundProfileOption,
  validateIdentityFields,
  validateReason,
} from './authzAdminModel';
import type { IdentityDetailResponse, UnboundProfileResponse } from './authzAdminTypes';
import styles from './AuthzAdmin.module.css';

function dedupeProfiles(lists: UnboundProfileResponse[][]): UnboundProfileResponse[] {
  const seen = new Map<string, UnboundProfileResponse>();
  for (const list of lists) {
    for (const item of list) {
      if (!seen.has(item.profileId)) {
        seen.set(item.profileId, item);
      }
    }
  }
  return Array.from(seen.values());
}

export function EditIdentityModal({
  client,
  userId,
  allowStatusChange = true,
  onClose,
  onUpdated,
}: {
  client: AuthClient;
  userId: string;
  allowStatusChange?: boolean;
  onClose: () => void;
  onUpdated: (updated: IdentityDetailResponse) => void;
}) {
  const formId = useId();
  const fullNameId = useId();
  const fullNameErrorId = useId();
  const emailId = useId();
  const emailErrorId = useId();
  const staffSelectId = useId();
  const studentSelectId = useId();

  const [detail, setDetail] = useState<IdentityDetailResponse | null>(null);
  const [etag, setEtag] = useState('');
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<unknown>(null);
  const [detailReloadTick, setDetailReloadTick] = useState(0);

  const [fullName, setFullName] = useState('');
  const [email, setEmail] = useState('');
  const [active, setActive] = useState(true);
  const [attachStaffId, setAttachStaffId] = useState('');
  const [attachStudentId, setAttachStudentId] = useState('');
  const [reason, setReason] = useState('');

  const [staffOptions, setStaffOptions] = useState<UnboundProfileResponse[]>([]);
  const [studentOptions, setStudentOptions] = useState<UnboundProfileResponse[]>([]);
  const [profilesLoading, setProfilesLoading] = useState(false);
  const [profilesError, setProfilesError] = useState<unknown>(null);
  const [profilesReloadTick, setProfilesReloadTick] = useState(0);

  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [submitError, setSubmitError] = useState<unknown>(null);
  const [noChangeNote, setNoChangeNote] = useState('');
  const [busy, setBusy] = useState(false);
  const inFlightRef = useRef(false);
  const lastLoadedRef = useRef<{ userId: string; etag: string }>({ userId: '', etag: '' });

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setLoadError(null);
    setSubmitError(null);
    setNoChangeNote('');
    getIdentity(client, userId, controller.signal)
      .then((res) => {
        if (!controller.signal.aborted) {
          setDetail(res.data);
          setEtag(res.etag);
          // Preserve the draft after a business conflict when the identity did not change.
          const changed = lastLoadedRef.current.userId !== userId || lastLoadedRef.current.etag !== res.etag;
          lastLoadedRef.current = { userId, etag: res.etag };
          if (changed) {
            setFullName(res.data.fullName ?? '');
            setEmail(res.data.email ?? '');
            setActive(res.data.active);
          }
          setAttachStaffId('');
          setAttachStudentId('');
        }
      })
      .catch((err) => {
        if (!controller.signal.aborted) {
          setLoadError(err);
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setLoading(false);
        }
      });
    return () => controller.abort();
  }, [client, userId, detailReloadTick]);

  const accountIdsKey = detail?.accountIds.join(',') ?? '';
  const needsStaffLookup = Boolean(detail && detail.staffId === null && detail.accountIds.length > 0);
  const needsStudentLookup = Boolean(
    detail && detail.studentId === null && detail.accountIds.length > 0,
  );

  // Query ALL verified accountIds for unbound profiles (first-time attach only)
  useEffect(() => {
    if (!detail || (!needsStaffLookup && !needsStudentLookup)) {
      setStaffOptions([]);
      setStudentOptions([]);
      setProfilesLoading(false);
      setProfilesError(null);
      return;
    }
    const controller = new AbortController();
    setProfilesLoading(true);
    setProfilesError(null);
    const accountIds = detail.accountIds;
    const staffPromise = needsStaffLookup
      ? Promise.all(
          accountIds.map((accountId) =>
            listUnboundProfiles(
              client,
              { accountId, profileType: 'staff', page: 0, size: 50 },
              controller.signal,
            ).then((r) => r.items),
          ),
        ).then(dedupeProfiles)
      : Promise.resolve<UnboundProfileResponse[]>([]);

    const studentPromise = needsStudentLookup
      ? Promise.all(
          accountIds.map((accountId) =>
            listUnboundProfiles(
              client,
              { accountId, profileType: 'student', page: 0, size: 50 },
              controller.signal,
            ).then((r) => r.items),
          ),
        ).then(dedupeProfiles)
      : Promise.resolve<UnboundProfileResponse[]>([]);

    Promise.all([staffPromise, studentPromise])
      .then(([staffList, studentList]) => {
        if (!controller.signal.aborted) {
          setStaffOptions(staffList);
          setStudentOptions(studentList);
        }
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
  }, [client, accountIdsKey, needsStaffLookup, needsStudentLookup, profilesReloadTick]);

  async function handleSubmit(event: React.FormEvent) {
    event.preventDefault();
    if (inFlightRef.current || !detail || reloadRequired) {
      return;
    }
    const nextErrors: Record<string, string> = {
      ...validateIdentityFields({
        fullName,
        email,
        allowEmptyFullName: detail.fullName === null,
        allowEmptyEmail: true,
      }),
    };
    const reasonErr = validateReason(reason);
    if (reasonErr) {
      nextErrors.reason = reasonErr;
    }
    setFieldErrors(nextErrors);
    if (Object.keys(nextErrors).length > 0) {
      return;
    }

    const payload = buildUpdateIdentityPayload({
      detail,
      fullName,
      email,
      active,
      attachStaffId,
      attachStudentId,
      reason,
    });
    if (!payload) {
      setNoChangeNote('Chưa có thay đổi nào so với dữ liệu hiện tại.');
      return;
    }

    inFlightRef.current = true;
    setNoChangeNote('');
    setSubmitError(null);
    setBusy(true);
    try {
      const res = await updateIdentity(client, detail.userId, etag, payload);
      onUpdated(res.data);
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

  const isEtagConflict =
    submitError instanceof ApiError &&
    (submitError.status === 412 || submitError.code === 'ETAG_MISMATCH');
  const reloadRequired = isEtagConflict || (submitError instanceof ApiError && submitError.status === 409);
  const canRenderStaffSelect = Boolean(detail && detail.staffId === null && staffOptions.length > 0);
  const canRenderStudentSelect = Boolean(
    detail && detail.studentId === null && studentOptions.length > 0,
  );

  return (
    <AdminDialog
      title={detail ? `Cập nhật hồ sơ CTSV · #${detail.userId}` : 'Cập nhật hồ sơ CTSV'}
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
            disabled={busy || loading || !detail || reloadRequired}
          >
            {busy ? 'Đang lưu…' : 'Lưu thay đổi'}
          </button>
        </>
      }
    >
      {loading || loadError || !detail ? (
        <StatePanel
          loading={loading}
          error={loadError}
          onRetry={() => setDetailReloadTick((t) => t + 1)}
        />
      ) : (
        <form id={formId} className={styles.modalStack} noValidate onSubmit={handleSubmit}>
          {noChangeNote && <InlineBanner tone="info" title={noChangeNote} />}

          {submitError != null && (
            <InlineBanner
              tone="danger"
              title={isEtagConflict ? 'Xung đột phiên bản dữ liệu (412)' : 'Cập nhật thất bại'}
              action={
                reloadRequired ? (
                  <button
                    type="button"
                    className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                    onClick={() => setDetailReloadTick((t) => t + 1)}
                  >
                    Tải lại bản mới nhất
                  </button>
                ) : undefined
              }
            >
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
              <label htmlFor={emailId}>Địa chỉ email (để trống để xóa)</label>
              <input
                id={emailId}
                type="email"
                value={email}
                disabled={busy}
                aria-invalid={Boolean(fieldErrors.email)}
                aria-describedby={fieldErrors.email ? emailErrorId : undefined}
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

          {detail.accountIds.length > 1 && <InlineBanner tone="warning"
            title={`Thay đổi danh tính áp dụng cho cả ${detail.accountIds.length} tài khoản liên kết.`} />}
          {allowStatusChange && <div className={styles.filterField}>
            <label className={styles.inlineCheck}>
              <input
                type="checkbox"
                checked={active}
                disabled={busy}
                onChange={(e) => setActive(e.currentTarget.checked)}
              />
              Cho phép truy cập cổng CTSV
            </label>
            <span className={styles.fieldHint}>
              Bỏ chọn để tạm ngừng truy cập cổng CTSV; lịch sử phân quyền vẫn được giữ nguyên.
            </span>
          </div>}

          <section className={styles.modalSection} aria-label="Hồ sơ cán bộ và sinh viên">
            <div className={styles.modalSectionHead}>
              <h3 className={styles.modalSectionTitle}>Hồ sơ nguồn gắn kèm</h3>
              <span className={styles.modalSectionMeta}>Chỉ gắn lần đầu · không hỗ trợ gỡ</span>
            </div>
            {profilesLoading || profilesError ? (
              <StatePanel
                loading={profilesLoading}
                error={profilesError}
                onRetry={() => setProfilesReloadTick((t) => t + 1)}
              />
            ) : (
              <div className={styles.formGrid}>
                <div className={styles.filterField}>
                  {canRenderStaffSelect ? (
                    <label htmlFor={staffSelectId}>Hồ sơ cán bộ</label>
                  ) : (
                    <span className={styles.fieldLabel}>Hồ sơ cán bộ</span>
                  )}
                  {detail.staffId ? (
                    <div className={styles.profileStatusRow}>
                      <StatusTag tone="info" label={`Đã gắn Cán bộ #${detail.staffId}`} />
                    </div>
                  ) : canRenderStaffSelect ? (
                    <select
                      id={staffSelectId}
                      value={attachStaffId}
                      disabled={busy}
                      onChange={(e) => setAttachStaffId(e.currentTarget.value)}
                    >
                      <option value="">Chưa gắn hồ sơ cán bộ</option>
                      {staffOptions.map((opt) => (
                        <option key={opt.profileId} value={opt.profileId}>
                          {formatUnboundProfileOption(opt)}
                        </option>
                      ))}
                    </select>
                  ) : (
                    <span className={styles.fieldHint}>
                      Chưa có hồ sơ cán bộ khớp liên kết xác minh.
                    </span>
                  )}
                </div>

                <div className={styles.filterField}>
                  {canRenderStudentSelect ? (
                    <label htmlFor={studentSelectId}>Hồ sơ sinh viên</label>
                  ) : (
                    <span className={styles.fieldLabel}>Hồ sơ sinh viên</span>
                  )}
                  {detail.studentId ? (
                    <div className={styles.profileStatusRow}>
                      <StatusTag tone="muted" label={`Đã gắn Sinh viên #${detail.studentId}`} />
                    </div>
                  ) : canRenderStudentSelect ? (
                    <select
                      id={studentSelectId}
                      value={attachStudentId}
                      disabled={busy}
                      onChange={(e) => setAttachStudentId(e.currentTarget.value)}
                    >
                      <option value="">Chưa gắn hồ sơ sinh viên</option>
                      {studentOptions.map((opt) => (
                        <option key={opt.profileId} value={opt.profileId}>
                          {formatUnboundProfileOption(opt)}
                        </option>
                      ))}
                    </select>
                  ) : (
                    <span className={styles.fieldHint}>
                      Chưa có hồ sơ sinh viên khớp liên kết xác minh.
                    </span>
                  )}
                </div>
              </div>
            )}
          </section>

          <div className={styles.modalSection}>
            <ReasonField
              label="Lý do cập nhật"
              value={reason}
              disabled={busy}
              error={fieldErrors.reason}
              placeholder="Ví dụ: Điều chỉnh email chuẩn hóa theo quyết định nhân sự…"
              onChange={(nextValue) => {
                setReason(nextValue);
                setFieldErrors((prev) => ({ ...prev, reason: '' }));
              }}
            />
          </div>
        </form>
      )}
    </AdminDialog>
  );
}
