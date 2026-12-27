import {useEffect,useRef,useState,type FormEvent} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {PdfViewer} from '../../../shared/ui/pdf';
import {reviewDocumentLabel} from './model.mjs';
import {changeCommonPaperDates,changeBenefitDate,reviewReadiness} from './hard-copy-model.mjs';
import styles from './ReviewWorkspace.module.css';
import css from './HardCopyAssessment.module.css';
type Row=Record<string,any>;
type Props={client:AuthClient;form:Row;policy:Row;source:Row;documents:Row[];preview:Row|null;term:Row|null;process:Row|null;busy:boolean;error:string;onChange:(form:Row)=>void;onPreview:(paper:Row)=>void;onSave:(event:FormEvent)=>Promise<void>;onConclude:(result:string,reason?:string)=>Promise<void>};
const same=(a:unknown,b:unknown)=>String(a)===String(b);
const displayDay=(date:string)=>date?date.split('-').reverse().join('/'):'Chưa có ngày';
function ReviewDialog({kind,busy,error,onClose,onConfirm,periods}:{kind:string;busy:boolean;error:string;onClose:()=>void;onConfirm:(reason:string)=>void;periods:Row[]}){
 const ref=useRef<HTMLDialogElement>(null),[reason,setReason]=useState('');
 useEffect(()=>{const d=ref.current;d?.showModal();return()=>d?.close();},[]);
 const rejecting=kind==='reject';
 return <dialog ref={ref} className={css.dialog} aria-labelledby="review-confirm-title" onCancel={e=>{e.preventDefault();if(!busy)onClose();}}>
  <h2 id="review-confirm-title">{rejecting?'Từ chối bản cứng':'Xác nhận duyệt bản cứng'}</h2>
  {rejecting?<><p>Chỉ từ chối khi đã xác định điều kiện hoặc giấy không đáp ứng. Hồ sơ sẽ kết thúc, không được đối chiếu lại.</p><label htmlFor="paper-rejection-reason">Lý do</label><textarea id="paper-rejection-reason" aria-label="Lý do" value={reason} onChange={e=>setReason(e.target.value)} maxLength={4000} autoFocus disabled={busy}/></>:<>
   <p>Bạn xác nhận đã đối chiếu và chấp nhận các giấy của bản nộp này.</p>
   {periods.length?<><p>Thời gian hưởng đã nhập:</p><ul>{periods.map((p,i)=><li key={i}>{displayDay(p.from)} — {displayDay(p.to)}</li>)}</ul></>:<p>Chưa xác định thời gian hưởng. Cần bổ sung trước khi chốt chuyển Hội đồng.</p>}
   <p>Kết quả này hoàn tất bước bản cứng; chưa phải kết quả Hội đồng hoặc công bố.</p>
  </>}
  {error&&<p role="alert" className={css.error}>{error}</p>}
  <div className={css.buttons}><button type="button" disabled={busy} onClick={onClose}>Quay lại</button><button type="button" className={rejecting?'danger':'primary'} disabled={busy||(rejecting&&!reason.trim())} onClick={()=>onConfirm(reason.trim())}>{busy?'Đang ghi nhận…':rejecting?'Xác nhận từ chối':'Xác nhận duyệt'}</button></div>
 </dialog>;
}
export function HardCopyAssessment({client,form,policy,source,documents,preview,term,process,busy,error,onChange,onPreview,onSave,onConclude}:Props){
 const [dialog,setDialog]=useState('');
 const [draftDates,setDraftDates]=useState<Record<string,{from:string;to:string}>>({});
 const sourceDocs=documents.filter(d=>same(d.submissionId,form.submissionId)),paper=preview??sourceDocs[0]??documents[0];
 const uses=paper?form.evidence.filter((e:Row)=>same(e.documentId,paper.id)):[];
 const dates=paper?(draftDates[paper.id]??{from:uses[0]?.from??'',to:uses[0]?.to??''}):{from:'',to:''};
 const mixed=uses.some((e:Row)=>e.from!==uses[0]?.from||e.to!==uses[0]?.to);
 const missing=reviewReadiness(form,policy,documents,term,process,source.onlineChecklist);
 const ageNeeded=policy.minimumAge!=null||policy.maximumAge!=null||policy.ageReferenceRule||source.policyCode==='M3'||form.birthDateUsed||form.ageReferenceDate;
 const change=(key:string,value:unknown)=>onChange({...form,[key]:value});
 function editDates(from:string,to:string){if(!paper)return;setDraftDates(v=>({...v,[paper.id]:{from,to}}));onChange(changeCommonPaperDates(form,paper.id,from,to));}
 return <form className={css.form} onSubmit={onSave}>
  <section className={styles.card} aria-label="Đối chiếu giấy bản cứng"><h2>Đối chiếu giấy bản cứng</h2><p className={styles.hint}>Đối chiếu bản cứng với PDF. Chỉ ghi giới hạn thời gian khi giấy có yêu cầu.</p>
   <div className={css.paperTabs} aria-label="Giấy đã nộp">{documents.map(document=><button key={document.id} type="button" aria-pressed={paper?.id===document.id} onClick={()=>onPreview(document)}>{reviewDocumentLabel(document,source)}<small>{!same(document.submissionId,form.submissionId)?'Bản nộp khác · chỉ xem':form.evidence.some((use:Row)=>same(use.documentId,document.id)&&(use.from||use.to))?'Có giới hạn thời gian':'Không ghi giới hạn thời gian'}</small></button>)}</div>
   {paper?<div className={css.paperGrid}><div className={css.viewer}><PdfViewer client={client} fileId={paper.fileId} title={reviewDocumentLabel(paper,source)}/></div><aside className={css.panel}>
    <div><h3>Thời gian giấy chứng minh <small>(không bắt buộc)</small></h3><p className={css.explanation}>Để trống nếu không cần giới hạn thời gian. Ngày cấp giấy không mặc nhiên là ngày bắt đầu hưởng.</p>{mixed&&<p className={css.explanation}>Bản nháp cũ có các khoảng khác nhau theo điều kiện. Giữ nguyên nếu chưa sửa; thay ngày dưới đây sẽ áp dụng cho các liên kết của giấy này.</p>}<div className={css.compactDates}><label htmlFor="paper-valid-from">Từ ngày</label><label htmlFor="paper-valid-to">Đến ngày</label><input id="paper-valid-from" aria-label="Giấy chứng minh từ ngày" type="date" disabled={busy||!same(paper.submissionId,form.submissionId)} value={dates.from} onChange={e=>editDates(e.target.value,dates.to)}/><input id="paper-valid-to" aria-label="Giấy chứng minh đến ngày" type="date" disabled={busy||!same(paper.submissionId,form.submissionId)} value={dates.to} onChange={e=>editDates(dates.from,e.target.value)}/></div></div>
   </aside></div>:<p>Chưa có giấy nguồn để xem.</p>}
  </section>
  {ageNeeded&&<section className={styles.card}><h2>Điều kiện tuổi cần xác minh</h2><div className={styles.grid}><label>Ngày sinh đã xác minh<input type="date" value={form.birthDateUsed??''} disabled={busy} onChange={e=>change('birthDateUsed',e.target.value||null)}/></label><label>Ngày đối chiếu tuổi<input type="date" value={form.ageReferenceDate??''} disabled={busy} onChange={e=>change('ageReferenceDate',e.target.value||null)}/></label></div></section>}
  <section className={styles.card} aria-label="Kết luận đối chiếu"><h2>Kết luận &amp; thời gian hưởng</h2>
   <p className={styles.hint}>Có thể để trống cả hai ngày và bổ sung trước khi chốt chuyển Hội đồng.</p>
   {(form.eligiblePeriods.length?form.eligiblePeriods:[{from:'',to:''}]).map((period:Row,index:number)=><div className={styles.grid} key={index}>
    <label>Từ ngày hưởng<input type="date" value={period.from??''} disabled={busy} onChange={event=>onChange(changeBenefitDate(form,index,'from',event.target.value))}/></label>
    <label>Đến ngày hưởng<input type="date" value={period.to??''} disabled={busy} onChange={event=>onChange(changeBenefitDate(form,index,'to',event.target.value))}/></label>
   </div>)}
   <div className={missing.length?css.missing:css.ready} aria-label="Việc còn thiếu để duyệt"><strong>{missing.length?'Cần hoàn tất trước khi duyệt':'Đã đủ thông tin để gửi duyệt'}</strong>{missing.length>0&&<ul>{missing.map(message=><li key={message}>{message}</li>)}</ul>}</div>
   <div className={styles.actions}><button type="button" className="primary" disabled={busy||missing.length>0} onClick={()=>setDialog('approve')}>Duyệt bản cứng</button><button type="button" className="danger" disabled={busy} onClick={()=>setDialog('reject')}>Từ chối bản cứng</button><button type="submit" className={styles.secondary} disabled={busy}>Lưu để làm tiếp</button></div>
   {error&&<p role="alert" className={css.error}>{error}</p>}
  </section>
  {dialog&&<ReviewDialog kind={dialog} busy={busy} error={error} periods={form.eligiblePeriods} onClose={()=>setDialog('')} onConfirm={reason=>void onConclude(dialog==='approve'?'dat':'khong_dat',reason)}/>}
 </form>;
}
