import {
  SideInspector,
  StatusTag,
  kitStyles,
  type StatusTagTone,
} from '../../../shared/ui/kit';
import {
  GRANT_STATUS_LABELS,
  displayIdentityName,
  formatViDateTime,
  moduleLabel,
} from './authzAdminModel';
import type {
  GrantDetailResponse,
  GrantStatus,
  GrantSummaryResponse,
} from './authzAdminTypes';
import edStyles from './AuthzAdminEditorial.module.css';

function grantStatusTone(status: GrantStatus): StatusTagTone {
  return status === 'ACTIVE' ? 'ok' : status === 'SCHEDULED' ? 'warn' : 'muted';
}

export function GrantInspector({
  grant,
  detail,
  loading,
  error,
  onRetry,
  onClose,
  onOpenDetail,
  onOpenEffective,
}: {
  grant: GrantSummaryResponse;
  detail: GrantDetailResponse | null;
  loading: boolean;
  error: unknown;
  onRetry: () => void;
  onClose: () => void;
  onOpenDetail: (grantId: string) => void;
  onOpenEffective: (userId: string) => void;
}) {
  // Strictly bind detail to the currently selected grant so stale data from a prior row never leaks
  const activeDetail = detail && detail.grantId === grant.grantId ? detail : null;
  const shownName = displayIdentityName(
    activeDetail?.fullName ?? grant.fullName,
    activeDetail?.email ?? grant.email,
    grant.userId,
  );
  const shownEmail = activeDetail?.email ?? grant.email;
  const shownStatus = activeDetail?.effectiveBreakdown.grantStatus ?? grant.grantStatus;
  const deniedCodes = activeDetail?.effectiveBreakdown.deniedPermissions ?? [];
  const inactiveDeniedCodes = activeDetail?.effectiveBreakdown.inactiveDeniedPermissions ?? [];
  const killSwitchedCodes = activeDetail?.effectiveBreakdown.killSwitchedPermissions ?? [];
  const effectiveCodes = activeDetail?.effectiveBreakdown.effectivePermissions ?? [];
  const projectedCodes = activeDetail?.effectiveBreakdown.projectedPermissions ?? [];

  return (
    <SideInspector
      ariaLabel={`Chi tiết và thao tác nhanh cho ${shownName}`}
      focusKey={grant.grantId}
      title={shownName}
      subtitle={`User #${grant.userId} · ${grant.moduleCode}`}
      statusBadge={
        <StatusTag
          tone={grantStatusTone(shownStatus)}
          label={GRANT_STATUS_LABELS[shownStatus] ?? shownStatus}
        />
      }
      loading={loading}
      error={error}
      onRetry={onRetry}
      onClose={onClose}
      footer={
        <>
          <button
            type="button"
            className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnFull}`}
            onClick={() => onOpenEffective(grant.userId)}
          >
            Xem quyền hiệu lực đầy đủ
          </button>

          {shownStatus === 'ENDED' ? (
            <button
              type="button"
              className={`${kitStyles.btn} ${kitStyles.btnPrimary} ${kitStyles.btnFull}`}
              onClick={() => onOpenDetail(grant.grantId)}
            >
              Xem chi tiết
            </button>
          ) : (
            <div className={edStyles.inspectorActionGrid}>
              <button
                type="button"
                className={`${kitStyles.btn} ${kitStyles.btnPrimary}`}
                onClick={() => onOpenDetail(grant.grantId)}
              >
                {shownStatus === 'SCHEDULED' ? 'Điều chỉnh · Lịch cấp' : 'Điều chỉnh · Gia hạn'}
              </button>
              <button
                type="button"
                className={`${kitStyles.btn} ${kitStyles.btnDangerGhost}`}
                onClick={() => onOpenDetail(grant.grantId)}
              >
                {shownStatus === 'SCHEDULED' ? 'Hủy lịch cấp' : 'Thu hồi quyền'}
              </button>
            </div>
          )}
        </>
      }
    >
      <dl className={kitStyles.inspectorDl}>
        <div className={kitStyles.inspectorDlRow}>
          <dt>Vai trò</dt>
          <dd>{activeDetail?.roleName ?? grant.roleName}</dd>
        </div>
        <div className={kitStyles.inspectorDlRow}>
          <dt>Phân hệ</dt>
          <dd>{moduleLabel(grant.moduleCode)}</dd>
        </div>
        <div className={kitStyles.inspectorDlRow}>
          <dt>Phạm vi</dt>
          <dd>Toàn trường</dd>
        </div>
        <div className={kitStyles.inspectorDlRow}>
          <dt>Bắt đầu</dt>
          <dd className={kitStyles.tabular}>
            {formatViDateTime(activeDetail?.effectiveFrom ?? grant.effectiveFrom)}
          </dd>
        </div>
        <div className={kitStyles.inspectorDlRow}>
          <dt>Kết thúc</dt>
          <dd className={kitStyles.tabular}>
            {formatViDateTime(activeDetail?.effectiveTo ?? grant.effectiveTo)}
          </dd>
        </div>
        {shownEmail && (
          <div className={kitStyles.inspectorDlRow}>
            <dt>Email hồ sơ</dt>
            <dd className={kitStyles.mono} translate="no">
              {shownEmail}
            </dd>
          </div>
        )}
        {activeDetail && (
          <div className={kitStyles.inspectorDlRow}>
            <dt>{shownStatus === 'SCHEDULED' ? 'Dự kiến hiệu lực' : 'Quyền hiệu lực'}</dt>
            <dd className={kitStyles.tabular}>
              {shownStatus === 'SCHEDULED'
                ? `${projectedCodes.length} quyền`
                : `${effectiveCodes.length} quyền`}
            </dd>
          </div>
        )}
      </dl>

      <div className={kitStyles.inspectorSection}>
        <div className={kitStyles.inspectorSectionHead}>
          <span>Ngoại lệ bỏ tích trên bản cấp</span>
          {shownStatus !== 'ENDED' && (
            <button
              type="button"
              className={kitStyles.rowTriggerBtn}
              onClick={() => onOpenDetail(grant.grantId)}
            >
              Điều chỉnh
            </button>
          )}
        </div>

        {deniedCodes.length === 0 && inactiveDeniedCodes.length === 0 ? (
          <p className={edStyles.inspectorMuted}>Áp dụng đủ 100% quyền mẫu hiện hành.</p>
        ) : (
          <div className={edStyles.denyList}>
            {deniedCodes.map((code) => (
              <div key={code} className={edStyles.denyItem}>
                <span className={edStyles.denyItemCode} translate="no">
                  {code}
                </span>
                <span className={edStyles.denyItemTag}>Đã bỏ tích</span>
              </div>
            ))}
            {inactiveDeniedCodes.map((code) => (
              <div key={code} className={edStyles.denyItem}>
                <span className={edStyles.denyItemCode} translate="no">
                  {code}
                </span>
                <span className={edStyles.denyItemTag}>Cũ / đã tắt</span>
              </div>
            ))}
          </div>
        )}
      </div>

      {killSwitchedCodes.length > 0 && (
        <div className={kitStyles.inspectorSection}>
          <div className={kitStyles.inspectorSectionHead}>
            <span>Đang bị tắt khẩn cấp toàn cổng ({killSwitchedCodes.length})</span>
          </div>
          <div className={edStyles.permList}>
            {killSwitchedCodes.map((code) => (
              <span key={code} className={edStyles.permChip} translate="no">
                {code}
              </span>
            ))}
          </div>
        </div>
      )}
    </SideInspector>
  );
}
