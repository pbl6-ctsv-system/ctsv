import { useCallback, useState } from 'react';
import { SearchBox, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { Icon } from '../../../shared/ui/Icon';
import { listClassBallots, type ClassStatus } from '../api/classes';
import { getMeeting, listAttendance, type AttendanceFilter } from '../api/dossier';
import { useDrlRead, useScopeCheck } from '../shared/useDrlRead';
import { collectPages } from '../shared/collectPages';
import { ClassBallotPage } from './ClassBallotPage';
import { Paging } from '../shared/Paging';
import { classUrl, routeLink } from './ClassNavigation';
import { type AdvisorView, work } from './advisorModel';
import { scoreText } from '../shared/display';
import { classDate } from './classModel';
import { foldVietnamese } from '../shared/drlUi';
import table from '../progress/RoundProgress.module.css';
import css from './Advisor.module.css';

const statuses:Record<ClassStatus,string> = {
  ALL:'Tất cả sinh viên', WAITING_SELF:'Chưa tự đánh giá', WAITING_CLASS:'Chờ Lớp trưởng chấm',
  CLASS_SAVED:'Đã chấm', BLOCKING:'Chưa đủ điều kiện chốt'
};
const attendance:Record<AttendanceFilter,string> = {
  ALL:'Tất cả tình trạng', UNMARKED:'Chưa điểm danh', PRESENT:'Có mặt',
  EXCUSED_ABSENCE:'Vắng có phép', UNEXCUSED_ABSENCE:'Vắng không phép'
};

function Refresh({refresh}:{refresh:()=>void}) {
  return <button className={kit.btn} onClick={refresh}><Icon name="refresh" size={15}/> Làm mới</button>;
}
export function AdvisorStudents({client,item,state,onNavigate,refresh,lost}:AdvisorView) {
  const {classRoundId,studentCount,selfConfirmedCount,classScoredCount,scoreVisible,classLockedAt} = item;
  const past = item.roundStatus==='PUBLISHED';
  const [query,search] = useState(state.keyword);
  const [filter,setFilter] = useState<ClassStatus>(state.status);
  const [page,setPage] = useState(state.page);
  const [size,setSize] = useState(state.size);
  const options = (Object.keys(statuses) as ClassStatus[]).filter(key=>key==='ALL' || key==='WAITING_SELF' ||
    scoreVisible && !classLockedAt);
  const status = options.includes(filter) && !past ? filter : 'ALL';
  const load = useCallback((signal:AbortSignal)=>collectPages(p=>listClassBallots(client,classRoundId,'ALL','',p,100,signal)),[client,classRoundId]);
  const active=state.section==='assessment';
  const data = useDrlRead(load,active);
  useScopeCheck(data.error,lost);
  const term=foldVietnamese(query.trim());
  const rows=(data.data??[]).filter(r=>(!term || foldVietnamese([r.studentCode,r.studentName].join(' ')).includes(term)) &&
    (status==='ALL' || (status==='WAITING_SELF' ? !r.selfConfirmed : status==='WAITING_CLASS' ? r.selfConfirmed && !r.classScored :
      status==='CLASS_SAVED' ? r.classScored : r.blockingReasons.length>0)));
  const index=rows.findIndex(r=>r.ballotId===state.ballotId);
  const href=(ballotId?:string,p=page)=>classUrl(state,{section:'assessment',ballotId,keyword:query,status,page:p,size});
  if (!active) return null;
  if (!data.data) return <StatePanel loading={data.loading} error={data.error} onRetry={refresh}/>;
  if (state.ballotId && scoreVisible) {
    const move=(i:number)=>{setPage(Math.floor(i/size));onNavigate(href(rows[i].ballotId,Math.floor(i/size)));};
    return <ClassBallotPage key={state.ballotId} client={client} classId={classRoundId} ballotId={state.ballotId}
      back={href()} onNavigate={onNavigate} advisorNav={index<0?null:<div className={css.nav}>
        <button className={kit.btn} disabled={index===0} aria-label="Sinh viên trước" onClick={()=>move(index-1)}>←</button>
        <span>{index+1}/{rows.length}</span>
        <button className={kit.btn} disabled={index===rows.length-1} aria-label="Sinh viên tiếp theo" onClick={()=>move(index+1)}>→</button>
      </div>}/>;
  }
  const task=work(item);
  const waiting=data.data.filter(r=>r.selfConfirmed && !r.classScored).length;
  return <div className={css.stack}>
    {!past && <div className={css.bar}>
      <div>{classLockedAt ? <strong>Đã chốt điểm lớp · {classDate(classLockedAt)}</strong> : <>
        <strong>{selfConfirmedCount}/{studentCount} SV đã xác nhận</strong>
        {scoreVisible ? ' · '+classScoredCount+' đã chấm · '+waiting+' chờ chấm' : ' · '+(studentCount-selfConfirmedCount)+' chưa xác nhận'}
        <small>{scoreVisible?'Hạn đánh giá cấp lớp ':'Hạn tự đánh giá '}{classDate(scoreVisible?item.classDeadline:item.commonSelfDeadline)}</small>
      </>}</div>
      <Refresh refresh={refresh}/>
    </div>}
    {task.order<2 && <div className={css.banner}><strong>{task.label}</strong>
      <button className={table.link} onClick={()=>onNavigate(classUrl(state,{section:'dossier'}))}>
        {task.order===0?'Kiểm tra hồ sơ':'Kiểm tra và ký'} <Icon name="arrow" size={15}/></button></div>}
    <div className={css.filters}>
      <SearchBox label="Tìm MSSV, họ tên" placeholder="Tìm MSSV, họ tên..." value={query}
        onChange={v=>{search(v);setPage(0);}}/>
      {!past && <select aria-label="Tình trạng" value={status} onChange={e=>{setFilter(e.target.value as ClassStatus);setPage(0);}}>
        {options.map(k=><option key={k} value={k}>{statuses[k]}</option>)}</select>}
    </div>
    {!rows.length ? <p>Không tìm thấy sinh viên phù hợp.</p> :
      <div className={css.scroll} role="region" tabIndex={0} aria-label="Danh sách sinh viên, có thể cuộn ngang">
        <table className={table.table+" "+css.students} aria-label="Danh sách sinh viên"><thead><tr>
          <th>MSSV</th><th>Họ và tên</th>
          {!scoreVisible ? <th>Tự đánh giá</th> : <>
            {!past && <th>Cá nhân</th>}<th>{classLockedAt?'Lớp chốt':'Lớp'}</th>
            {past && <><th>CTSV</th><th>Điểm cuối</th></>}{classLockedAt && <th>Xếp loại</th>}<th>Thao tác</th>
          </>}
        </tr></thead><tbody>
          {rows.slice(page*size,(page+1)*size).map(row=>{
            const url=href(row.ballotId);
            const extension=row.extendedDeadline && !row.selfConfirmed && <small>Gia hạn đến {classDate(row.effectiveSelfDeadline)}</small>;
            return <tr key={row.ballotId}>
              <th scope="row">{row.studentCode}</th><td>{row.studentName}</td>
              {!scoreVisible ? <td data-label="Tự đánh giá">{row.selfConfirmed?'Đã xác nhận':'Chưa xác nhận'}{extension}</td> : <>
                {!past && <td data-label="Cá nhân">{scoreText(row.selfTotal)}{!row.selfConfirmed && <small>Chưa xác nhận</small>}{extension}</td>}
                <td data-label={classLockedAt?"Lớp chốt":"Lớp"}><span>{row.classTotal===null && !classLockedAt ? 'Chưa chấm' : scoreText(row.lockedClassTotal??row.classTotal)}</span>
                  {row.lockedClassScoreSource==='KHONG_TU_DANH_GIA' && <small>Không tự đánh giá</small>}
                  {!past && row.officeTotal!==null && <><small>CTSV {scoreText(row.officeTotal)}</small><small>Điểm cuối {scoreText(row.finalScore)}</small></>}
                </td>
                {past && <><td data-label="CTSV">{scoreText(row.officeTotal)}</td><td data-label="Điểm cuối"><strong>{scoreText(row.finalScore)}</strong></td></>}
                {classLockedAt && <td data-label="Xếp loại">{(past?row.finalRating:row.classRating)??'—'}</td>}
                <td className={css.open}><a href={url} className={table.link} onClick={e=>routeLink(e,url,onNavigate)}>Xem phiếu <Icon name="arrow" size={14}/></a></td>
              </>}
            </tr>;
          })}
        </tbody></table>
      </div>}
    <Paging page={page} size={size} total={rows.length} pages={Math.ceil(rows.length/size)}
      change={(p,n)=>{setPage(p);setSize(n);}}/>
  </div>;
}

export function AdvisorMeeting({client,item,refresh,lost}:AdvisorView) {
  const id=item.classRoundId;
  const [filter,setFilter]=useState<AttendanceFilter>('ALL');
  const [query,search]=useState('');
  const [page,setPage]=useState(0);
  const [size,setSize]=useState(20);
  const load=useCallback((signal:AbortSignal)=>Promise.all([getMeeting(client,id,signal),
    collectPages(p=>listAttendance(client,id,'ALL','',p,100,signal))]),[client,id]);
  const data=useDrlRead(load);
  useScopeCheck(data.error,lost);
  if (!data.data) return <StatePanel loading={data.loading} error={data.error} onRetry={refresh}/>;
  const [{meeting:m,participants,attendanceSummary:s},rows]=data.data;
  const term=foldVietnamese(query.trim());
  const matches=rows.filter(r=>(filter==='ALL'||(r.attendanceStatus??'UNMARKED')===filter) &&
    foldVietnamese([r.studentCode,r.studentName].join(' ')).includes(term));
  return <div className={css.stack}>
    <section className={css.stack}>
      <div className={css.bar}><h2 id="drl-meeting-title">Thông tin cuộc họp</h2><Refresh refresh={refresh}/></div>
      {!Object.values(m).some(Boolean) ? <p>Lớp trưởng chưa cập nhật thông tin cuộc họp.</p> :
        <dl className={css.facts}>
          <div><dt>Thời gian</dt><dd>{m.startedAt?classDate(m.startedAt):'Chưa cập nhật'}{m.endedAt && ' – '+classDate(m.endedAt)}</dd></div>
          <div><dt>Địa điểm</dt><dd id="drl-meeting-location">{m.location||'Chưa cập nhật'}</dd></div>
          <div><dt>GVCN</dt><dd>{participants.advisorName??'—'}</dd></div>
          <div><dt>Lớp trưởng</dt><dd>{participants.classLeaderName??'—'}</dd></div>
          <div><dt>Nội dung cuộc họp</dt><dd>{m.content||'Chưa cập nhật'}</dd></div>
          {m.recommendations && <div><dt>Kiến nghị</dt><dd>{m.recommendations}</dd></div>}
        </dl>}
    </section>
    <h2>Điểm danh</h2>
    <p>{s.studentCount} sinh viên · {s.presentCount} có mặt · {s.excusedAbsentCount} vắng có phép · {s.unexcusedAbsentCount} vắng không phép
      {!!s.unmarkedCount && ' · '+s.unmarkedCount+' chưa điểm danh'}</p>
    <div className={css.filters}>
      <SearchBox label="Tìm MSSV, họ tên" placeholder="Tìm MSSV, họ tên..." value={query} onChange={v=>{search(v);setPage(0);}}/>
      <select aria-label="Tình trạng tham dự" value={filter} onChange={e=>{setFilter(e.target.value as AttendanceFilter);setPage(0);}}>
        {Object.entries(attendance).map(([key,label])=><option value={key} key={key}>{label}</option>)}</select>
    </div>
    {!matches.length?<p>Không tìm thấy sinh viên phù hợp.</p>:<div className={css.scroll}>
      <table className={table.table} aria-label="Danh sách điểm danh">
        <thead><tr><th>MSSV</th><th>Họ và tên</th><th>Tham dự</th></tr></thead>
        <tbody>{matches.slice(page*size,(page+1)*size).map(r=><tr key={r.ballotId}>
          <th scope="row">{r.studentCode}</th><td>{r.studentName}</td><td>{attendance[r.attendanceStatus??'UNMARKED']}</td>
        </tr>)}</tbody>
      </table>
    </div>}
    <Paging page={page} size={size} total={matches.length} pages={Math.ceil(matches.length/size)}
      change={(p,n)=>{setPage(p);setSize(n);}}/>
  </div>;
}
