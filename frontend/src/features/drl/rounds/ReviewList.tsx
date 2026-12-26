import { classLabel } from '../shared/display';
import { useMemo, useState } from 'react';
import { PaginationBar, SegmentedControl, SearchBox, kitStyles as kit } from '../../../shared/ui/kit';
import type { ReviewClassItem as Row } from '../api/review';
import type { Progress } from '../api/results';
import { DRL_PAGE_SIZES, foldVietnamese } from '../shared/drlUi';
import { formatVnDateTime } from '../shared/roundTime';
import { Icon } from '../../../shared/ui/Icon';
import table from '../progress/RoundProgress.module.css';
import css from '../dossier/DossierLayout.module.css';

export type FacultyIndex = Map<string, Progress>;
export type Queue = { ids: string[]; index: number };
type Group = { id: string; name: string; total: number; students: number; rows: Row[]; waiting: Row[] };
type Props = {
  readOnly: boolean; published: boolean; pending?: boolean; rows: Row[]; faculties?: FacultyIndex; refresh: () => void;
  open: (queue: Queue) => void; progress?: () => void;
};
const byName = new Intl.Collator('vi', { numeric: true });
export const minute = (value: string) => formatVnDateTime(value).slice(0,16);
const matches = (row: Row | Progress, term: string) =>
  foldVietnamese(row.classCode + ' ' + row.className).includes(term);

function groupClasses(rows: Row[], faculties?: FacultyIndex) {
  const groups = new Map<string, Group>();
  function group(info?: Progress) {
    const id = info?.facultyRoundId ?? '';
    let value = groups.get(id);
    if (!value) {
      value = { id, name: info?.facultyName ?? 'Chưa xác định Khoa', total: 0, students: 0, rows: [], waiting: [] };
      groups.set(id, value);
    }
    return value;
  }
  faculties?.forEach(info => { const item = group(info); item.total++; item.students += info.studentCount; });
  for (const row of rows) {
    const item = group(faculties?.get(row.classRoundId));
    item.rows.push(row);
    if (!row.confirmedAt) item.waiting.push(row);
  }
  return [...groups.values()].sort((a,b) => byName.compare(a.name,b.name));
}


const modes = [{value:'faculty',label:'Theo Khoa'}, {value:'class',label:'Theo lớp'}] as const;

