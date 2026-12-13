import { useCallback, useEffect, useId, useMemo, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { Button } from '../../../shared/ui/Button';
import { Icon } from '../../../shared/ui/Icon';
import {
  getGrant,
  getRoleTemplate,
  updateGrant,
  updateGrantDeniedPermissions,
  type EntityWithEtag,
} from './authzAdminApi';
import {
  AdminDialog,
  ConfirmReasonDialog,
  GrantStatusBadge,
  InlineBanner,
  StatePanel,
} from './AuthzAdminComponents';
import {
  buildUpdateGrantPayload,
  displayIdentityName,
  formatViDateTime,
  moduleLabel,
  scopeLabel,
  permissionDisplayLabel,
  toLocalDateTimeInput,
  validateGrantWindow,
} from './authzAdminModel';
import type { GrantDetailResponse, RoleTemplateResponse } from './authzAdminTypes';
import styles from './AuthzAdmin.module.css';

export type GrantAction = 'view' | 'dates' | 'permissions';

interface PendingGrantAction {
  title: string;
  description: string;
  confirmLabel: string;
  variant: 'primary' | 'danger';
  run: (reason: string) => Promise<EntityWithEtag<GrantDetailResponse>>;
}

export function GrantDetailModal({
  client,
  grantId,
  action,
  onClose,
  onChanged,
}: {
  client: AuthClient;
  grantId: string;
  action: GrantAction;
  onClose: () => void;
  onChanged: () => void;
}) {
  const fromId = useId();
  const fromHintId = useId();
  const fromErrorId = useId();
  const toId = useId();
  const toErrorId = useId();

  const [detail, setDetail] = useState<GrantDetailResponse | null>(null);
  const [etag, setEtag] = useState<string>('');
  const [loading, setLoading] = useState<boolean>(true);
  const [loadError, setLoadError] = useState<unknown>(null);
  const [detailReloadTick, setDetailReloadTick] = useState<number>(0);

  const [template, setTemplate] = useState<RoleTemplateResponse | null>(null);
  const [templateLoading, setTemplateLoading] = useState<boolean>(false);
  const [templateError, setTemplateError] = useState<unknown>(null);
  const [templateReloadTick, setTemplateReloadTick] = useState<number>(0);

  const [fromLocal, setFromLocal] = useState<string>('');
  const [toLocal, setToLocal] = useState<string>('');
  const [unlimited, setUnlimited] = useState<boolean>(true);
  const [dateErrors, setDateErrors] = useState<{ effectiveFrom?: string; effectiveTo?: string }>({});
  const [deniedSet, setDeniedSet] = useState<Set<string>>(() => new Set());
  const [notice, setNotice] = useState<{ tone: 'success' | 'info'; text: string } | null>(null);
  const [pendingAction, setPendingAction] = useState<PendingGrantAction | null>(null);

  const syncFormFromDetail = useCallback((next: GrantDetailResponse, nextEtag: string) => {
    setDetail(next);
    setEtag(nextEtag);
    setFromLocal(toLocalDateTimeInput(next.effectiveFrom));
    setToLocal(next.effectiveTo ? toLocalDateTimeInput(next.effectiveTo) : '');
    setUnlimited(next.effectiveTo === null);
    setDateErrors({});
    setDeniedSet(
      new Set([
        ...next.effectiveBreakdown.deniedPermissions,
        ...next.effectiveBreakdown.inactiveDeniedPermissions,
      ]),
    );
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setLoadError(null);
    getGrant(client, grantId, controller.signal)
      .then((res) => {
        if (!controller.signal.aborted) {
          syncFormFromDetail(res.data, res.etag);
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
  }, [client, grantId, detailReloadTick, syncFormFromDetail]);

  const roleCode = detail?.roleCode ?? '';
  const moduleCode = detail?.moduleCode ?? '';
  const detailStatus = detail?.effectiveBreakdown.grantStatus ?? 'ENDED';

  useEffect(() => {
    if (action !== 'permissions' || !roleCode || !moduleCode || detailStatus === 'ENDED') {
      return;
    }
    const controller = new AbortController();
    setTemplateLoading(true);
    setTemplateError(null);
    getRoleTemplate(client, roleCode, moduleCode, controller.signal)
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
  }, [action, client, roleCode, moduleCode, detailStatus, templateReloadTick]);

  const triggerReloadAll = useCallback(() => {
    setDetailReloadTick((t) => t + 1);
    setTemplateReloadTick((t) => t + 1);
  }, []);

  function openDateSaveConfirm() {
    if (!detail) {
      return;
    }
    const errs = validateGrantWindow({
      effectiveFromLocal: fromLocal,
      effectiveToLocal: toLocal,
      unlimited,
    });
    setDateErrors(errs);
    if (Object.keys(errs).length > 0) {
      return;
    }
    const previewPayload = buildUpdateGrantPayload({
      grant: {
        effectiveFrom: detail.effectiveFrom,
        effectiveTo: detail.effectiveTo,
        grantStatus: detail.effectiveBreakdown.grantStatus,
      },
      nextFromLocal: fromLocal,
      nextToLocal: toLocal,
      unlimited,
      reason: 'preview',
    });
    if (!previewPayload) {
      setNotice({ tone: 'info', text: 'Chưa có thay đổi thời hạn nào để lưu.' });
      return;
    }
    setNotice(null);
    const targetName = displayIdentityName(detail.fullName, detail.email, detail.userId);
    setPendingAction({
      title: 'Xác nhận cập nhật thời hạn hiệu lực',
      description: `Cập nhật thời hạn bản cấp ${detail.roleName} (${moduleLabel(detail.moduleCode)}) của ${targetName}. Các ngoại lệ hiện có được giữ nguyên.`,
      confirmLabel: 'Lưu thời hạn',
      variant: 'primary',
      run: async (reasonText) => {
        const finalPayload = buildUpdateGrantPayload({
          grant: {
            effectiveFrom: detail.effectiveFrom,
            effectiveTo: detail.effectiveTo,
            grantStatus: detail.effectiveBreakdown.grantStatus,
          },
          nextFromLocal: fromLocal,
          nextToLocal: toLocal,
          unlimited,
          reason: reasonText,
        });
        if (!finalPayload) {
          throw new Error('Không có thay đổi thời hạn để lưu.');
        }
        return updateGrant(client, detail.grantId, etag, finalPayload);
      },
    });
  }

  function openDenySaveConfirm() {
    if (!detail) {
      return;
    }
    setNotice(null);
    const nextDenied = Array.from(deniedSet).sort();
    const targetName = displayIdentityName(detail.fullName, detail.email, detail.userId);
    setPendingAction({
      title: 'Xác nhận điều chỉnh quyền',
      description: `Áp dụng ${nextDenied.length} ngoại lệ cá nhân trên bản cấp ${detail.roleName} (${moduleLabel(detail.moduleCode)}) của ${targetName}. Quyền được áp dụng theo thời hạn và trạng thái của hệ thống.`,
      confirmLabel: 'Lưu thay đổi',
      variant: 'primary',
      run: (reasonText) =>
        updateGrantDeniedPermissions(client, detail.grantId, etag, nextDenied, reasonText),
    });
  }

  const breakdown = detail?.effectiveBreakdown ?? null;
  const grantStatus = breakdown?.grantStatus ?? 'ENDED';
  const isEnded = grantStatus === 'ENDED';
  const isScheduled = grantStatus === 'SCHEDULED';
  const activeTemplatePerms = useMemo(
    () => (template?.permissions ?? []).filter((p) => p.granted || p.locked),
    [template],
  );

  const editDates = action === 'dates' && !isEnded;
  const editPermissions = action === 'permissions' && !isEnded;
  const readOnly = action === 'view' || isEnded;

  return (
    <AdminDialog
      title={editDates ? 'Điều chỉnh thời hạn' : editPermissions ? 'Điều chỉnh quyền' : `Chi tiết bản cấp #${grantId}`}
      size={editDates ? 'md' : 'lg'}
      busy={Boolean(pendingAction)}
      onClose={onClose}
      footer={
        <>
          <Button variant="secondary" disabled={loading} onClick={triggerReloadAll}>
            <Icon name="refresh" size={14} /> Tải lại
          </Button>
          <Button variant="secondary" onClick={onClose}>Đóng</Button>
          {!loading && !loadError && editDates && (
            <Button variant="primary" onClick={openDateSaveConfirm}>Lưu thời hạn</Button>
          )}
          {!loading && !loadError && editPermissions && (
            <Button variant="primary" disabled={!template || templateLoading || Boolean(templateError)} onClick={openDenySaveConfirm}>
              Lưu điều chỉnh
            </Button>
          )}
        </>
      }
    >
      {loading || loadError || !detail || !breakdown ? (
        <StatePanel loading={loading} error={loadError} onRetry={triggerReloadAll} />
      ) : (
        <div className={styles.formStack}>
          <div className={styles.toolbar}>
            <div className={styles.cellStack}>
              <strong className={styles.cellPrimary}>
                {displayIdentityName(detail.fullName, detail.email, detail.userId)}
              </strong>
              <span className={styles.cellSub}>
                {detail.email ?? '—'} · {detail.roleName} ·{' '}
                {moduleLabel(detail.moduleCode)}
              </span>
            </div>
            <GrantStatusBadge status={grantStatus} />
          </div>

          {notice && <InlineBanner tone={notice.tone} title={notice.text} />}

          {isEnded && (
            <InlineBanner tone="info" title="Lượt cấp đã kết thúc · Chỉ đọc toàn phần">
              <span>Lượt cấp đã kết thúc không thể mở lại. Hãy tạo lượt cấp mới.</span>
            </InlineBanner>
          )}
          {isScheduled && (
            <InlineBanner tone="warning" title="Chưa tới thời gian hiệu lực">
              <span>
                Tài khoản chưa nhận quyền từ lượt cấp này.
              </span>
            </InlineBanner>
          )}

          {!editPermissions && (
            <section className={styles.modalSection} aria-label="Thời gian hiệu lực bản cấp">
              {readOnly ? (
                <div className={styles.formGrid}>
                  <div className={styles.cellStack}>
                    <span className={styles.cellSub}>Bắt đầu hiệu lực</span>
                    <strong>{formatViDateTime(detail.effectiveFrom)}</strong>
                  </div>
                  <div className={styles.cellStack}>
                    <span className={styles.cellSub}>Kết thúc hiệu lực</span>
                    <strong>{formatViDateTime(detail.effectiveTo)}</strong>
                  </div>
                </div>
              ) : (
                <div className={styles.formGrid}>
                  <div className={styles.filterField}>
                    <label htmlFor={fromId}>Bắt đầu hiệu lực</label>
                    <input
                      id={fromId}
                      type="datetime-local"
                      value={fromLocal}
                      disabled={!isScheduled}
                      aria-invalid={Boolean(dateErrors.effectiveFrom)}
                      aria-describedby={
                        [
                          !isScheduled ? fromHintId : '',
                          dateErrors.effectiveFrom ? fromErrorId : '',
                        ]
                          .filter(Boolean)
                          .join(' ') || undefined
                      }
                      onChange={(e) => {
                        setFromLocal(e.currentTarget.value);
                        setDateErrors((prev) => ({ ...prev, effectiveFrom: undefined }));
                      }}
                    />
                    {!isScheduled && (
                      <span id={fromHintId} className={styles.fieldHint}>
                        Bản cấp đang hiệu lực khóa ô ngày bắt đầu.
                      </span>
                    )}
                    {dateErrors.effectiveFrom && (
                      <span id={fromErrorId} role="alert" className={styles.fieldError}>
                        {dateErrors.effectiveFrom}
                      </span>
                    )}
                  </div>
                  <div className={styles.filterField}>
                    <label htmlFor={toId}>Kết thúc hiệu lực</label>
                    <input
                      id={toId}
                      type="datetime-local"
                      value={toLocal}
                      disabled={unlimited}
                      aria-invalid={Boolean(dateErrors.effectiveTo)}
                      aria-describedby={dateErrors.effectiveTo ? toErrorId : undefined}
                      onChange={(e) => {
                        setToLocal(e.currentTarget.value);
                        setDateErrors((prev) => ({ ...prev, effectiveTo: undefined }));
                      }}
                    />
                    <label className={styles.inlineCheck}>
                      <input
                        type="checkbox"
                        checked={unlimited}
                        onChange={(e) => {
                          const nextUnlimited = e.currentTarget.checked;
                          setUnlimited(nextUnlimited);
                          if (nextUnlimited) {
                            setToLocal('');
                            setDateErrors((prev) => ({ ...prev, effectiveTo: undefined }));
                          }
                        }}
                      />
                      Không giới hạn thời gian
                    </label>
                    {dateErrors.effectiveTo && (
                      <span id={toErrorId} role="alert" className={styles.fieldError}>
                        {dateErrors.effectiveTo}
                      </span>
                    )}
                  </div>
                </div>
              )}
            </section>
          )}

          {readOnly && (
            <section className={styles.formStack} aria-label="Phân rã hiệu lực quyền">
              {[
                { label: isScheduled ? 'Quyền dự kiến' : 'Quyền đang hiệu lực', codes: isScheduled ? breakdown.projectedPermissions : breakdown.effectivePermissions },
                { label: 'Chặn riêng', codes: breakdown.deniedPermissions },
                { label: 'Tắt toàn hệ thống', codes: breakdown.killSwitchedPermissions },
                { label: 'Chặn ngoài mẫu hiện tại', codes: breakdown.inactiveDeniedPermissions },
                { label: 'Mẫu quyền hiện hành', codes: breakdown.templatePermissions },
              ].map(({ label, codes }) => (
                <div key={label} className={styles.modalSection}>
                  <h3 className={styles.modalSectionTitle}>{label} ({codes.length})</h3>
                  <span className={styles.cellSub}>{codes.map(permissionDisplayLabel).join(' · ') || 'Không có'}</span>
                </div>
              ))}
            </section>
          )}

          {editPermissions && (
            <section className={styles.modalSection} aria-label="Ngoại lệ cá nhân">
              <span className={styles.fieldHint}>
                Bỏ chọn để chặn riêng. Chọn lại để áp dụng theo mẫu. Quyền đang tắt toàn hệ thống vẫn bị chặn.
              </span>
              {templateLoading || templateError ? (
                <StatePanel
                  loading={templateLoading}
                  error={templateError}
                  onRetry={() => setTemplateReloadTick((t) => t + 1)}
                />
              ) : (
                <div className={styles.formStack}>
                  <div className={styles.permList}>
                    {activeTemplatePerms.map((perm) => {
                      const isChecked = perm.locked || !deniedSet.has(perm.permissionCode);
                      return (
                        <div
                          key={perm.permissionCode}
                          className={`${styles.permRow} ${perm.locked ? styles.permRowMuted : ''}`}
                        >
                          <label className={styles.permCheckLabel}>
                            <input
                              type="checkbox"
                              checked={isChecked}
                              disabled={perm.locked}
                              onChange={(e) => {
                                const checked = e.currentTarget.checked;
                                setDeniedSet((prev) => {
                                  const next = new Set(prev);
                                  if (checked) {
                                    next.delete(perm.permissionCode);
                                  } else {
                                    next.add(perm.permissionCode);
                                  }
                                  return next;
                                });
                              }}
                            />
                            <span className={styles.cellStack}>
                              <span className={styles.cellPrimary}>
                                {permissionDisplayLabel(perm.permissionCode)}
                              </span>
                              <span className={styles.cellSub}>
                                <span translate="no">{perm.permissionCode}</span> · {scopeLabel(perm.requiredScope)}
                              </span>
                            </span>
                          </label>
                          <span className={styles.pillRow}>
                            {perm.locked && (
                              <span className={`${styles.badgeInline} ${styles.badgeProtected}`}>
                                <Icon name="lock" size={12} /> Bảo vệ
                              </span>
                            )}
                            {(!perm.permissionActive || breakdown.killSwitchedPermissions.includes(perm.permissionCode)) && (
                              <span className={`${styles.badgeInline} ${styles.badgeDanger}`}>
                                Tắt khẩn cấp
                              </span>
                            )}
                          </span>
                        </div>
                      );
                    })}
                  </div>

                  {breakdown.inactiveDeniedPermissions.length > 0 && (
                    <div className={styles.modalSection}>
                      <h4 className={styles.modalSectionTitle}>Quyền bị chặn ngoài mẫu</h4>
                      <span className={styles.fieldHint}>
                        Giữ dấu chọn để tiếp tục chặn nếu quyền được thêm lại vào mẫu.
                      </span>
                      <div className={styles.permList}>
                        {breakdown.inactiveDeniedPermissions.map((code) => (
                          <div key={code} className={`${styles.permRow} ${styles.permRowMuted}`}>
                            <label className={styles.permCheckLabel}>
                              <input
                                type="checkbox"
                                checked={deniedSet.has(code)}
                                onChange={(e) => {
                                  const keepDenied = e.currentTarget.checked;
                                  setDeniedSet((prev) => {
                                    const next = new Set(prev);
                                    if (keepDenied) {
                                      next.add(code);
                                    } else {
                                      next.delete(code);
                                    }
                                    return next;
                                  });
                                }}
                              />
                              <span className={styles.cellStack}>
                                <span className={`${styles.cellPrimary} ${styles.mono}`}>
                                  {code}
                                </span>
                                <span className={styles.cellSub}>
                                  Giữ chặn riêng
                                </span>
                              </span>
                            </label>
                            <span className={`${styles.badgeInline} ${styles.badgeEnded}`}>
                              Ngoài mẫu
                            </span>
                          </div>
                        ))}
                      </div>
                    </div>
                  )}
                </div>
              )}
            </section>
          )}

        </div>
      )}

      {pendingAction && (
        <ConfirmReasonDialog
          title={pendingAction.title}
          description={pendingAction.description}
          confirmLabel={pendingAction.confirmLabel}
          confirmVariant={pendingAction.variant}
          onConfirm={async (reasonText) => {
            const updated = await pendingAction.run(reasonText);
            syncFormFromDetail(updated.data, updated.etag);
            setPendingAction(null);
            setNotice({ tone: 'success', text: 'Đã lưu thay đổi bản cấp quyền thành công.' });
            onChanged();
          }}
          onReloadConflict={triggerReloadAll}
          onClose={() => setPendingAction(null)}
        />
      )}
    </AdminDialog>
  );
}
