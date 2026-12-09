import { useState } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import type { AuthClient } from '../../../shared/types/api';
import { Button } from '../../../shared/ui/Button';
import { Icon } from '../../../shared/ui/Icon';
import workspace from '../../../shared/ui/WorkspacePage.module.css';
import { InlineBanner, StatePanel } from './AuthzAdminComponents';
import { moduleShortLabel } from './authzAdminModel';
import { MatrixSaveModal } from './MatrixSaveModal';
import { MatrixTable } from './MatrixTable';
import {
  INITIAL_AUTO_EXPAND_COUNT,
  useTemplateMatrix,
  type PermTypeFilter,
  type RoleGroupFilter,
} from './useTemplateMatrix';
import styles from './AuthzAdmin.module.css';
import matrixStyles from './MatrixTable.module.css';

export function TemplatesTab({ client }: { client: AuthClient }) {
  const matrix = useTemplateMatrix(client);
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [notice, setNotice] = useState('');

  function handleReloadAll() {
    setNotice('');
    matrix.reloadAll();
  }

  return (
    <div className={styles.tabPanel}>
      <div className={workspace.card}>
        <div className={styles.toolbar}>
          <div>
            <h2>Ma trận quyền theo vai trò &amp; phân hệ (vai_tro_quyen)</h2>
            <p className={styles.fieldHint}>
              Hiển thị ma trận 2 chiều theo Trần quyền (Role Ceiling Allowlist) của các vai trò trên
              những phân hệ đã khai báo mã quyền trong hệ thống
              {matrix.allModules.length > INITIAL_AUTO_EXPAND_COUNT
                ? ' (các phân hệ bổ sung được tải theo nhu cầu khi mở nhóm).'
                : '.'}
            </p>
          </div>
          <Button variant="secondary" disabled={matrix.rolesLoading} onClick={handleReloadAll}>
            <Icon name="refresh" size={14} /> Tải lại ma trận
          </Button>
        </div>

        {notice && (
          <InlineBanner
            tone="success"
            title={notice}
            action={
              <Button variant="secondary" className={styles.compactBtn} onClick={() => setNotice('')}>
                Đóng
              </Button>
            }
          />
        )}

        {matrix.inactiveRoles.length > 0 && (
          <InlineBanner
            tone="warning"
            title={`Vai trò đang tắt khẩn cấp: ${matrix.inactiveRoles.map((r) => r.name).join(', ')}`}
          >
            <span>
              Vẫn có thể điều chỉnh trước mẫu quyền, nhưng quyền chưa có hiệu lực cho đến khi vai
              trò được bật lại ở tab Tắt / Bật khẩn cấp.
            </span>
          </InlineBanner>
        )}

        {matrix.rolesError != null && matrix.roles.length > 0 && (
          <InlineBanner
            tone="warning"
            title="Chưa làm mới được danh sách vai trò"
            action={
              <Button
                variant="secondary"
                className={styles.compactBtn}
                onClick={matrix.retryRoles}
              >
                Thử lại
              </Button>
            }
          >
            <span>{errorMessage(matrix.rolesError)}</span>
          </InlineBanner>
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
          <section
            className={matrixStyles.matrixCard}
            aria-label="Ma trận quyền động theo vai trò và phân hệ"
          >
            <div className={matrixStyles.matrixHead}>
              <div className={matrixStyles.matrixToolbar}>
                <input
                  type="search"
                  className={matrixStyles.matrixSearchInput}
                  aria-label="Tìm tên quyền hoặc mã quyền"
                  placeholder="Tìm tên quyền hoặc mã quyền…"
                  value={matrix.search}
                  onChange={(e) => matrix.handleSearchChange(e.currentTarget.value)}
                />

                <div className={matrixStyles.matrixFilterGroup}>
                  <select
                    className={matrixStyles.matrixSelect}
                    aria-label="Lọc phân hệ"
                    value={matrix.moduleFilter}
                    onChange={(e) => matrix.handleModuleFilterChange(e.currentTarget.value)}
                  >
                    <option value="ALL">Phân hệ: Tất cả ({matrix.allModules.length})</option>
                    {matrix.allModules.map((mod) => {
                      const st = matrix.moduleStatus[mod] ?? 'idle';
                      const count = matrix.modulePermissions[mod]?.length ?? 0;
                      const dirty = matrix.dirtyByModule[mod] ?? 0;
                      const suffix =
                        st === 'loaded'
                          ? ` (${count})${dirty > 0 ? ` · ${dirty} sửa` : ''}`
                          : st === 'loading'
                            ? ' (đang tải…)'
                            : ' (chưa tải)';
                      return (
                        <option key={mod} value={mod}>
                          {moduleShortLabel(mod)}
                          {suffix}
                        </option>
                      );
                    })}
                  </select>

                  <select
                    className={matrixStyles.matrixSelect}
                    aria-label="Lọc nhóm vai trò"
                    value={matrix.roleGroupFilter}
                    onChange={(e) =>
                      matrix.setRoleGroupFilter(e.currentTarget.value as RoleGroupFilter)
                    }
                  >
                    <option value="ALL">Vai trò: Tất cả ({matrix.roles.length})</option>
                    <option value="GAN_TRUC_TIEP">Cấp trực tiếp</option>
                    <option value="SUY_DIEN_DONG">Theo phân công</option>
                  </select>

                  <select
                    className={matrixStyles.matrixSelect}
                    aria-label="Lọc loại quyền"
                    value={matrix.permTypeFilter}
                    onChange={(e) =>
                      matrix.handlePermTypeFilterChange(e.currentTarget.value as PermTypeFilter)
                    }
                  >
                    <option value="ALL">Loại quyền: Tất cả</option>
                    <option value="READ">Chỉ quyền đọc</option>
                    <option value="WRITE">Quyền tác nghiệp</option>
                    {matrix.totalChanges > 0 && (
                      <option value="CHANGED">Đã chỉnh sửa ({matrix.totalChanges})</option>
                    )}
                  </select>
                </div>

                <div className={matrixStyles.matrixToolbarEnd}>
                  {matrix.moduleFilter === 'ALL' && (
                    <Button
                      variant="secondary"
                      className={styles.compactBtn}
                      onClick={matrix.handleToggleAllModules}
                    >
                      <Icon name={matrix.allExpanded ? 'chevron-down' : 'chevron'} size={13} />
                      {matrix.allExpanded ? 'Thu gọn' : 'Mở tất cả'}
                    </Button>
                  )}
                  {matrix.hasActiveFilters && (
                    <Button
                      variant="secondary"
                      className={styles.compactBtn}
                      onClick={matrix.resetFilters}
                    >
                      Xóa lọc
                    </Button>
                  )}
                </div>
              </div>

              {matrix.normalizedSearch && matrix.unloadedCount > 0 && (
                <span className={styles.fieldHint}>
                  Đang lọc trên các phân hệ đã mở (còn {matrix.unloadedCount} phân hệ chưa tải). Bấm{' '}
                  <strong>Mở tất cả</strong> nếu muốn tra cứu toàn bộ {matrix.allModules.length}{' '}
                  phân hệ.
                </span>
              )}
            </div>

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
              className={`${matrixStyles.matrixFooter} ${
                matrix.totalChanges > 0 ? matrixStyles.matrixFooterDirty : ''
              }`}
            >
              <div className={matrixStyles.matrixFooterInfo}>
                {matrix.totalChanges === 0 ? (
                  <span className={styles.fieldHint}>
                    {matrix.hasEditing
                      ? `Đang chỉnh sửa cột: ${matrix.editingRoleList.map((r) => r.name).join(', ')} · Bấm các ô có khung hoặc tỷ lệ nhóm để bật/tắt quyền trong trần.`
                      : 'Chế độ xem · Bấm nút bút ở đầu cột vai trò để bật chỉnh sửa.'}
                  </span>
                ) : (
                  <>
                    <strong className={styles.cellPrimary}>
                      {matrix.totalChanges} thay đổi chưa lưu trên {matrix.dirtyPairs.length} cặp vai
                      trò – phân hệ
                    </strong>
                    <div className={styles.pillRow}>
                      {matrix.dirtyPairs.map((item) => {
                        const parts = [
                          item.added.length > 0 ? `+${item.added.length}` : '',
                          item.removed.length > 0 ? `−${item.removed.length}` : '',
                        ]
                          .filter(Boolean)
                          .join(' / ');
                        return (
                          <span
                            key={item.key}
                            className={`${styles.badgeInline} ${styles.badgeScheduled}`}
                          >
                            {item.role.name} · {moduleShortLabel(item.moduleCode)} ({parts})
                          </span>
                        );
                      })}
                    </div>
                  </>
                )}
              </div>

              <div className={styles.actionGroup}>
                {matrix.hasEditing && matrix.totalChanges === 0 && (
                  <Button
                    variant="secondary"
                    className={styles.compactBtn}
                    onClick={matrix.clearEditing}
                  >
                    Đóng chỉnh sửa
                  </Button>
                )}
                {matrix.totalChanges > 0 && (
                  <Button
                    variant="secondary"
                    className={styles.compactBtn}
                    onClick={matrix.revertDrafts}
                  >
                    Hoàn tác
                  </Button>
                )}
                <Button
                  variant="primary"
                  disabled={matrix.totalChanges === 0}
                  onClick={() => setConfirmOpen(true)}
                >
                  {matrix.totalChanges > 0 ? `Lưu ma trận (${matrix.totalChanges})` : 'Lưu ma trận'}
                </Button>
              </div>
            </footer>
          </section>
        )}
      </div>

      {confirmOpen && (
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
