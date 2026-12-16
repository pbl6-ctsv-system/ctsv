import { useEffect, useId, useMemo, useRef, useState } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { kitStyles } from '../../../shared/ui/kit';
import { createGrant, getRoleTemplate, listIdentities } from './authzAdminApi';
import {
  InlineBanner,
  ReasonField,
  UserPicker,
} from './AuthzAdminComponents';
import { GrantActionDrawer, useGrantForm } from './GrantActionDrawer';
import {
  buildCreateGrantDeniedCodes,
  createIdempotencyKey,
  extractActiveCatalogModules,
  extractConflictDetail,
  extractFieldErrorMap,
  filterRoleModuleOptions,
  moduleLabel,
  toLocalDateTimeInput,
  toUtcIso,
  validateGrantWindow,
  validateReason,
} from './authzAdminModel';
import type {
  CreateGrantPayload,
  GrantDetailResponse,
  IdentitySummaryResponse,
  RoleTemplateResponse,
  SharedAuthzCatalog,
} from './authzAdminTypes';
import styles from './AuthzAdmin.module.css';
import { GrantComparison, GrantPermissionPreview } from './CreateGrantModal.sections';

type RecipientCheck =
  | { key: string; state: 'eligible'; requiresConfirmation: boolean }
  | { key: string; state: 'ineligible' }
  | { key: string; state: 'error'; error: unknown };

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
  const employmentErrorId = useId();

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
  const recipientBlocked = usesStaffEligibility && !!recipientId && currentRecipientCheck?.state !== 'eligible';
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

  const [comparisonVersion, setComparisonVersion] = useState(0);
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
  const dirty = Boolean(roleCode || chosenModule || reason || !immediate || !unlimited
    || uncheckedCodes.size || confirmedEmployment || (!fixedRecipient && pickedUser?.userId !== initialUser?.userId));
  const { formRef, close, focusInvalidField } = useGrantForm(dirty, busy, onClose);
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
    setUncheckedCodes(new Set());
  }, [selectedRoleCode, moduleCode]);

  useEffect(() => {
    setTemplate(null);
    setTemplateError(null);
    if (!selectedRoleCode || !moduleCode || !isModuleSupported) {
      return;
    }
    const controller = new AbortController();
    getRoleTemplate(client, selectedRoleCode, moduleCode, controller.signal, templateReloadTick > 0)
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
    if (inFlightRef.current || blocked) {
      return;
    }
    const nextErrors: Record<string, string> = {};
    if (!selectedUser?.active && isModuleSupported) {
      nextErrors.userId = 'Vui lòng chọn tài khoản CTSV đang hoạt động từ danh bạ.';
    }
    if (requiresConfirmation && !confirmedEmployment) {
      nextErrors.confirmEmployment = 'Xác nhận cán bộ còn công tác trước khi cấp quyền.';
    }
    if (!selectedRole) {
      nextErrors.roleCode = 'Vui lòng chọn vai trò.';
    }
    if (selectedRole && !moduleCode) {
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
    if (Object.keys(nextErrors).length > 0 || !selectedUser?.active || !selectedRole || !template || !templateReady) {
      focusInvalidField();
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
          setComparisonVersion((version) => version + 1);
        }
        if (err.code === 'BUSINESS_STATE_CONFLICT') {
          setTemplate(null);
          setTemplateReloadTick((t) => t + 1);
        }
      }
      const serverFields = extractFieldErrorMap(err);
      if (Object.keys(serverFields).length > 0) {
        setFieldErrors((prev) => ({ ...prev, ...serverFields }));
        focusInvalidField();
      }
    } finally {
      inFlightRef.current = false;
      setBusy(false);
    }
  }

  const requiresStaff = selectedRole && !isAdminRole;
  const missingStaffWarning = Boolean(selectedUser && requiresStaff && !selectedUser.staffId);
  const templateReady = !!template?.permissions.some((p) => p.granted || p.locked);
  const blocked = busy || !directRoles.length || missingStaffWarning || recipientBlocked
    || Boolean(selectedRole && !roleModuleOptions.length) || (isModuleSupported && !templateReady);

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
            setComparisonVersion(0);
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
            aria-invalid={Boolean(fieldErrors.confirmEmployment)}
            aria-describedby={fieldErrors.confirmEmployment ? employmentErrorId : undefined}
            onChange={(event) => {
              setConfirmedRecipientKey(event.currentTarget.checked ? recipientKey : '');
              setFieldErrors((prev) => ({ ...prev, confirmEmployment: '' }));
            }} />
          Tôi xác nhận cán bộ này hiện còn công tác tại Phòng Công tác sinh viên.
        </label>
      )}
      {requiresConfirmation && fieldErrors.confirmEmployment && (
        <span id={employmentErrorId} role="alert" className={styles.fieldError}>{fieldErrors.confirmEmployment}</span>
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
      onClose={close}
      footer={
        <>
          <button
            type="button"
            className={`${kitStyles.btn} ${kitStyles.btnSecondary}`}
            disabled={busy}
            onClick={close}
          >
            Hủy
          </button>
          <button
            type="submit"
            form={formId}
            className={`${kitStyles.btn} ${kitStyles.btnPrimary}`}
            disabled={blocked}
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
                  setTemplateReloadTick(0);
                  recheckRecipient();
                  setComparisonVersion(0);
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
                  setTemplateReloadTick(0);
                  recheckRecipient();
                  setComparisonVersion(0);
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
                type={unlimited ? 'text' : 'datetime-local'}
                placeholder={unlimited ? 'Chưa đặt thời điểm kết thúc' : undefined}
                value={unlimited ? '' : effectiveToLocal}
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

        {recipientId && isModuleSupported && (
          <GrantComparison key={`${recipientId}/${selectedRoleCode}/${moduleCode}/${comparisonVersion}`}
            client={client} recipientId={recipientId} selectedRoleCode={selectedRoleCode} moduleCode={moduleCode}
            start={immediate ? Date.now() : Date.parse(effectiveFromLocal)}
            end={unlimited ? Infinity : Date.parse(effectiveToLocal)}
            initiallyOpen={comparisonVersion > 0} />
        )}

        {selectedRole && isModuleSupported && (
          <GrantPermissionPreview
            roleActive={selectedRole.active} template={template} templateError={templateError}
            busy={busy} uncheckedCodes={uncheckedCodes} togglePermission={togglePermission}
            permissionsOpen={permissionsOpen} setPermissionsOpen={setPermissionsOpen}
            onRetry={() => setTemplateReloadTick((tick) => tick + 1)} />
        )}
      </form>
    </GrantActionDrawer>
  );
}
