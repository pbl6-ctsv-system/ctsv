import { isAdminPermissionVisible } from './permissionVisibility.mjs';
import { useEffect, useId, useRef, useState, type FormEvent } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { StatusTag, kitStyles } from '../../../shared/ui/kit';
import { Icon } from '../../../shared/ui/Icon';
import {
  getGrant,
  getRoleTemplate,
  revokeGrant,
  updateGrant,
  updateGrantDeniedPermissions,
  type EntityWithEtag,
} from './authzAdminApi';
import { GrantStatusBadge, InlineBanner, ReasonField, StatePanel } from './AuthzAdminComponents';
import { GrantActionDrawer, useGrantForm } from './GrantActionDrawer';
import {
  buildUpdateGrantPayload,
  displayIdentityName,
  extractConflictDetail,
  extractFieldErrorMap,
  formatViDateTime,
  isStrongEtag,
  moduleLabel,
  permissionDisplayLabel,
  scopeLabel,
  toLocalDateTimeInput,
  toUtcIso,
  validateGrantWindow,
  validateReason,
} from './authzAdminModel';
import type { GrantDetailResponse, RoleTemplateResponse } from './authzAdminTypes';
import styles from './AuthzAdmin.module.css';
import editorStyles from './GrantEditDrawer.module.css';

export type GrantAction = 'view' | 'dates' | 'permissions' | 'revoke';

type GrantSnapshot = EntityWithEtag<GrantDetailResponse>;
type DateDraft = { from?: string; to?: { value: string; unlimited: boolean } };

function isGrantSnapshot(snapshot: GrantSnapshot | undefined, grantId: string): snapshot is GrantSnapshot {
  return snapshot?.data.grantId === grantId && isStrongEtag(snapshot.etag);
}