export function ReviewList({ readOnly, rows, faculties, published, pending, refresh, open, progress }: Props) {
  const [mode, setMode] = useState<'class' | 'faculty'>(pending ? 'class' : 'faculty');
  const [query, setQuery] = useState('');
  const [faculty, setFaculty] = useState('');
  const [status, setStatus] = useState(pending ? 'waiting' : '');
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);
  const groups = useMemo(() => groupClasses(rows, faculties), [rows, faculties]);
  const known = !!faculties?.size;
  const single = faculties?.size === 1 && groups.length === 1;
  const byFaculty = known && !single && mode === 'faculty';
  const received = new Set(rows.map(row => row.classRoundId));
  const missing = [...faculties?.values() ?? []].filter(row => !received.has(row.classRoundId));
  const waiting = rows.filter(row => !row.confirmedAt);
  const term = foldVietnamese(query.trim());
  const visible = [...rows, ...missing].filter(row => {
    const found = received.has(row.classRoundId);
    if (faculty && known && (faculties?.get(row.classRoundId)?.facultyRoundId ?? 'unknown') !== faculty) return false;
    if (status && status !== (!found ? 'missing' : row.confirmedAt ? 'confirmed' : 'waiting')) return false;
    return !term || matches(row,term);
  });
  const pages = Math.ceil(visible.length / size);
  const index = Math.max(0, Math.min(page,pages - 1));
  function showClasses(id = '') {
    setFaculty(id); setStatus(''); setQuery(''); setPage(0); setMode('class');
  }
  const reload = !published && <button className={kit.btn} onClick={refresh}>Làm mới</button>;
  if (!rows.length && !known) return <div className={css.empty}>
    <strong>Chưa có hồ sơ lớp</strong>Hồ sơ sẽ xuất hiện sau khi Khoa ký.
    <div className={css.actions}>{progress && <button className={css.link} onClick={progress}>Xem tiến độ</button>}{reload}</div>
  </div>;
  return <div className={css.section}>
    <div className={css.row}>
      {known && !single && <SegmentedControl ariaLabel="Xem hồ sơ" options={modes} value={mode}
        onChange={value => value === 'class' ? showClasses() : setMode('faculty')}/>}
      {!published && <div className={css.totals}>
        <strong>{rows.length}{faculties && groups.every(g=>g.id) ? '/' + faculties.size : ''} hồ sơ đã nhận</strong>
        <span>{waiting.length} chờ xác nhận</span><span>{rows.length-waiting.length} đã xác nhận</span>
      </div>}
      {reload}
    </div>
    {missing.some(row=>row.facultySignedAt) && <span role="status">Một số lớp đã ký chưa có trong danh sách hồ sơ.</span>}
    {byFaculty ? <table className={table.table} aria-label="Hồ sơ theo Khoa">
      <thead><tr><th>Khoa</th>{published ? <><th>Số lớp</th><th>Số sinh viên</th></> :
        <><th>Đã nhận</th><th>Chờ xác nhận</th><th>Đã xác nhận</th>{!readOnly && <th>Thao tác</th>}</>}</tr></thead>
      <tbody>{groups.map(g => <tr key={g.id}>
        <th scope="row"><button className={table.link} onClick={()=>showClasses(g.id || 'unknown')}>
          {g.name}<Icon name="arrow" size={14}/></button></th>
        {published ? <><td>{g.total || g.rows.length}</td><td>{g.total ? g.students.toLocaleString('vi-VN') : '—'}</td></> :
          <><td>{g.rows.length}{g.total ? '/' + g.total : ''}</td>
            <td className={g.waiting.length ? css.waiting : undefined}>{g.rows.length ? g.waiting.length : '—'}</td>
            <td className={g.total && g.rows.length === g.total && !g.waiting.length ? table.done : undefined}>{g.rows.length ? g.rows.length - g.waiting.length : '—'}</td>
            {!readOnly && <td>{g.waiting.length > 0 && <button className={table.link}
              onClick={()=>open({ids:g.waiting.map(r=>r.classRoundId),index:0})}>Bắt đầu rà soát</button>}</td>}</>}
      </tr>)}</tbody>
    </table> : <>
      <div className={css.row}>
        <SearchBox className={css.search} label="Tìm mã lớp, tên lớp" placeholder="Tìm mã lớp, tên lớp..."
          value={query} onChange={value=>{ setQuery(value); setPage(0); }} maxLength={200}/>
        {known && !single && <select aria-label="Khoa" value={faculty} onChange={e=>{setFaculty(e.target.value);setPage(0);}}>
          <option value="">Tất cả Khoa</option>
          {groups.map(g=><option key={g.id} value={g.id || 'unknown'}>{g.name}</option>)}
        </select>}
        {!published && <select aria-label="Tình trạng hồ sơ" value={status} onChange={e=>{setStatus(e.target.value);setPage(0);}}>
          <option value="">Tất cả tình trạng</option>
          {known && <option value="missing">Chưa nhận hồ sơ</option>}
          <option value="waiting">Chờ xác nhận</option><option value="confirmed">Đã xác nhận</option>
        </select>}
      </div>
      {(term || status || faculty) && <div className={css.row}>
        <span role="status">Tìm thấy {visible.length} lớp {faculty || status ? 'trong phạm vi lọc' : known ? 'trong đợt' : 'đã nhận hồ sơ'}</span>
        <button className={css.link} onClick={()=>showClasses()}>Xóa bộ lọc</button></div>}
      {!visible.length ? <div className={css.empty}>Không có hồ sơ phù hợp.</div> : <>
        <table className={table.table} aria-label="Hồ sơ lớp">
          <thead><tr><th>Lớp đánh giá</th>{known && <th>Khoa</th>}{known && published && <th>Số SV</th>}
            <th>Khoa ký</th><th>CTSV xác nhận</th><th>Thao tác</th></tr></thead>
          <tbody>{visible.slice(index*size,(index+1)*size).map(row=>{
            const id = row.classRoundId;
            const info = faculties?.get(id);
            const found = received.has(id);
            return <tr key={id}>
              <th scope="row">{classLabel(row)}{row.className && !row.className.endsWith(row.classCode) && <small className={css.code}>{row.classCode}</small>}</th>
              {known && <td>{info?.facultyName ?? '—'}</td>}{known && published && <td>{info?.studentCount ?? '—'}</td>}
              <td>{row.facultySignedAt ? minute(row.facultySignedAt) : '—'}</td>
              <td>{!found ? row.facultySignedAt ? 'Chưa đồng bộ' : 'Chưa nhận hồ sơ' : row.confirmedAt ?
                minute(row.confirmedAt) : published ? '—' : <span className={css.pending}>Chờ xác nhận</span>}</td>
              <td>{found && <button className={table.link} onClick={()=>open({ids:[id],index:0})}>
                {published || readOnly || row.confirmedAt ? 'Xem hồ sơ' : 'Rà soát hồ sơ'}</button>}</td>
            </tr>;
          })}</tbody>
        </table>
        <PaginationBar page={{number:index,size,totalElements:visible.length,totalPages:pages}} pageSizeOptions={DRL_PAGE_SIZES}
          onPageChange={setPage} onPageSizeChange={n=>{setPage(0);setSize(n);}}/>
      </>}
    </>}
  </div>;
}
