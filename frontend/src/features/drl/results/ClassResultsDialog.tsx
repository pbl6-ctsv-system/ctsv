import { useCallback, useEffect, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { ModalDialog, PaginationBar, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { published, type SemesterClass, type Statistics } from '../api/results';
import { DRL_PAGE_SIZES } from '../shared/drlUi';
import { useDrlRead } from '../shared/useDrlRead';
import chrome from '../shared/DrlChrome.module.css';
import css from './Semester.module.css';

export function ClassResultsDialog({client,report,group,close,onLost}:{
  client:AuthClient; report:Statistics; group:SemesterClass; close:()=>void; onLost:()=>void;
}) {
  const [page,setPage]=useState(0);
  const [size,setSize]=useState(50);
  const {semesterId,roundId,catalog}=report;
  const {facultyId,classId}=group;
  const load=useCallback((signal:AbortSignal)=>published(client,semesterId,page,signal,
    {facultyId,classId,roundId:roundId??undefined},size),[client,semesterId,facultyId,classId,roundId,page,size]);
  const {data,error,loading,retry}=useDrlRead(load);
  useEffect(()=>{
    if(error instanceof ApiError && [403,404].includes(error.status)) onLost();
  },[error,onLost]);
  const groups=catalog.filter(c=>c.classId===classId && c.facultyId===facultyId && (!roundId || c.roundId===roundId));
  const codes=new Map(groups.map(c=>[c.classRoundId,c.roundCode]));
  const expected=report.classes.find(g=>g.classId===classId && g.facultyId===facultyId);
  const stale=data && (data.page.totalElements!==expected?.total || data.items.some(s=>!codes.has(s.classRoundId)));
  return <ModalDialog title={'Chi tiết lớp '+(group.className || group.classCode)} size="lg" onClose={close}
    footer={<button className={kit.btn} onClick={close}>Đóng</button>}>
    <div className={css.stack}>
      <strong>{group.facultyName} · {expected?.total} sinh viên · {groups.length===1?groups[0].roundCode:'Tất cả đợt đã công bố'}</strong>
      {!data ? <StatePanel loading={loading} error={error} onRetry={retry}/> :
        stale ? <p>Dữ liệu đã thay đổi. Đóng chi tiết và làm mới thống kê để đối chiếu.</p> : <>
          <div className={chrome.tableFrame+' '+css.detail} role="region" aria-label="Điểm chính thức của lớp" tabIndex={0}>
            <table aria-label="Kết quả rèn luyện">
              <thead><tr><th>Sinh viên</th>{groups.length>1 && <th>Đợt xét</th>}<th>Điểm cuối</th><th>Xếp loại</th></tr></thead>
              <tbody>{data.items.map(s=><tr key={s.studentId}>
                <th scope="row">{s.studentName}<small>{s.studentCode}</small></th>
                {groups.length>1 && <td>{codes.get(s.classRoundId)}</td>}
                <td>{s.finalScore.replace('.',',')}</td><td>{s.finalRating}</td>
              </tr>)}</tbody>
            </table>
          </div>
          {data.page.totalElements>20 && <PaginationBar page={data.page} pageSizeOptions={DRL_PAGE_SIZES}
            onPageChange={setPage} onPageSizeChange={n=>{setSize(n);setPage(0);}}/>}
        </>}
    </div>
  </ModalDialog>;
}
