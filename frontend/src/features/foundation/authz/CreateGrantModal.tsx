import { useEffect, useId, useMemo, useRef, useState } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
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
  extractActiveCatalogModules,
  extractConflictDetail,
  extractFieldErrorMap,
  filterRoleModuleOptions,
  moduleLabel,
  formatViDateTime,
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
  RoleTemplateResponse,
  SharedAuthzCatalog,
} from './authzAdminTypes';
import styles from './AuthzAdmin.module.css';

export function CreateGrantModal({
  client,
  catalog,
  initialUser = null,
  onOpenIdentityDirectory,
  onClose,
  onSaved,
}: {
  client: AuthClient;
  catalog: SharedAuthzCatalog;
  initialUser?: Omit<IdentitySummaryResponse, 'accountIds' | 'etag'> | null;
  onOpenIdentityDirectory?: () => void;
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

  const { roles, rolesLoading, rolesError, refreshRoles, permissions, permsLoading, permsError, refreshPermissions } = catalog;
  const directRoles = useMemo(
    () => rolesLoading || rolesError ? [] : roles.filter((r) => r.assignmentType === 'GAN_TRUC_TIEP'),
    [roles, rolesLoading, rolesError],
  );

  const [selectedUser, setSelectedUser] = useState<Omit<IdentitySummaryResponse, 'accountIds' | 'etag'> | null>(() =>
    initialUser?.active ? initialUser : null,
  );
  const [roleCode, setRoleCode] = useState('');
  const selectedRole = useMemo(
    () => directRoles.find((r) => r.roleCode === roleCode) ?? null,
    [directRoles, roleCode],
  );
  const selectedRoleCode = selectedRole?.roleCode ?? '';
  const isAdminRole = selectedRoleCode === 'admin_ctsv';
  const roleModuleOptions = useMemo(
    () => permsLoading || permsError
      ? []
      : filterRoleModuleOptions(selectedRole?.supportedModuleCodes ?? [], extractActiveCatalogModules(permissions)),
    [selectedRole, permissions, permsLoading, permsError],
  );
  const [chosenModule, setChosenModule] = useState('');
  const moduleCode = isAdminRole ? 'CTSV' : roleModuleOptions.includes(chosenModule) ? chosenModule : '';
  const isModuleSupported = roleModuleOptions.includes(moduleCode);
  let modulePlaceholder = 'Chọn phân hệ';
  if (!selectedRole) {
    modulePlaceholder = 'Chọn vai trò trước';
  } else if (permsLoading) {
    modulePlaceholder = 'Đang tải phân hệ…';
  } else if (permsError) {
    modulePlaceholder = 'Chưa tải được phân hệ';
  } else if (!roleModuleOptions.length) {
    modulePlaceholder = 'Chưa có phân hệ phù hợp';
  }
  const [immediate, setImmediate] = useState(true);
  const [effectiveFromLocal, setEffectiveFromLocal] = useState<string>(() =>
    toLocalDateTimeInput(new Date().toISOString()),
  );
  const [effectiveToLocal, setEffectiveToLocal] = useState<string>('');
  const [unlimited, setUnlimited] = useState<boolean>(true);
  const [reason, setReason] = useState<string>('');
  const [uncheckedCodes, setUncheckedCodes] = useState<Set<string>>(() => new Set());

  const [loadedTemplate, setTemplate] = useState<RoleTemplateResponse | null>(null);
  const template = isModuleSupported && loadedTemplate?.roleCode === selectedRoleCode &&
    loadedTemplate.moduleCode === moduleCode ? loadedTemplate : null;
  const [templateError, setTemplateError] = useState<unknown>(null);
  const [templateReloadTick, setTemplateReloadTick] = useState<number>(0);

  const [existingGrants, setExistingGrants] = useState<GrantSummaryResponse[]>([]);
  const [moreGrants, setMoreGrants] = useState(false);
  const [existingGrantsError, setExistingGrantsError] = useState<unknown>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [submitError, setSubmitError] = useState<unknown>(null);
  const [busy, setBusy] = useState<boolean>(false);
  const formRef = useRef<HTMLFormElement>(null);
  useEffect(() => {
    if (submitError) {
      formRef.current?.scrollIntoView({ block: 'start' });
    }
  }, [submitError]);

  const inFlightRef = useRef(false);
  const intentRef = useRef<{ fingerprint: string; key: string; from: string } | null>(null);

  useEffect(() => {
    setMoreGrants(false);
    if (!selectedUser) {
      setExistingGrants([]);
      setExistingGrantsError(null);
      return;
    }
    const controller = new AbortController();
    setExistingGrants([]);
    setExistingGrantsError(null);
    listGrants(client, { userId: selectedUser.userId, page: 0, size: 50 }, controller.signal)
      .then((res) => {
        if (!controller.signal.aborted) {
          setMoreGrants(res.page.totalPages > 1);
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

  useEffect(() => {
    setUncheckedCodes(new Set());
  }, [selectedRoleCode, moduleCode]);

  useEffect(() => {
    setTemplate(null);
    setTemplateError(null);
    if (!selectedRoleCode || !moduleCode || !isModuleSupported) {
      return;
    }
    const controller = new AbortController();
    getRoleTemplate(client, selectedRoleCode, moduleCode, controller.signal)
      .then((res) => {
        if (!controller.signal.aborted) {
          if (res.data.roleCode !== selectedRoleCode || res.data.moduleCode !== moduleCode) {
            throw new Error('Mẫu quyền không khớp với vai trò và phân hệ đã chọn.');
          }
          setTemplate(res.data);
        }
      })
      .catch((err) => {
        if (!controller.signal.aborted) {
          setTemplateError(err);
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
    if (inFlightRef.current || missingStaffWarning || !templateReady) {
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
      validateGrantWindow({
        effectiveFromLocal: immediate ? toLocalDateTimeInput(new Date().toISOString()) : effectiveFromLocal,
        effectiveToLocal, unlimited,
      }),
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
      effectiveFrom: immediate ? new Date().toISOString() : toUtcIso(effectiveFromLocal),
      ...(unlimited ? {} : { effectiveTo: toUtcIso(effectiveToLocal) }),
      deniedPermissionCodes,
      reason: reason.trim(),
    };
    const fingerprint = JSON.stringify({ ...payload, effectiveFrom: immediate ? 'now' : payload.effectiveFrom });
    if (intentRef.current?.fingerprint !== fingerprint) {
      intentRef.current = { fingerprint, key: createIdempotencyKey(), from: payload.effectiveFrom };
    } else {
      payload.effectiveFrom = intentRef.current.from;
    }

    inFlightRef.current = true;
    setSubmitError(null);
    setBusy(true);
    try {
      const res = await createGrant(client, payload, intentRef.current.key);
      onSaved(res.data);
    } catch (err) {
      setSubmitError(err);
      if (err instanceof ApiError && err.status === 409) {
        // A rejected grant can start at the next confirmation. Preserve the intent on uncertain outcomes.
        if (immediate && ['GRANT_TIME_OVERLAP', 'BUSINESS_STATE_CONFLICT', 'TARGET_ACCOUNT_DISABLED'].includes(err.code)) {
          intentRef.current = null;
        }
        if (err.code === 'BUSINESS_STATE_CONFLICT') {
          setTemplate(null);
          setTemplateReloadTick((t) => t + 1);
        }
      }
      const serverFields = extractFieldErrorMap(err);
      if (Object.keys(serverFields).length > 0) {
        setFieldErrors((prev) => ({ ...prev, ...serverFields }));
      }
    } finally {
      inFlightRef.current = false;
      setBusy(false);
    }
  }

  const requiresStaff = selectedRole && !isAdminRole;
  const missingStaffWarning = Boolean(selectedUser && requiresStaff && !selectedUser.staffId);
  const deniedCount = activeTemplatePerms.filter((p) => !p.locked && uncheckedCodes.has(p.permissionCode)).length;
  const templateReady = activeTemplatePerms.length > 0;
  const disabledCount = activeTemplatePerms.filter((p) =>
    !uncheckedCodes.has(p.permissionCode) && (!p.permissionActive || !selectedRole?.active)).length;
  const start = immediate ? Date.now() : Date.parse(effectiveFromLocal);
  const end = unlimited ? Infinity : Date.parse(effectiveToLocal);
  const overlap = existingGrants.find((grant) =>
    grant.roleCode === selectedRoleCode && grant.moduleCode === moduleCode &&
    start < (grant.effectiveTo ? Date.parse(grant.effectiveTo) : Infinity) && end > Date.parse(grant.effectiveFrom));
  const exact = overlap && Date.parse(overlap.effectiveFrom) === start &&
    (overlap.effectiveTo ? Date.parse(overlap.effectiveTo) : Infinity) === end;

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
            disabled={busy || !templateReady || missingStaffWarning}
          >
            {busy ? 'Đang cấp quyền…' : 'Xác nhận cấp quyền'}
          </button>
        </>
      }
    >
      <form ref={formRef} id={formId} className={styles.modalStack} noValidate onSubmit={handleSubmit}>
        {submitError != null && (
          <InlineBanner tone="danger" title="Không thể tạo bản cấp quyền">
            <span>{extractConflictDetail(submitError) || errorMessage(submitError)}</span>
          </InlineBanner>
        )}

        <section className={styles.modalSectionFirst} aria-label="Người nhận quyền">
          <UserPicker
            client={client}
            label="Người nhận quyền"
            activeOnly
            selected={selectedUser}
            disabled={busy}
            error={fieldErrors.userId}
            onSelect={(u) => {
              setSelectedUser(u);
              setRoleCode('');
              setChosenModule('');
              setSubmitError(null);
              setFieldErrors((prev) => ({ ...prev, userId: '', roleCode: '', moduleCode: '' }));
            }}
            onOpenIdentityDirectory={onOpenIdentityDirectory}
          />

          {missingStaffWarning && (
            <InlineBanner tone="warning" title="Tài khoản chưa gắn hồ sơ cán bộ">
              <span>
                Vai trò nghiệp vụ toàn trường yêu cầu tài khoản có hồ sơ cán bộ. Cần gắn hồ sơ cán bộ trong Quản lý người dùng trước khi cấp.
              </span>
            </InlineBanner>
          )}

          {existingGrantsError != null && (
            <InlineBanner
              tone="warning"
              title="Chưa tải được danh sách bản cấp hiện có để tham khảo"
            >
              <span>
                {errorMessage(existingGrantsError)} Bạn vẫn có thể tiếp tục cấp quyền. Máy chủ sẽ tự
                kiểm tra trùng khoảng thời gian.
              </span>
            </InlineBanner>
          )}

          {moreGrants && (
            <span className={styles.fieldHint}>
              Chỉ đối chiếu 50 lượt cấp gần nhất. Máy chủ kiểm tra toàn bộ khi xác nhận.
            </span>
          )}
          {existingGrants.length > 0 && (
            <details className={styles.fieldHint} open={Boolean(overlap)}>
              <summary>{existingGrants.length} lượt đang hiệu lực hoặc hẹn giờ</summary>
              <ul className={styles.codeList}>
                {existingGrants.map((g) => (
                  <li key={g.grantId}>
                    {g.roleName} · {moduleLabel(g.moduleCode)} · {formatViDateTime(g.effectiveFrom)} – {formatViDateTime(g.effectiveTo)}
                  </li>
                ))}
              </ul>
            </details>
          )}
        </section>

        <section className={styles.modalSection} aria-label="Vai trò và phạm vi">
          {!rolesLoading && !directRoles.length && (
            <InlineBanner
              tone={rolesError ? 'danger' : 'warning'}
              title={rolesError ? 'Chưa tải được danh mục vai trò' : 'Chưa có vai trò để cấp trực tiếp.'}
              action={<button type="button" className={kitStyles.btn} onClick={refreshRoles}>Tải lại vai trò</button>}
            />
          )}
          <div className={styles.formGrid}>
            <div className={styles.filterField}>
              <label htmlFor={roleSelectId}>Vai trò</label>
              <select
                id={roleSelectId}
                value={selectedRoleCode}
                disabled={busy || !selectedUser || !directRoles.length}
                aria-invalid={Boolean(fieldErrors.roleCode)}
                aria-describedby={fieldErrors.roleCode ? roleErrorId : undefined}
                onChange={(e) => {
                  setRoleCode(e.currentTarget.value);
                  setChosenModule('');
                  setFieldErrors((prev) => ({ ...prev, roleCode: '', moduleCode: '' }));
                  setSubmitError(null);
                }}
              >
                <option value="" disabled>
                  {rolesLoading ? 'Đang tải vai trò…' : selectedUser ? 'Chọn vai trò' : 'Chọn người nhận trước'}
                </option>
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
                disabled={busy || isAdminRole || !roleModuleOptions.length}
                aria-invalid={Boolean(fieldErrors.moduleCode)}
                aria-describedby={
                  fieldErrors.moduleCode ? `${moduleHintId} ${moduleErrorId}` : moduleHintId
                }
                onChange={(e) => {
                  setChosenModule(e.currentTarget.value);
                  setFieldErrors((prev) => ({ ...prev, moduleCode: '' }));
                  setSubmitError(null);
                }}
              >
                {!isAdminRole && <option value="">{modulePlaceholder}</option>}
                {(isAdminRole ? ['CTSV'] : roleModuleOptions).map((code) => (
                  <option key={code} value={code}>
                    {moduleLabel(code)}
                  </option>
                ))}
              </select>
              <span id={moduleHintId} className={styles.fieldHint} aria-live="polite">
                {isAdminRole
                  ? 'Quản trị hệ thống áp dụng cố định trên nền tảng CTSV.'
                  : isModuleSupported ? 'Áp dụng toàn trường trong phân hệ này.'
                  : 'Mỗi lượt cấp áp dụng cho một phân hệ.'}
              </span>
              {fieldErrors.moduleCode && (
                <span id={moduleErrorId} role="alert" className={styles.fieldError}>
                  {fieldErrors.moduleCode}
                </span>
              )}
            </div>
          </div>

        </section>

        {selectedRole && !permsLoading && (permsError != null || !roleModuleOptions.length) && (
          <InlineBanner
            tone={permsError ? 'danger' : 'warning'}
            title={permsError ? 'Chưa tải được danh mục phân hệ' : 'Vai trò này chưa có phân hệ được cấu hình.'}
            action={<button type="button" className={kitStyles.btn} onClick={refreshPermissions}>Tải lại phân hệ</button>}
          />
        )}

        {selectedRole && isModuleSupported && (
          <section className={styles.modalSection} aria-label="Quyền áp dụng">
            <div className={styles.modalSectionHead}>
              <h3 className={styles.modalSectionTitle}>Quyền áp dụng</h3>
              {templateReady && <span className={styles.modalSectionMeta} aria-live="polite">
                Đã chọn {activeTemplatePerms.length - deniedCount}/{activeTemplatePerms.length}
                {disabledCount > 0 && ` · ${disabledCount} đang tắt toàn hệ thống`}
                {deniedCount > 0 ? ` · ${deniedCount} bỏ chọn riêng` : ''}
              </span>}
            </div>
            {!template ? (
              <StatePanel
                loading={!templateError}
                error={templateError}
                onRetry={() => setTemplateReloadTick((t) => t + 1)}
              />
            ) : !templateReady ? (
              <InlineBanner tone="warning" title="Chưa có quyền áp dụng">
                {template.permissions.length
                  ? 'Mẫu chưa bật quyền nào. Kiểm tra ma trận quyền của vai trò này trước khi cấp.'
                  : 'Vai trò này chưa có mẫu trong phân hệ đã chọn. Hãy chọn vai trò hoặc phân hệ khác.'}
              </InlineBanner>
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
                        {(!perm.permissionActive || !selectedRole.active) && <StatusTag tone="err" label="Đang tắt khẩn cấp" />}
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
        )}

        <section className={styles.modalSection} aria-label="Thời hạn và lý do">
          <div className={styles.formGrid}>
            <div className={styles.filterField}>
              <label htmlFor={fromId}>Bắt đầu hiệu lực</label>
              <input
                id={fromId}
                type={immediate ? 'text' : 'datetime-local'}
                placeholder={immediate ? 'Tính từ lúc xác nhận' : undefined}
                value={immediate ? '' : effectiveFromLocal}
                disabled={busy || immediate}
                aria-invalid={Boolean(fieldErrors.effectiveFrom)}
                aria-describedby={fieldErrors.effectiveFrom ? fromErrorId : undefined}
                onChange={(e) => {
                  setEffectiveFromLocal(e.currentTarget.value);
                  setFieldErrors((prev) => ({ ...prev, effectiveFrom: '' }));
                }}
              />
              <label className={styles.inlineCheck}>
                <input type="checkbox" checked={immediate} disabled={busy}
                  onChange={(e) => {
                    setImmediate(e.currentTarget.checked);
                    setFieldErrors((prev) => ({ ...prev, effectiveFrom: '' }));
                  }} />
                Có hiệu lực ngay
              </label>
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
          {overlap && (
            <InlineBanner tone={exact ? 'info' : 'warning'}
              title={exact ? 'Trùng cả hai mốc. Hệ thống sẽ giữ nguyên lượt cấp và ngoại lệ cũ.' : 'Thời hạn chồng lấn với lượt cấp cùng vai trò.'}>
              <span>#{overlap.grantId} · {formatViDateTime(overlap.effectiveFrom)} – {formatViDateTime(overlap.effectiveTo)}</span>
            </InlineBanner>
          )}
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
        </section>
      </form>
    </AdminDialog>
  );
}
