import { classLabel } from '../shared/display';
import { useEffect, useState } from 'react';
import { kitStyles as kit } from '../../../shared/ui/kit';
import { type DossierDocument } from '../api/dossier';
import { getClass, type ClassItem } from '../api/classes';
import type { SigningState } from '../api/signing';
import { termOf, type AdvisorView } from '../classes/advisorModel';
import { DossierReader, type ReaderProps } from './DossierReader';
import reader from './DossierLayout.module.css';
import css from './DossierReader.module.css';

export const classSigner=(item:ClassItem)=>item.readRoles.includes('lop_truong')?'lop_truong':'gvcn';
const slotOf = (doc:DossierDocument,item:ClassItem) => doc.signingSlots.find(slot=>slot.signerRole===classSigner(item))?.state;
const unfinished = (s?:SigningState|null)=>s==='PENDING_RECONCILIATION'||s==='IN_PROGRESS'||s==='PENDING_SAVE';
export type AdvisorContext = {
  item:ClassItem; onNavigate:AdvisorView['onNavigate']; updated:(item:ClassItem)=>void; documents:DossierDocument[]; busy:(busy:boolean)=>void; lost:()=>void; scores:()=>void;
};
export function firstDocument([minutes,summary]:DossierDocument[],item:ClassItem) {
  const a=slotOf(minutes,item), b=slotOf(summary,item);
  return unfinished(a) || !unfinished(b) && a!=='SIGNED' ? minutes.documentId : summary.documentId;
}

export function AdvisorReader({context,client,pdf,isMinutes,busy,messages,sidebar,change,fingerprint,current}:ReaderProps & {
  context:AdvisorContext; client:AdvisorView['client']; current?:SigningState|null;
}) {
  const {item,documents,scores,updated}=context;
  const [checkFailed,setCheckFailed]=useState(false);
  const [attempt,retry]=useState(0);
  const [signed,setSigned]=useState(()=>documents.map(d=>slotOf(d,item)==='SIGNED'));
  const role=classSigner(item);
  const i=isMinutes?0:1;
  const done=signed.filter(Boolean).length;
  useEffect(()=>{
    if (current==='SIGNED' && !signed[i]) setSigned(old=>old.map((v,n)=>n===i||v));
  },[current,i,signed]);
  useEffect(()=>{
    if (!done || item.handover?.submittedAt || role==='gvcn' && item.advisorConfirmed) return;
    const ctrl = new AbortController();
    getClass(client,item.classRoundId,ctrl.signal).then(value=>{
      if (ctrl.signal.aborted) return;
      if (!value.readRoles?.includes(role)) context.lost();
      else { setCheckFailed(false); updated(value); }
    }).catch(error=>{
      if (ctrl.signal.aborted) return;
      if (error.status===403 || error.status===404) context.lost();
      else setCheckFailed(true);
    });
    return ()=>ctrl.abort();
  },[client,done,item.classRoundId,item.advisorConfirmed,item.handover?.submittedAt,updated,attempt,role]);
  const h=item.handover;
  const archived=item.roundStatus==='PUBLISHED';
  return <DossierReader name={classLabel(item)} pdf={pdf} fingerprint={fingerprint}>
    <div className={reader.identity}>
      <strong>Bạn đã ký {done}/2 văn bản</strong>
      {h?.facultySignedAt ? <span>Đã chuyển đến Phòng CTSV</span> : h?.submittedAt ? <span>Đã chuyển đến Khoa</span> :
        done===2 && <span>{role==='lop_truong' && !item.advisorConfirmed?'Đang chờ GVCN ký.':role==='gvcn' && item.advisorConfirmed?'Đang chờ Lớp trưởng hoàn thành chữ ký.':'Đang cập nhật trạng thái bàn giao.'}</span>}
    </div>
    <div className={reader.documents} role="group" aria-label="Văn bản trong hồ sơ">
      <h3>Tài liệu</h3>
      {documents.map((doc,n)=>{
        const state=n===i && current ? current : slotOf(doc,item);
        return <button className={reader.document} key={doc.documentId} aria-pressed={i===n}
          disabled={busy} onClick={()=>{if(i!==n)change(n===0);}}>
          {n===0?'Biên bản':'Bảng tổng hợp'}
          <small>{signed[n]?'Bạn đã ký':archived?'Chỉ xem':state==='PENDING_SAVE'?'Chờ lưu':
            unfinished(state)?'Đang xử lý':state==='PREPARED'?'Chờ ký':'Chưa rõ'}</small>
        </button>;
      })}
    </div>
    <button className={reader.link} onClick={scores} disabled={busy}>Xem bảng điểm →</button>
    {checkFailed && <div role="status">Chưa cập nhật được tình trạng lớp.
      <button className={reader.link} disabled={busy} onClick={()=>retry(n=>n+1)}>Đọc lại trạng thái lớp</button>
    </div>}
    {messages}{sidebar}
    {!archived && signed[i] && done===1 && <div className={reader.footer+' '+css.action}>
      <button className={kit.btn+' '+kit.btnPrimary} disabled={busy} onClick={()=>change(!isMinutes)}>
        Tiếp tục với {isMinutes?'Bảng tổng hợp':'Biên bản'} →
      </button>
    </div>}
  </DossierReader>;
}

export const advisorIdentity=(item:ClassItem)=>classLabel(item)+' · '+termOf(item);
