import { useCallback, useState } from 'react';
import type { AuthClient } from '../../shared/types/api';
import { Icon } from '../../shared/ui/Icon';
import { DataTable, FilterBar, SearchBox, StatusTag, StatePanel, PaginationBar, kitStyles as kit } from '../../shared/ui/kit';
import { duration, failedBeforeRun, isId, modeName, nameOf, number, outcomes, time, tone } from './syncAdminModel';
import type { Group, Resource, Run } from './syncAdminTypes';
import { history } from './syncAdminApi';
import { useRead } from './useSyncAdmin';
import css from './SyncAdmin.module.css';

export const emptyFilter = { resource: '', groupId: '', status: '', page: 0 };
export function useHistory(client: AuthClient, filter: typeof emptyFilter, version: number, visible: boolean) {
  const [retry, setRetry] = useState(0);
  const { resource, groupId, status, page } = filter;
  const invalid = groupId !== '' && !isId(groupId);
  const params = new URLSearchParams({ page: String(page), size: '10' });
  if (groupId) params.set('groupId', groupId);
  if (resource) params.set('resource', resource);
  if (status) params.set('status', status);
  const query = !visible || invalid ? '' : params.toString();
  const load = useCallback((signal: AbortSignal) => history(client, query, signal), [client, query]);
  const { data, error } = useRead(query, load, version + retry);
  return { data, error, invalid, retry: () => setRetry(n => n + 1) };
}
export function SyncRunHistory({ rows, filter, change, result, current, onRun, onGroup, tracked }: {
  result: ReturnType<typeof useHistory>;
  tracked?: Group;
  rows: Resource[];
  filter: typeof emptyFilter;
  change: (next: typeof emptyFilter) => void;
  current?: string;
  onRun: (run: Run) => void;
  onGroup: (id: string) => void;
}) {
  const { resource, status, groupId } = filter;
  const { data, error, invalid, retry } = result;
  const beforeRun = (!groupId || groupId.toLowerCase() === tracked?.groupId) &&
    failedBeforeRun(rows.find(row => row.resource === resource), tracked);
  const clear = () => change(emptyFilter);
  return <div className={css.history}>
    <FilterBar end={<>
      {data && <span>{number(data.page.totalElements)} lượt</span>}
      {(groupId || resource || status) && <button className={kit.filterResetBtn} onClick={clear}>Xóa bộ lọc</button>}
    </>}>
      <SearchBox label="Tìm mã nhóm" placeholder="Tìm mã nhóm" value={groupId} ariaInvalid={invalid}
        ariaDescribedBy={invalid ? 'sync-id-help' : undefined} onChange={id => change({ ...filter, groupId: id.trim(), page: 0 })} />
      <select aria-label="Lọc tài nguyên" className={kit.filterSelect} value={resource}
        onChange={e => change({ ...filter, resource: e.target.value, page: 0 })}>
        <option value="">Tất cả tài nguyên</option>
        {rows.map(r => <option key={r.resource} value={r.resource}>{nameOf(r.resource)}</option>)}
      </select>
      <select aria-label="Trạng thái lượt" className={kit.filterSelect} value={status}
        onChange={e => change({ ...filter, status: e.target.value, page: 0 })}>
        <option value="">Mọi trạng thái</option>
        {(['RUNNING','SUCCESS','FAILED','INTERRUPTED'] as const).map(k => <option key={k} value={k}>{outcomes[k]}</option>)}
      </select>
    </FilterBar>
    {invalid ? <p id="sync-id-help" className={css.warn}>Nhập mã nhóm đầy đủ gồm 36 ký tự từ chi tiết nhóm.</p> :
      <StatePanel loading={!data && !error} error={error} onRetry={retry}
        empty={data?.items.length === 0} emptyTitle="Không có lượt phù hợp" emptyMessage={beforeRun
          ? 'Lần đồng bộ gần nhất của tài nguyên gặp lỗi trước khi tạo lượt. Xem chi tiết tài nguyên để xử lý.'
          : 'Chỉ hiển thị các lượt đã được tạo.'} />}
    {data && data.items.length > 0 && <>
      <DataTable ariaLabel="Lịch sử đồng bộ" responsiveCards={false}>
        <thead><tr><th>Tài nguyên</th><th>Mã nhóm</th><th>Trạng thái</th><th>Chế độ</th>
          <th className={css.numeric}>Bản ghi</th><th>Bắt đầu</th><th>Thời lượng</th><th aria-label="Chi tiết" /></tr></thead>
        <tbody>{data.items.map(run => <tr key={run.runId} onClick={() => onRun(run)}
          className={kit.tableRowInteractive + (current === run.runId ? ' ' + kit.tableRowSelected : '')}>
          <td><button className={kit.rowTriggerBtn}>{nameOf(run.resource)}</button></td>
          <td data-label="Mã nhóm">{run.groupId ? <button className={css.link} title={run.groupId}
            onClick={e => { e.stopPropagation(); onGroup(run.groupId!); }}>{run.groupId.slice(0,8)}</button> : '—'}</td>
          <td><StatusTag label={outcomes[run.status]} tone={tone(run.status)} /></td>
          <td data-label="Chế độ">{modeName(run.mode)}</td>
          <td data-label="Bản ghi" className={css.numeric}>{number(run.processedRows)}</td>
          <td data-label="Bắt đầu">{time(run.startedAt, true)}</td>
          <td data-label="Thời lượng">{duration(run.startedAt, run.finishedAt)}</td>
          <td className={css.actions}><button aria-label={'Chi tiết lượt ' + nameOf(run.resource)}><Icon name="chevron" size={15}/></button></td>
        </tr>)}</tbody>
      </DataTable>
      <PaginationBar page={data.page} onPageChange={page => change({ ...filter, page })}/>
    </>}
  </div>;
}
