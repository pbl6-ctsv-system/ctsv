import { useEffect, useState } from 'react';
import { PaginationBar, SearchBox, kitStyles as kit } from '../../../shared/ui/kit';
import { Icon } from '../../../shared/ui/Icon';
import { DRL_PAGE_SIZES, foldVietnamese } from '../shared/drlUi';
import { formatShortVnDateTime as date } from '../shared/format';
import { progressClassLabel, fmt } from '../shared/display';
import { byClass, ClassTable, ProgressInspector } from '../progress/ProgressTables';
import { matchesStage, stages, type Stage } from '../progress/progressView';
import { RoundProgressTimeline } from '../progress/RoundProgressTimeline';
import type { ClassData } from './facultyView';
import type { Progress } from '../api/results';
import table from '../progress/RoundProgress.module.css';
import styles from '../dossier/DossierLayout.module.css';
import css from './FacultyPage.module.css';

type Props = {
  data?: ClassData; records:boolean; archived:boolean; active:boolean; params:URLSearchParams;
  refresh:()=>void; showPending:()=>void; pendingFilter:number; open:(root:string,scores?:boolean,ids?:Set<string>)=>void;
};
const filters:Stage[] = ['all','self','unlocked','handover','faculty','pending','confirmed'];

export function FacultyList({data,records,archived,active,params,refresh,showPending,pendingFilter,open}: Props) {
  const [query,search] = useState('');
  const [stage,filter] = useState<string>();
  const [selected,select] = useState<string>();
  const [page,setPage] = useState(()=>Math.max(0,Number(params.get('page'))||0));
  const [size,setSize] = useState<number>(()=>DRL_PAGE_SIZES.find(n=>n===Number(params.get('size'))) ?? 50);
  useEffect(()=>{if(records && pendingFilter){filter('faculty');search('');setPage(0);}},[records,pendingFilter]);
  if (!data) return null;
  const {rows,sent,signed,pending} = data;
  const value = stage ?? (records && pending && !archived ? 'faculty':'all');
  const term = foldVietnamese(query.trim());
  const matches = (records ? sent : [...rows].sort(byClass)).filter(row=>
    (value==='signed' ? !!row.facultySignedAt : matchesStage(row,value as Stage))
    && (!term || foldVietnamese(row.classCode+' '+row.className).includes(term)));
  const pages = Math.ceil(matches.length/size);
  const index = Math.max(0,Math.min(page,pages-1));
  const visible = matches.slice(index*size,(index+1)*size);
  const current = rows.find(r=>r.classRoundId===selected);
  const reload = <button className={kit.btn} onClick={refresh}><Icon name="refresh" size={15}/> Làm mới</button>;
  const jump = (id:string,scores=false)=>{select(undefined);open(id,scores,new Set(matches.map(r=>r.classRoundId)));};
  return <div className={css.stack+' '+styles.section}>
    {!archived && (records ? <div className={css.row}>
      <div className={styles.totals}><strong>{sent.length} hồ sơ đã nhận</strong>
        <span>{pending} chờ ký</span><span>{signed} đã ký</span></div>{reload}
    </div> : <>
      <div className={css.row}><h2>Tiến độ toàn Khoa</h2><span className={css.muted}>Cập nhật lúc {data.updated}</span>{reload}</div>
      <RoundProgressTimeline totals={data.totals}/>
      <div className={css.banner} data-pending={pending>0}>
        {pending ? <><strong>{pending} lớp chờ Khoa ký</strong>
          <button className={table.link} onClick={showPending}>Xem hồ sơ lớp <Icon name="arrow" size={15}/></button></>
          : !sent.length ? 'Chưa có lớp bàn giao hồ sơ lên Khoa.'
          : sent.length===rows.length ? '✓ Đã ký và chuyển CTSV toàn bộ '+signed+' hồ sơ lớp.'
          : 'Đã ký đủ '+signed+' hồ sơ đã nhận · Còn '+(rows.length-sent.length)+' lớp chưa bàn giao.'}
      </div>
    </>)}
    {records && !sent.length ? <p>Chưa có lớp bàn giao hồ sơ lên Khoa.</p> : <>
      <div className={styles.row}>
        <SearchBox className={styles.search} label="Tìm mã, tên lớp" placeholder="Tìm mã, tên lớp..." value={query} onChange={v=>{search(v);setPage(0);}}/>
        {!archived && <select aria-label="Tình trạng" value={value} onChange={ev=>{filter(ev.target.value);setPage(0);}}>
          {records ? <><option value="all">Tất cả hồ sơ</option><option value="faculty">Chờ Khoa ký</option>
            <option value="signed">Đã ký</option></> : filters.map(k=><option key={k} value={k}>{stages[k]}</option>)}
        </select>}
      </div>
      {(term || value!=='all') && <div className={css.row}><span role="status">{matches.length} lớp · {fmt(matches.reduce((n,r)=>n+r.studentCount,0))} sinh viên</span>
        <button className={table.link} onClick={()=>{filter('all');search('');setPage(0);}}>Xóa bộ lọc</button></div>}
      {!matches.length ? <p>Không tìm thấy lớp phù hợp.</p> : <div className={css.scroll} role="region" tabIndex={0} aria-label="Danh sách lớp">
        {!records && !archived ? <ClassTable unit rows={visible} selected={selected} onSelect={select}/> :
          <RecordTable rows={visible} records={records} archived={archived} open={jump}/>}
      </div>}
      {matches.length>20 && <PaginationBar page={{number:index,size,totalElements:matches.length,totalPages:pages}}
        pageSizeOptions={DRL_PAGE_SIZES} onPageChange={setPage} onPageSizeChange={n=>{setSize(n);setPage(0);}}/>}
    </>}
    {active && current && <ProgressInspector unit row={current} onClose={()=>select(undefined)}
      onReview={jump} onScores={id=>jump(id,true)}/>}
  </div>;
}

function RecordTable({rows,records,archived,open}: Pick<Props,'records'|'archived'|'open'> & {rows:Progress[]}) {
  return <table className={table.table} aria-label={records?'Hồ sơ lớp':'Kết quả đợt'}>
    <thead><tr><th>Lớp đánh giá</th>{archived && <th>Số sinh viên</th>}
      {records && <><th>Gửi Khoa</th><th>Khoa ký</th>{!archived && <th>Tình trạng</th>}</>}<th>Thao tác</th></tr></thead>
    <tbody>{rows.map(r=><tr key={r.classRoundId}>
      <th scope="row">{progressClassLabel(r)}{!archived && <small className={styles.code}>{r.studentCount} SV</small>}</th>
      {archived && <td>{r.studentCount}</td>}
      {records && <><td>{date(r.submittedAt!)}</td><td>{r.facultySignedAt ? date(r.facultySignedAt) : '—'}</td>
        {!archived && <td>{r.confirmedAt ? 'CTSV đã xác nhận' : r.facultySignedAt ? 'Đã chuyển CTSV' :
          <span className={styles.pending}>Chờ Khoa ký</span>}</td>}</>}
      <td><button className={table.link} onClick={()=>open(r.classRoundId,!records)}>
        {!records?'Xem bảng điểm':archived || r.facultySignedAt?'Xem hồ sơ':'Kiểm tra và ký'} <Icon name="arrow" size={15}/>
      </button></td>
    </tr>)}</tbody>
  </table>;
}
