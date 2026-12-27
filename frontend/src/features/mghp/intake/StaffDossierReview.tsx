import {ActionFeedback} from '../../../shared/ui/Feedback';
import {useMghpCan} from '../api/MghpPermissions';
import {useEffect,useRef,useState,type ReactNode} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {errorMessage} from '../../../shared/api/error-message';
import {Alert} from '../../../shared/ui/Alert';
import {claimLabels,dateTime} from '../presentation.mjs';
import {PdfViewer} from '../../../shared/ui/pdf';
import {currentCheck,pdfAccepted,nextPendingPaper,approvalBlockers,acceptPdfReview} from './review-model.mjs';
import {OnlineChecklist,type OnlineChecklistView} from './OnlineChecklist';
import {checklistReady,checklistRequest} from './checklist-model.mjs';
import type {Dossier} from './dossier-types';
import styles from './IntakeWorkspace.module.css';

type Check={id:string;kind:string;result:string;note:string|null;checkedAt:string};
type Paper={id:string;submissionId:string;requirementId:string;fileId:string;documentNumber:string|null;checks:Check[]};
type Review={documents:Paper[];comparisons:{field:string;declaredValue:string|null;sourceValue:string|null;status:string|null}[];evaluations:{status:string}[];onlineChecklist:OnlineChecklistView|null};
const checkNames:Record<string,string>={pass:'Đã đồng ý PDF',fail:'PDF chưa được đồng ý',needs_verification:'Cần xác minh PDF',not_applicable:'Không áp dụng'};
function failure(error:unknown){
 if(error instanceof ApiError){
  if(error.code==='INTAKE_STAGE_CLOSED')return 'Đợt đã chốt hồ sơ online. Bước tiếp nhận chỉ còn xem lại; tiếp tục xử lý tại Đối chiếu bản cứng.';
  if(error.status===412)return 'Hồ sơ đã thay đổi. Hãy đọc lại hồ sơ trước khi thao tác.';
  if(error.code==='APPLICATION_REVIEW_INCOMPLETE')return 'Chưa thể đồng ý hồ sơ. Hãy kiểm tra các PDF mới nhất và xử lý yêu cầu bổ sung đang chờ.';
  if(error.code==='APPLICATION_NOT_REVIEWABLE')return 'Hồ sơ đã kết thúc hoặc đã có đánh giá xác nhận; không thể đổi kết luận tại đây.';
  if(error.code==='ONLINE_CHECKLIST_INCOMPLETE')return 'Chưa xác nhận đủ điều kiện của hồ sơ. Hãy hoàn tất checklist trước khi duyệt online.';
  if(error.code==='ONLINE_CHECKLIST_SOURCE_CONFLICT')return 'Bản nộp hoặc chính sách đã thay đổi. Hãy đọc lại hồ sơ và kiểm điều kiện của đúng bản mới.';
 }
 return errorMessage(error);
}

