import { isAdminPermissionVisible } from './permissionVisibility.mjs';
import { useState, type ReactNode } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { ConfirmReasonDialog } from './AuthzAdminComponents';
import { revokeGrant, updateGrantDeniedPermissions } from './authzAdminApi';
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
  permissionDisplayLabel,
} from './authzAdminModel';
import type {
  GrantDetailResponse,
  GrantStatus,
  GrantSummaryResponse,
} from './authzAdminTypes';
import type { GrantAction } from './GrantDetailModal';
import edStyles from './AuthzAdminEditorial.module.css';

function grantStatusTone(status: GrantStatus): StatusTagTone {
  return status === 'ACTIVE' ? 'ok' : status === 'SCHEDULED' ? 'warn' : 'muted';
}

export function GrantInspector({
  client,
  onChanged,
  grant,
  detail,
  loading,
  error,
  onRetry,
  onClose,
  onOpenDetail,
  onOpenEffective,
  onShowHistory,
  fromPerson = false,
  returnAction,
}: {
  client: AuthClient;
  onChanged: (message: string) => void;
  grant: GrantSummaryResponse;
  detail: GrantDetailResponse | null;
  loading: boolean;
  error: unknown;
  onRetry: () => void;
  onClose: () => void;
  onOpenDetail: (action: GrantAction) => void;
  onShowHistory: (grantId: string) => void;
  onOpenEffective: (userId: string) => void;
  fromPerson?: boolean;
  returnAction?: ReactNode;
}) {
  // Strictly bind detail to the currently selected grant so stale data from a prior row never leaks
  const [confirm, setConfirm] = useState<{ target: GrantDetailResponse; restore?: string } | null>(null);
  const activeDetail = detail && detail.grantId === grant.grantId ? detail : null;
  const current = activeDetail ?? grant;
  const shownName = displayIdentityName(current.fullName, current.email, current.userId);
  const shownEmail = current.email;
  const shownStatus = activeDetail?.effectiveBreakdown.grantStatus ?? grant.grantStatus;
  const deniedCodes = (activeDetail?.effectiveBreakdown.deniedPermissions ?? []).filter(isAdminPermissionVisible);
  const inactiveDeniedCodes = (activeDetail?.effectiveBreakdown.inactiveDeniedPermissions ?? []).filter(isAdminPermissionVisible);
  const killSwitchedCodes = (activeDetail?.effectiveBreakdown.killSwitchedPermissions ?? []).filter(isAdminPermissionVisible);
  const effectiveCodes = (activeDetail?.effectiveBreakdown.effectivePermissions ?? []).filter(isAdminPermissionVisible);
  const projectedCodes = (activeDetail?.effectiveBreakdown.projectedPermissions ?? []).filter(isAdminPermissionVisible);

  const cancelling = confirm?.target.effectiveBreakdown.grantStatus === 'SCHEDULED';
  const confirmLabel = confirm?.restore ? 'Bỏ chặn riêng' : cancelling ? 'Hủy lịch cấp' : 'Thu hồi quyền';

  return (
    <SideInspector
      ariaLabel={`Chi tiết và thao tác nhanh cho ${shownName}`}
      focusKey={grant.grantId}
      title={shownName}
      subtitle={`Lượt cấp #${grant.grantId} · ${moduleLabel(grant.moduleCode)}`}
      statusBadge={
        <StatusTag
          tone={grantStatusTone(shownStatus)}
          label={GRANT_STATUS_LABELS[shownStatus] ?? 'Chưa rõ trạng thái'}
        />
      }
      loading={loading}
      error={error}
      onRetry={onRetry}
      onClose={onClose}
      footer={activeDetail && !loading && !error && (
        shownStatus === 'ENDED' ? (
          <button type="button" data-grant-action="view" className={`${kitStyles.btn} ${kitStyles.btnPrimary} ${kitStyles.btnFull}`}
            onClick={() => onOpenDetail('view')}>
            Xem chi tiết
          </button>
        ) : (
          <>
            <button type="button" data-grant-action="permissions" className={`${kitStyles.btn} ${kitStyles.btnPrimary} ${kitStyles.btnFull}`}
              onClick={() => onOpenDetail('permissions')}>
              Điều chỉnh quyền
            </button>
            <div className={edStyles.inspectorActionGrid}>
              <button type="button" data-grant-action="dates" className={`${kitStyles.btn} ${kitStyles.btnSecondary}`}
                onClick={() => onOpenDetail('dates')}>
                {shownStatus === 'SCHEDULED' ? 'Đổi lịch cấp' : 'Gia hạn'}
              </button>
              <button type="button" className={`${kitStyles.btn} ${kitStyles.btnDangerGhost}`}
                onClick={() => setConfirm({ target: activeDetail })}>
                {shownStatus === 'SCHEDULED' ? 'Hủy lịch cấp' : 'Thu hồi quyền'}
              </button>
            </div>
          </>
        )
      )}
    >
      <div className={edStyles.inspectorLinks}>
        <button type="button" className={kitStyles.rowTriggerBtn} onClick={() => onOpenEffective(grant.userId)}>
          {fromPerson ? 'Về quyền của người dùng' : 'Quyền của người này'}
        </button>
        <button type="button" className={kitStyles.rowTriggerBtn} onClick={() => onShowHistory(grant.grantId)}>
          Nhật ký lượt cấp
        </button>
        {returnAction}
      </div>
      <dl className={kitStyles.inspectorDl}>
        <div className={kitStyles.inspectorDlRow}>
          <dt>Vai trò</dt>
          <dd>{current.roleName}</dd>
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
            {formatViDateTime(current.effectiveFrom)}
          </dd>
        </div>
        <div className={kitStyles.inspectorDlRow}>
          <dt>Kết thúc</dt>
          <dd className={kitStyles.tabular}>
            {formatViDateTime(current.effectiveTo)}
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

      {shownStatus !== 'ENDED' && (
        <div className={kitStyles.inspectorSection}>
          <div className={kitStyles.inspectorSectionHead}>
            {shownStatus === 'SCHEDULED' ? 'Quyền dự kiến' : 'Quyền của lượt cấp'}
          </div>
          <p className={edStyles.inspectorNote}>
            {(shownStatus === 'SCHEDULED' ? projectedCodes : effectiveCodes).map(permissionDisplayLabel).join(' · ') || 'Không có'}
          </p>
        </div>
      )}
      <div className={kitStyles.inspectorSection}>
        <div className={kitStyles.inspectorSectionHead}>Ngoại lệ cá nhân</div>
        {deniedCodes.length === 0 && inactiveDeniedCodes.length === 0 ? (
          <p className={edStyles.inspectorMuted}>Không có quyền bị chặn riêng.</p>
        ) : (
          <div className={edStyles.denyList}>
            {deniedCodes.map((code) => (
              <div key={code} className={edStyles.denyItem}>
                <span className={edStyles.inspectorNote}>
                  {permissionDisplayLabel(code)}
                </span>
                {activeDetail && shownStatus !== 'ENDED' ? (
                  <button type="button" className={kitStyles.rowTriggerBtn}
                    aria-label={`Bỏ chặn riêng ${permissionDisplayLabel(code)}`}
                    onClick={() => setConfirm({ target: activeDetail, restore: code })}>
                    Bỏ chặn riêng
                  </button>
                ) : <span className={edStyles.denyItemTag}>Chặn riêng</span>}
              </div>
            ))}
            {inactiveDeniedCodes.map((code) => (
              <div key={code} className={edStyles.denyItem}>
                <span className={edStyles.inspectorNote}>
                  {permissionDisplayLabel(code)}
                </span>
                <span className={edStyles.denyItemTag}>Ngoài mẫu</span>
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
              <span key={code} className={edStyles.inspectorNote}>
                {permissionDisplayLabel(code)}
              </span>
            ))}
          </div>
        </div>
      )}
      {confirm && (
        <ConfirmReasonDialog
          title={`Xác nhận ${confirmLabel.toLocaleLowerCase('vi')}`}
          description={
            <>
              <strong>{shownName} · {confirm.target.roleName} · {moduleLabel(confirm.target.moduleCode)}</strong>
              <p className={edStyles.inspectorNote}>
                {confirm.restore
                  ? `${permissionDisplayLabel(confirm.restore)} sẽ theo mẫu của lượt #${confirm.target.grantId}. Quyền đang tắt toàn hệ thống vẫn bị chặn.`
                  : cancelling
                    ? `Hủy lịch bắt đầu lúc ${formatViDateTime(confirm.target.effectiveFrom)}. Các lượt cấp khác được giữ nguyên.`
                    : `Kết thúc ngay lượt cấp #${confirm.target.grantId}. Các lượt cấp khác được giữ nguyên.`}
              </p>
            </>
          }
          confirmLabel={confirmLabel}
          confirmVariant={confirm.restore ? 'primary' : 'danger'}
          onClose={() => setConfirm(null)}
          onReloadConflict={onRetry}
          onConfirm={async (reason) => {
            const { target, restore } = confirm;
            if (restore) {
              const { deniedPermissions, inactiveDeniedPermissions } = target.effectiveBreakdown;
              const remaining = [...deniedPermissions, ...inactiveDeniedPermissions].filter((code) => code !== restore);
              await updateGrantDeniedPermissions(client, target.grantId, target.etag, remaining, reason);
            } else {
              await revokeGrant(client, target.grantId, target.etag, reason);
            }
            setConfirm(null);
            onChanged(restore ? 'Đã bỏ chặn riêng.' : cancelling ? 'Đã hủy lịch cấp.' : 'Đã thu hồi lượt cấp.');
          }}
        />
      )}
    </SideInspector>
  );
}
