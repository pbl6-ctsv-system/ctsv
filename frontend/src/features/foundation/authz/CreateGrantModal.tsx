import { useEffect, useId, useMemo, useRef, useState } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import type { AuthClient } from '../../../shared/types/api';
import { StatusTag, kitStyles } from '../../../shared/ui/kit';
import { createGrant, getRoleTemplate, listGrants } from './authzAdminApi';
import {
  AdminDialog,
  InlineBanner,
  ReasonField,
  StatePanel,
  UserPicker,
} from './AuthzAdminComponents';
import {
  buildCreateGrantDeniedCodes,
  createIdempotencyKey,
  extractConflictDetail,
  extractFieldErrorMap,
  filterRoleModuleOptions,
  moduleLabel,
  permissionDisplayLabel,
  scopeLabel,
  toLocalDateTimeInput,
  toUtcIso,
  validateGrantWindow,
  validateReason,
} from './authzAdminModel';
import type {
  CreateGrantPayload,
  GrantDetailResponse,
  GrantSummaryResponse,
  IdentitySummaryResponse,
  RoleSummaryResponse,
  RoleTemplateResponse,
} from './authzAdminTypes';
import styles from './AuthzAdmin.module.css';

export function CreateGrantModal({
  client,
  roles,
  activeCatalogModules,
  initialUser = null,
  onOpenIdentityDirectory,
  onClose,
  onSaved,
}: {
  client: AuthClient;
  roles: RoleSummaryResponse[];
  activeCatalogModules?: readonly string[];
  initialUser?: IdentitySummaryResponse | null;
  onOpenIdentityDirectory: () => void;
  onClose: () => void;
  onSaved: (detail: GrantDetailResponse) => void;
}) {
  const formId = useId();
  const roleSelectId = useId();
  const roleErrorId = useId();
  const moduleSelectId = useId();
  const moduleHintId = useId();
  const moduleErrorId = useId();
  const fromId = useId();
  const fromErrorId = useId();
  const toId = useId();
  const toErrorId = useId();

  const directRoles = useMemo(
    () => roles.filter((r) => r.assignmentType === 'GAN_TRUC_TIEP'),
    [roles],
  );

  const [selectedUser, setSelectedUser] = useState<IdentitySummaryResponse | null>(() =>
    initialUser?.active ? initialUser : null,
  );
  const [roleCode, setRoleCode] = useState<string>(
    () =>
      directRoles.find((r) => r.roleCode !== 'admin_ctsv')?.roleCode ??
      directRoles[0]?.roleCode ??
      '',
  );
  const selectedRole = useMemo(
    () => directRoles.find((r) => r.roleCode === roleCode) ?? directRoles[0] ?? null,
    [directRoles, roleCode],
  );
  const selectedRoleCode = selectedRole?.roleCode ?? '';
  const roleModuleOptions = useMemo(
    () => filterRoleModuleOptions(selectedRole?.supportedModuleCodes ?? [], activeCatalogModules),
    [selectedRole, activeCatalogModules],
  );
  const [moduleCode, setModuleCode] = useState<string>(() => roleModuleOptions[0] ?? '');
  const [effectiveFromLocal, setEffectiveFromLocal] = useState<string>(() =>
    toLocalDateTimeInput(new Date(Date.now() - 60_000).toISOString()),
  );
  const [effectiveToLocal, setEffectiveToLocal] = useState<string>('');
  const [unlimited, setUnlimited] = useState<boolean>(true);
  const [reason, setReason] = useState<string>('');
  const [uncheckedCodes, setUncheckedCodes] = useState<Set<string>>(() => new Set());

  const [template, setTemplate] = useState<RoleTemplateResponse | null>(null);
  const [templateLoading, setTemplateLoading] = useState<boolean>(false);
  const [templateError, setTemplateError] = useState<unknown>(null);
  const [templateReloadTick, setTemplateReloadTick] = useState<number>(0);

  const [existingGrants, setExistingGrants] = useState<GrantSummaryResponse[]>([]);
  const [existingGrantsError, setExistingGrantsError] = useState<unknown>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [submitError, setSubmitError] = useState<unknown>(null);
  const [busy, setBusy] = useState<boolean>(false);
  const inFlightRef = useRef(false);
  const intentRef = useRef<{ fingerprint: string; key: string } | null>(null);

  useEffect(() => {
    if (!selectedRole) {
      return;
    }
    if (!roleModuleOptions.includes(moduleCode)) {
      setModuleCode(roleModuleOptions[0] ?? '');
    }
  }, [selectedRole, roleModuleOptions, moduleCode]);

  useEffect(() => {
    if (!selectedUser) {
      setExistingGrants([]);
      setExistingGrantsError(null);
      return;
    }
    const controller = new AbortController();
    setExistingGrantsError(null);
    listGrants(client, { userId: selectedUser.userId, page: 0, size: 50 }, controller.signal)
      .then((res) => {
        if (!controller.signal.aborted) {
          setExistingGrants(res.items.filter((g) => g.grantStatus !== 'ENDED'));
        }
      })
      .catch((err) => {
        if (!controller.signal.aborted) {
          setExistingGrants([]);
          setExistingGrantsError(err);
        }
      });
    return () => controller.abort();
  }, [client, selectedUser]);

  const isModuleSupported = Boolean(
    selectedRole && moduleCode && selectedRole.supportedModuleCodes.includes(moduleCode),
  );

  useEffect(() => {
    if (!selectedRoleCode || !moduleCode || !isModuleSupported) {
      setTemplate(null);
      setTemplateError(null);
      setTemplateLoading(false);
      setUncheckedCodes(new Set());
      return;
    }
    const controller = new AbortController();
    setTemplateLoading(true);
    setTemplateError(null);
    setTemplate(null);
    setUncheckedCodes(new Set());
    getRoleTemplate(client, selectedRoleCode, moduleCode, controller.signal)
      .then((res) => {
        if (!controller.signal.aborted) {
          setTemplate(res.data);
        }
      })
      .catch((err) => {
        if (!controller.signal.aborted) {
          setTemplateError(err);
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setTemplateLoading(false);
        }
      });
    return () => controller.abort();
  }, [client, selectedRoleCode, moduleCode, isModuleSupported, templateReloadTick]);

  const activeTemplatePerms = useMemo(
    () => (template?.permissions ?? []).filter((p) => p.granted || p.locked),
    [template],
  );
  const nonTemplateCeilingPerms = useMemo(
    () => (template?.permissions ?? []).filter((p) => !p.granted && !p.locked),
    [template],
  );

  function togglePermission(code: string, checked: boolean) {
    setUncheckedCodes((prev) => {
      const next = new Set(prev);
      if (checked) {
        next.delete(code);
      } else {
        next.add(code);
      }
      return next;
    });
  }

  async function handleSubmit(event: React.FormEvent) {
    event.preventDefault();
    if (inFlightRef.current) {
      return;
    }
    const nextErrors: Record<string, string> = {};
    if (!selectedUser) {
      nextErrors.userId = 'Vui lòng chọn tài khoản CTSV đang hoạt động từ danh bạ.';
    }
    if (!selectedRole) {
      nextErrors.roleCode = 'Vui lòng chọn vai trò.';
    }
    if (!moduleCode) {
      nextErrors.moduleCode = 'Vui lòng chọn phân hệ áp dụng.';
    }
    Object.assign(
      nextErrors,
      validateGrantWindow({ effectiveFromLocal, effectiveToLocal, unlimited }),
    );
    const reasonErr = validateReason(reason);
    if (reasonErr) {
      nextErrors.reason = reasonErr;
    }

    setFieldErrors(nextErrors);
    if (Object.keys(nextErrors).length > 0 || !selectedUser || !selectedRole || !template) {
      return;
    }

    const deniedPermissionCodes = buildCreateGrantDeniedCodes(
      template.permissions,
      Array.from(uncheckedCodes),
    );
    const payload: CreateGrantPayload = {
      userId: selectedUser.userId,
      roleCode: selectedRole.roleCode,
      moduleCode,
      effectiveFrom: toUtcIso(effectiveFromLocal),
      ...(unlimited ? {} : { effectiveTo: toUtcIso(effectiveToLocal) }),
      deniedPermissionCodes,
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
      const res = await createGrant(client, payload, intentRef.current.key);
      onSaved(res.data);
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

  const requiresStaff = selectedRole ? selectedRole.roleCode !== 'admin_ctsv' : false;
  const missingStaffWarning = Boolean(selectedUser && requiresStaff && !selectedUser.staffId);
  const deniedCount = uncheckedCodes.size;

  return (
    <AdminDialog
      title="Cấp quyền mới"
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
            disabled={busy || templateLoading || !template}
          >
            {busy ? 'Đang cấp quyền…' : 'Xác nhận cấp quyền'}
          </button>
        </>
      }
    >
      <form id={formId} className={styles.modalStack} noValidate onSubmit={handleSubmit}>
        {submitError != null && (
          <InlineBanner tone="danger" title="Không thể tạo bản cấp quyền">
            <span>{extractConflictDetail(submitError) || errorMessage(submitError)}</span>
          </InlineBanner>
        )}

        <section className={styles.modalSectionFirst} aria-label="Cán bộ được cấp quyền">
          <UserPicker
            client={client}
            label="Cán bộ được cấp quyền"
            activeOnly
            selected={selectedUser}
            disabled={busy}
            error={fieldErrors.userId}
            onSelect={(u) => {
              setSelectedUser(u);
              setFieldErrors((prev) => ({ ...prev, userId: '' }));
            }}
            onOpenIdentityDirectory={() => {
              onClose();
              onOpenIdentityDirectory();
            }}
          />

          {missingStaffWarning && (
            <InlineBanner tone="warning" title="Tài khoản chưa gắn hồ sơ cán bộ">
              <span>
                Vai trò nghiệp vụ toàn trường yêu cầu tài khoản có hồ sơ cán bộ. Mở Danh bạ &amp;
                Kích hoạt để gắn hồ sơ cán bộ trước khi cấp.
              </span>
            </InlineBanner>
          )}

          {existingGrantsError != null && (
            <InlineBanner
              tone="warning"
              title="Chưa tải được danh sách bản cấp hiện có để tham khảo"
            >
              <span>
                {errorMessage(existingGrantsError)} Bạn vẫn có thể tiếp tục cấp quyền; máy chủ sẽ tự
                kiểm tra trùng khoảng thời gian.
              </span>
            </InlineBanner>
          )}

          {existingGrants.length > 0 && (
            <InlineBanner
              tone="info"
              title={`Hiện có ${existingGrants.length} bản cấp đang hiệu lực / hẹn giờ`}
            >
              <span>
                Có thể kiêm nhiều vai trò khác nhau cùng lúc. Nếu trùng cả vai trò, phân hệ và 2 mốc
                thời gian, hệ thống giữ nguyên bản cấp cũ cùng các mục đã bỏ chọn trước đó.
              </span>
              <ul className={styles.codeList}>
                {existingGrants.map((g) => (
                  <li key={g.grantId}>
                    {g.roleName} · {moduleLabel(g.moduleCode)} (
                    {g.grantStatus === 'SCHEDULED' ? 'Hẹn giờ' : 'Đang hiệu lực'})
                  </li>
                ))}
              </ul>
            </InlineBanner>
          )}
        </section>

        <section className={styles.modalSection} aria-label="Vai trò và thời hạn">
          <div className={styles.formGrid}>
            <div className={styles.filterField}>
              <label htmlFor={roleSelectId}>Vai trò</label>
              <select
                id={roleSelectId}
                value={selectedRoleCode}
                disabled={busy}
                aria-invalid={Boolean(fieldErrors.roleCode)}
                aria-describedby={fieldErrors.roleCode ? roleErrorId : undefined}
                onChange={(e) => setRoleCode(e.currentTarget.value)}
              >
                {directRoles.map((r) => (
                  <option key={r.roleCode} value={r.roleCode}>
                    {r.name}
                  </option>
                ))}
              </select>
              {fieldErrors.roleCode && (
                <span id={roleErrorId} role="alert" className={styles.fieldError}>
                  {fieldErrors.roleCode}
                </span>
              )}
            </div>

            <div className={styles.filterField}>
              <label htmlFor={moduleSelectId}>Phân hệ áp dụng</label>
              <select
                id={moduleSelectId}
                value={moduleCode}
                disabled={busy || roleModuleOptions.length <= 1}
                aria-invalid={Boolean(fieldErrors.moduleCode)}
                aria-describedby={
                  fieldErrors.moduleCode ? `${moduleHintId} ${moduleErrorId}` : moduleHintId
                }
                onChange={(e) => setModuleCode(e.currentTarget.value)}
              >
                {roleModuleOptions.map((code) => (
                  <option key={code} value={code}>
                    {moduleLabel(code)}
                  </option>
                ))}
              </select>
              <span id={moduleHintId} className={styles.fieldHint}>
                {selectedRoleCode === 'admin_ctsv'
                  ? 'Quản trị CTSV áp dụng cố định trên nền tảng CTSV.'
                  : 'Phạm vi áp dụng toàn trường trên phân hệ đã chọn.'}
              </span>
              {fieldErrors.moduleCode && (
                <span id={moduleErrorId} role="alert" className={styles.fieldError}>
                  {fieldErrors.moduleCode}
                </span>
              )}
            </div>
          </div>

          <div className={styles.formGrid}>
            <div className={styles.filterField}>
              <label htmlFor={fromId}>Bắt đầu hiệu lực</label>
              <input
                id={fromId}
                type="datetime-local"
                value={effectiveFromLocal}
                disabled={busy}
                aria-invalid={Boolean(fieldErrors.effectiveFrom)}
                aria-describedby={fieldErrors.effectiveFrom ? fromErrorId : undefined}
                onChange={(e) => {
                  setEffectiveFromLocal(e.currentTarget.value);
                  setFieldErrors((prev) => ({ ...prev, effectiveFrom: '' }));
                }}
              />
              {fieldErrors.effectiveFrom && (
                <span id={fromErrorId} role="alert" className={styles.fieldError}>
                  {fieldErrors.effectiveFrom}
                </span>
              )}
            </div>

            <div className={styles.filterField}>
              <label htmlFor={toId}>Kết thúc hiệu lực</label>
              <input
                id={toId}
                type="datetime-local"
                value={effectiveToLocal}
                disabled={busy || unlimited}
                aria-invalid={Boolean(fieldErrors.effectiveTo)}
                aria-describedby={fieldErrors.effectiveTo ? toErrorId : undefined}
                onChange={(e) => {
                  setEffectiveToLocal(e.currentTarget.value);
                  setFieldErrors((prev) => ({ ...prev, effectiveTo: '' }));
                }}
              />
              <label className={styles.inlineCheck}>
                <input
                  type="checkbox"
                  checked={unlimited}
                  disabled={busy}
                  onChange={(e) => {
                    const nextUnlimited = e.currentTarget.checked;
                    setUnlimited(nextUnlimited);
                    if (nextUnlimited) {
                      setEffectiveToLocal('');
                      setFieldErrors((prev) => ({ ...prev, effectiveTo: '' }));
                    }
                  }}
                />
                Không giới hạn thời gian
              </label>
              {fieldErrors.effectiveTo && (
                <span id={toErrorId} role="alert" className={styles.fieldError}>
                  {fieldErrors.effectiveTo}
                </span>
              )}
            </div>
          </div>
        </section>

        <section className={styles.modalSection} aria-label="Quyền áp dụng">
          <div className={styles.modalSectionHead}>
            <h3 className={styles.modalSectionTitle}>Quyền áp dụng</h3>
            <span className={styles.modalSectionMeta}>
              {activeTemplatePerms.length - deniedCount}/{activeTemplatePerms.length} quyền
              {deniedCount > 0 ? ` · ${deniedCount} bỏ chọn riêng` : ''}
            </span>
          </div>
          {templateLoading || templateError ? (
            <StatePanel
              loading={templateLoading}
              error={templateError}
              onRetry={() => setTemplateReloadTick((t) => t + 1)}
            />
          ) : activeTemplatePerms.length === 0 ? (
            <p className={styles.compactEmpty}>
              Mẫu hiện hành của vai trò và phân hệ này chưa bật quyền nào.
            </p>
          ) : (
            <div className={styles.flatPermList}>
              {activeTemplatePerms.map((perm) => {
                const isChecked = perm.locked || !uncheckedCodes.has(perm.permissionCode);
                const permLabel = permissionDisplayLabel(perm.permissionCode);
                return (
                  <div
                    key={perm.permissionCode}
                    className={`${styles.flatPermRow}${
                      perm.locked ? ` ${styles.flatPermRowLocked}` : ''
                    }`}
                  >
                    <label className={styles.flatPermCheck}>
                      <input
                        type="checkbox"
                        checked={isChecked}
                        disabled={busy || perm.locked}
                        onChange={(e) =>
                          togglePermission(perm.permissionCode, e.currentTarget.checked)
                        }
                      />
                      <span className={styles.cellStack}>
                        <span className={styles.cellPrimary}>{permLabel}</span>
                        <span className={styles.cellSub}>
                          <span className={styles.mono} translate="no">
                            {perm.permissionCode}
                          </span>{' '}
                          · {scopeLabel(perm.requiredScope)} ·{' '}
                          {perm.readOnly ? 'Chỉ đọc' : 'Có thao tác ghi'}
                        </span>
                      </span>
                    </label>
                    <span className={styles.pillRow}>
                      {perm.locked && <StatusTag tone="prot" label="Bảo vệ" />}
                      {!perm.permissionActive && <StatusTag tone="err" label="Đang tắt khẩn cấp" />}
                    </span>
                  </div>
                );
              })}
            </div>
          )}
          {nonTemplateCeilingPerms.length > 0 && (
            <details>
              <summary className={styles.detailsLink}>
                {nonTemplateCeilingPerms.length} quyền chưa bật trong mẫu hiện hành (không tạo ngoại
                lệ chặn)
              </summary>
              <ul className={styles.codeList}>
                {nonTemplateCeilingPerms.map((p) => (
                  <li key={p.permissionCode}>
                    {permissionDisplayLabel(p.permissionCode)} (
                    <span className={styles.mono} translate="no">
                      {p.permissionCode}
                    </span>
                    )
                  </li>
                ))}
              </ul>
            </details>
          )}
        </section>

        <div className={styles.modalSection}>
          <ReasonField
            label="Lý do cấp quyền"
            value={reason}
            disabled={busy}
            error={fieldErrors.reason}
            placeholder="Ví dụ: Phân công chuyên viên phụ trách nghiệp vụ học kỳ 1 năm học 2026-2027…"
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
