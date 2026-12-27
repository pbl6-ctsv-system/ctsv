import { isAdminPermissionVisible } from './permissionVisibility.mjs';
import { useEffect, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { StatusTag } from '../../../shared/ui/kit';
import { listGrants } from './authzAdminApi';
import { InlineBanner, StatePanel } from './AuthzAdminComponents';
import { formatViDateTime, permissionDisplayLabel, scopeLabel } from './authzAdminModel';
import type { GrantSummaryResponse, RoleTemplateResponse } from './authzAdminTypes';
import styles from './AuthzAdmin.module.css';
import drawerStyles from './CreateGrantModal.module.css';

const comparisonStatuses = ['ACTIVE', 'SCHEDULED'] as const;
const comparisonPageSize = 10;

type Comparison = {
  grants?: GrantSummaryResponse[];
  more?: boolean;
  error?: unknown;
};

export function GrantComparison({
  client, recipientId, selectedRoleCode, moduleCode, start, end, initiallyOpen,
}: {
  client: AuthClient;
  recipientId: string;
  selectedRoleCode: string;
  moduleCode: string;
  start: number;
  end: number;
  initiallyOpen: boolean;
}) {
  const [comparisonOpen, setComparisonOpen] = useState(initiallyOpen);
  const [comparison, setComparison] = useState<Comparison | null>(null);

  useEffect(() => {
    if (!comparisonOpen || comparison) {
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
            grants: [...grants.values()],
            more: pages.some(({ page }) => page.totalPages > 1),
          });
        }
      })
      .catch((error) => {
        if (!controller.signal.aborted) {
          setComparison({ error });
        }
      });
    return () => controller.abort();
  }, [client, comparison, comparisonOpen, moduleCode, recipientId, selectedRoleCode]);

  const overlap = comparison?.grants?.find((grant) =>
    grant.roleCode === selectedRoleCode && grant.moduleCode === moduleCode &&
    start < (grant.effectiveTo ? Date.parse(grant.effectiveTo) : Infinity) && end > Date.parse(grant.effectiveFrom));
  const exact = overlap && Date.parse(overlap.effectiveFrom) === start &&
    (overlap.effectiveTo ? Date.parse(overlap.effectiveTo) : Infinity) === end;

  return (
    <details className={drawerStyles.disclosure} open={comparisonOpen}
      onToggle={(event) => setComparisonOpen(event.currentTarget.open)}>
      <summary>Đối chiếu thời hạn</summary>
      <div className={drawerStyles.disclosureBody}>
        {!comparison ? <StatePanel loading /> : comparison.error != null ? (
          <StatePanel error={comparison.error}
            onRetry={() => setComparison(null)} />
        ) : comparison.grants?.length ? (
          <>
            {overlap && (
              <InlineBanner tone={exact ? 'info' : 'warning'}
                title={exact ? 'Trùng cả hai mốc. Hệ thống sẽ giữ nguyên lượt cấp và ngoại lệ cũ.' : 'Thời hạn chồng lấn với lượt cấp cùng vai trò.'}>
                <span>#{overlap.grantId} · {formatViDateTime(overlap.effectiveFrom)} – {formatViDateTime(overlap.effectiveTo)}</span>
              </InlineBanner>
            )}
            <ul className={styles.codeList}>
              {comparison.grants.map((grant) => (
                <li key={grant.grantId}>
                  {grant.grantStatus === 'ACTIVE' ? 'Đang hiệu lực' : 'Sắp tới'} ·{' '}
                  {formatViDateTime(grant.effectiveFrom)} – {formatViDateTime(grant.effectiveTo)}
                </li>
              ))}
            </ul>
            {comparison.more && (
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
  );
}

export function GrantPermissionPreview({
  roleActive, template, templateError, uncheckedCodes, togglePermission, busy, permissionsOpen, setPermissionsOpen, onRetry,
}: {
  roleActive: boolean;
  template: RoleTemplateResponse | null;
  templateError: unknown;
  uncheckedCodes: ReadonlySet<string>;
  togglePermission: (code: string, checked: boolean) => void;
  busy: boolean;
  permissionsOpen: boolean;
  setPermissionsOpen: (open: boolean) => void;
  onRetry: () => void;
}) {
  const visiblePermissions = (template?.permissions ?? []).filter((p) => isAdminPermissionVisible(p.permissionCode));
  const activeTemplatePerms = visiblePermissions.filter((p) => p.granted || p.locked);
  const nonTemplateCeilingPerms = visiblePermissions.filter((p) => !p.granted && !p.locked);
  const deniedCount = activeTemplatePerms.filter((p) => !p.locked && uncheckedCodes.has(p.permissionCode)).length;
  const templateReady = activeTemplatePerms.length > 0;
  const disabledCount = activeTemplatePerms.filter((p) =>
    !uncheckedCodes.has(p.permissionCode) && (!p.permissionActive || !roleActive)).length;

  return (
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
            onRetry={onRetry}
          />
        ) : !templateReady ? (
          <InlineBanner tone="warning" title="Chưa có quyền áp dụng">
            {visiblePermissions.length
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
                    {(!perm.permissionActive || !roleActive) && <StatusTag tone="err" label="Đang tắt khẩn cấp" />}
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
  );
}