export function GrantDetailModal({
  client,
  grantId,
  action,
  initialDetail,
  onClose,
  onChanged,
}: {
  client: AuthClient;
  grantId: string;
  action: GrantAction;
  initialDetail?: GrantSnapshot;
  onClose: () => void;
  onChanged: (updated: GrantSnapshot) => void;
}) {
  const formId = useId();
  const fromId = useId();
  const fromErrorId = useId();
  const toId = useId();
  const toErrorId = useId();
  const [seed] = useState(() => isGrantSnapshot(initialDetail, grantId) ? initialDetail : undefined);
  const [snapshot, setSnapshot] = useState(seed);
  const [loading, setLoading] = useState(!seed);
  const [loadError, setLoadError] = useState<unknown>(null);
  const [detailReload, setDetailReload] = useState(0);
  const [template, setTemplate] = useState<RoleTemplateResponse>();
  const [templateError, setTemplateError] = useState<unknown>(null);
  const [templateReload, setTemplateReload] = useState(0);

  const [dates, setDates] = useState<DateDraft>({});
  const [permissionEdits, setPermissionEdits] = useState<ReadonlyMap<string, boolean>>(() => new Map());
  const [reason, setReason] = useState('');
  const [fieldErrors, setFieldErrors] = useState<Record<string, string | undefined>>({});
  const [submitError, setSubmitError] = useState<unknown>(null);
  const [saved, setSaved] = useState(false);
  const [busy, setBusy] = useState(false);
  const inFlight = useRef(false);
  const resultFeedback = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (submitError != null || saved) {
      resultFeedback.current?.scrollIntoView({ block: 'nearest' });
    }
  }, [submitError, saved]);

  const detail = snapshot?.data;
  const breakdown = detail?.effectiveBreakdown;
  const grantStatus = breakdown?.grantStatus ?? 'ENDED';
  const isEnded = grantStatus === 'ENDED';
  const isScheduled = grantStatus === 'SCHEDULED';
  const isEditingDates = action === 'dates' && !isEnded;
  const isEditingPermissions = action === 'permissions' && !isEnded;
  const isRevoking = action === 'revoke' && !isEnded && !saved;
  const cancelSchedule = isScheduled || (saved && detail?.effectiveFrom === detail?.effectiveTo);
  const readOnly = action === 'view' || isEnded || (action === 'revoke' && saved);
  const roleCode = detail?.roleCode;
  const moduleCode = detail?.moduleCode;
  const hasConflict = submitError instanceof ApiError && (submitError.status === 409 || submitError.status === 412);
  const isEtagConflict = submitError instanceof ApiError && submitError.status === 412;

  useEffect(() => {
    if (seed && detailReload === 0) {
      return;
    }
    const controller = new AbortController();
    queueMicrotask(() => {
      if (controller.signal.aborted) {
        return;
      }
      void getGrant(client, grantId, controller.signal)
        .then((result) => {
          if (controller.signal.aborted) {
            return;
          }
          if (!isGrantSnapshot(result, grantId)) {
            throw new Error('Không xác minh được phiên bản của lượt cấp.');
          }
          setSnapshot(result);
          setSubmitError(null);
        })
        .catch((error: unknown) => {
          if (!controller.signal.aborted) {
            setLoadError(error);
          }
        })
        .finally(() => {
          if (!controller.signal.aborted) {
            setLoading(false);
          }
        });
    });
    return () => controller.abort();
  }, [client, grantId, seed, detailReload]);

  useEffect(() => {
    if (!isEditingPermissions || !roleCode || !moduleCode) {
      return;
    }
    const controller = new AbortController();
    queueMicrotask(() => {
      if (controller.signal.aborted) {
        return;
      }
      void getRoleTemplate(client, roleCode, moduleCode, controller.signal, templateReload > 0)
        .then(({ data }) => {
          if (controller.signal.aborted) {
            return;
          }
          if (data.roleCode !== roleCode || data.moduleCode !== moduleCode) {
            throw new Error('Mẫu quyền không khớp với lượt cấp.');
          }
          setTemplate(data);
        })
        .catch((error: unknown) => {
          if (!controller.signal.aborted) {
            setTemplateError(error);
          }
        });
    });
    return () => controller.abort();
  }, [client, isEditingPermissions, roleCode, moduleCode, templateReload]);

  const currentTemplate = template?.roleCode === roleCode && template?.moduleCode === moduleCode ? template : undefined;
  const metadata = currentTemplate?.permissions ?? [];
  const snapshotTemplateCodes = new Set(breakdown?.templatePermissions ?? []);
  const metadataGrantedCodes = new Set(metadata.filter((permission) => permission.granted).map((permission) => permission.permissionCode));
  const templateChanged = !!currentTemplate && (snapshotTemplateCodes.size !== metadataGrantedCodes.size
    || [...snapshotTemplateCodes].some((code) => !metadataGrantedCodes.has(code)));
  const lockedPermissionCodes = new Set(metadata.filter((permission) => permission.locked).map((permission) => permission.permissionCode));
  const templatePermissions = metadata.filter((permission) => isAdminPermissionVisible(permission.permissionCode)
    && (permission.locked || (permission.granted && snapshotTemplateCodes.has(permission.permissionCode))));
  const editablePermissionCodes = new Set(templatePermissions.filter((permission) => !permission.locked)
    .map((permission) => permission.permissionCode));
  const inactiveDenied = (breakdown?.inactiveDeniedPermissions ?? []).filter((code) => isAdminPermissionVisible(code) && !lockedPermissionCodes.has(code));
  const inactiveDeniedCodes = new Set(inactiveDenied);
  const currentDenied = new Set([...(breakdown?.deniedPermissions ?? []), ...(breakdown?.inactiveDeniedPermissions ?? [])]);
  const denied = new Set(currentDenied);
  const permissionChanges: { code: string; deny: boolean }[] = [];
  for (const [code, deny] of permissionEdits) {
    // Preserve changes made by someone else after a conflict. Apply only still-editable draft choices.
    if (deny === currentDenied.has(code) || (!editablePermissionCodes.has(code) && !(inactiveDeniedCodes.has(code) && !deny))) {
      continue;
    }
    if (deny) {
      denied.add(code);
    } else {
      denied.delete(code);
    }
    permissionChanges.push({ code, deny });
  }
  const removedDraftEdits = [...permissionEdits].filter(([code, deny]) => deny !== currentDenied.has(code)
    && !editablePermissionCodes.has(code) && !(inactiveDeniedCodes.has(code) && !deny));

  const currentFrom = detail ? toLocalDateTimeInput(detail.effectiveFrom) : '';
  const currentTo = detail?.effectiveTo ? toLocalDateTimeInput(detail.effectiveTo) : '';
  const from = isScheduled ? dates.from ?? currentFrom : currentFrom;
  const to = dates.to?.value ?? currentTo;
  const unlimited = dates.to?.unlimited ?? !detail?.effectiveTo;
  const startNeedsReview = isEditingDates && !isScheduled && dates.from !== undefined && dates.from !== currentFrom;
  const updateWindow = detail ? buildUpdateGrantPayload({
    grant: { ...detail, grantStatus },
    nextFromLocal: from,
    nextToLocal: to,
    unlimited,
    reason,
  }) : null;
  const canSave = !busy && !loading && !loadError && !hasConflict && !startNeedsReview && !templateChanged
    && (isRevoking || isEditingDates || (isEditingPermissions && !!currentTemplate));
  const changedDates = (dates.from !== undefined && dates.from !== currentFrom)
    || (dates.to !== undefined && (unlimited !== !detail?.effectiveTo || (!unlimited && to !== currentTo)));
  const dirty = Boolean(reason || changedDates || permissionEdits.size);
  const { formRef, close, focusInvalidField } = useGrantForm(dirty, busy, onClose);

  function reloadTemplate() {
    setTemplate(undefined);
    setTemplateError(null);
    setTemplateReload((value) => value + 1);
  }

  function reloadDetail() {
    setLoading(true);
    setLoadError(null);
    setFieldErrors({});
    setSaved(false);
    setDetailReload((value) => value + 1);
    if (isEditingPermissions) {
      reloadTemplate();
    }
  }

  function changePermission(code: string, deny: boolean) {
    setSaved(false);
    setFieldErrors((old) => ({ ...old, body: undefined }));
    setPermissionEdits((previous) => {
      const next = new Map(previous);
      if (deny === currentDenied.has(code)) {
        next.delete(code);
      } else {
        next.set(code, deny);
      }
      return next;
    });
  }

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (inFlight.current || !canSave || !snapshot) {
      return;
    }
    const errors: Record<string, string | undefined> = {};
    const reasonError = validateReason(reason);
    if (reasonError) {
      errors.reason = reasonError;
    }
    if (isEditingPermissions && !permissionChanges.length) {
      errors.body = 'Chưa có thay đổi quyền nào để lưu.';
    }
    if (isEditingDates) {
      Object.assign(errors, validateGrantWindow({ effectiveFromLocal: from, effectiveToLocal: to, unlimited }));
      if (!updateWindow && !errors.effectiveFrom && !errors.effectiveTo) {
        errors.body = 'Chưa có thay đổi thời hạn nào để lưu.';
      }
    }
    setFieldErrors(errors);
    if (Object.keys(errors).length > 0) {
      focusInvalidField();
      return;
    }
    inFlight.current = true;
    setBusy(true);
    setSubmitError(null);
    setSaved(false);
    try {
      let updated: GrantSnapshot;
      if (isRevoking) {
        updated = await revokeGrant(client, grantId, snapshot.etag, reason);
      } else if (isEditingDates && updateWindow) {
        updated = await updateGrant(client, grantId, snapshot.etag, updateWindow);
      } else if (isEditingPermissions) {
        updated = await updateGrantDeniedPermissions(client, grantId, snapshot.etag, [...denied].sort(), reason);
      } else {
        return;
      }
      onChanged(updated);
      if (!isGrantSnapshot(updated, grantId)) {
        reloadDetail();
        return;
      }
      setSnapshot(updated);
      setDates({});
      setPermissionEdits(new Map());
      setReason('');
      setSaved(true);
    } catch (error: unknown) {
      setFieldErrors(extractFieldErrorMap(error));
      setSubmitError(error);
      focusInvalidField();
    } finally {
      inFlight.current = false;
      setBusy(false);
    }
  }

  function editEnd(value: string, nextUnlimited: boolean) {
    setSaved(false);
    setDates((old) => ({ ...old, to: { value, unlimited: nextUnlimited } }));
    setFieldErrors((old) => ({ ...old, effectiveTo: undefined, body: undefined }));
  }

  const revokeLabel = cancelSchedule ? 'Hủy lịch cấp' : 'Thu hồi quyền';
  const title = action === 'dates' ? 'Điều chỉnh thời hạn'
    : action === 'permissions' ? 'Điều chỉnh quyền'
    : action === 'revoke' ? `Xác nhận ${revokeLabel.toLocaleLowerCase('vi')}`
    : 'Chi tiết bản cấp #' + grantId;
  const successMessage = action !== 'revoke' ? 'Đã lưu thay đổi bản cấp quyền thành công.'
    : cancelSchedule ? 'Đã hủy lịch cấp.' : 'Đã thu hồi lượt cấp.';
  const secondaryButton = `${kitStyles.btn} ${kitStyles.btnSecondary}`;

  return (
    <GrantActionDrawer
      title={title}
      busy={busy}
      onClose={close}
      footer={(
        <>
          {action !== 'revoke' && (
            <button type="button" className={secondaryButton} disabled={busy || loading} onClick={reloadDetail}>
              <Icon name="refresh" size={14} /> Tải lại
            </button>
          )}
          <button type="button" className={secondaryButton} disabled={busy} onClick={close}>Đóng</button>
          {(isEditingDates || isEditingPermissions || isRevoking) && (
            <button type="submit" form={formId} className={`${kitStyles.btn} ${isRevoking ? kitStyles.btnDanger : kitStyles.btnPrimary}`} disabled={!canSave}>
              {busy ? 'Đang lưu…' : isRevoking ? revokeLabel : isEditingDates ? 'Lưu thời hạn' : 'Lưu điều chỉnh'}
            </button>
          )}
        </>
      )}
    >
      {(loading || loadError != null) && <StatePanel loading={loading} error={loadError} onRetry={reloadDetail} />}
      {detail && breakdown && (
        <form id={formId} ref={formRef} className={styles.formStack} onSubmit={save} noValidate>
          <div className={styles.toolbar}>
            <div className={styles.cellStack}>
              <strong className={styles.cellPrimary}>{displayIdentityName(detail.fullName, detail.email, detail.userId)}</strong>
              <span className={styles.cellSub}>{detail.roleName} · {moduleLabel(detail.moduleCode)}</span>
              {detail.email && <span className={styles.cellSub} translate="no">{detail.email}</span>}
            </div>
            <GrantStatusBadge status={grantStatus} />
          </div>

          {(saved || submitError != null) && (
            <div ref={resultFeedback} tabIndex={-1} data-form-message>
              {saved ? <InlineBanner tone="success" title={successMessage} /> : (
                <InlineBanner
                  tone="danger"
                  title={isEtagConflict ? 'Xung đột phiên bản dữ liệu (412)' : hasConflict ? 'Không thể lưu do xung đột (409)' : 'Không thể lưu thay đổi'}
                  action={hasConflict && !loading
                    ? <button type="button" className={secondaryButton} onClick={reloadDetail}>Tải lại bản mới nhất</button>
                    : undefined}
                >
                  <p>{extractConflictDetail(submitError) || errorMessage(submitError)}</p>
                  {hasConflict && <p>Tải bản mới nhất để đối chiếu trước khi lưu lại. Nội dung đã nhập được giữ trong ngăn này.</p>}
                </InlineBanner>
              )}
            </div>
          )}
          {fieldErrors.body && <div tabIndex={-1} data-form-message><InlineBanner tone="info" title={fieldErrors.body} /></div>}
          {isRevoking && (
            <InlineBanner tone="warning" title={isScheduled ? 'Lịch cấp sẽ bị hủy' : 'Lượt cấp sẽ kết thúc ngay'}>
              {isScheduled
                ? `Người dùng sẽ không nhận quyền theo lịch bắt đầu lúc ${formatViDateTime(detail.effectiveFrom)}.`
                : 'Người dùng sẽ mất các quyền chỉ được cấp qua lượt này.'} Các lượt cấp khác được giữ nguyên.
            </InlineBanner>
          )}
          {isEnded && !saved && (
            <InlineBanner tone="info" title="Lượt cấp đã kết thúc · Chỉ đọc toàn phần">
              Lượt cấp đã kết thúc không thể mở lại. Hãy tạo lượt cấp mới.
            </InlineBanner>
          )}
          {isEnded && action !== 'view' && (reason || dates.from !== undefined || dates.to || permissionEdits.size > 0) && (
            <details>
              <summary>Bản nháp chưa lưu</summary>
              <p className={editorStyles.description}>Lượt cấp đã kết thúc. Bản nháp chỉ còn để đối chiếu trong ngăn này.</p>
              <ul className={styles.codeList}>
                {reason && <li>Lý do đã nhập · {reason}</li>}
                {dates.from !== undefined && <li>Mốc bắt đầu đã nhập · {dates.from ? formatViDateTime(toUtcIso(dates.from)) : 'Chưa chọn'}</li>}
                {dates.to && <li>Mốc kết thúc đã nhập · {dates.to.unlimited ? 'Không giới hạn' : dates.to.value ? formatViDateTime(toUtcIso(dates.to.value)) : 'Chưa chọn'}</li>}
                {[...permissionEdits].map(([code, deny]) => <li key={code}>{deny ? 'Chặn trong lượt này' : 'Bỏ chặn trong lượt này'} · {permissionDisplayLabel(code)}</li>)}
              </ul>
            </details>
          )}
          {isScheduled && !isRevoking && <InlineBanner tone="warning" title="Chưa tới thời gian hiệu lực">Tài khoản chưa nhận quyền từ lượt cấp này.</InlineBanner>}
          {startNeedsReview && (
            <InlineBanner tone="warning" title="Lượt cấp đã bắt đầu hiệu lực" action={
              <button type="button" className={secondaryButton} onClick={() => setDates((old) => ({ to: old.to }))}>Bỏ mốc bắt đầu đã nhập</button>
            }>
              <p>Mốc bắt đầu đã nhập · {dates.from ? formatViDateTime(toUtcIso(dates.from)) : 'Chưa chọn'}</p>
              <p>Xác nhận bỏ mốc này để có thể lưu thời điểm kết thúc.</p>
            </InlineBanner>
          )}

          {(readOnly || isEditingDates) && (
            <section className={styles.modalSection} aria-label="Thời gian hiệu lực bản cấp">
              <h3 className={styles.modalSectionTitle}>Thời hạn hiện tại</h3>
              <dl className={editorStyles.currentWindow}>
                <div><dt>Bắt đầu</dt><dd>{formatViDateTime(detail.effectiveFrom)}</dd></div>
                <div><dt>Kết thúc</dt><dd>{formatViDateTime(detail.effectiveTo)}</dd></div>
              </dl>
            </section>
          )}

          {isEditingDates && (
            <fieldset className={editorStyles.editFields} disabled={busy || loading || loadError != null}>
              <legend className={styles.modalSectionTitle}>Thời hạn mới</legend>
              <div className={styles.formGrid}>
                {isScheduled && (
                  <div className={styles.filterField}>
                    <label htmlFor={fromId}>Bắt đầu hiệu lực</label>
                    <input id={fromId} type="datetime-local" value={from}
                      aria-invalid={Boolean(fieldErrors.effectiveFrom)}
                      aria-describedby={fieldErrors.effectiveFrom ? fromErrorId : undefined}
                      onChange={(event) => {
                        const value = event.currentTarget.value;
                        setSaved(false);
                        setDates((old) => ({ ...old, from: value }));
                        setFieldErrors((old) => ({ ...old, effectiveFrom: undefined, body: undefined }));
                      }} />
                    {fieldErrors.effectiveFrom && <span id={fromErrorId} role="alert" className={styles.fieldError}>{fieldErrors.effectiveFrom}</span>}
                  </div>
                )}
                <div className={styles.filterField}>
                  <label htmlFor={toId}>Kết thúc hiệu lực</label>
                  <input id={toId} type={unlimited ? 'text' : 'datetime-local'}
                    placeholder={unlimited ? 'Chưa đặt thời điểm kết thúc' : undefined}
                    value={unlimited ? '' : to} disabled={unlimited}
                    aria-invalid={Boolean(fieldErrors.effectiveTo)}
                    aria-describedby={fieldErrors.effectiveTo ? toErrorId : undefined}
                    onChange={(event) => editEnd(event.currentTarget.value, false)} />
                  <label className={styles.inlineCheck}>
                    <input type="checkbox" checked={unlimited} onChange={(event) => editEnd(to, event.currentTarget.checked)} />
                    Không giới hạn thời gian
                  </label>
                  {fieldErrors.effectiveTo && <span id={toErrorId} role="alert" className={styles.fieldError}>{fieldErrors.effectiveTo}</span>}
                </div>
              </div>
            </fieldset>
          )}

          {readOnly && action !== 'revoke' && (
            <section className={styles.formStack} aria-label="Phân rã hiệu lực quyền">
              {[
                { label: isScheduled ? 'Quyền dự kiến' : 'Quyền đang hiệu lực', codes: isScheduled ? breakdown.projectedPermissions : breakdown.effectivePermissions },
                { label: 'Chặn riêng', codes: breakdown.deniedPermissions },
                { label: 'Tắt toàn hệ thống', codes: breakdown.killSwitchedPermissions },
                { label: 'Chặn ngoài mẫu hiện tại', codes: breakdown.inactiveDeniedPermissions },
                { label: 'Mẫu quyền hiện hành', codes: breakdown.templatePermissions },
              ].map(({ label, codes }) => ({ label, codes: codes.filter(isAdminPermissionVisible) })).map(({ label, codes }) => (
                <div key={label} className={styles.modalSection}>
                  <h3 className={styles.modalSectionTitle}>{label} ({codes.length})</h3>
                  <span className={styles.cellSub}>{codes.map(permissionDisplayLabel).join(' · ') || 'Không có'}</span>
                </div>
              ))}
            </section>
          )}

          {isEditingPermissions && (
            <section className={styles.modalSection} aria-label="Ngoại lệ cá nhân">
              <h3 className={styles.modalSectionTitle}>Giới hạn quyền của lượt cấp này</h3>
              <p className={editorStyles.description}>Bỏ chọn để chặn trong lượt này. Người dùng vẫn có quyền nếu được cấp từ lượt khác. Quyền đang tắt toàn hệ thống vẫn bị chặn.</p>
              {templateChanged && (
                <InlineBanner tone="warning" title="Mẫu quyền đã thay đổi"
                  action={<button type="button" className={secondaryButton} disabled={loading} onClick={reloadDetail}>Tải lại bản mới nhất</button>}>
                  Tải lại lượt cấp và mẫu quyền để tiếp tục đối chiếu. Lý do và các quyền đã chọn được giữ để kiểm tra lại.
                </InlineBanner>
              )}
              {!currentTemplate ? (
                <StatePanel loading={templateError == null} error={templateError} onRetry={reloadTemplate} />
              ) : (
                <>
                  {removedDraftEdits.length > 0 && (
                    <InlineBanner tone="warning" title="Một số quyền đã đổi cấu hình">
                      Các điều chỉnh sau không còn áp dụng trong mẫu hiện tại: {removedDraftEdits.map(([code]) => permissionDisplayLabel(code)).join(' · ')}.
                    </InlineBanner>
                  )}
                  <fieldset className={editorStyles.editFields} disabled={busy || loading || loadError != null || templateChanged}>
                    <legend className={styles.fieldLabel}>Quyền trong mẫu</legend>
                    <div className={editorStyles.permissionList}>
                      {templatePermissions.map((permission) => {
                        const code = permission.permissionCode;
                        const disabledBySwitch = !permission.permissionActive || breakdown.killSwitchedPermissions.includes(code);
                        return (
                          <div key={code} className={editorStyles.permissionRow}>
                            <label className={styles.permCheckLabel}>
                              <input type="checkbox" checked={permission.locked || !denied.has(code)} disabled={permission.locked}
                                onChange={(event) => changePermission(code, !event.currentTarget.checked)} />
                              <span className={styles.cellStack}>
                                <span className={styles.cellPrimary}>{permissionDisplayLabel(code)}</span>
                                <span className={styles.cellSub}><span translate="no">{code}</span> · {scopeLabel(permission.requiredScope)} · {permission.readOnly ? 'Chỉ đọc' : 'Có thao tác ghi'}</span>
                              </span>
                            </label>
                            <span className={styles.pillRow}>
                              {permission.locked && <StatusTag tone="prot" label="Bảo vệ" />}
                              {disabledBySwitch && <StatusTag tone="err" label="Tắt khẩn cấp" />}
                            </span>
                          </div>
                        );
                      })}
                    </div>
                  </fieldset>
                  {inactiveDenied.length > 0 && (
                    <fieldset className={editorStyles.editFields} disabled={busy || loading || loadError != null || templateChanged}>
                      <legend className={styles.fieldLabel}>Quyền bị chặn ngoài mẫu</legend>
                      <p className={editorStyles.description}>Giữ dấu chọn để tiếp tục chặn nếu quyền được thêm lại vào mẫu.</p>
                      <div className={editorStyles.permissionList}>
                        {inactiveDenied.map((code) => (
                          <label key={code} className={editorStyles.permissionRow + ' ' + styles.permCheckLabel}>
                            <input type="checkbox" checked={denied.has(code)} onChange={(event) => changePermission(code, event.currentTarget.checked)} />
                            <span className={styles.cellStack}>
                              <span className={styles.cellPrimary}>Giữ chặn riêng</span>
                              <span className={styles.mono} translate="no">{code}</span>
                            </span>
                          </label>
                        ))}
                      </div>
                    </fieldset>
                  )}
                  {permissionChanges.length > 0 && (
                    <section aria-label="Thay đổi sẽ lưu">
                      <h4 className={styles.modalSectionTitle}>Thay đổi sẽ lưu</h4>
                      <ul className={styles.codeList}>{permissionChanges.map(({ code, deny }) => (
                        <li key={code}>{deny ? 'Chặn trong lượt này' : 'Bỏ chặn trong lượt này'} · {permissionDisplayLabel(code)}</li>
                      ))}</ul>
                    </section>
                  )}
                </>
              )}
            </section>
          )}

          {!readOnly && (
            <ReasonField label="Lý do thực hiện" value={reason} error={fieldErrors.reason} disabled={busy}
              placeholder={isRevoking ? 'Ví dụ: Đã bàn giao công việc cho cán bộ khác.' : isEditingDates ? 'Ví dụ: Gia hạn theo quyết định phân công.' : 'Ví dụ: Cập nhật theo nhiệm vụ được giao.'}
              onChange={(value) => {
                setSaved(false);
                setReason(value);
                setFieldErrors((old) => ({ ...old, reason: undefined }));
              }} />
          )}
        </form>
      )}
    </GrantActionDrawer>
  );
}
