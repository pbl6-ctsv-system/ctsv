import { useCallback, useEffect, useId, useMemo, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { Button } from '../../../shared/ui/Button';
import { Icon } from '../../../shared/ui/Icon';
import {
  getGrant,
  getRoleTemplate,
  revokeGrant,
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
  toLocalDateTimeInput,
  validateGrantWindow,
} from './authzAdminModel';
import type { GrantDetailResponse, RoleTemplateResponse } from './authzAdminTypes';
import styles from './AuthzAdmin.module.css';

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
  onClose,
  onChanged,
}: {
  client: AuthClient;
  grantId: string;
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
    if (!roleCode || !moduleCode || detailStatus === 'ENDED') {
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
  }, [client, roleCode, moduleCode, detailStatus, templateReloadTick]);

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
      description: `Cập nhật thời hạn bản cấp ${detail.roleName} (${moduleLabel(detail.moduleCode)}) của ${targetName}. Các mục bỏ tích (DENY) hiện có được giữ nguyên.`,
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
      title: 'Xác nhận cập nhật mục bỏ tích (DENY)',
      description: `Áp dụng ${nextDenied.length} mục bỏ tích riêng trên bản cấp ${detail.roleName} (${moduleLabel(detail.moduleCode)}) của ${targetName}. Hiệu lực áp dụng tức thì mà không đăng xuất người dùng.`,
      confirmLabel: 'Lưu mục bỏ tích',
      variant: 'primary',
      run: (reasonText) =>
        updateGrantDeniedPermissions(client, detail.grantId, etag, nextDenied, reasonText),
    });
  }

  function openRevokeConfirm() {
    if (!detail) {
      return;
    }
    const isScheduled = detail.effectiveBreakdown.grantStatus === 'SCHEDULED';
    const targetName = displayIdentityName(detail.fullName, detail.email, detail.userId);
    setNotice(null);
    setPendingAction({
      title: isScheduled ? 'Xác nhận hủy lịch cấp quyền' : 'Xác nhận thu hồi bản cấp quyền',
      description: isScheduled
        ? `Hủy lịch cấp ${detail.roleName} (${moduleLabel(detail.moduleCode)}) của ${targetName} (đóng khoảng rỗng tại ngày bắt đầu). Lịch sử vẫn được lưu giữ.`
        : `Thu hồi mềm bản cấp ${detail.roleName} (${moduleLabel(detail.moduleCode)}) của ${targetName}. Quyền bị thu hồi ở request kế tiếp mà không bắt đăng xuất.`,
      confirmLabel: isScheduled ? 'Hủy lịch cấp' : 'Thu hồi quyền',
      variant: 'danger',
      run: (reasonText) => revokeGrant(client, detail.grantId, etag, reasonText),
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

  return (
    <AdminDialog
      title={detail ? `Chi tiết bản cấp #${detail.grantId}` : 'Chi tiết bản cấp quyền'}
      size="lg"
      busy={Boolean(pendingAction)}
      onClose={onClose}
      footer={
        <>
          <Button variant="secondary" disabled={loading} onClick={triggerReloadAll}>
            <Icon name="refresh" size={14} /> Tải lại
          </Button>
          <Button variant="primary" onClick={onClose}>
            Đóng
          </Button>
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
                {detail.email ?? '—'} · {detail.roleName} ({detail.roleCode}) ·{' '}
                {moduleLabel(detail.moduleCode)}
              </span>
            </div>
            <GrantStatusBadge status={grantStatus} />
          </div>

          {notice && <InlineBanner tone={notice.tone} title={notice.text} />}

          {isEnded && (
            <InlineBanner tone="info" title="Lượt cấp đã kết thúc · Chỉ đọc toàn phần">
              <span>Lượt cấp đã kết thúc không thể mở lại; hãy tạo lượt cấp mới.</span>
            </InlineBanner>
          )}
          {isScheduled && (
            <InlineBanner tone="warning" title="Chưa tới thời gian hiệu lực">
              <span>
                Tài khoản chưa nhận quyền từ lượt cấp này. Các quyền dự kiến được hiển thị bên dưới
                để đối chiếu.
              </span>
            </InlineBanner>
          )}

          <section className={styles.subCard} aria-label="Thời gian hiệu lực bản cấp">
            <div className={styles.subCardHeader}>
              <h3>Thời gian hiệu lực</h3>
              {!isEnded && (
                <Button
                  variant="secondary"
                  className={styles.compactBtn}
                  onClick={openDateSaveConfirm}
                >
                  Lưu thời hạn
                </Button>
              )}
            </div>
            {isEnded ? (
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
                    Không giới hạn thời gian (clearEffectiveTo)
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

          <section className={styles.formStack} aria-label="Phân rã hiệu lực quyền">
            <h3>Phân rã hiệu lực quyền</h3>
            <div className={styles.breakdownGrid}>
              <div className={styles.subCard}>
                <div className={styles.subCardHeader}>
                  <h4>{isScheduled ? 'Quyền dự kiến (projected)' : 'Quyền đang hiệu lực'}</h4>
                  <span
                    className={`${styles.badgeInline} ${isScheduled ? styles.badgeScheduled : styles.badgeActive}`}
                  >
                    {(isScheduled ? breakdown.projectedPermissions : breakdown.effectivePermissions)
                      .length}
                  </span>
                </div>
                {isScheduled && (
                  <span className={styles.fieldHint}>
                    Quyền đang hiệu lực hiện tại: 0 (chưa tới thời gian hiệu lực).
                  </span>
                )}
                {(isScheduled ? breakdown.projectedPermissions : breakdown.effectivePermissions)
                  .length === 0 ? (
                  <span className={styles.fieldHint}>Không có quyền nào.</span>
                ) : (
                  <ul className={styles.codeList}>
                    {(isScheduled
                      ? breakdown.projectedPermissions
                      : breakdown.effectivePermissions
                    ).map((code) => (
                      <li key={code} className={styles.mono}>
                        {code}
                      </li>
                    ))}
                  </ul>
                )}
              </div>

              <div className={styles.subCard}>
                <div className={styles.subCardHeader}>
                  <h4>Đang bỏ tích riêng (DENY)</h4>
                  <span className={`${styles.badgeInline} ${styles.badgeScheduled}`}>
                    {breakdown.deniedPermissions.length}
                  </span>
                </div>
                {breakdown.deniedPermissions.length === 0 ? (
                  <span className={styles.fieldHint}>Không có quyền bị bỏ tích.</span>
                ) : (
                  <ul className={styles.codeList}>
                    {breakdown.deniedPermissions.map((code) => (
                      <li key={code} className={styles.mono}>
                        {code}
                      </li>
                    ))}
                  </ul>
                )}
              </div>

              <div className={styles.subCard}>
                <div className={styles.subCardHeader}>
                  <h4>Đang tắt khẩn cấp toàn hệ thống</h4>
                  <span className={`${styles.badgeInline} ${styles.badgeDanger}`}>
                    {breakdown.killSwitchedPermissions.length}
                  </span>
                </div>
                {breakdown.killSwitchedPermissions.length === 0 ? (
                  <span className={styles.fieldHint}>Không có quyền bị tắt khẩn cấp.</span>
                ) : (
                  <ul className={styles.codeList}>
                    {breakdown.killSwitchedPermissions.map((code) => (
                      <li key={code} className={styles.mono}>
                        {code}
                      </li>
                    ))}
                  </ul>
                )}
              </div>

              <div className={styles.subCard}>
                <div className={styles.subCardHeader}>
                  <h4>Dấu bỏ tích ngoài template hiện tại</h4>
                  <span className={`${styles.badgeInline} ${styles.badgeEnded}`}>
                    {breakdown.inactiveDeniedPermissions.length}
                  </span>
                </div>
                <span className={styles.fieldHint}>
                  Bảo vệ fail-closed: giữ lại dấu bỏ tích để quyền không tự mở lại nếu mẫu vai trò
                  được bật lại sau này.
                </span>
                {breakdown.inactiveDeniedPermissions.length === 0 ? (
                  <span className={styles.fieldHint}>Không có dấu bỏ tích ngoài template.</span>
                ) : (
                  <ul className={styles.codeList}>
                    {breakdown.inactiveDeniedPermissions.map((code) => (
                      <li key={code} className={styles.mono}>
                        {code}
                      </li>
                    ))}
                  </ul>
                )}
              </div>
            </div>
          </section>

          <details>
            <summary className={styles.fieldHint}>
              Danh sách quyền mẫu hiện hành ({breakdown.templatePermissions.length} quyền)
            </summary>
            <ul className={styles.codeList}>
              {breakdown.templatePermissions.map((code) => (
                <li key={code} className={styles.mono}>
                  {code}
                </li>
              ))}
            </ul>
          </details>

          {!isEnded && (
            <section className={styles.subCard} aria-label="Điều chỉnh mục bỏ tích DENY">
              <div className={styles.subCardHeader}>
                <h3>Điều chỉnh mục bỏ tích cá nhân (DENY)</h3>
                <Button
                  variant="secondary"
                  className={styles.compactBtn}
                  disabled={!template || templateLoading || Boolean(templateError)}
                  onClick={openDenySaveConfirm}
                >
                  Lưu bỏ tích
                </Button>
              </div>
              <span className={styles.fieldHint}>
                Bỏ tích một quyền trong mẫu hiện hành để ghi ngoại lệ chặn (DENY); tích lại để xóa
                ngoại lệ chặn đó.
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
                              <span className={`${styles.cellPrimary} ${styles.mono}`}>
                                {perm.permissionCode}
                              </span>
                              <span className={styles.cellSub}>
                                Phạm vi: {scopeLabel(perm.requiredScope)}
                              </span>
                            </span>
                          </label>
                          <span className={styles.pillRow}>
                            {perm.locked && (
                              <span className={`${styles.badgeInline} ${styles.badgeProtected}`}>
                                <Icon name="lock" size={12} /> Bảo vệ
                              </span>
                            )}
                            {!perm.permissionActive && (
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
                    <div className={styles.subCard}>
                      <h4>Dấu bỏ tích ngoài template hiện tại (giữ chặn fail-closed)</h4>
                      <span className={styles.fieldHint}>
                        Các quyền dưới đây không còn trong mẫu hiện hành; giữ nguyên tích để bảo lưu
                        ngoại lệ chặn fail-closed.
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
                                  Giữ dấu bỏ tích ngoài template
                                </span>
                              </span>
                            </label>
                            <span className={`${styles.badgeInline} ${styles.badgeEnded}`}>
                              Ngoài template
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

          {!isEnded && (
            <div className={styles.dangerZone}>
              <div>
                <strong>{isScheduled ? 'Hủy lịch cấp quyền' : 'Thu hồi bản cấp quyền'}</strong>
                <p>
                  {isScheduled
                    ? 'Đóng khoảng hiệu lực ngay tại mốc bắt đầu; tài khoản sẽ không nhận vai trò này.'
                    : 'Kết thúc hiệu lực bản cấp ngay lập tức mà không xóa lịch sử và không đăng xuất người dùng.'}
                </p>
              </div>
              <Button variant="danger" onClick={openRevokeConfirm}>
                {isScheduled ? 'Hủy lịch cấp' : 'Thu hồi quyền'}
              </Button>
            </div>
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
