import { useCallback, useEffect, useId, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { Button } from '../../../shared/ui/Button';
import { Icon } from '../../../shared/ui/Icon';
import workspace from '../../../shared/ui/WorkspacePage.module.css';
import { listAuditLogs } from './authzAdminApi';
import {
  AdminDialog,
  InlineBanner,
  OffsetPaginationBar,
  StatePanel,
  UserPicker,
} from './AuthzAdminComponents';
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
import styles from './AuthzAdmin.module.css';

export function AuditTab({ client }: { client: AuthClient }) {
  const targetTypeId = useId();
  const targetIdInputId = useId();
  const fromInputId = useId();
  const toInputId = useId();
  const rangeErrorId = useId();
  const sizeSelectId = useId();

  const [actorUser, setActorUser] = useState<IdentitySummaryResponse | null>(null);
  const [targetType, setTargetType] = useState('');
  const [targetId, setTargetId] = useState('');
  const [fromLocal, setFromLocal] = useState('');
  const [toLocal, setToLocal] = useState('');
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
  const [selectedEntry, setSelectedEntry] = useState<AuditEntryResponse | null>(null);

  const validationErrors = validateAuditWindow({ fromLocal, toLocal, size });
  const hasValidationError = Boolean(validationErrors.range || validationErrors.size);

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
        targetId: targetId.trim() || undefined,
        from: fromLocal ? toUtcIso(fromLocal) : undefined,
        to: toLocal ? toUtcIso(toLocal) : undefined,
        page: pageNum,
        size,
      },
      controller.signal,
    )
      .then((res) => {
        if (!controller.signal.aborted) {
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
    targetId,
    fromLocal,
    toLocal,
    size,
    pageNum,
    hasValidationError,
    reloadTick,
  ]);

  const applyRangePreset = useCallback((days: number) => {
    const now = Date.now();
    setFromLocal(toLocalDateTimeInput(new Date(now - days * 24 * 60 * 60 * 1000).toISOString()));
    setToLocal(toLocalDateTimeInput(new Date(now).toISOString()));
    setPageNum(0);
  }, []);

  const beforeSnap = selectedEntry ? parseAuditSnapshot(selectedEntry.beforeSnapshot) : null;
  const afterSnap = selectedEntry ? parseAuditSnapshot(selectedEntry.afterSnapshot) : null;

  return (
    <div className={styles.tabPanel}>
      <div className={workspace.card}>
        <div className={styles.toolbar}>
          <div>
            <h2>Nhật ký phân quyền (Audit Log · Chỉ đọc)</h2>
            <p className={styles.fieldHint}>
              Ghi nhận nguyên tử mọi thay đổi bản cấp quyền, mẫu vai trò, tắt khẩn cấp và danh tính
              L1A. Giới hạn tối đa 90 ngày và 100 bản ghi mỗi trang.
            </p>
          </div>
          <Button
            variant="secondary"
            disabled={loading || hasValidationError}
            onClick={() => setReloadTick((t) => t + 1)}
          >
            <Icon name="refresh" size={14} /> Tải lại
          </Button>
        </div>

        <UserPicker
          client={client}
          label="Người thực hiện (actorUserId, tùy chọn)"
          compact
          selected={actorUser}
          onSelect={(u) => {
            setActorUser(u);
            setPageNum(0);
          }}
        />

        <div className={styles.filterGrid}>
          <div className={styles.filterField}>
            <label htmlFor={targetTypeId}>Loại đối tượng</label>
            <select
              id={targetTypeId}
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
          </div>

          <div className={styles.filterField}>
            <label htmlFor={targetIdInputId}>Mã đối tượng (targetId)</label>
            <input
              id={targetIdInputId}
              type="text"
              value={targetId}
              placeholder="Ví dụ: 42 hoặc cv_ctsv:DRL"
              onChange={(e) => {
                setTargetId(e.currentTarget.value);
                setPageNum(0);
              }}
            />
          </div>

          <div className={styles.filterField}>
            <label htmlFor={fromInputId}>Từ thời điểm</label>
            <input
              id={fromInputId}
              type="datetime-local"
              value={fromLocal}
              aria-invalid={Boolean(validationErrors.range)}
              aria-describedby={validationErrors.range ? rangeErrorId : undefined}
              onChange={(e) => {
                setFromLocal(e.currentTarget.value);
                setPageNum(0);
              }}
            />
          </div>

          <div className={styles.filterField}>
            <label htmlFor={toInputId}>Đến thời điểm</label>
            <input
              id={toInputId}
              type="datetime-local"
              value={toLocal}
              aria-invalid={Boolean(validationErrors.range)}
              aria-describedby={validationErrors.range ? rangeErrorId : undefined}
              onChange={(e) => {
                setToLocal(e.currentTarget.value);
                setPageNum(0);
              }}
            />
          </div>

          <div className={styles.filterField}>
            <label htmlFor={sizeSelectId}>Số dòng / trang</label>
            <select
              id={sizeSelectId}
              value={String(size)}
              onChange={(e) => {
                setSize(Number(e.currentTarget.value));
                setPageNum(0);
              }}
            >
              <option value="20">20 dòng</option>
              <option value="50">50 dòng</option>
              <option value="100">100 dòng (tối đa)</option>
            </select>
          </div>
        </div>

        <div className={styles.actionGroup}>
          <span className={styles.fieldHint}>Chọn nhanh khoảng thời gian:</span>
          <Button variant="secondary" className={styles.compactBtn} onClick={() => applyRangePreset(1)}>
            24 giờ
          </Button>
          <Button variant="secondary" className={styles.compactBtn} onClick={() => applyRangePreset(7)}>
            7 ngày
          </Button>
          <Button variant="secondary" className={styles.compactBtn} onClick={() => applyRangePreset(30)}>
            30 ngày
          </Button>
          <Button variant="secondary" className={styles.compactBtn} onClick={() => applyRangePreset(90)}>
            90 ngày
          </Button>
          {(fromLocal || toLocal) && (
            <Button
              variant="secondary"
              className={styles.compactBtn}
              onClick={() => {
                setFromLocal('');
                setToLocal('');
                setPageNum(0);
              }}
            >
              Xóa mốc ngày
            </Button>
          )}
        </div>

        {hasValidationError && (
          <InlineBanner tone="danger" title="Khoảng lọc nhật ký không hợp lệ">
            <span id={rangeErrorId}>{validationErrors.range ?? validationErrors.size}</span>
          </InlineBanner>
        )}

        {!hasValidationError && (loading || error || items.length === 0) ? (
          <StatePanel
            loading={loading}
            error={error}
            empty={!loading && !error && items.length === 0}
            emptyTitle="Chưa có bản ghi nhật ký phù hợp"
            emptyMessage="Không tìm thấy thao tác phân quyền nào trong điều kiện lọc hiện tại."
            onRetry={() => setReloadTick((t) => t + 1)}
          />
        ) : !hasValidationError ? (
          <>
            <div className={styles.tableScroll}>
              <table className={styles.dataTable}>
                <thead>
                  <tr>
                    <th scope="col">Thời điểm</th>
                    <th scope="col">Người thực hiện</th>
                    <th scope="col">Đối tượng</th>
                    <th scope="col">Hành động</th>
                    <th scope="col">Lý do &amp; Correlation ID</th>
                    <th scope="col">Chi tiết</th>
                  </tr>
                </thead>
                <tbody>
                  {items.map((entry) => {
                    const tone = auditActionTone(entry.action, entry.afterSnapshot);
                    return (
                      <tr key={entry.id}>
                        <td>{formatViDateTime(entry.createdAt)}</td>
                        <td className={styles.mono}>
                          {entry.actorUserId ? `User #${entry.actorUserId}` : 'Hệ thống'}
                        </td>
                        <td>
                          <div className={styles.cellStack}>
                            <span className={styles.cellPrimary}>
                              {auditTargetLabel(entry.targetType)}
                            </span>
                            <span className={`${styles.cellSub} ${styles.mono}`}>
                              {entry.targetId}
                            </span>
                          </div>
                        </td>
                        <td>
                          <div className={styles.cellStack}>
                            <span
                              className={`${styles.badgeInline} ${
                                tone === 'create'
                                  ? styles.badgeCreate
                                  : tone === 'danger'
                                    ? styles.badgeDanger
                                    : styles.badgeUpdate
                              }`}
                            >
                              {auditActionLabel(entry.action)}
                            </span>
                            <span className={`${styles.cellSub} ${styles.mono}`}>
                              {entry.action}
                            </span>
                          </div>
                        </td>
                        <td>
                          <div className={styles.cellStack}>
                            <span>{entry.reason || '—'}</span>
                            {entry.correlationId && (
                              <span className={`${styles.cellSub} ${styles.mono}`}>
                                {entry.correlationId}
                              </span>
                            )}
                          </div>
                        </td>
                        <td>
                          <Button
                            variant="secondary"
                            className={styles.compactBtn}
                            onClick={() => setSelectedEntry(entry)}
                          >
                            Xem chi tiết
                          </Button>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>

            <OffsetPaginationBar
              page={pageInfo}
              disabled={loading}
              onPageChange={setPageNum}
            />
          </>
        ) : null}
      </div>

      {selectedEntry && (
        <AdminDialog
          title={`Chi tiết nhật ký #${selectedEntry.id}`}
          size="lg"
          onClose={() => setSelectedEntry(null)}
          footer={
            <Button variant="primary" onClick={() => setSelectedEntry(null)}>
              Đóng
            </Button>
          }
        >
          <div className={styles.formStack}>
            <div className={styles.formGrid}>
              <div className={styles.cellStack}>
                <span className={styles.cellSub}>Thời điểm</span>
                <strong>{formatViDateTime(selectedEntry.createdAt)}</strong>
              </div>
              <div className={styles.cellStack}>
                <span className={styles.cellSub}>Người thực hiện</span>
                <strong className={styles.mono}>
                  {selectedEntry.actorUserId ? `User #${selectedEntry.actorUserId}` : 'Hệ thống'}
                </strong>
              </div>
              <div className={styles.cellStack}>
                <span className={styles.cellSub}>Đối tượng</span>
                <strong>
                  {auditTargetLabel(selectedEntry.targetType)} · {selectedEntry.targetId}
                </strong>
              </div>
              <div className={styles.cellStack}>
                <span className={styles.cellSub}>Hành động</span>
                <strong>{auditActionLabel(selectedEntry.action)}</strong>
              </div>
            </div>

            <div className={styles.subCard}>
              <h3>Lý do &amp; Correlation ID</h3>
              <p>{selectedEntry.reason || 'Không có lý do ghi nhận.'}</p>
              {selectedEntry.correlationId && (
                <span className={`${styles.cellSub} ${styles.mono}`}>
                  correlationId: {selectedEntry.correlationId}
                </span>
              )}
            </div>

            <div className={styles.diffGrid}>
              <div className={styles.subCard}>
                <h3>Trạng thái trước (beforeSnapshot)</h3>
                {beforeSnap && beforeSnap.kind !== 'empty' ? (
                  <pre className={styles.codeBlock}>{beforeSnap.text}</pre>
                ) : (
                  <span className={styles.fieldHint}>Không có (tạo mới).</span>
                )}
              </div>
              <div className={styles.subCard}>
                <h3>Trạng thái sau (afterSnapshot)</h3>
                {afterSnap && afterSnap.kind !== 'empty' ? (
                  <pre className={styles.codeBlock}>{afterSnap.text}</pre>
                ) : (
                  <span className={styles.fieldHint}>Không có dữ liệu ảnh chụp sau.</span>
                )}
              </div>
            </div>
          </div>
        </AdminDialog>
      )}
    </div>
  );
}