export function StaffDossierReview({client,application,rootTag,refresh,onSupplement,declaredNames,section,onSectionChange,overview}:{client:AuthClient;application:Dossier;rootTag:string|null;declaredNames?:Record<string,string|null>;
 section:'info'|'review';onSectionChange:(section:'info'|'review')=>void;overview:ReactNode;
 refresh:()=>Promise<void>;onSupplement:()=>void}) {
 const canReview=useMghpCan('mghp.record.review');
 const [review,setReview]=useState<Review|null>(null),[selected,setSelected]=useState('');
 const [busy,setBusy]=useState(false),[error,setError]=useState(''),[message,setMessage]=useState(''),[reason,setReason]=useState('');
 const [decision,setDecision]=useState<'approved'|'rejected'|null>(null);
 const [checklistDirty,setChecklistDirty]=useState(false);
 const [names,setNames]=useState<Record<string,Record<string,string>>>({});
 const [labelError,setLabelError]=useState(false);
 const dialog=useRef<HTMLDialogElement>(null),running=useRef(false);
 const loadedApplication=useRef(''),[reviewTag,setReviewTag]=useState<string|null>(null);
 const [reviewVisited,setReviewVisited]=useState(section==='review');
 useEffect(()=>{if(section==='review')setReviewVisited(true);},[section]);
 useEffect(()=>{
  let live=true;setError('');
  // A check changes metadata, not PDF bytes. Keep the viewer mounted for this root,
  // but fence every mutation until the fresh review context matches the new ETag.
  if(loadedApplication.current!==application.id){setReview(null);setSelected('');loadedApplication.current=application.id;}
  const url='/api/ctsv/mghp/ho-so/'+application.id;
  void Promise.all([client.request(url+'/ngu-canh-xet-duyet').then(r=>r.json() as Promise<Review>),client.request(url)]).then(([data,after])=>{
   if(!live)return;if(after.headers.get('ETag')!==rootTag)throw new Error('Hồ sơ đã thay đổi. Hãy đọc lại hồ sơ.');setReview(data);setReviewTag(rootTag);
  }).catch(e=>{if(live)setError(failure(e));});
  return ()=>{live=false;};
 },[client,application.id,rootTag]);
 useEffect(()=>{let live=true;setNames({});setLabelError(false);if(!review)return;const kinds:Record<string,string>={ethnicityId:'ethnicities',classId:'classes',cohortId:'cohorts',managementUnitId:'units'};
  void Promise.all(Object.entries(kinds).map(async([field,kind])=>{const ids=[...new Set(review.comparisons.filter(c=>c.field===field).flatMap(c=>[c.declaredValue,c.sourceValue]).filter((v):v is string=>!!v&&/^[1-9]\d*$/.test(v)))];if(!ids.length)return [field,{}] as const;const r=await client.request('/api/ctsv/nen-tang/danh-muc?kind='+kind+'&ids='+ids.join(','));const data=await r.json();return [field,Object.fromEntries(data.items.map((item:{id:string;name:string|null;code:string|null})=>[item.id,item.name||item.code||'Chưa có tên']))] as const;})).then(entries=>{if(live)setNames(Object.fromEntries(entries));}).catch(()=>{if(live)setLabelError(true);});return()=>{live=false;};
 },[client,review]);
 function comparisonValue(field:string,value:string|null,declared=false){return (declared?declaredNames?.[field]:null)||names[field]?.[value??'']||value||'Chưa có nguồn';}
 useEffect(()=>{if(decision)dialog.current?.showModal();else dialog.current?.close();},[decision]);
 const latest=application.submittedVersions.find(v=>!v.evidenceContextId);
 const papers=review?.documents.filter(d=>d.submissionId===latest?.id)??[];
 const paper=papers.find(d=>d.id===selected)??papers[0];
 const pending=['pending','supplementing','supplement_responded'].includes(application.onlineStatus??'');
 const locked=!!review?.evaluations.some(e=>e.status==='confirmed');
 const loadingReview=reviewTag!==rootTag;
 const editable=canReview&&application.allowedActions?.includes('review_online')===true&&pending&&!locked&&!application.intakeSealed&&!loadingReview;
 const blockers=approvalBlockers(papers,(application.supplementRequests??[]).filter(s=>!s.evidenceContextId));
 const paperReady=(p:Paper)=>pdfAccepted(p)&&!blockers.otherCheckIds.includes(p.id);
 const blocked=!papers.length||blockers.pendingPdfIds.length>0||blockers.otherCheckIds.length>0||blockers.supplementIds.length>0||checklistDirty||!checklistReady(review?.onlineChecklist);
 const title=(p:Paper)=>application.documentRequirements?.find(r=>r.id===p.requirementId)?.name||p.documentNumber||'Minh chứng PDF';
 const lastCheck=(p:Paper)=>currentCheck(p,'content');
 async function run(action:()=>Promise<void>){if(running.current)return false;running.current=true;setBusy(true);setError('');setMessage('');try{await action();return true;}catch(e){setError(failure(e));return false;}finally{running.current=false;setBusy(false);}}
 async function saveChecklist(keys:string[]){if(!rootTag||!review?.onlineChecklist||loadingReview)return false;const value=review.onlineChecklist;return run(async()=>{
  const response=await client.request('/api/ctsv/mghp/ho-so/'+application.id+'/dieu-kien-online',{method:'PUT',headers:{'Content-Type':'application/json','If-Match':rootTag},body:JSON.stringify(checklistRequest(value,keys))});
  const saved=await response.json() as OnlineChecklistView;setReview(v=>v?{...v,onlineChecklist:saved}:v);await refresh();
 });}
 async function check(){
  if(!paper||!rootTag||loadingReview)return;
  const next=nextPendingPaper(papers,paper.id)??papers.find(p=>p.id!==paper.id&&blockers.otherCheckIds.includes(p.id))?.id??null;
  await run(async()=>{
   try{await acceptPdfReview(client,application.id,paper,rootTag);}finally{await refresh();}
   if(next)setSelected(next);
   setMessage(next?'Đã đồng ý PDF. Đang xem giấy tờ cần kiểm tra tiếp theo.':'Đã đồng ý PDF. Không còn giấy tờ chưa đồng ý.');
  });
 }
 async function conclude(){
  if(!rootTag||!decision||loadingReview)return;const result=decision;
  await run(async()=>{
   await client.request('/api/ctsv/mghp/ho-so/'+application.id+'/ket-luan',{method:'POST',headers:{'Content-Type':'application/json','If-Match':rootTag},body:JSON.stringify(result==='rejected'?{result,reason}:{result})});
   setDecision(null);await refresh();setMessage(result==='approved'?'Đã duyệt hồ sơ online (V1).':'Đã từ chối hồ sơ và lưu lý do.');
  });
 }
 const responded=application.supplementRequests?.find(s=>!s.evidenceContextId&&s.status==='responded');
 return <section className={styles.taskGroup} aria-label="Xử lý hồ sơ chuyên viên" aria-busy={busy}>
  <nav id={'staff-overview-'+application.id} className={styles.tabs+' '+styles.overviewTabs} aria-label="Các phần tổng quan"><button type="button" aria-pressed={section==='info'} onClick={()=>onSectionChange('info')}>Thông tin hồ sơ</button><button type="button" aria-pressed={section==='review'} onClick={()=>onSectionChange('review')}>Kiểm tra PDF &amp; kết luận</button></nav>
  {error&&<Alert>{error}</Alert>}{message&&<ActionFeedback>{message}</ActionFeedback>}
  {loadingReview&&<p role="status">Đang cập nhật thông tin kiểm tra hồ sơ…</p>}
  {responded&&<aside className={styles.requestNote}><strong>Sinh viên đã trả lời yêu cầu bổ sung lần {responded.roundNumber}</strong><p>{responded.reason}</p><span>Nhận phản hồi: {dateTime(responded.respondedAt)}</span></aside>}
  <div className={styles.overviewPage} hidden={section!=='info'} aria-label="Thông tin hồ sơ">
  <details className={styles.disclosure} open><summary>Thông tin sinh viên</summary><section className={styles.contentBlock}>
   {labelError&&<p role="status">Chưa đọc được tên danh mục; đang hiển thị giá trị nguồn gốc. Đọc lại hồ sơ để thử lại.</p>}
   {!review?<p role="status">Đang đọc thông tin đối chiếu…</p>:<div className={styles.reviewTable}><table><thead><tr><th>Thông tin</th><th>Đã kê khai</th><th>Nguồn đào tạo</th><th>Kết quả</th></tr></thead>
    <tbody>{review.comparisons.map(c=><tr key={c.field} className={c.status!=='trung_khop'?styles.comparisonDifference:undefined} data-comparison={c.status==='khac_biet'?'different':c.status==='trung_khop'?'matching':'unavailable'}><th>{claimLabels[c.field as keyof typeof claimLabels]??c.field}</th><td>{comparisonValue(c.field,c.declaredValue,true)}</td><td>{comparisonValue(c.field,c.sourceValue)}</td><td>{{trung_khop:'Trùng khớp',khac_biet:'Cần đối chiếu',khong_co_nguon:'Chưa có nguồn'}[c.status??'']??'Chưa xác định'}</td></tr>)}</tbody></table></div>}
  </section></details>
  {overview}
  <div className={styles.overviewFooter}><button type="button" className="primary" onClick={()=>onSectionChange('review')}>Tiếp tục kiểm tra PDF <span aria-hidden="true">→</span></button></div>
  </div>
  {(reviewVisited||section==='review')&&<div className={styles.overviewPage} hidden={section!=='review'} aria-label="Kiểm tra PDF và kết luận">
  <div className={styles.reviewLayout}><section id={'review-pdf-'+application.id} className={styles.contentBlock}><h3>Kiểm tra PDF</h3><p className={styles.muted}>Kiểm tra từng PDF trước khi duyệt hồ sơ.</p>
   <p role="status" className={styles.reviewProgress}>{papers.filter(paperReady).length} / {papers.length} giấy tờ đã đồng ý nội dung</p>
   <div className={styles.paperChoices}>{papers.map((p,index)=><button type="button" disabled={busy} aria-pressed={paper?.id===p.id} data-review-state={paperReady(p)?'accepted':'pending'} key={p.id} onClick={()=>{setSelected(p.id);setError('');}}>
    <span>{index+1}. {title(p)}</span><small>{paperReady(p)?'✓ Đã đồng ý PDF':lastCheck(p)?'! Cần kiểm tra lại':'○ Chưa đồng ý PDF'}</small></button>)}</div>
   {paper&&<><PdfViewer client={client} fileId={paper.fileId} title={title(paper)}/>
    {editable&&<div className={styles.reviewActions}><div className={styles.actions}>
     <button type="button" className="primary" disabled={busy||paperReady(paper)} onClick={()=>void check()}>{paperReady(paper)?'Đã đồng ý PDF':'Đồng ý PDF'}</button>
     <button type="button" disabled={busy} onClick={onSupplement}>Yêu cầu bổ sung</button></div></div>}
    {editable&&<p className={styles.muted}>Đồng ý PDF xác nhận nội dung, hình thức, thời hạn và đúng chủ thể của giấy tờ.</p>}
   </>}
   {review&&!papers.length&&<p>Không có PDF trong bản nộp mới nhất.</p>}
  </section>
  {review?.onlineChecklist&&<div className={styles.dossierChecklist}><OnlineChecklist value={review.onlineChecklist} editable={editable} busy={busy} onSave={saveChecklist} onDirtyChange={setChecklistDirty}/></div>}</div>
  <section className={styles.contentBlock+' '+styles.conclusion}><h3>Kết luận hồ sơ online</h3>
   {locked?<p>Hồ sơ đã có đánh giá xác nhận. Kết luận và nguồn đã chốt được giữ nguyên.</p>:editable?<div className={styles.reviewActions}>
    <p className={styles.muted}>Kiểm đủ PDF và điều kiện trước khi duyệt. Từ chối sẽ kết thúc hồ sơ và cần lý do.</p>
    {review&&blocked&&<div role="status"><p>{!papers.length?'Chưa có PDF để kiểm tra.':blockers.pendingPdfIds.length?'Còn '+blockers.pendingPdfIds.length+' PDF chưa đồng ý.':blockers.otherCheckIds.length?'Còn điều kiện giấy tờ chưa được xác minh.':blockers.supplementIds.length?'Còn yêu cầu bổ sung chưa xử lý xong.':checklistDirty?'Điều kiện hồ sơ chưa được lưu thành công.':'Còn điều kiện hồ sơ chưa được xác nhận.'}</p>
     <div className={styles.actions}>{(blockers.pendingPdfIds.length>0||blockers.otherCheckIds.length>0)&&<button type="button" className="secondary" onClick={()=>{setSelected(blockers.pendingPdfIds[0]??blockers.otherCheckIds[0]);document.getElementById('review-pdf-'+application.id)?.scrollIntoView({block:'start'});}}>Xem giấy cần kiểm tra</button>}{blockers.supplementIds.length>0&&<button type="button" className="secondary" onClick={onSupplement}>Xử lý yêu cầu bổ sung</button>}</div></div>}
    <div className={styles.actions}><button type="button" className="primary" disabled={busy||!review||blocked} onClick={()=>{setReason('');setDecision('approved');}}>Duyệt hồ sơ online</button><button type="button" className="danger" disabled={busy||!review} onClick={()=>{setReason('');setDecision('rejected');}}>Từ chối hồ sơ</button></div>
   </div>:<p>Hồ sơ đang ở trạng thái kết thúc hoặc chưa đủ điều kiện thao tác; không sửa kết luận tại đây.</p>}

  </section>
  <div className={styles.overviewFooter}><button type="button" onClick={()=>onSectionChange('info')}>← Về thông tin hồ sơ</button></div>
  </div>}
  <dialog className={styles.confirmDialog} ref={dialog} aria-labelledby="disposition-title" onCancel={e=>{e.preventDefault();if(!busy)setDecision(null);}}>
   <h3 id="disposition-title">{decision==='approved'?'Duyệt hồ sơ online này?':'Từ chối hồ sơ này?'}</h3>
   {decision==='rejected'&&<label className={styles.reviewActions}>Lý do từ chối hồ sơ<textarea required maxLength={4000} value={reason} onChange={e=>{setReason(e.currentTarget.value);setError('');}}/></label>}
   <p>Kết luận sẽ được lưu vào lịch sử hồ sơ.</p>
   {error&&<p role="alert">{error}</p>}
   <div className={styles.actions}><button type="button" autoFocus disabled={busy} onClick={()=>setDecision(null)}>Quay lại</button><button type="button" className={decision==='rejected'?'danger':'primary'} disabled={busy||!editable||(decision==='rejected'&&!reason.trim())} onClick={()=>void conclude()}>Xác nhận kết luận</button></div>
  </dialog>
 </section>;
}
