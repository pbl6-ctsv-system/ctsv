import { useId } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import {
  FilterBar, FilterChips, FilterExtras, NoticeBanner, SearchBox, SegmentedControl, kitStyles as k,
  type FilterChip,
} from '../../../shared/ui/kit';
import { UserPicker } from './AuthzAdminComponents';
import type { AdminLocation, QueryChanges } from './adminLocation';
import {
  auditActionLabel, auditTargetLabel, formatViDateTime, toUtcIso,
} from './authzAdminModel';
import { AUDIT_RANGES, type useAuditLog } from './useAuditLog';
import s from './AuthzAdminEditorial.module.css';
import styles from './AuditTab.module.css';

const clearTime = { from: null, to: null, range: null };
const clearAll = { ...clearTime, keyword: null, action: null, targetType: null, targetId: null, actorUserId: null };

export function AuditFilters({ client, filters, update }: {
  client: AuthClient;
  filters: ReturnType<typeof useAuditLog>;
  update: AdminLocation['update'];
}) {
  const { keyword, actions, action, targets, targetType, actorUserId, targetId, range, fromLocal, toLocal, validation } = filters;
  const actorName = filters.data?.items.find((row) => row.actorUserId === actorUserId)?.actorDisplayName;
  const actorLabel = actorName?.trim() || 'Người dùng #' + actorUserId;
  const errorId = useId();
  const actionId = useId();
  const targetTypeId = useId();
  const fromId = useId();
  const toId = useId();
  const apply = (changes: QueryChanges) => update({ page: null, auditId: null, ...changes });
  const extraCount = Number(Boolean(actorUserId)) + Number(Boolean(targetId.trim())) +
    Number(Boolean(fromLocal || toLocal));
  const dateLabel = (value: string) => toUtcIso(value) ? formatViDateTime(value) : 'Ngày không hợp lệ';
  const period = (fromLocal ? dateLabel(fromLocal) : '90 ngày trước mốc cuối') + ' – ' +
    (toLocal ? dateLabel(toLocal) : 'Hiện tại');
  const chips: FilterChip[] = [];
  if (keyword.trim()) chips.push({ key: 'keyword', label: 'Từ khóa “' + keyword.trim() + '”', onRemove: () => apply({ keyword: null }) });
  if (action) chips.push({ key: 'action', label: auditActionLabel(action), onRemove: () => apply({ action: null }) });
  if (targetType) chips.push({ key: 'type', label: auditTargetLabel(targetType), onRemove: () => apply({ targetType: null }) });
  if (targetId.trim()) chips.push({
    key: 'target', label: /^\d{1,19}$/.test(targetId.trim()) ? 'Mã đối tượng #' + targetId.trim() : 'Mã đối tượng',
    onRemove: () => apply({ targetId: null }),
  });
  if (actorUserId) chips.push({ key: 'actor', label: actorLabel, onRemove: () => apply({ actorUserId: null }) });
  if (fromLocal || toLocal) chips.push({ key: 'period', label: period, onRemove: () => apply(clearTime) });

  const periods = (
    <SegmentedControl
      ariaLabel="Chọn nhanh khoảng thời gian"
      value={range ?? null}
      options={AUDIT_RANGES}
      onChange={(value) => apply({ ...clearTime, range: value === range ? null : value })}
    />
  );
  return (
    <div className={styles.toolbar}>
      <FilterBar>
        <SearchBox label="Tìm nhật ký" value={keyword} maxLength={512}
          className={styles.search} placeholder="Tìm nhật ký…"
          spellCheck={false} autoComplete="off" onChange={(value) => apply({ keyword: value })} />
        <label htmlFor={actionId} className={k.srOnly}>Hành động</label>
        <select id={actionId} value={action} className={k.filterSelect + ' ' + styles.select}
          onChange={(event) => apply({ action: event.currentTarget.value })}>
          <option value="">Mọi hành động</option>
          {actions.map(([code, label]) => <option key={code} value={code}>{label}</option>)}
        </select>
        <label htmlFor={targetTypeId} className={k.srOnly}>Loại đối tượng</label>
        <select id={targetTypeId} value={targetType} className={k.filterSelect + ' ' + styles.select}
          onChange={(event) => apply({ targetType: event.currentTarget.value })}>
          <option value="">Mọi đối tượng</option>
          {targets.map(([code, label]) => <option key={code} value={code}>{label}</option>)}
        </select>
        <FilterExtras label="Người & thời gian" count={extraCount}>
          <div className={styles.extraFields}>
            {periods}
            {actorUserId ? (
              <div className={styles.linkedActor}>
                <span>Người thực hiện · {actorLabel}</span>
                <button type="button" className={k.btn + ' ' + k.btnSecondary}
                  onClick={() => apply({ actorUserId: null })}>Đổi người</button>
              </div>
            ) : (
              <UserPicker client={client} label="Người thực hiện" compact selected={null}
                onSelect={(user) => apply({ actorUserId: user?.userId })} />
            )}
            <div className={styles.dateRange}>
              <div className={k.filterField}>
                <label htmlFor={fromId}>Từ thời điểm</label>
                <input id={fromId} type="datetime-local" value={fromLocal} className={s.dateInput}
                  aria-invalid={Boolean(validation)} aria-describedby={validation ? errorId : undefined}
                  onChange={(event) => apply({ range: null, from: event.currentTarget.value, to: toLocal })} />
              </div>
              <div className={k.filterField}>
                <label htmlFor={toId}>Đến thời điểm</label>
                <input id={toId} type="datetime-local" value={toLocal} className={s.dateInput}
                  aria-invalid={Boolean(validation)} aria-describedby={validation ? errorId : undefined}
                  onChange={(event) => apply({ range: null, from: fromLocal, to: event.currentTarget.value })} />
              </div>
              <div className={k.filterField}>
                <label htmlFor={targetTypeId + '-code'}>Mã đối tượng</label>
                <input id={targetTypeId + '-code'} type="text" translate="no" value={targetId}
                  spellCheck={false} autoComplete="off" placeholder="Nhập đúng mã"
                  onChange={(event) => apply({ targetId: event.currentTarget.value })} />
              </div>
            </div>
          </div>
        </FilterExtras>
      </FilterBar>
      <FilterChips chips={chips} onClear={() => apply(clearAll)} />
      {!fromLocal && !toLocal && <div className={s.rangeNote}>90 ngày gần nhất</div>}
      {validation && (
        <div id={errorId}>
          <NoticeBanner tone="err" title="Bộ lọc nhật ký chưa hợp lệ">{validation}</NoticeBanner>
        </div>
      )}
    </div>
  );
}
