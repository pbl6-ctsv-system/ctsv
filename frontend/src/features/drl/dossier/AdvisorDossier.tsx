import { useCallback, useState } from 'react';
import { StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { getDossier, type DossierDocument } from '../api/dossier';
import { type ClassItem } from '../api/classes';
import { useDrlRead, useScopeCheck } from '../shared/useDrlRead';
import { classDate } from '../classes/classModel';
import { type AdvisorView } from '../classes/advisorModel';
import { DossierReader } from './DossierReader';
import reader from './DossierLayout.module.css';
import { SigningPanel } from './SigningPanel';
import type { ClassSection } from './ClassDossierPage';
import page from '../classes/Advisor.module.css';

export function AdvisorDossier({item,client,refresh,busy,change,updated,lost,onNavigate}:AdvisorView & {
  updated:(item:ClassItem)=>void; busy:(busy:boolean)=>void; change:(next:ClassSection)=>void;
}) {
  const id=item.classRoundId;
  const load=useCallback((signal:AbortSignal)=>getDossier(client,id,signal),[client,id]);
  const read=useDrlRead(load,!!item.classLockedAt);
  useScopeCheck(read.error,lost);
  if (!item.classLockedAt) return <div className={page.stack}>
    <h2>Lớp trưởng chưa chốt điểm lớp.</h2><p>{item.classScoredCount}/{item.studentCount} sinh viên đã được chấm</p>
    <div><button className={kit.btn} onClick={()=>change('assessment')}>Xem sinh viên →</button></div>
  </div>;
  if (!read.data) return <StatePanel loading={read.loading} error={read.error} onRetry={refresh}/>;
  const {documents}=read.data;
  if (!documents.length) return <div className={page.stack}>
    <strong>Đã chốt điểm lớp · {classDate(item.classLockedAt)}</strong>
    <p>Đang chờ Lớp trưởng lập biên bản và bảng tổng hợp.</p>
    <div className={page.nav}><button className={kit.btn} onClick={()=>change('meeting')}>Xem thông tin họp lớp</button>
      <button className={kit.btn} onClick={refresh}>Làm mới</button></div>
  </div>;
  return <ClassDocuments {...{documents,client,item,busy,lost,updated,onNavigate,change}}/>;
}

export function ClassDocuments({documents,client,item,busy,lost,updated,onNavigate,change}:Pick<AdvisorView,'client'|'item'|'lost'|'onNavigate'> & {
  documents:DossierDocument[]; busy:(value:boolean)=>void; updated:(item:ClassItem)=>void; change:(next:ClassSection)=>void;
}) {
  const id=item.classRoundId;
  const readable=documents.filter(doc=>doc.allowedActions.includes('viewAttachment') && doc.file.allowedActions.includes('viewAttachment'));
  if (!readable.length) return <p>Bạn chưa được phép xem tài liệu của lớp.</p>;
  if (readable.length!==2 || !documents.every(d=>d.layoutVersion && d.signingSlots.length)) {
    return <SavedDocuments documents={readable} client={client} name={item.className||item.classCode||'đã lưu'}/>;
  }
  return <SigningPanel client={client} classRoundId={id} documentType="BANG_TONG_HOP"
    documentId={documents[1].documentId} minutesDocumentId={documents[0].documentId}
    advisor={{item,documents,updated,busy,lost,onNavigate,scores:()=>change('assessment')}}/>;
}

function SavedDocuments({documents,client,name}:{name:string;documents:DossierDocument[];client:AdvisorView['client']}) {
  const [index,select]=useState(0);
  const {file,title,allowedActions}=documents[index];
  return <DossierReader name={name} fingerprint={file.fileId} pdf={{
    client,title,fileId:file.fileId,fileName:file.fileName,expectedSha256:file.sha256,
    showDownload:allowedActions.includes('downloadPdf') && file.allowedActions.includes('downloadPdf')
  }}>
    <div className={reader.documents} role="group" aria-label="Văn bản trong hồ sơ">
      <h3>Tài liệu</h3>
      {documents.map((doc,i)=><button key={doc.documentId} className={reader.document}
        aria-pressed={index===i} onClick={()=>select(i)}>{doc.title}</button>)}
    </div>
    <p>Chỉ xem tài liệu đã lưu.</p>
  </DossierReader>;
}
