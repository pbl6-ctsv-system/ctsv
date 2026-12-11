import { useEffect, useId, useState } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import {
  FilterBar,
  NoticeBanner,
  SearchBox,
  StatePanel,
  kitStyles,
} from '../../../shared/ui/kit';
import { moduleShortLabel } from './authzAdminModel';
import type { SharedAuthzCatalog } from './authzAdminTypes';
import { MatrixSaveModal } from './MatrixSaveModal';
import { MatrixTable } from './MatrixTable';
import {
  useTemplateMatrix,
  type PermTypeFilter,
  type RoleGroupFilter,
} from './useTemplateMatrix';
import matrixStyles from './MatrixTable.module.css';

export function TemplatesTab({
  client,
  catalog,
  isActive = true,
  catalogMutationVersion = 0,
  onAuditMutated,
}: {
  client: AuthClient;
  catalog: SharedAuthzCatalog;
  isActive?: boolean;
  catalogMutationVersion?: number;
  onAuditMutated?: () => void;
}) {
  const searchId = useId();
  const moduleFilterId = useId();
  const roleGroupId = useId();
  const permTypeId = useId();

  const matrix = useTemplateMatrix(
    client,
    catalog,
    isActive,
    catalogMutationVersion,
    onAuditMutated,
  );
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [notice, setNotice] = useState('');

  useEffect(() => {
    if (!isActive) {
      setConfirmOpen(false);
    }
  }, [isActive]);

  function handleReloadAll() {
    setNotice('');
    matrix.reloadAll();
  }

  return (
    <div className={matrixStyles.matrixWrap}>
      {notice && (
        <NoticeBanner
          tone="ok"
          title={notice}
          action={
            <button
              type="button"
              className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
              onClick={() => setNotice('')}
            >
              Đóng
            </button>
          }
        />
      )}

      {matrix.inactiveRoles.length > 0 && (
        <NoticeBanner
          tone="warn"
          title={`Vai trò đang tắt khẩn cấp: ${matrix.inactiveRoles.map((r) => r.name).join(', ')}`}
        >
          <span>
            Vẫn có thể điều chỉnh trước mẫu quyền, nhưng quyền chưa có hiệu lực cho đến khi vai trò
            được bật lại ở tab Tắt / Bật khẩn cấp.
          </span>
        </NoticeBanner>
      )}

      {matrix.rolesError != null && matrix.roles.length > 0 && (
        <NoticeBanner
          tone="warn"
          title="Chưa làm mới được danh sách vai trò"
          action={
            <button
              type="button"
              className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
              onClick={matrix.retryRoles}
            >
              Thử lại
            </button>
          }
        >
          <span>{errorMessage(matrix.rolesError)}</span>
        </NoticeBanner>
      )}

      {matrix.roles.length === 0 || matrix.allModules.length === 0 ? (
        <StatePanel
          loading={matrix.rolesLoading}
          error={matrix.rolesError}
          empty={!matrix.rolesLoading && !matrix.rolesError}
          emptyTitle="Chưa có dữ liệu ma trận quyền"
          emptyMessage="Hệ thống chưa khai báo vai trò hoặc phân hệ có mã quyền."
          onRetry={matrix.retryRoles}
        />
      ) : (
        <>
          <FilterBar
            end={
              matrix.moduleFilter === 'ALL' ? (
                <button
                  type="button"
                  className={matrixStyles.collapseToggleBtn}
                  onClick={matrix.handleToggleAllModules}
                >
                  <Icon name={matrix.allExpanded ? 'chevron-down' : 'chevron'} size={14} />
                  <span>{matrix.allExpanded ? 'Thu gọn' : 'Mở tất cả'}</span>
                </button>
              ) : undefined
            }
          >
            <SearchBox
              id={searchId}
              label="Tìm tên quyền hoặc mã quyền"
              placeholder="Tìm tên quyền hoặc mã quyền…"
              value={matrix.search}
              className={matrixStyles.searchBoxMatrix}
              onChange={matrix.handleSearchChange}
            />

            <label htmlFor={moduleFilterId} className={kitStyles.srOnly}>
              Lọc phân hệ
            </label>
            <select
              id={moduleFilterId}
              className={`${kitStyles.filterSelect}${
                matrix.moduleFilter !== 'ALL' ? ` ${kitStyles.filterSelectActive}` : ''
              }`}
              value={matrix.moduleFilter}
              onChange={(e) => matrix.handleModuleFilterChange(e.currentTarget.value)}
            >
              <option value="ALL">Tất cả phân hệ ({matrix.allModules.length})</option>
              {matrix.allModules.map((mod) => {
                const st = matrix.moduleStatus[mod] ?? 'idle';
                const count = matrix.modulePermissions[mod]?.length ?? 0;
                const dirty = matrix.dirtyByModule[mod] ?? 0;
                const metaParts: string[] = [];
                if (st === 'loaded') {
                  metaParts.push(`${count}`);
                } else if (st === 'loading') {
                  metaParts.push('…');
                }
                if (dirty > 0) {
                  metaParts.push(`${dirty} sửa`);
                }
                const suffix = metaParts.length > 0 ? ` (${metaParts.join(' · ')})` : '';
                return (
                  <option key={mod} value={mod}>
                    {moduleShortLabel(mod)}
                    {suffix}
                  </option>
                );
              })}
            </select>

            <label htmlFor={roleGroupId} className={kitStyles.srOnly}>
              Lọc nhóm vai trò
            </label>
            <select
              id={roleGroupId}
              className={`${kitStyles.filterSelect}${
                matrix.roleGroupFilter !== 'ALL' ? ` ${kitStyles.filterSelectActive}` : ''
              }`}
              value={matrix.roleGroupFilter}
              onChange={(e) =>
                matrix.setRoleGroupFilter(e.currentTarget.value as RoleGroupFilter)
              }
            >
              <option value="ALL">Tất cả vai trò ({matrix.roles.length})</option>
              <option value="GAN_TRUC_TIEP">Cấp trực tiếp</option>
              <option value="SUY_DIEN_DONG">Theo phân công</option>
            </select>

            <label htmlFor={permTypeId} className={kitStyles.srOnly}>
              Lọc loại quyền
            </label>
            <select
              id={permTypeId}
              className={`${kitStyles.filterSelect}${
                matrix.permTypeFilter !== 'ALL' ? ` ${kitStyles.filterSelectActive}` : ''
              }`}
              value={matrix.permTypeFilter}
              onChange={(e) =>
                matrix.handlePermTypeFilterChange(e.currentTarget.value as PermTypeFilter)
              }
            >
              <option value="ALL">Tất cả loại quyền</option>
              <option value="READ">Chỉ quyền đọc</option>
              <option value="WRITE">Quyền tác nghiệp</option>
              {matrix.totalChanges > 0 && (
                <option value="CHANGED">Đã chỉnh sửa ({matrix.totalChanges})</option>
              )}
            </select>

            {matrix.hasActiveFilters && (
              <button
                type="button"
                className={kitStyles.filterResetBtn}
                onClick={matrix.resetFilters}
              >
                <Icon name="close" size={13} />
                <span>Xóa lọc</span>
              </button>
            )}
          </FilterBar>

          {matrix.normalizedSearch && matrix.unloadedCount > 0 && (
            <p className={matrixStyles.unloadedHint}>
              Đang lọc trên các phân hệ đã mở (còn {matrix.unloadedCount} phân hệ chưa tải). Bấm{' '}
              <strong>Mở tất cả</strong> nếu muốn tra cứu toàn bộ {matrix.allModules.length} phân
              hệ.
            </p>
          )}

          <section
            className={matrixStyles.matrixFrame}
            aria-label="Ma trận quyền động theo vai trò và phân hệ"
          >
            <MatrixTable
              activeModules={matrix.activeModules}
              directRoles={matrix.directRoles}
              assignedRoles={matrix.assignedRoles}
              pairs={matrix.pairs}
              allowedByPair={matrix.allowedByPair}
              moduleStatus={matrix.moduleStatus}
              moduleErrors={matrix.moduleErrors}
              expandedModules={matrix.expandedModules}
              filteredModuleRows={matrix.filteredModuleRows}
              editingRoles={matrix.editingRoles}
              hasActiveFilters={matrix.hasActiveFilters}
              moduleFilter={matrix.moduleFilter}
              dirtyByModule={matrix.dirtyByModule}
              dirtyByRole={matrix.dirtyByRole}
              dirtyPairMap={matrix.dirtyPairMap}
              onToggleRoleEdit={matrix.toggleRoleEdit}
              onToggleModule={matrix.handleToggleModule}
              onRetryModule={(mod) => matrix.ensureModuleRequested(mod, true)}
              onTogglePairAll={matrix.togglePairAll}
              onToggleCell={matrix.toggleCell}
              onResetFilters={matrix.resetFilters}
            />

            <footer
              className={`${matrixStyles.matrixFooter}${
                matrix.totalChanges > 0 ? ` ${matrixStyles.matrixFooterDirty}` : ''
              }`}
            >
              <div className={matrixStyles.matrixFooterInfo}>
                {matrix.totalChanges === 0 ? (
                  <span className={matrixStyles.matrixFooterHint}>
                    {matrix.hasEditing
                      ? `Đang chỉnh sửa cột: ${matrix.editingRoleList.map((r) => r.name).join(', ')} · Bấm vào ô quyền hoặc tỷ lệ nhóm để bật/tắt.`
                      : 'Chế độ xem · Chọn biểu tượng bút ở cột vai trò để bật chỉnh sửa.'}
                  </span>
                ) : (
                  <>
                    <strong className={matrixStyles.matrixFooterDirtyTitle}>
                      {matrix.totalChanges} thay đổi chưa lưu trên {matrix.dirtyPairs.length} cặp
                      vai trò – phân hệ
                    </strong>
                    <div className={matrixStyles.matrixDirtyChips}>
                      {matrix.dirtyPairs.map((item) => {
                        const parts = [
                          item.added.length > 0 ? `+${item.added.length}` : '',
                          item.removed.length > 0 ? `−${item.removed.length}` : '',
                        ]
                          .filter(Boolean)
                          .join(' / ');
                        return (
                          <span key={item.key} className={matrixStyles.matrixDirtyChip}>
                            {item.role.name} · {moduleShortLabel(item.moduleCode)} ({parts})
                          </span>
                        );
                      })}
                    </div>
                  </>
                )}
              </div>

              {(matrix.hasEditing || matrix.totalChanges > 0) && (
                <div className={matrixStyles.matrixFooterActions}>
                  {matrix.hasEditing && matrix.totalChanges === 0 && (
                    <button
                      type="button"
                      className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                      onClick={matrix.clearEditing}
                    >
                      Đóng chỉnh sửa
                    </button>
                  )}
                  {matrix.totalChanges > 0 && (
                    <button
                      type="button"
                      className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                      onClick={matrix.revertDrafts}
                    >
                      Hoàn tác
                    </button>
                  )}
                  <button
                    type="button"
                    className={`${kitStyles.btn} ${kitStyles.btnPrimary} ${kitStyles.btnCompact}`}
                    disabled={matrix.totalChanges === 0}
                    onClick={() => setConfirmOpen(true)}
                  >
                    {matrix.totalChanges > 0
                      ? `Lưu ma trận (${matrix.totalChanges})`
                      : 'Lưu ma trận'}
                  </button>
                </div>
              )}
            </footer>
          </section>
        </>
      )}

      {isActive && confirmOpen && (
        <MatrixSaveModal
          client={client}
          dirtyPairs={matrix.dirtyPairs}
          bumpedRoleCodes={matrix.bumpedRoleCodes}
          onPairSaved={matrix.recordPairSaved}
          onAllSaved={(savedCount) => {
            setConfirmOpen(false);
            matrix.finishAllSaved();
            setNotice(
              `Đã lưu cập nhật ma trận quyền cho ${savedCount} cặp vai trò – phân hệ. Các mục bỏ tích cá nhân (DENY) vẫn được giữ nguyên.`,
            );
          }}
          onReloadAll={handleReloadAll}
          onClose={() => {
            setConfirmOpen(false);
            matrix.handleSaveModalClosed();
          }}
        />
      )}
    </div>
  );
}
