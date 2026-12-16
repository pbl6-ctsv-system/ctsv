import { useEffect, useId, useRef, useState } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import type { AuthClient } from '../../../shared/types/api';
import {
  FilterBar,
  FilterChips,
  FilterExtras,
  NoticeBanner,
  SearchBox,
  StatePanel,
  kitStyles,
  type FilterChip,
} from '../../../shared/ui/kit';
import type { AdminLocation } from './adminLocation';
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

const groupLabels = { GAN_TRUC_TIEP: 'Cấp trực tiếp', SUY_DIEN_DONG: 'Theo phân công' };
const typeLabels = { READ: 'Chỉ quyền đọc', WRITE: 'Quyền tác nghiệp', CHANGED: 'Đã chỉnh sửa' };

export function TemplatesTab({
  client,
  catalog,
  location,
  isActive = true,
  catalogMutationVersion = 0,
  onAuditMutated,
}: {
  client: AuthClient;
  catalog: SharedAuthzCatalog;
  location: AdminLocation;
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
    location,
    isActive,
    catalogMutationVersion,
    onAuditMutated,
  );
  const [confirmOpen, setConfirmOpen] = useState(false);
  const hadDialog = useRef(false);
  const [notice, setNotice] = useState('');
  const confirmDiscard = useDirtyGuard(matrix.totalChanges > 0, { keepOnPath: true });
  const catalogUnavailable = matrix.rolesLoading || matrix.rolesError != null;
  const canSave = !catalogUnavailable && matrix.dirtyPairs.every((pair) => matrix.moduleStatus[pair.moduleCode] === 'loaded');
  const chips: FilterChip[] = [];
  const clearRole = () => location.update({ roleCode: null, granted: null });
  if (matrix.selectedRole) {
    chips.push({ key: 'roleCode', label: matrix.selectedRole.name, onRemove: clearRole });
  }
  if (matrix.grantedFilter) {
    chips.push({
      key: 'granted',
      label: matrix.grantedFilter === 'true' ? 'Đã có trong mẫu' : 'Chưa có trong mẫu',
      onRemove: () => location.update({ granted: null }),
    });
  }
  if (matrix.normalizedSearch) {
    chips.push({ key: 'keyword', label: `Từ khóa “${matrix.search.trim()}”`, onRemove: () => matrix.handleSearchChange('') });
  }
  if (matrix.moduleFilter !== 'ALL') {
    chips.push({ key: 'moduleCode', label: moduleShortLabel(matrix.moduleFilter), onRemove: () => matrix.handleModuleFilterChange('ALL') });
  }
  if (matrix.roleGroupFilter !== 'ALL') {
    chips.push({ key: 'roleGroup', label: groupLabels[matrix.roleGroupFilter], onRemove: () => matrix.setRoleGroupFilter('ALL') });
  }
  if (matrix.permTypeFilter !== 'ALL') {
    chips.push({ key: 'permissionType', label: typeLabels[matrix.permTypeFilter], onRemove: () => matrix.handlePermTypeFilterChange('ALL') });
  }

  useEffect(() => {
    if (!isActive) {
      setConfirmOpen(false);
    } else if (hadDialog.current && !confirmOpen && document.activeElement === document.body) {
      // The save button disappears after a successful write or an explicit reload.
      document.getElementById(searchId)?.focus();
    }
    hadDialog.current = confirmOpen;
  }, [isActive, confirmOpen, searchId]);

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
            Bạn vẫn có thể sửa mẫu quyền. Thay đổi có hiệu lực khi vai trò được bật lại.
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
          <FilterBar>
            <SearchBox
              id={searchId}
              label="Tìm tên quyền hoặc mã quyền"
              placeholder="Tên hoặc mã quyền…"
              value={matrix.search}
              className={matrixStyles.searchBoxMatrix}
              onChange={matrix.handleSearchChange}
            />
            <select
              aria-label="Lọc theo vai trò"
              className={`${kitStyles.filterSelect} ${matrixStyles.matrixSelect}${matrix.selectedRole ? ` ${kitStyles.filterSelectActive}` : ''}`}
              value={matrix.selectedRole?.roleCode ?? ''}
              onChange={(event) => event.currentTarget.value ? location.update({ roleCode: event.currentTarget.value }) : clearRole()}
            >
              <option value="">Tất cả vai trò</option>
              {matrix.roleOptions.map((role) => <option key={role.roleCode} value={role.roleCode}>{role.name}</option>)}
            </select>

            <label htmlFor={moduleFilterId} className={kitStyles.srOnly}>
              Lọc phân hệ
            </label>
            <select
              id={moduleFilterId}
              className={`${kitStyles.filterSelect} ${matrixStyles.matrixSelect}${
                matrix.moduleFilter !== 'ALL' ? ` ${kitStyles.filterSelectActive}` : ''
              }`}
              value={matrix.moduleFilter}
              onChange={(e) => matrix.handleModuleFilterChange(e.currentTarget.value)}
            >
              <option value="ALL">Tất cả phân hệ</option>
              {matrix.availableModules.map((mod) => {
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

            <FilterExtras count={Number(matrix.roleGroupFilter !== 'ALL') + Number(matrix.permTypeFilter !== 'ALL') + Number(!!matrix.grantedFilter)}>
              {matrix.selectedRole && (
                <select
                  aria-label="Quyền trong mẫu"
                  className={kitStyles.filterSelect}
                  value={matrix.grantedFilter}
                  onChange={(event) => location.update({ granted: event.currentTarget.value || null })}
                >
                  <option value="">Tất cả quyền được phép cấp</option>
                  <option value="true">Đã có trong mẫu</option>
                  <option value="false">Chưa có trong mẫu</option>
                </select>
              )}
              <label htmlFor={roleGroupId} className={kitStyles.srOnly}>Lọc nhóm vai trò</label>
              <select
                id={roleGroupId}
                className={kitStyles.filterSelect}
                value={matrix.roleGroupFilter}
                onChange={(e) => matrix.setRoleGroupFilter(e.currentTarget.value as RoleGroupFilter)}
              >
                <option value="ALL">Tất cả cách cấp</option>
                {Object.entries(groupLabels).map(([key, name]) => <option key={key} value={key}>{name}</option>)}
              </select>
              <label htmlFor={permTypeId} className={kitStyles.srOnly}>Lọc loại quyền</label>
              <select
                id={permTypeId}
                className={kitStyles.filterSelect}
                value={matrix.permTypeFilter}
                onChange={(e) => matrix.handlePermTypeFilterChange(e.currentTarget.value as PermTypeFilter)}
              >
                <option value="ALL">Tất cả loại quyền</option>
                <option value="READ">{typeLabels.READ}</option>
                <option value="WRITE">{typeLabels.WRITE}</option>
                {matrix.totalChanges > 0 && <option value="CHANGED">{typeLabels.CHANGED} ({matrix.totalChanges})</option>}
              </select>
            </FilterExtras>
          </FilterBar>
          <FilterChips chips={chips} onClear={matrix.resetFilters} />

          {matrix.normalizedSearch && matrix.unloadedCount > 0 && (
            <p className={matrixStyles.unloadedHint}>
              Đang lọc trên các phân hệ đã mở (còn {matrix.unloadedCount} phân hệ chưa tải). Bấm{' '}
              <strong>Mở tất cả</strong> nếu muốn tra cứu toàn bộ {matrix.availableModules.length} phân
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
              allExpanded={matrix.allExpanded}
              onToggleAllModules={matrix.handleToggleAllModules}
              onToggleModule={matrix.handleToggleModule}
              onRetryModule={(mod) => matrix.ensureModuleRequested(mod, true)}
              onTogglePairAll={matrix.togglePairAll}
              onToggleCell={matrix.toggleCell}
              readOnly={catalogUnavailable}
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
                      : 'Chọn biểu tượng bút ở cột vai trò để sửa mẫu quyền.'}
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
                      onClick={() => { if (confirmDiscard()) matrix.revertDrafts(); }}
                    >
                      Hoàn tác
                    </button>
                  )}
                  {matrix.totalChanges > 0 && (
                    <button
                      type="button"
                      className={`${kitStyles.btn} ${kitStyles.btnPrimary} ${kitStyles.btnCompact}`}
                      disabled={!canSave}
                      onClick={() => setConfirmOpen(true)}
                    >
                      Lưu ma trận ({matrix.totalChanges})
                    </button>
                  )}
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
              `Đã lưu cập nhật ma trận quyền cho ${savedCount} cặp vai trò – phân hệ. Các quyền bị từ chối riêng cho từng người vẫn được giữ nguyên.`,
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
