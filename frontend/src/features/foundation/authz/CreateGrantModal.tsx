import { useEffect, useId, useMemo, useRef, useState } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { StatusTag, kitStyles } from '../../../shared/ui/kit';
import { createGrant, getRoleTemplate, listGrants, listIdentities } from './authzAdminApi';
import {
  InlineBanner,
  ReasonField,
  StatePanel,
  UserPicker,
} from './AuthzAdminComponents';
import { GrantActionDrawer } from './GrantActionDrawer';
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
import drawerStyles from './CreateGrantModal.module.css';

type RecipientCheck =
  | { key: string; state: 'eligible'; requiresConfirmation: boolean }
  | { key: string; state: 'ineligible' }
  | { key: string; state: 'error'; error: unknown };

const comparisonStatuses = ['ACTIVE', 'SCHEDULED'] as const;
const comparisonPageSize = 10;

type GrantComparison = {
  key: string;
  grants?: GrantSummaryResponse[];
  more?: boolean;
  error?: unknown;
};

export function CreateGrantModal({
  client,
  catalog,
  initialUser = null,
  fixedRecipient,
  onOpenIdentityDirectory,
  onClose,
  onSaved,
}: {
  client: AuthClient;
  catalog: SharedAuthzCatalog;
  initialUser?: Omit<IdentitySummaryResponse, 'accountIds' | 'etag'> | null;
  fixedRecipient?: IdentitySummaryResponse;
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

  const [pickedUser, setPickedUser] = useState<Omit<IdentitySummaryResponse, 'accountIds' | 'etag'> | null>(() =>
    initialUser?.active ? initialUser : null,
  );
  const selectedUser = fixedRecipient ?? pickedUser;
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
  const usesStaffEligibility = (selectedRoleCode === 'cv_ctsv' || selectedRoleCode === 'pho_truong_phong') &&
    (moduleCode === 'DRL' || moduleCode === 'HOC_BONG');
  const recipientId = selectedUser?.userId;
  const recipientScope = usesStaffEligibility ? `${selectedRoleCode}/${moduleCode}` : '';
  const [recipientCheckTick, setRecipientCheckTick] = useState(0);
  const recipientKey = recipientScope && recipientId ? `${recipientScope}/${recipientId}/${recipientCheckTick}` : '';
  const [recipientCheck, setRecipientCheck] = useState<RecipientCheck | null>(null);
  const [pickerProof, setPickerProof] = useState<Extract<RecipientCheck, { state: 'eligible' }> | null>(null);
  const [confirmedRecipientKey, setConfirmedRecipientKey] = useState('');
  const hasPickerProof = recipientKey !== '' && pickerProof?.key === recipientKey;
  const currentRecipientCheck = hasPickerProof ? pickerProof
    : recipientKey && recipientCheck?.key === recipientKey ? recipientCheck : null;
  const requiresConfirmation = currentRecipientCheck?.state === 'eligible' && currentRecipientCheck.requiresConfirmation;
  const confirmedEmployment = requiresConfirmation && confirmedRecipientKey === recipientKey;
  const recipientBlocked = usesStaffEligibility && (
    currentRecipientCheck?.state !== 'eligible' || (requiresConfirmation && !confirmedEmployment)
  );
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

  const [comparisonOpen, setComparisonOpen] = useState(false);
  const [comparisonTick, setComparisonTick] = useState(0);
  const [comparison, setComparison] = useState<GrantComparison | null>(null);
  const comparisonKey = recipientId && isModuleSupported
    ? `${recipientId}/${selectedRoleCode}/${moduleCode}/${comparisonTick}`
    : '';
  const currentComparison = comparison?.key === comparisonKey ? comparison : null;
  const [permissionsOpen, setPermissionsOpen] = useState(false);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [submitError, setSubmitError] = useState<unknown>(null);
  const submitErrorCode = submitError instanceof ApiError ? submitError.code : '';
  const submitErrorMessage = submitErrorCode === 'GRANT_RECIPIENT_INELIGIBLE'
    ? 'Người nhận không còn đáp ứng điều kiện cấp vai trò. Hãy kiểm tra lại hồ sơ hoặc chọn người khác.'
    : submitErrorCode === 'EMPLOYMENT_CONFIRMATION_REQUIRED'
      ? 'Cần xác nhận cán bộ hiện còn công tác trước khi cấp quyền.'
      : extractConflictDetail(submitError) || errorMessage(submitError);
  const [busy, setBusy] = useState<boolean>(false);
  const formRef = useRef<HTMLFormElement>(null);
  useEffect(() => {
    if (submitError) {
      formRef.current?.scrollIntoView({ block: 'start' });
    }
  }, [submitError]);

  const inFlightRef = useRef(false);
  const intentRef = useRef<{ fingerprint: string; key: string; from: string } | null>(null);

  function recheckRecipient() {
    setConfirmedRecipientKey('');
    setRecipientCheckTick((tick) => tick + 1);
  }

  useEffect(() => {
    if (!recipientKey || !recipientId || hasPickerProof) {
      return;
    }
    const controller = new AbortController();
    listIdentities(client, { roleCode: selectedRoleCode, moduleCode, userId: recipientId }, controller.signal)
      .then(({ items }) => {
        if (controller.signal.aborted) return;
        const candidate = items.find((item) => item.userId === recipientId && item.active);
        if (!candidate) {
          setRecipientCheck({ key: recipientKey, state: 'ineligible' });
        } else if (typeof candidate.employmentConfirmationRequired === 'boolean') {
          setRecipientCheck({ key: recipientKey, state: 'eligible', requiresConfirmation: candidate.employmentConfirmationRequired });
        } else {
          setRecipientCheck({ key: recipientKey, state: 'error', error: new Error('Thiếu kết quả kiểm tra hồ sơ cán bộ.') });
        }
      })
      .catch((error) => {
        if (!controller.signal.aborted) {
          setRecipientCheck({ key: recipientKey, state: 'error', error });
        }
      });
    return () => controller.abort();
  }, [client, selectedRoleCode, moduleCode, recipientId, recipientKey, hasPickerProof]);

  useEffect(() => {
    if (!comparisonOpen || !comparisonKey || !recipientId || comparison?.key === comparisonKey) {
      return;
    }
    const controller = new AbortController();
    Promise.all(comparisonStatuses.map((status) => listGrants(client, {
      userId: recipientId, roleCode: selectedRoleCode, moduleCode, status, page: 0, size: comparisonPageSize,
    }, controller.signal)))
      .then((pages) => {
        if (!controller.signal.aborted) {
          const grants = new Map<string, GrantSummaryResponse>();
          for (const { items } of pages) {
            for (const grant of items) {
              if (grant.userId === recipientId && grant.roleCode === selectedRoleCode &&
                  grant.moduleCode === moduleCode && grant.grantStatus !== 'ENDED') {
                grants.set(grant.grantId, grant);
              }
            }
          }
          setComparison({
            key: comparisonKey,
            grants: [...grants.values()],
            more: pages.some(({ page }) => page.totalPages > 1),
          });
        }
      })
      .catch((error) => {
        if (!controller.signal.aborted) {
          setComparison({ key: comparisonKey, error });
        }
      });
    return () => controller.abort();
  }, [client, comparison?.key, comparisonKey, comparisonOpen, moduleCode, recipientId, selectedRoleCode]);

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
          if (!res.data.permissions.some((permission) => permission.granted || permission.locked)) {
            setPermissionsOpen(true);
          }
        }
      })
      .catch((err) => {
        if (!controller.signal.aborted) {
          setTemplateError(err);
          setPermissionsOpen(true);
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
    if (inFlightRef.current || missingStaffWarning || recipientBlocked || !templateReady) {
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
      ...(confirmedEmployment ? { confirmEmployment: true } : {}),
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
      if (err instanceof ApiError && (err.code === 'GRANT_RECIPIENT_INELIGIBLE' || err.code === 'EMPLOYMENT_CONFIRMATION_REQUIRED')) {
        recheckRecipient();
      }
      if (err instanceof ApiError && err.status === 409) {
        // A rejected grant can start at the next confirmation. Preserve the intent on uncertain outcomes.
        if (immediate && ['GRANT_TIME_OVERLAP', 'BUSINESS_STATE_CONFLICT', 'TARGET_ACCOUNT_DISABLED'].includes(err.code)) {
          intentRef.current = null;
        }
        if (err.code === 'GRANT_TIME_OVERLAP') {
          setComparisonOpen(true);
          setComparisonTick((tick) => tick + 1);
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
  const overlap = currentComparison?.grants?.find((grant) =>
    grant.roleCode === selectedRoleCode && grant.moduleCode === moduleCode &&
    start < (grant.effectiveTo ? Date.parse(grant.effectiveTo) : Infinity) && end > Date.parse(grant.effectiveFrom));
  const exact = overlap && Date.parse(overlap.effectiveFrom) === start &&
    (overlap.effectiveTo ? Date.parse(overlap.effectiveTo) : Infinity) === end;

  const recipientSection = (
    <section className={fixedRecipient ? styles.modalSectionFirst : styles.modalSection} aria-label="Người nhận quyền">
      {(selectedUser || isModuleSupported) ? (
        <UserPicker
          key={`${selectedRoleCode}/${moduleCode}`}
          client={client}
          label="Người nhận quyền"
          activeOnly
          profileType={requiresStaff ? 'staff' : undefined}
          grantRoleCode={usesStaffEligibility ? selectedRoleCode : undefined}
          grantModuleCode={usesStaffEligibility ? moduleCode : undefined}
          selected={selectedUser}
          fixedSelection={!!fixedRecipient}
          disabled={busy}
          error={fieldErrors.userId}
          onSelect={(user) => {
            setPickedUser(user);
            setConfirmedRecipientKey('');
            setRecipientCheck(null);
            setComparisonOpen(false);
            setPickerProof(recipientScope && user?.active && typeof user.employmentConfirmationRequired === 'boolean'
              ? {
                key: `${recipientScope}/${user.userId}/${recipientCheckTick}`,
                state: 'eligible',
                requiresConfirmation: user.employmentConfirmationRequired,
              }
              : null);
            setSubmitError(null);
            setFieldErrors((prev) => ({ ...prev, userId: '', confirmEmployment: '' }));
          }}
          onOpenIdentityDirectory={onOpenIdentityDirectory}
        />
      ) : (
        <div className={styles.cellStack}>
          <span className={styles.fieldLabel}>Người nhận quyền</span>
          <span className={styles.fieldHint}>Chọn vai trò và phân hệ trước để tra cứu người nhận.</span>
        </div>
      )}

      {usesStaffEligibility && (
        <span className={styles.fieldHint}>
          {selectedRoleCode === 'cv_ctsv'
            ? 'Chỉ chọn cán bộ thuộc Phòng Công tác sinh viên.'
            : 'Chỉ chọn cán bộ Phòng Công tác sinh viên có chức vụ Phó Trưởng phòng.'}
        </span>
      )}
      {recipientKey && !currentRecipientCheck && (
        <span role="status" className={styles.fieldHint}>Đang kiểm tra điều kiện của người nhận…</span>
      )}
      {currentRecipientCheck?.state === 'ineligible' && (
        <InlineBanner tone="warning" title="Người nhận không đủ điều kiện cho vai trò và phân hệ đã chọn" />
      )}
      {currentRecipientCheck?.state === 'error' && (
        <InlineBanner tone="danger" title="Chưa kiểm tra được điều kiện của người nhận"
          action={<button type="button" className={kitStyles.btn} onClick={recheckRecipient}>Thử lại</button>}>
          {errorMessage(currentRecipientCheck.error)}
        </InlineBanner>
      )}
      {requiresConfirmation && (
        <label className={styles.inlineCheck}>
          <input type="checkbox" checked={confirmedEmployment} disabled={busy}
            onChange={(event) => {
              setConfirmedRecipientKey(event.currentTarget.checked ? recipientKey : '');
              setFieldErrors((prev) => ({ ...prev, confirmEmployment: '' }));
            }} />
          Tôi xác nhận cán bộ này hiện còn công tác tại Phòng Công tác sinh viên.
        </label>
      )}
      {fieldErrors.confirmEmployment && (
        <span role="alert" className={styles.fieldError}>{fieldErrors.confirmEmployment}</span>
      )}

      {missingStaffWarning && !usesStaffEligibility && (
        <InlineBanner tone="warning" title="Tài khoản chưa gắn hồ sơ cán bộ">
          <span>
            Vai trò nghiệp vụ toàn trường yêu cầu tài khoản có hồ sơ cán bộ. Cần gắn hồ sơ cán bộ trong Quản lý người dùng trước khi cấp.
          </span>
        </InlineBanner>
      )}
    </section>
  );

  return (
    <GrantActionDrawer
      title="Cấp quyền mới"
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
            disabled={busy || !templateReady || missingStaffWarning || recipientBlocked}
          >
            {busy ? 'Đang cấp quyền…' : 'Xác nhận cấp quyền'}
          </button>
        </>
      }
    >
      <form ref={formRef} id={formId} className={styles.modalStack} noValidate onSubmit={handleSubmit}>
        {submitError != null && (
          <InlineBanner tone="danger" title="Không thể tạo bản cấp quyền">
            <span>{submitErrorMessage}</span>
          </InlineBanner>
        )}

        {fixedRecipient && recipientSection}

        <section className={fixedRecipient ? styles.modalSection : styles.modalSectionFirst} aria-label="Vai trò và phạm vi">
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
                disabled={busy || !directRoles.length}
                aria-invalid={Boolean(fieldErrors.roleCode)}
                aria-describedby={fieldErrors.roleCode ? roleErrorId : undefined}
                onChange={(e) => {
                  setRoleCode(e.currentTarget.value);
                  setChosenModule('');
                  recheckRecipient();
                  setComparisonOpen(false);
                  setFieldErrors((prev) => ({ ...prev, roleCode: '', moduleCode: '', userId: '', confirmEmployment: '' }));
                  setSubmitError(null);
                }}
              >
                <option value="" disabled>
                  {rolesLoading ? 'Đang tải vai trò…' : 'Chọn vai trò'}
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
                  recheckRecipient();
                  setComparisonOpen(false);
                  setFieldErrors((prev) => ({ ...prev, moduleCode: '', userId: '', confirmEmployment: '' }));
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

        {!fixedRecipient && recipientSection}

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

        {comparisonKey && (
          <details className={drawerStyles.disclosure} open={comparisonOpen}
            onToggle={(event) => setComparisonOpen(event.currentTarget.open)}>
            <summary>Đối chiếu thời hạn</summary>
            <div className={drawerStyles.disclosureBody}>
              {!currentComparison ? <StatePanel loading /> : currentComparison.error != null ? (
                <StatePanel error={currentComparison.error}
                  onRetry={() => setComparisonTick((tick) => tick + 1)} />
              ) : currentComparison.grants?.length ? (
                <>
                  {overlap && (
                    <InlineBanner tone={exact ? 'info' : 'warning'}
                      title={exact ? 'Trùng cả hai mốc. Hệ thống sẽ giữ nguyên lượt cấp và ngoại lệ cũ.' : 'Thời hạn chồng lấn với lượt cấp cùng vai trò.'}>
                      <span>#{overlap.grantId} · {formatViDateTime(overlap.effectiveFrom)} – {formatViDateTime(overlap.effectiveTo)}</span>
                    </InlineBanner>
                  )}
                  <ul className={styles.codeList}>
                    {currentComparison.grants.map((grant) => (
                      <li key={grant.grantId}>
                        {grant.grantStatus === 'ACTIVE' ? 'Đang hiệu lực' : 'Sắp tới'} ·{' '}
                        {formatViDateTime(grant.effectiveFrom)} – {formatViDateTime(grant.effectiveTo)}
                      </li>
                    ))}
                  </ul>
                  {currentComparison.more && (
                    <span className={styles.fieldHint}>
                      Hiện {comparisonPageSize} lượt gần nhất mỗi trạng thái. Hệ thống kiểm tra toàn bộ lượt cấp khi xác nhận.
                    </span>
                  )}
                </>
              ) : (
                <span className={styles.fieldHint}>Chưa có lượt đang hiệu lực hoặc sắp tới cho vai trò và phân hệ này.</span>
              )}
            </div>
          </details>
        )}

        {selectedRole && isModuleSupported && (
          <details className={drawerStyles.disclosure} open={permissionsOpen}
            onToggle={(event) => setPermissionsOpen(event.currentTarget.open)}>
            <summary>
              <span>Xem quyền và ngoại lệ</span>
              {templateReady && <span className={drawerStyles.permissionSummary} aria-live="polite">
                Đã chọn {activeTemplatePerms.length - deniedCount}/{activeTemplatePerms.length}
                {disabledCount > 0 && ` · ${disabledCount} đang tắt toàn hệ thống`}
                {deniedCount > 0 && ` · ${deniedCount} bỏ chọn riêng`}
              </span>}
              {!template && !templateError && (
                <span className={drawerStyles.permissionSummary} role="status">Đang tải mẫu quyền…</span>
              )}
            </summary>
            <section className={drawerStyles.disclosureBody} aria-label="Quyền áp dụng">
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
          </details>
        )}
      </form>
    </GrantActionDrawer>
  );
}
