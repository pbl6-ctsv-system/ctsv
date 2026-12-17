import { useState, type ReactNode } from 'react';
import { DataTable, ModalDialog, PaginationBar, StatePanel, kitStyles } from '../../../shared/ui/kit';
import type { RosterClass } from '../api/roster';
import { primary, secondary } from '../rounds/RoundEditorFields';
import { formatCount, normalizeFacultyName, plainText } from '../shared/format';
import styles from './Roster.module.css';
import ui from './ClassRoster.module.css';

export const format = formatCount;
const normalize = plainText;
export const className = (row: RosterClass) => row.evaluationClassName || 'Lớp ' + row.evaluationClassId;
const facultyName = (row: RosterClass) => normalizeFacultyName(row.facultyName, row.facultyId);

export const initialClassFilters = { query: '', status: '', page: 0 };

interface Props {
  filters: typeof initialClassFilters;
  onFilter: (value: typeof initialClassFilters) => void;
  rows: RosterClass[];
  selected: Set<string>;
  pending: boolean;
  faculty?: string;
  classId?: string;
  canAdd: boolean;
  tools: ReactNode;
  onFaculty: (id: string) => void;
  onInspect: (id: string) => void;
  onChange: (ids: string[], remove: boolean, all: boolean) => void;
  onOutside: (n: number) => ReactNode;
}

function GroupBox({ ids, selected, label, onChange }: {
  ids: string[]; selected: Set<string>; label: string; onChange: Props['onChange'];
}) {
  const count = ids.filter(id => selected.has(id)).length;
  return <input type="checkbox" aria-label={label} disabled={!ids.length}
    ref={input => { if (input) input.indeterminate = count > 0 && count < ids.length; }}
    checked={count > 0 && count === ids.length} onChange={event => onChange(ids, !event.currentTarget.checked, false)} />;
}

