import { useState } from 'react';
import { Icon } from '../../shared/ui/Icon';
import { DataTable, FilterBar, SearchBox, StatusTag, kitStyles as kit } from '../../shared/ui/kit';
import { domains, failedBeforeRun, filterResources, modeName, nameOf, needsAttention, number, statusLabels, time, tone } from './syncAdminModel';
import type { Domain, Resource, Group } from './syncAdminTypes';
import css from './SyncAdmin.module.css';

export function SyncResourceTable({ rows, onSelect, current, onRun, disabled, selected, change, replay, review, tracked }: {
  rows: Resource[];
  onSelect: (row: Resource) => void;
  current?: string;
  onRun: (row: Resource) => void;
  disabled: boolean;
  selected?: string[];
  change: (next: string[]) => void;
  replay: boolean;
  review: () => void;
  tracked?: Group;
}) {
  const [query, setQuery] = useState('');
  const [filter, setFilter] = useState('');
  const [expanded, setExpanded] = useState(() => {
    const targets = rows.filter(needsAttention);
    return new Set((targets.length ? targets : rows.slice(0, 1)).map(r => r.domain));
  });
  const matches = filterResources(rows, query, filter);
  const shown = (Object.keys(domains) as Domain[]).filter(d => matches.some(r => r.domain === d));
  const allOpen = shown.every(d => expanded.has(d));
  function toggle(keys: Domain[], open: boolean) {
    const next = new Set(expanded);
    keys.forEach(d => open ? next.add(d) : next.delete(d));
    setExpanded(next);
  }
  function search(text: string, status: string) {
    setQuery(text);
    setFilter(status);
    toggle(filterResources(rows, text, status).map(r => r.domain), true);
  }
  return <>
    <FilterBar end={shown.length > 0 && <button className={css.link} onClick={() => toggle(shown, !allOpen)}>
      <Icon name={allOpen ? 'chevron' : 'chevron-down'} size={14} />{allOpen ? 'Thu gọn tất cả' : 'Mở tất cả'}
    </button>}>
      <SearchBox label="Tìm tài nguyên" placeholder="Tìm tài nguyên" value={query} onChange={q => search(q, filter)} />
      <select className={kit.filterSelect} aria-label="Trạng thái tài nguyên" value={filter} onChange={e => search(query, e.target.value)}>
        <option value="">Mọi trạng thái</option><option value="attention">Cần chú ý</option>
        {Object.entries(statusLabels).map(([key, label]) => <option key={key} value={key}>{label}</option>)}
      </select>
      {(query || filter) && !!matches.length && <>
        <span>{matches.length} tài nguyên</span>
        <button className={kit.filterResetBtn} onClick={() => search('', '')}>Xóa bộ lọc</button>
      </>}
    </FilterBar>
    {selected && <div className={css.chosen}>
      <strong>Đã chọn {selected.length}/{rows.length}</strong>
      <button className={css.link} onClick={() => change(rows.filter(r => replay || (!r.activeGroupId && r.status !== 'RUNNING')).map(r => r.resource))}>Chọn tất cả</button>
      <button className={css.link} disabled={!selected.length} onClick={() => change([])}>Bỏ chọn</button>
      <button className={css.link} disabled={!selected.length || disabled || (!replay && rows.some(r =>
        selected.includes(r.resource) && (r.activeGroupId || r.status === 'RUNNING')))} onClick={review}>Xem lại</button>
    </div>}
    {!shown.length ? <p role="status">Không tìm thấy tài nguyên. <button className={css.link}
      onClick={() => search('', '')}>Xóa bộ lọc</button></p> :
    <div className={css.frame}>
      <DataTable ariaLabel="Tài nguyên đồng bộ" responsiveCards={false}>
        <thead><tr><th>Tài nguyên</th><th>Trạng thái</th><th>Chế độ</th><th>Thành công gần nhất</th>
          <th className={css.numeric}>Hiện diện</th><th className={css.numeric}>Vắng</th><th className={css.numeric}>Thao tác</th>
        </tr></thead>
        {shown.map(d => {
          const group = rows.filter(r => r.domain === d);
          const ready = group.filter(r => r.readEligible).length;
          const open = expanded.has(d);
          return <tbody key={d}>
            <tr><th colSpan={7} scope="rowgroup" className={css.domain}>
              <button aria-expanded={open} onClick={() => toggle([d], !open)}>
                <Icon name={open ? 'chevron-down' : 'chevron'} size={14} />
                {domains[d]} <small>({group.length})</small>
                <span className={ready < group.length ? css.warn : ''}>{ready}/{group.length} sẵn sàng</span>
              </button>
            </th></tr>
            {open && matches.filter(r => r.domain === d).map(r => {
              const label = nameOf(r.resource);
              const beforeRun = failedBeforeRun(r, tracked);
              return <tr key={r.resource} className={kit.tableRowInteractive + (current === r.resource ? ' ' + kit.tableRowSelected : '')}
                onClick={() => onSelect(r)}>
                <td><div className={css.resourceName}>{selected && <label onClick={e => e.stopPropagation()}><input aria-label={'Chọn ' + label} type="checkbox" checked={selected.includes(r.resource)}
                  disabled={!replay && (!!r.activeGroupId || r.status === 'RUNNING') && !selected.includes(r.resource)}
                  onClick={e => e.stopPropagation()} onChange={e => change(e.target.checked ? [...selected, r.resource]
                    : selected.filter(id => id !== r.resource))} /></label>}<button className={kit.rowTriggerBtn}>{label}</button></div></td>
                <td><StatusTag label={statusLabels[r.status]} tone={tone(r.status)} />
                  {r.dirty && <small className={css.error}>Ghi dở</small>}
                  {beforeRun && <small className={css.warn}>Lỗi trước khi tạo lượt</small>}
                  {(r.lastError || r.status === 'READY' && !r.readEligible) && <small>
                    {r.readEligible ? 'Đủ điều kiện đọc' : 'Chưa đủ điều kiện đọc'}
                  </small>}
                </td>
                <td data-label="Chế độ">{modeName(r.lastMode)}</td>
                <td data-label="Thành công gần nhất">{time(r.checkpoint?.lastSuccessAt)}</td>
                <td className={css.numeric} data-label="Hiện diện">{number(r.presentCount)}</td>
                <td className={css.numeric} data-label="Vắng">{number(r.absentCount)}</td>
                <td className={css.actions}>
                  <button aria-label={'Chạy riêng ' + label} disabled={disabled || (!replay && (!!r.activeGroupId || r.status === 'RUNNING'))}
                    onClick={e => { e.stopPropagation(); onRun(r); }}>
                    <svg width="16" height="16" viewBox="0 0 16 16" aria-hidden="true">
                      <path d="M4 2.5v11L14 8Z" fill="none" stroke="currentColor" strokeLinejoin="round"/>
                    </svg>
                  </button>
                  <button aria-label={'Chi tiết ' + label}><Icon name="chevron" size={15} /></button>
                </td>
              </tr>;
            })}
          </tbody>;
        })}
      </DataTable>
    </div>}
  </>;
}
