import { isAdminPermissionVisible } from './permissionVisibility.mjs';
import { Fragment } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import { Icon } from '../../../shared/ui/Icon';
import { kitStyles } from '../../../shared/ui/kit';
import {
  matrixPairKey,
  moduleShortLabel,
  permissionDisplayLabel,
  type MatrixDirtyPair,
  type MatrixPairSnapshot,
} from './authzAdminModel';
import type { RoleSummaryResponse } from './authzAdminTypes';
import matrixStyles from './MatrixTable.module.css';

export type ModuleLoadState = 'idle' | 'loading' | 'loaded' | 'error';

export interface PermissionRowMeta {
  code: string;
  readOnly: boolean;
  permissionActive: boolean;
}

const COMPACT_ROLE_NAME: Record<string, string> = {
  gvcn: 'GVCN',
};

export function MatrixTable({
  activeModules,
  directRoles,
  assignedRoles,
  pairs,
  allowedByPair,
  moduleStatus,
  moduleErrors,
  expandedModules,
  filteredModuleRows,
  editingRoles,
  hasActiveFilters,
  moduleFilter,
  dirtyByModule,
  dirtyByRole,
  dirtyPairMap,
  onToggleRoleEdit,
  allExpanded,
  onToggleAllModules,
  onToggleModule,
  onRetryModule,
  onTogglePairAll,
  onToggleCell,
  readOnly,
}: {
  activeModules: readonly string[];
  directRoles: readonly RoleSummaryResponse[];
  assignedRoles: readonly RoleSummaryResponse[];
  pairs: Readonly<Record<string, MatrixPairSnapshot>>;
  allowedByPair: Readonly<Record<string, ReadonlySet<string>>>;
  moduleStatus: Readonly<Record<string, ModuleLoadState>>;
  moduleErrors: Readonly<Record<string, unknown>>;
  expandedModules: Readonly<Record<string, boolean>>;
  filteredModuleRows: Readonly<Record<string, PermissionRowMeta[]>>;
  editingRoles: Readonly<Record<string, boolean>>;
  hasActiveFilters: boolean;
  moduleFilter: string;
  dirtyByModule: Readonly<Record<string, number>>;
  dirtyByRole: Readonly<Record<string, { added: number; removed: number }>>;
  dirtyPairMap: ReadonlyMap<string, MatrixDirtyPair>;
  onToggleRoleEdit: (roleCode: string) => void;
  allExpanded: boolean;
  onToggleAllModules: () => void;
  onToggleModule: (mod: string) => void;
  onRetryModule: (mod: string) => void;
  onTogglePairAll: (roleCode: string, mod: string) => void;
  onToggleCell: (roleCode: string, mod: string, permissionCode: string) => void;
  readOnly: boolean;
}) {
  const orderedRoles = [...directRoles, ...assignedRoles];
  const groupBoundaryRoleCode =
    directRoles.length > 0 && assignedRoles.length > 0 ? assignedRoles[0].roleCode : null;
  const visiblePermissionCount = activeModules.reduce(
    (sum, mod) => sum + (filteredModuleRows[mod]?.length ?? 0),
    0,
  );
  const anyActiveLoading = activeModules.some(
    (mod) => (moduleStatus[mod] ?? 'idle') === 'loading',
  );

  if (orderedRoles.length === 0) {
    return <p role="status" className={matrixStyles.matrixModuleNoteCell}>Không có vai trò phù hợp với phân hệ và nhóm đã chọn.</p>;
  }

  return (
    <div
      className={matrixStyles.matrixScroll}
      tabIndex={0}
      role="region"
      aria-label="Bảng ma trận quyền theo vai trò"
    >
      <table className={matrixStyles.matrixTable}>
        <thead>
          <tr>
            <th
              scope="col"
              rowSpan={2}
              className={`${matrixStyles.matrixStickyCol} ${matrixStyles.matrixCorner}`}
            >
              <strong>Phân hệ / Quyền hạn</strong>
              <span>
                {visiblePermissionCount} quyền đang hiện · {orderedRoles.length} vai trò
              </span>
              {moduleFilter === 'ALL' && (
                <button
                  type="button"
                  className={matrixStyles.collapseToggleBtn}
                  onClick={onToggleAllModules}
                >
                  <Icon name={allExpanded ? 'chevron-down' : 'chevron'} size={14} />
                  {allExpanded ? 'Thu gọn' : 'Mở tất cả'}
                </button>
              )}
            </th>
            {directRoles.length > 0 && (
              <th
                scope="colgroup"
                colSpan={directRoles.length}
                className={matrixStyles.matrixSuperGroup}
              >
                Cấp trực tiếp ({directRoles.length})
              </th>
            )}
            {assignedRoles.length > 0 && (
              <th
                scope="colgroup"
                colSpan={assignedRoles.length}
                className={`${matrixStyles.matrixSuperGroup}${
                  directRoles.length > 0 ? ` ${matrixStyles.matrixGroupDivider}` : ''
                }`}
              >
                Theo phân công ({assignedRoles.length})
              </th>
            )}
          </tr>
          <tr>
            {orderedRoles.map((role) => {
              let totalCeiling = 0;
              let totalEnabled = 0;
              for (const mod of activeModules) {
                const snap = pairs[matrixPairKey(role.roleCode, mod)];
                if (!snap) {
                  continue;
                }
                const visible = snap.permissions.filter((p) => isAdminPermissionVisible(p.permissionCode));
                totalCeiling += visible.length;
                totalEnabled += visible.filter((p) => allowedByPair[matrixPairKey(role.roleCode, mod)]?.has(p.permissionCode)).length;
              }
              const roleDirty = dirtyByRole[role.roleCode];
              const isEditing = Boolean(editingRoles[role.roleCode]);
              const isBoundary = role.roleCode === groupBoundaryRoleCode;

              return (
                <th
                  key={role.roleCode}
                  scope="col"
                  className={`${matrixStyles.matrixRoleTh}${
                    isBoundary ? ` ${matrixStyles.matrixGroupDivider}` : ''
                  }${isEditing ? ` ${matrixStyles.matrixRoleColEditing}` : ''}${
                    !role.active ? ` ${matrixStyles.matrixRoleColOff}` : ''
                  }`}
                >
                  <div className={matrixStyles.matrixRoleHeadInner}>
                    <span
                      className={matrixStyles.matrixRoleName}
                      title={role.name}
                    >
                      <span>{COMPACT_ROLE_NAME[role.roleCode] ?? role.name}</span>
                      {role.protected && (
                        <span
                          role="img"
                          className={matrixStyles.matrixLockIcon}
                          title="Vai trò có quyền lõi được bảo vệ, không thể gỡ"
                          aria-label="Có quyền lõi bảo vệ"
                        >
                          <Icon name="lock" size={12} />
                        </span>
                      )}
                    </span>

                    <div className={matrixStyles.matrixRoleMetaRow}>
                      {!role.active ? (
                        <span className={matrixStyles.matrixRoleOffTag}>Đang tắt</span>
                      ) : (
                        <span className={matrixStyles.matrixRoleStat}>
                          <span>{totalCeiling > 0 ? `${totalEnabled}/${totalCeiling}` : '—'}</span>
                          {roleDirty && (
                            <span className={matrixStyles.matrixRoleDelta}>
                              {roleDirty.added > 0 ? `+${roleDirty.added}` : ''}
                              {roleDirty.added > 0 && roleDirty.removed > 0 ? ' ' : ''}
                              {roleDirty.removed > 0 ? `−${roleDirty.removed}` : ''}
                            </span>
                          )}
                        </span>
                      )}

                      {totalCeiling > 0 && (
                        <button
                          type="button"
                          className={`${matrixStyles.matrixEditBtn}${
                            isEditing ? ` ${matrixStyles.matrixEditBtnActive}` : ''
                          }`}
                          aria-pressed={isEditing}
                          disabled={readOnly}
                          aria-label={
                            isEditing
                              ? `Xong chỉnh sửa quyền vai trò ${role.name} (${role.roleCode})`
                              : `Chỉnh sửa quyền vai trò ${role.name} (${role.roleCode})`
                          }
                          title={
                            isEditing
                              ? `Thoát chế độ sửa cột ${role.name}`
                              : `Bật chế độ sửa cột ${role.name}`
                          }
                          onClick={() => onToggleRoleEdit(role.roleCode)}
                        >
                          <Icon name={isEditing ? 'check' : 'pencil'} size={13} />
                        </button>
                      )}
                    </div>
                  </div>
                </th>
              );
            })}
          </tr>
        </thead>
        <tbody>
          {activeModules.map((mod) => {
            const status = moduleStatus[mod] ?? 'idle';
            const rows = filteredModuleRows[mod] ?? [];
            const isExpanded = status !== 'idle' && Boolean(expandedModules[mod]);
            const modDirty = dirtyByModule[mod] ?? 0;

            if (
              hasActiveFilters &&
              status === 'loaded' &&
              rows.length === 0 &&
              moduleFilter === 'ALL'
            ) {
              return null;
            }

            return (
              <Fragment key={mod}>
                <tr>
                  <th
                    scope="row"
                    className={`${matrixStyles.matrixStickyCol} ${matrixStyles.matrixGroupTh}`}
                  >
                    <button
                      type="button"
                      className={matrixStyles.matrixGroupBtn}
                      aria-expanded={isExpanded}
                      onClick={() => onToggleModule(mod)}
                    >
                      <Icon name={isExpanded ? 'chevron-down' : 'chevron'} size={14} />
                      <span>{moduleShortLabel(mod)}</span>
                      {status === 'loading' && (
                        <span className={matrixStyles.matrixGroupHint}>Đang tải…</span>
                      )}
                      {status === 'error' && (
                        <span className={`${matrixStyles.matrixTag} ${matrixStyles.matrixTagDanger}`}>
                          Lỗi tải
                        </span>
                      )}
                      {status === 'idle' && (
                        <span className={matrixStyles.matrixGroupHint}>Mở để tải</span>
                      )}
                      {status === 'loaded' && (
                        <span className={matrixStyles.matrixGroupCount}>{rows.length}</span>
                      )}
                      {modDirty > 0 && (
                        <span className={matrixStyles.matrixGroupDirty}>{modDirty} sửa</span>
                      )}
                    </button>
                  </th>

                  {orderedRoles.map((role) => {
                    const key = matrixPairKey(role.roleCode, mod);
                    const snap = pairs[key];
                    const isEditing = Boolean(editingRoles[role.roleCode]);
                    const isBoundary = role.roleCode === groupBoundaryRoleCode;
                    const cellClass = `${matrixStyles.matrixGroupCell}${
                      isBoundary ? ` ${matrixStyles.matrixGroupDivider}` : ''
                    }${isEditing ? ` ${matrixStyles.matrixCellEditing}` : ''}`;

                    if (!role.supportedModuleCodes.includes(mod)) {
                      return (
                        <td key={role.roleCode} className={cellClass}>
                          <span className={matrixStyles.matrixNa}>—</span>
                        </td>
                      );
                    }

                    if (!snap) {
                      return (
                        <td key={role.roleCode} className={cellClass}>
                          <span className={matrixStyles.matrixNa}>
                            {status === 'loading' ? '…' : '·'}
                          </span>
                        </td>
                      );
                    }

                    const visible = snap.permissions.filter((p) => isAdminPermissionVisible(p.permissionCode));
                    if (visible.length === 0) {
                      return (
                        <td key={role.roleCode} className={cellClass}>
                          <span className={matrixStyles.matrixNa}>—</span>
                        </td>
                      );
                    }

                    const enabled = visible.filter((p) => allowedByPair[key]?.has(p.permissionCode)).length;
                    const total = visible.length;
                    const isDirty = dirtyPairMap.has(key);
                    const editableCount = visible.filter((p) => !p.locked).length;
                    const toneClass =
                      enabled === total
                        ? matrixStyles.matrixRatioFull
                        : enabled === 0
                          ? matrixStyles.matrixRatioEmpty
                          : matrixStyles.matrixRatioPartial;

                    return (
                      <td key={role.roleCode} className={cellClass}>
                        {isEditing && editableCount > 0 ? (
                          <button
                            type="button"
                            className={`${matrixStyles.matrixRatioBtn} ${toneClass}${
                              isDirty ? ` ${matrixStyles.matrixRatioDirty}` : ''
                            }`}
                            aria-label={`Bật hoặc tắt tất cả quyền của ${role.name} trên ${moduleShortLabel(mod)}: ${enabled}/${total}`}
                            title={`Bấm để bật/tắt toàn bộ quyền mở khóa của ${role.name} trên ${moduleShortLabel(mod)}`}
                            disabled={readOnly || status !== 'loaded'}
                            onClick={() => onTogglePairAll(role.roleCode, mod)}
                          >
                            {enabled}/{total}
                          </button>
                        ) : (
                          <span
                            className={`${matrixStyles.matrixRatio} ${toneClass}${
                              isDirty ? ` ${matrixStyles.matrixRatioDirty}` : ''
                            }`}
                          >
                            {enabled}/{total}
                          </span>
                        )}
                      </td>
                    );
                  })}
                </tr>

                {isExpanded && status === 'loading' && rows.length === 0 && (
                  <tr>
                    <td
                      colSpan={orderedRoles.length + 1}
                      className={matrixStyles.matrixModuleNoteCell}
                      role="status"
                      aria-busy="true"
                    >
                      Đang tải trần quyền phân hệ {moduleShortLabel(mod)}…
                    </td>
                  </tr>
                )}

                {isExpanded && status === 'error' && (
                  <tr>
                    <td
                      colSpan={orderedRoles.length + 1}
                      className={matrixStyles.matrixModuleNoteCell}
                      role="alert"
                    >
                      <span>
                        Không thể tải phân hệ {moduleShortLabel(mod)}:{' '}
                        {errorMessage(moduleErrors[mod])}
                      </span>{' '}
                      <button
                        type="button"
                        className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                        onClick={() => onRetryModule(mod)}
                      >
                        Thử lại
                      </button>
                    </td>
                  </tr>
                )}

                {isExpanded && status === 'loaded' && rows.length === 0 && (
                  <tr>
                    <td
                      colSpan={orderedRoles.length + 1}
                      className={matrixStyles.matrixModuleNoteCell}
                    >
                      {hasActiveFilters
                        ? `Không có mã quyền phù hợp bộ lọc trong phân hệ ${moduleShortLabel(mod)}.`
                        : `Phân hệ ${moduleShortLabel(mod)} chưa có mã quyền nào trong trần cho phép.`}
                    </td>
                  </tr>
                )}

                {isExpanded &&
                  rows.map((meta) => {
                    const label = permissionDisplayLabel(meta.code);
                    return (
                      <tr key={`${mod}:${meta.code}`} className={matrixStyles.matrixPermRow}>
                        <th
                          scope="row"
                          className={`${matrixStyles.matrixStickyCol} ${matrixStyles.matrixPermCell}`}
                        >
                          <div className={matrixStyles.matrixPermTitle}>
                            <strong>{label}</strong>
                            {meta.readOnly && (
                              <span
                                className={`${matrixStyles.matrixTag} ${matrixStyles.matrixTagRead}`}
                              >
                                Đọc
                              </span>
                            )}
                            {!meta.permissionActive && (
                              <span
                                className={`${matrixStyles.matrixTag} ${matrixStyles.matrixTagDanger}`}
                              >
                                Đang tắt khẩn cấp
                              </span>
                            )}
                          </div>
                          <span className={matrixStyles.matrixPermCode} translate="no">
                            {meta.code}
                          </span>
                        </th>

                        {orderedRoles.map((role) => {
                          const key = matrixPairKey(role.roleCode, mod);
                          const snap = pairs[key];
                          const cell = snap?.permissions.find(
                            (p) => p.permissionCode === meta.code,
                          );
                          const isEditing = Boolean(editingRoles[role.roleCode]);
                          const isBoundary = role.roleCode === groupBoundaryRoleCode;
                          const tdClass = `${matrixStyles.matrixCell}${
                            isBoundary ? ` ${matrixStyles.matrixGroupDivider}` : ''
                          }${isEditing ? ` ${matrixStyles.matrixCellEditing}` : ''}`;

                          if (!cell) {
                            return (
                              <td key={role.roleCode} className={tdClass}>
                                <span
                                  className={matrixStyles.matrixNa}
                                  title="Ngoài trần quyền của vai trò này"
                                >
                                  —
                                </span>
                              </td>
                            );
                          }

                          const isChecked =
                            cell.locked || Boolean(allowedByPair[key]?.has(meta.code));
                          const wasChecked = cell.granted || cell.locked;
                          const changeState =
                            isChecked !== wasChecked
                              ? isChecked
                                ? 'added'
                                : 'removed'
                              : '';
                          const inactive = !role.active || !cell.permissionActive;
                          const baseAria = `${label} (${meta.code}) — ${role.name} (${role.roleCode}) · ${moduleShortLabel(mod)}`;
                          const ariaLabel = cell.locked
                            ? `${baseAria} · Quyền bảo vệ bắt buộc`
                            : baseAria;
                          const titleText = cell.locked
                            ? `${baseAria} · Quyền bảo vệ bắt buộc, không thể gỡ`
                            : !isEditing
                              ? `${baseAria} · ${isChecked ? 'Đang bật trong mẫu' : 'Chưa bật'} (bấm biểu tượng bút ở cột ${role.name} để sửa)`
                              : `${baseAria} · Bấm để ${isChecked ? 'gỡ khỏi' : 'thêm vào'} mẫu quyền`;

                          return (
                            <td key={role.roleCode} className={tdClass}>
                              <label
                                className={`${matrixStyles.matrixToggle}${
                                  isEditing && !cell.locked ? ` ${matrixStyles.matrixToggleEditing}` : ''
                                }${isChecked ? ` ${matrixStyles.matrixToggleChecked}` : ''}${
                                  cell.locked ? ` ${matrixStyles.matrixToggleLocked}` : ''
                                }${changeState === 'added' ? ` ${matrixStyles.matrixToggleAdded}` : ''}${
                                  changeState === 'removed' ? ` ${matrixStyles.matrixToggleRemoved}` : ''
                                }${inactive ? ` ${matrixStyles.matrixToggleInactive}` : ''}`}
                                title={titleText}
                              >
                                <input
                                  type="checkbox"
                                  checked={isChecked}
                                  disabled={readOnly || status !== 'loaded' || !isEditing || cell.locked}
                                  aria-label={ariaLabel}
                                  onChange={() => onToggleCell(role.roleCode, mod, meta.code)}
                                />
                                <span className={matrixStyles.matrixMark} aria-hidden="true">
                                  {cell.locked ? (
                                    <Icon name="lock" size={14} />
                                  ) : changeState === 'removed' ? (
                                    <Icon name="close" size={13} />
                                  ) : isChecked ? (
                                    <Icon name="check" size={isEditing ? 15 : 17} />
                                  ) : !isEditing ? (
                                    <span className={matrixStyles.matrixUncheckedDot} />
                                  ) : null}
                                </span>
                                {changeState === 'added' && (
                                  <span
                                    className={`${matrixStyles.matrixDelta} ${matrixStyles.matrixDeltaAdd}`}
                                    aria-hidden="true"
                                  >
                                    +
                                  </span>
                                )}
                                {changeState === 'removed' && (
                                  <span
                                    className={`${matrixStyles.matrixDelta} ${matrixStyles.matrixDeltaRem}`}
                                    aria-hidden="true"
                                  >
                                    −
                                  </span>
                                )}
                              </label>
                            </td>
                          );
                        })}
                      </tr>
                    );
                  })}
              </Fragment>
            );
          })}

          {hasActiveFilters &&
            moduleFilter === 'ALL' &&
            !anyActiveLoading &&
            visiblePermissionCount === 0 && (
              <tr>
                <td
                  colSpan={orderedRoles.length + 1}
                  className={matrixStyles.matrixModuleNoteCell}
                >
                  Không có mã quyền nào khớp bộ lọc hiện tại trên các phân hệ đã tải.
                </td>
              </tr>
            )}
        </tbody>
      </table>
    </div>
  );
}
