import { useCallback, useEffect, useId, useLayoutEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { useDebouncedValue } from '../../../shared/hooks/useDebouncedValue';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import {
  DataTable,
  FilterBar,
  NoticeBanner,
  PaginationBar,
  SearchBox,
  SegmentedControl,
  SideInspector,
  StatePanel,
  StatusTag,
  kitStyles,
  type StatusTagTone,
} from '../../../shared/ui/kit';
import { listAuditLogs } from './authzAdminApi';
import { UserPicker } from './AuthzAdminComponents';
import {
  AUDIT_TARGET_LABELS,
  auditActionLabel,
  auditActionTone,
  auditTargetLabel,
  formatViDateTime,
  parseAuditSnapshot,
  toLocalDateTimeInput,
  toUtcIso,
  validateAuditWindow,
} from './authzAdminModel';
import type {
  AuditEntryResponse,
  IdentitySummaryResponse,
  OffsetPage,
} from './authzAdminTypes';
import edStyles from './AuthzAdminEditorial.module.css';

function mapAuditStatusTone(action: string, afterSnapshot: string | null): StatusTagTone {
  const tone = auditActionTone(action, afterSnapshot);
  return tone === 'create' ? 'ok' : tone === 'danger' ? 'err' : tone === 'update' ? 'info' : 'muted';
}

export function AuditTab({
  client,
  isActive = true,
  auditVersion = 0,
  onHeaderActionsChange,
  onInspectorChange,
}: {
  client: AuthClient;
  isActive?: boolean;
  auditVersion?: number;
  onHeaderActionsChange?: (node: ReactNode) => void;
  onInspectorChange?: (node: ReactNode) => void;
}) {
  const targetTypeId = useId();
  const targetIdInputId = useId();
  const fromInputId = useId();
  const toInputId = useId();
  const rangeErrorId = useId();

  const [actorUser, setActorUser] = useState<IdentitySummaryResponse | null>(null);
  const [showAdvanced, setShowAdvanced] = useState(false);
  const [targetType, setTargetType] = useState('');
  const [targetId, setTargetId] = useState('');
  const debouncedTargetId = useDebouncedValue(targetId, 250);
  const [manualFrom, setFromLocal] = useState('');
  const [manualTo, setToLocal] = useState('');
  const [activePresetDays, setActivePresetDays] = useState<number | null>(null);
  const [size, setSize] = useState(20);
  const [pageNum, setPageNum] = useState(0);

  const [items, setItems] = useState<AuditEntryResponse[]>([]);
  const [pageInfo, setPageInfo] = useState<OffsetPage>({
    number: 0,
    size: 20,
    totalElements: 0,
    totalPages: 1,
  });
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<unknown>(null);
  const [reloadTick, setReloadTick] = useState(0);
  const lastAuditVersionRef = useRef<number>(auditVersion);

  // On-Demand Right Inspector (default CLOSED; click any audit row to open JSON diff)
  const [selectedEntry, setSelectedEntry] = useState<AuditEntryResponse | null>(null);

  // Keep one exact interval while paging. Only an explicit refresh moves the preset window.
  const preset = useMemo(() => {
    if (!activePresetDays) return null;
    const now = Date.now();
    return {
      from: new Date(now - activePresetDays * 86_400_000).toISOString(),
      to: new Date(now).toISOString(),
    };
  }, [activePresetDays, reloadTick]);
  const fromLocal = preset ? toLocalDateTimeInput(preset.from) : manualFrom;
  const toLocal = preset ? toLocalDateTimeInput(preset.to) : manualTo;
  const validationErrors = validateAuditWindow({ fromLocal, toLocal, size });
  const hasValidationError = Boolean(validationErrors.range || validationErrors.size);
  const hasActiveFilters = Boolean(actorUser || targetType || targetId.trim() || fromLocal || toLocal);

  // Silently refresh when returning to Audit tab after a write occurred in Tab 1/2/3
  useEffect(() => {
    if (!isActive || auditVersion === lastAuditVersionRef.current) {
      return;
    }
    lastAuditVersionRef.current = auditVersion;
    setReloadTick((t) => t + 1);
  }, [isActive, auditVersion]);

  useEffect(() => {
    if (hasValidationError) {
      setLoading(false);
      return;
    }
    const controller = new AbortController();
    setLoading(true);
    setError(null);
    listAuditLogs(
      client,
      {
        actorUserId: actorUser?.userId,
        targetType: targetType || undefined,
        targetId: debouncedTargetId.trim() || undefined,
        from: preset?.from ?? (fromLocal ? toUtcIso(fromLocal) : undefined),
        to: preset?.to ?? (toLocal ? toUtcIso(toLocal) : undefined),
        page: pageNum,
        size,
      },
      controller.signal,
    )
      .then((res) => {
        if (!controller.signal.aborted) {
          if (res.items.length === 0 && pageNum > 0 && res.page.totalPages > 0) {
            setPageNum(Math.max(0, res.page.totalPages - 1));
            return;
          }
          setItems(res.items);
          setPageInfo(res.page);
        }
      })
      .catch((err) => {
        if (!controller.signal.aborted) {
          setError(err);
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setLoading(false);
        }
      });
    return () => controller.abort();
  }, [
    client,
    actorUser,
    targetType,
    debouncedTargetId,
    preset,
    fromLocal,
    toLocal,
    size,
    pageNum,
    hasValidationError,
    reloadTick,
  ]);

  const applyRangePreset = useCallback(
    (days: number) => {
      if (activePresetDays === days) {
        setActivePresetDays(null);
        setFromLocal('');
        setToLocal('');
        setPageNum(0);
        return;
      }
      setActivePresetDays(days);
      setPageNum(0);
    },
    [activePresetDays],
  );

  const closeInspector = useCallback(() => {
    setSelectedEntry(null);
  }, []);

  function handleSelectRow(entry: AuditEntryResponse) {
    setSelectedEntry((prev) => (prev?.id === entry.id ? null : entry));
  }

  function handleClearFilters() {
    setActorUser(null);
    setTargetType('');
    setTargetId('');
    setFromLocal('');
    setToLocal('');
    setActivePresetDays(null);
    setPageNum(0);
  }

  const advancedFilterCount = (actorUser ? 1 : 0) + (fromLocal || toLocal ? 1 : 0);

  // Publish Tab 4 header Reload action to shared AuthzAdminPage shell only while active
  useLayoutEffect(() => {
    if (!isActive) {
      return;
    }
    onHeaderActionsChange?.(
      <button
        type="button"
        className={`${kitStyles.btn} ${kitStyles.btnSecondary}`}
        disabled={loading || hasValidationError}
        onClick={() => setReloadTick((t) => t + 1)}
      >
        <Icon name="refresh" size={14} /> Tải lại
      </button>,
    );
    return () => onHeaderActionsChange?.(null);
  }, [isActive, onHeaderActionsChange, loading, hasValidationError]);

  // Publish Audit diff SideInspector to shared AuthzAdminPage shell only while active
  useLayoutEffect(() => {
    if (!isActive) {
      return;
    }
    if (!selectedEntry) {
      onInspectorChange?.(null);
      return;
    }
    const beforeSnap = parseAuditSnapshot(selectedEntry.beforeSnapshot);
    const afterSnap = parseAuditSnapshot(selectedEntry.afterSnapshot);
    onInspectorChange?.(
      <SideInspector
        ariaLabel={`Chi tiết nhật ký phân quyền #${selectedEntry.id}`}
        focusKey={selectedEntry.id}
        title={`Nhật ký #${selectedEntry.id}`}
        subtitle={selectedEntry.correlationId || selectedEntry.action}
        statusBadge={
          <StatusTag
            tone={mapAuditStatusTone(selectedEntry.action, selectedEntry.afterSnapshot)}
            label={auditActionLabel(selectedEntry.action)}
          />
        }
        onClose={closeInspector}
        footer={
          <button
            type="button"
            className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnFull}`}
            onClick={closeInspector}
          >
            Đóng đối chiếu
          </button>
        }
      >
        <dl className={kitStyles.inspectorDl}>
          <div className={kitStyles.inspectorDlRow}>
            <dt>Thời điểm</dt>
            <dd className={kitStyles.tabular}>{formatViDateTime(selectedEntry.createdAt)}</dd>
          </div>
          <div className={kitStyles.inspectorDlRow}>
            <dt>Người thực hiện</dt>
            <dd className={kitStyles.mono} translate="no">
              {selectedEntry.actorUserId ? `User #${selectedEntry.actorUserId}` : 'Hệ thống'}
            </dd>
          </div>
          <div className={kitStyles.inspectorDlRow}>
            <dt>Đối tượng</dt>
            <dd>
              {auditTargetLabel(selectedEntry.targetType)} ·{' '}
              <span className={kitStyles.mono} translate="no">
                {selectedEntry.targetId}
              </span>
            </dd>
          </div>
          <div className={kitStyles.inspectorDlRow}>
            <dt>Mã hành động</dt>
            <dd className={kitStyles.mono} translate="no">
              {selectedEntry.action}
            </dd>
          </div>
        </dl>

        <div className={kitStyles.inspectorSection}>
          <div className={kitStyles.inspectorSectionHead}>
            <span>Lý do ghi nhận</span>
          </div>
          <p className={edStyles.inspectorNote}>{selectedEntry.reason || '—'}</p>
        </div>

        <div className={kitStyles.inspectorSection}>
          <div className={kitStyles.inspectorSectionHead}>
            <span>Trạng thái trước</span>
          </div>
          {beforeSnap.kind !== 'empty' ? (
            <pre className={edStyles.codeBlock} translate="no">
              {beforeSnap.text}
            </pre>
          ) : (
            <p className={edStyles.inspectorMuted}>Không có dữ liệu ảnh chụp trước.</p>
          )}
        </div>

        <div className={kitStyles.inspectorSection}>
          <div className={kitStyles.inspectorSectionHead}>
            <span>Trạng thái sau</span>
          </div>
          {afterSnap.kind !== 'empty' ? (
            <pre className={edStyles.codeBlock} translate="no">
              {afterSnap.text}
            </pre>
          ) : (
            <p className={edStyles.inspectorMuted}>Không có dữ liệu ảnh chụp sau.</p>
          )}
        </div>
      </SideInspector>,
    );
    return () => onInspectorChange?.(null);
  }, [isActive, onInspectorChange, selectedEntry, closeInspector]);

  return (
    <>
      <FilterBar
        end={
          <SegmentedControl
            ariaLabel="Chọn nhanh khoảng thời gian"
            value={activePresetDays ? String(activePresetDays) : null}
            options={[
              { value: '1', label: '24 giờ' },
              { value: '7', label: '7 ngày' },
              { value: '30', label: '30 ngày' },
              { value: '90', label: '90 ngày' },
            ]}
            onChange={(nextDays) => applyRangePreset(Number(nextDays))}
          />
        }
      >
        <SearchBox
          id={targetIdInputId}
          label="Mã đối tượng"
          value={targetId}
          spellCheck={false}
          autoComplete="off"
          placeholder="Mã đối tượng (VD: 42, cv_ctsv:DRL)…"
          className={edStyles.searchBoxAudit}
          onChange={(nextValue) => {
            setTargetId(nextValue);
            setPageNum(0);
          }}
        />

        <label htmlFor={targetTypeId} className={kitStyles.srOnly}>
          Loại đối tượng
        </label>
        <select
          id={targetTypeId}
          className={`${kitStyles.filterSelect}${
            targetType ? ` ${kitStyles.filterSelectActive}` : ''
          }`}
          value={targetType}
          onChange={(e) => {
            setTargetType(e.currentTarget.value);
            setPageNum(0);
          }}
        >
          <option value="">Tất cả loại đối tượng</option>
          {Object.entries(AUDIT_TARGET_LABELS).map(([key, label]) => (
            <option key={key} value={key}>
              {label}
            </option>
          ))}
        </select>

        <button
          type="button"
          className={`${kitStyles.btn} ${kitStyles.btnSecondary}${
            showAdvanced || advancedFilterCount > 0 ? ` ${kitStyles.filterTriggerActive}` : ''
          }`}
          aria-expanded={showAdvanced}
          onClick={() => setShowAdvanced((prev) => !prev)}
        >
          <Icon name="calendar" size={14} />
          <span>Người &amp; thời gian</span>
          {advancedFilterCount > 0 && (
            <span className={kitStyles.filterBadgeCount}>{advancedFilterCount}</span>
          )}
        </button>

        {hasActiveFilters && (
          <button
            type="button"
            className={kitStyles.filterResetBtn}
            onClick={handleClearFilters}
          >
            <Icon name="close" size={13} />
            <span>Xóa lọc</span>
          </button>
        )}
      </FilterBar>

      {showAdvanced && (
        <div className={edStyles.advancedDrawer}>
          <UserPicker
            client={client}
            label="Người thực hiện"
            compact
            selected={actorUser}
            onSelect={(u) => {
              setActorUser(u);
              setPageNum(0);
            }}
          />
          <div className={kitStyles.filterControls}>
            <div className={kitStyles.filterField}>
              <label htmlFor={fromInputId}>Từ thời điểm</label>
              <input
                id={fromInputId}
                type="datetime-local"
                className={edStyles.dateInput}
                value={fromLocal}
                aria-invalid={Boolean(validationErrors.range)}
                aria-describedby={validationErrors.range ? rangeErrorId : undefined}
                onChange={(e) => {
                  setFromLocal(e.currentTarget.value);
                  setToLocal(toLocal);
                  setActivePresetDays(null);
                  setPageNum(0);
                }}
              />
            </div>

            <div className={kitStyles.filterField}>
              <label htmlFor={toInputId}>Đến thời điểm</label>
              <input
                id={toInputId}
                type="datetime-local"
                className={edStyles.dateInput}
                value={toLocal}
                aria-invalid={Boolean(validationErrors.range)}
                aria-describedby={validationErrors.range ? rangeErrorId : undefined}
                onChange={(e) => {
                  setToLocal(e.currentTarget.value);
                  setFromLocal(fromLocal);
                  setActivePresetDays(null);
                  setPageNum(0);
                }}
              />
            </div>
          </div>
        </div>
      )}

      {(validationErrors.range || validationErrors.size) && (
        <div id={rangeErrorId}>
          <NoticeBanner tone="err" title="Khoảng lọc nhật ký chưa hợp lệ">
            <span>{validationErrors.range || validationErrors.size}</span>
          </NoticeBanner>
        </div>
      )}

      {!hasValidationError && (
        <StatePanel
          loading={loading && items.length === 0}
          error={error}
          empty={!loading && !error && items.length === 0}
          emptyTitle={hasActiveFilters ? 'Không có bản ghi nhật ký phù hợp' : 'Chưa có nhật ký phân quyền'}
          emptyMessage={
            hasActiveFilters
              ? 'Không có thay đổi phân quyền nào khớp với bộ lọc hiện tại.'
              : 'Mọi thay đổi cấp quyền, mẫu quyền và công tắc khẩn cấp sẽ được ghi nhận tại đây.'
          }
          emptyAction={
            hasActiveFilters ? (
              <button
                type="button"
                className={`${kitStyles.btn} ${kitStyles.btnSecondary}`}
                onClick={handleClearFilters}
              >
                Xóa bộ lọc
              </button>
            ) : undefined
          }
          onRetry={() => setReloadTick((t) => t + 1)}
        />
      )}

      {!hasValidationError && !error && items.length > 0 && (
        <>
          <DataTable ariaLabel="Danh sách nhật ký phân quyền" busy={loading}>
            <thead>
              <tr>
                <th scope="col">Thời điểm</th>
                <th scope="col">Hành động</th>
                <th scope="col">Đối tượng &amp; Lý do</th>
                <th scope="col">Người thực hiện</th>
              </tr>
            </thead>
            <tbody>
              {items.map((entry) => {
                const isSelected = selectedEntry?.id === entry.id;
                return (
                  <tr
                    key={entry.id}
                    className={`${kitStyles.tableRowInteractive}${
                      isSelected ? ` ${kitStyles.tableRowSelected}` : ''
                    }`}
                    onClick={() => handleSelectRow(entry)}
                  >
                    <td data-label="Thời điểm" className={edStyles.periodCell}>
                      {formatViDateTime(entry.createdAt)}
                    </td>
                    <td data-label="Hành động">
                      <div className={edStyles.cellStack}>
                        <div>
                          <StatusTag
                            tone={mapAuditStatusTone(entry.action, entry.afterSnapshot)}
                            label={auditActionLabel(entry.action)}
                          />
                        </div>
                        <span className={edStyles.cellSubMono} translate="no">
                          {entry.action}
                        </span>
                      </div>
                    </td>
                    <td data-label="Đối tượng & Lý do">
                      <div className={edStyles.cellStack}>
                        <button
                          type="button"
                          className={kitStyles.rowTriggerBtn}
                          aria-expanded={isSelected}
                          onClick={(e) => {
                            e.stopPropagation();
                            handleSelectRow(entry);
                          }}
                        >
                          {auditTargetLabel(entry.targetType)} ·{' '}
                          <span className={kitStyles.mono} translate="no">
                            {entry.targetId}
                          </span>
                        </button>
                        <span className={edStyles.reasonPreview}>{entry.reason || '—'}</span>
                        {entry.correlationId && (
                          <span className={edStyles.cellSubMono} translate="no">
                            {entry.correlationId}
                          </span>
                        )}
                      </div>
                    </td>
                    <td data-label="Người thực hiện" className={edStyles.cellSubMono} translate="no">
                      {entry.actorUserId ? `User #${entry.actorUserId}` : 'Hệ thống'}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </DataTable>

          <PaginationBar
            page={pageInfo}
            disabled={loading}
            pageSizeOptions={[20, 50, 100]}
            onPageSizeChange={(nextSize) => {
              setSize(nextSize);
              setPageNum(0);
            }}
            onPageChange={setPageNum}
          />
        </>
      )}
    </>
  );
}
