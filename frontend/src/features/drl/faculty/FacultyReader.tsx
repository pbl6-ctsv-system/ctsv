import { useState, type ReactNode } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { DossierReader, type ReaderProps } from '../dossier/DossierReader';
import shell from '../dossier/DossierReader.module.css';
import { kitStyles as kit } from '../../../shared/ui/kit';
import { Icon } from '../../../shared/ui/Icon';
import { BackArrow } from '../shared/BackArrow';
import { formatShortVnDateTime as date } from '../shared/format';
import type { Progress } from '../api/results';
import { progressClassLabel } from '../shared/display';
import { FacultyScores } from '../results/FacultyScores';
import reader from '../dossier/DossierLayout.module.css';
import css from './FacultyPage.module.css';

export type FacultyContext = {
  row: Progress; semester:string; archived:boolean; busy:(value:boolean)=>void; lost:()=>void;
  position:number; count:number; move:(i:number)=>void; backLabel:string;
};
type Props = ReaderProps & { context:FacultyContext; client:AuthClient; onBack:()=>void; signed:boolean; openedMinutes:boolean };

export function FacultyReader({context,client,onBack,pdf,messages,isMinutes,busy,sidebar,fingerprint,openedMinutes,signed,change}:Props) {
  const {row,position,count,move} = context;
  const [scores,showScores] = useState(false);
  const next = position>0 && position<count;
  const done = !!row.facultySignedAt || signed;
  const name = progressClassLabel(row);
  return <>
    {scores && <FacultyScores client={client} root={row.classRoundId} label={name} back={()=>showScores(false)} onLost={context.lost}/>}
    <DossierReader name={name} pdf={pdf} fingerprint={fingerprint} hidden={scores}>
        <button className={reader.link} disabled={busy} onClick={onBack}><BackArrow />{context.backLabel}</button>
        {position>0 && count>1 && <div className={css.row}>
          <button className={kit.btn} aria-label="Lớp trước" disabled={busy || position===1} onClick={()=>move(position-2)}>‹</button>
          {position}/{count}
          <button className={kit.btn} aria-label="Lớp sau" disabled={busy || !next} onClick={()=>move(position)}>›</button>
        </div>}
        <div className={reader.identity}>
          <h2>{name}</h2>
          <span>{name!==row.classCode && row.classCode+' · '}{row.studentCount} sinh viên</span>
          <span className={done ? reader.done : reader.pending}>{row.confirmedAt ? 'CTSV đã xác nhận' : done ? 'Đã chuyển CTSV':'Chờ Khoa ký'}</span>
          <span>Gửi Khoa · {date(row.submittedAt!)}</span>
          {row.facultySignedAt && <span>Khoa ký · {date(row.facultySignedAt)}</span>}
        </div>
        <div className={reader.documents} role="group" aria-label="Văn bản trong hồ sơ">
          <h3>Tài liệu</h3>
          {[true,false].map(minutes=><button key={String(minutes)} className={reader.document}
            aria-pressed={minutes===isMinutes} disabled={busy} onClick={()=>{if(minutes!==isMinutes)change(minutes);}}>
            {minutes ? 'Biên bản':'Bảng tổng hợp'}
            <small>{minutes ? '2/2':done?'3/3':'2/3'}{minutes && openedMinutes && ' · Đã mở'}</small>
          </button>)}
        </div>
        <button className={reader.link} disabled={busy} onClick={()=>showScores(true)}>Xem bảng điểm <Icon name="arrow" size={15}/></button>
        {messages}
        {sidebar}
        {isMinutes && pdf && <div className={reader.footer+" "+shell.action}><button className={kit.btn+' '+kit.btnPrimary} disabled={busy}
          onClick={()=>change(false)}>Xem bảng tổng hợp <Icon name="arrow" size={15}/></button></div>}
        {!isMinutes && signed && !row.facultySignedAt && <div className={reader.footer+" "+shell.action}>
          <strong role="status">Đã ký và chuyển hồ sơ lớp {name} đến CTSV.</strong>
          <button className={kit.btn+' '+kit.btnPrimary} disabled={busy} onClick={()=>next?move(position):onBack}>
            {next?'Lớp tiếp theo':'Về danh sách hồ sơ'}</button>
        </div>}
    </DossierReader>
  </>;
}