export function ClassRoster({ rows, selected, pending, faculty, classId, canAdd, tools, onFaculty, onInspect,
  filters, onFilter, onChange, onOutside }: Props) {
  const {query, status, page} = filters;
  const setPage = (value: number) => onFilter({ ...filters, page: value });
  const [facultyQuery, setFacultyQuery] = useState('');
  const [confirm, setConfirm] = useState(false);
  const [expanded, setExpanded] = useState(false);
  const [localFaculty, setLocalFaculty] = useState('');
  const unit = pending ? localFaculty : faculty;
  const groups = rows.map(row => ({
    ...row, picked: row.eligibleStudentIds.filter(id => selected.has(id)),
  })).filter(row => !pending || row.picked.length);
  const faculties = new Map<string, { name: string; picked: number; total: number }>();
  for (const row of groups) {
    if (!row.facultyId) continue;
    const scope = faculties.get(row.facultyId) ?? { name: facultyName(row), picked: 0, total: 0 };
    scope.total++;
    if (row.picked.length) scope.picked++;
    faculties.set(row.facultyId, scope);
  }
  const units = [...faculties].sort((a,b) => a[1].name.localeCompare(b[1].name, 'vi'));
  function choose(id: string) {
    setPage(0);
    if (pending) setLocalFaculty(id);
    else onFaculty(id);
  }
  const filtered = groups.filter(row => {
    const n = row.picked.length;
    const available = row.eligibleStudentIds.length;
    if (unit && unit !== row.facultyId || !pending && classId && classId !== row.evaluationClassId) return false;
    if (query && !normalize(className(row) + ' ' + facultyName(row)).includes(normalize(query))) return false;
    switch (status) {
      case 'partial': return n && n < available;
      case 'full': return n && n === available;
      case 'none': return !n && available > 0;
      case 'review': return row.reviewCount > 0;
      default: return true;
    }
  });
  const size = 12;
  const totalPages = Math.ceil(filtered.length / size);
  const current = Math.min(page, Math.max(0, totalPages - 1));
  const visible = filtered.slice(current * size, current * size + size);
  const ids = filtered.flatMap(row => row.eligibleStudentIds);
  const newIds = ids.filter(id => !selected.has(id));
  const chosen = ids.length - newIds.length;
  const pageIds = visible.flatMap(row => row.eligibleStudentIds);
  const canPick = canAdd && !pending;
  return <>
    <div className={ui.layout}>
      <aside className={ui.rail} aria-label="Lọc nhanh theo Khoa">
        <h2>Khoa quản lý</h2>
        <input type="search" aria-label="Tìm Khoa" placeholder="Tìm Khoa" value={facultyQuery}
          onChange={event => setFacultyQuery(event.target.value)} />
        <small>{pending ? 'Số lớp đang chọn' : 'Lớp đang chọn / Tổng lớp'}</small>
        <button type="button" aria-pressed={!unit} onClick={() => { setFacultyQuery(''); choose(''); }}>
          Tất cả Khoa <b>{groups.length}</b>
        </button>
        <div className={ui.units}>
          {units.filter(([,item]) => normalize(item.name).includes(normalize(facultyQuery))).map(([id,item]) =>
            <button type="button" key={id} aria-pressed={unit === id} onClick={() => choose(id)}>
              {item.name}<b>{pending ? item.picked : item.picked + ' / ' + item.total}</b>
            </button>)}
        </div>
      </aside>
      <div className={ui.work}>
        <div className={ui.tools} data-expanded={expanded}>
          <label>Tìm lớp<input type="search" placeholder="Mã lớp hoặc tên Khoa" value={query}
            onChange={e => onFilter({...filters, query: e.target.value, page: 0})} /></label>
          <button type="button" className={secondary + ' ' + ui.expand}
            aria-expanded={expanded} onClick={() => setExpanded(!expanded)}>{expanded ? 'Thu gọn' : 'Bộ lọc'}</button>
          <label className={ui.small}>Khoa quản lý<select value={unit ?? ''} onChange={e => choose(e.target.value)}>
            <option value="">Tất cả Khoa</option>
            {units.map(([id,item]) => <option key={id} value={id}>{item.name}</option>)}
          </select></label>
          {tools}
          <label>Trạng thái<select value={status} onChange={e => onFilter({...filters, status: e.target.value, page: 0})}>
            <option value="">Tất cả trạng thái</option>
            {!pending && <option value="none">Chưa chọn</option>}
            <option value="partial">Chọn một phần</option><option value="full">Đã chọn đủ</option>
            {!pending && <option value="review">Có SV cần rà</option>}
          </select></label>
        </div>
        <div className={styles.line}>
          <strong>{filtered.length} lớp</strong>
          <span>{pending ? format(chosen) + ' SV đang chọn' : format(ids.length) + ' SV đủ điều kiện'}</span>
          {unit && <button className={styles.textButton} type="button" onClick={() => choose('')}>
            {faculties.get(unit)?.name || 'Bỏ lọc Khoa'} ×</button>}
          {(query || status) && <button type="button" className={styles.textButton}
            onClick={() => onFilter(initialClassFilters)}>Xóa tìm kiếm và trạng thái</button>}
        </div>
        {canPick && !!ids.length && <div className={ui.bulk}>
          <label><GroupBox ids={pageIds} label="Chọn trang này" selected={selected} onChange={onChange} />
            Chọn trang này ({format(pageIds.length)} SV)</label>
          {!!newIds.length && <button type="button" className={styles.textButton} onClick={() => setConfirm(true)}>
            Chọn thêm {format(newIds.length)} SV theo bộ lọc</button>}
        </div>}
        {visible.length ? <DataTable ariaLabel={pending ? 'Các lớp đang chọn' : 'Lớp đánh giá'}>
          <thead><tr><th scope="col">Lớp đánh giá</th><th scope="col">Khoa quản lý</th>
            {!pending && <><th scope="col">Tổng SV</th><th scope="col">Cần rà</th><th scope="col">Đã thêm</th></>}
            <th scope="col">Đang chọn / Đủ ĐK</th>{pending && canAdd && <th scope="col">Thao tác</th>}</tr></thead>
          <tbody>{visible.map(row => {
            const { evaluationClassId: id, eligibleStudentIds: eligible, picked } = row;
            const n = picked.length;
            const name = className(row);
            return <tr key={id} className={n && !pending ? kitStyles.tableRowSelected : undefined}>
              <td data-label="Lớp đánh giá"><div className={ui.scope}>
                {canPick && <label className={ui.hit}>
                  <GroupBox ids={eligible} label={'Chọn lớp ' + name} selected={selected} onChange={onChange} />
                </label>}
                <button type="button" className={styles.textButton} onClick={() => onInspect(id)}>{name}</button>
              </div></td>
              <td data-label="Khoa quản lý">{facultyName(row)}</td>
              {!pending && <><td data-label="Tổng SV">{eligible.length + row.alreadyCount + row.reviewCount}</td>
                <td data-label="Cần rà" className={row.reviewCount ? ui.warn : undefined}>{row.reviewCount || '—'}</td>
                <td data-label="Đã thêm">{row.alreadyCount || '—'}</td></>}
              <td data-label="Đang chọn / Đủ ĐK">{eligible.length ? <div className={ui.progress}>
                <b>{n} / {eligible.length}</b>
                <progress max={eligible.length} value={n} aria-label={'Đang chọn lớp ' + name} />
                {!!n && (n < eligible.length ? <span className={ui.warn}>Một phần</span> : <span>Đủ</span>)}
              </div> : '—'}</td>
              {pending && canAdd && <td data-label="Thao tác"><button type="button" className={styles.textButton}
                aria-label={'Bỏ lớp ' + name} onClick={() => onChange(picked, true, false)}>Bỏ lớp</button></td>}
            </tr>;
          })}</tbody>
        </DataTable> : <StatePanel empty emptyTitle={pending && !selected.size ? 'Chưa chọn sinh viên' : 'Không có lớp phù hợp'}
          emptyAction={(query || status || unit) ? (
            <button type="button" className={secondary} onClick={() => {
              onFilter(initialClassFilters);
              if (unit) choose('');
            }}>Xóa bộ lọc</button>
          ) : undefined} />}
        {totalPages > 1 && <PaginationBar page={{number: current, size, totalElements: filtered.length, totalPages}}
          onPageChange={setPage} />}
      </div>
    </div>
    {onOutside(selected.size - chosen)}
    {confirm && canPick && <ModalDialog title="Chọn tất cả kết quả lọc?" onClose={() => setConfirm(false)}
      footer={<><button type="button" className={secondary} onClick={() => setConfirm(false)}>Quay lại</button>
        <button type="button" className={primary} onClick={() => {
          onChange(newIds, false, !query && !status); setConfirm(false);
        }}>Xác nhận chọn</button></>}>
      <p>Thêm {format(newIds.length)} SV từ {filtered.filter(row => row.eligibleStudentIds.length > row.picked.length).length} lớp,
        kể cả các trang khác. Tổng sau khi chọn là {format(selected.size + newIds.length)} SV.</p>
    </ModalDialog>}
  </>;
}
