import {ActionFeedback} from '../../../shared/ui/Feedback';
import {mghpAccess} from '../api/authz-client.mjs';
import {useBoundRound} from '../round-workspace/context.mjs';
import {useMghpCan} from '../api/MghpPermissions';
import {ContinuationHistory} from '../continuation/ContinuationHistory';
import {continuationPath} from '../continuation/model.mjs';
import {RoundFilterBar} from '../filters/RoundFilterBar';
import {loadOpenRoundFilter} from '../filters/model.mjs';
import {useEffect,useRef,useState,type FormEvent} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {errorMessage} from '../../../shared/api/error-message';
import {Alert} from '../../../shared/ui/Alert';
import {Icon} from '../../../shared/ui/Icon';
import {DeclarationForm,submissionErrorMessage,type FormContext,type SubmissionForm,type Attachment} from './DeclarationForm';
import styles from './IntakeWorkspace.module.css';
import {StaffSupplement,StudentSupplement} from './SupplementWorkspace';
import {applicationTitle,displayName,dateTime,claimLabels,submissionWindow,applicationStates,applicationStatusLabel,onlineStatusLabel,hardCopyStatusLabel,onlineFilters} from '../presentation.mjs';
import {applicationListUrl,noticeAction} from './dossier-model.mjs';
import {DeclarationSummary} from './DeclarationSummary';
import {PdfViewer} from '../../../shared/ui/pdf';
import {StaffDossierReview} from './StaffDossierReview';
import {OnlineChecklistHistory} from './OnlineChecklistHistory';
import {SupplementHistory} from './SupplementHistory';
import {RoundStagePanel} from '../RoundStagePanel';
import type {Dossier,Declaration} from './dossier-types';

const base='/api/ctsv/mghp';
const root=base+'/ho-so';
const inbox='/api/ctsv/toi/thong-bao';
type Page<T>={items:T[];page:number;size:number;totalElements:number};
type Summary={id:string;code:string;roundId:string;studyProcessId:string;policyId:string;policyVersionId:string;status:string|null;submittedAt:string|null;continuation?:boolean;continuationContextId?:string;sourceRoundName?:string;targetRoundName?:string;studentCode?:string;fullName?:string;classCode?:string|null;policyCode?:string};
type StudentDocument={id:string;requirementId:string;fileId:string;documentNumber:string|null;issuer:string|null};
type Version={id:string;revision:number;submittedAt:string;submissionType:string;documents:StudentDocument[]};
type Detail=Dossier;
type Round={id:string;code:string;name:string;status:string;opensAt:string;submissionDeadline:string;semesterId:string};
type Notice={id:string;title:string|null;content:string|null;readAt:string|null;actionUrl:string|null;publishedAt:string|null;createdAt:string|null;deadline:string|null;important:boolean|null};
type Ack={applicationId:string;versionId:string};
type History=Declaration;
const labels:Record<string,string>=applicationStates;

async function read<T>(client:AuthClient,url:string):Promise<T> {
 return (await client.request(url)).json() as Promise<T>;
}

export function IntakeWorkspace({client,mode}:{client:AuthClient;mode:'applications'|'staff-applications'|'inbox'}) {
 const boundRound=useBoundRound();
 const canInteract=useMghpCan('mghp.self.interact');
 const student=mode==='applications';
 const personalInbox=mode==='inbox'&&mghpAccess(client).student;
 const [rows,setRows]=useState<Summary[]>([]),[rounds,setRounds]=useState<Round[]>([]),[messages,setMessages]=useState<Notice[]>([]);
 const [detail,setDetail]=useState<Detail|null>(null),[tag,setTag]=useState<string|null>(null),[context,setContext]=useState<FormContext|null>(null);
 const [prefill,setPrefill]=useState<History|null>(null),[existing,setExisting]=useState<StudentDocument[]>([]);
 const [target,setTarget]=useState<string|null>(null),[reason,setReason]=useState(''),[message,setMessage]=useState('');
 const [busy,setBusy]=useState(false),[error,setError]=useState(''),[history,setHistory]=useState<History|null>(null);
 const [offset,setOffset]=useState(0),[count,setCount]=useState(0),[unread,setUnread]=useState(false);
 const operation=useRef<{json:string;id:string}|null>(null);
 const active=useRef(false);
 const [creating,setCreating]=useState(false);
 const [declaration,setDeclaration]=useState<Declaration|null>(null),[preview,setPreview]=useState<StudentDocument|null>(null);
 const [historyPreview,setHistoryPreview]=useState<{document:StudentDocument;revision:number}|null>(null);
 const [reviewSection,setReviewSection]=useState<'info'|'review'>('info');
 const [academicYear,setAcademicYear]=useState('');
 const [status,setStatus]=useState(''),[semester,setSemester]=useState('');
 const [stageBusy,setStageBusy]=useState(false);
 const [roundFilter,setRoundFilter]=useState(''),[staffRounds,setStaffRounds]=useState<Round[]>([]),[roundsLoading,setRoundsLoading]=useState(false);
 const [tab,setTab]=useState(new URLSearchParams(location.search).has('bo-sung')?'supplement':'overview');
 const [exportNotice,setExportNotice]=useState(0);
 const availableRounds=rounds.filter(round=>submissionWindow(round).canStart);
 function clearStartQuery(){const url=new URL(location.href);url.searchParams.delete('dot_xet_id');window.history.replaceState(null,'',url.pathname+url.search+url.hash);}

 async function run(task:()=>Promise<void>,formatError=errorMessage) {
  if(active.current)return;
  active.current=true;setBusy(true);setError('');
  try{await task();}catch(e){setError(formatError(e));}
  finally{active.current=false;setBusy(false);}
 }

 async function list(page=offset,onlyUnread=unread,filterStatus=status,filterSemester=semester,filterRound=roundFilter,year=academicYear) {
  if(mode==='inbox'){
   const result=await read<Page<Notice>>(client,inbox+'?page='+page+'&unreadOnly='+onlyUnread);
   if(page>0&&!result.items.length&&result.totalElements>0){await list(Math.max(0,Math.ceil(result.totalElements/20)-1),onlyUnread);return;}
   setMessages(result.items);setCount(result.totalElements);
  }else{
   const result=await read<Page<Summary>>(client,applicationListUrl(page,filterStatus,filterSemester,filterRound,student?'':'online',year));
   setRows(result.items);setCount(result.totalElements);
  }
  setOffset(page);
 }

 useEffect(()=>{
  if(mode!=='staff-applications')return;
  let cancelled=false;
  setStaffRounds([]);setRoundsLoading(true);
  void (async()=>{
   const items:Round[]=[];
   for(let page=0;;page++){
    const query=new URLSearchParams({page:String(page),size:'100'});
    if(semester)query.set('semesterId',semester);
    const result=await read<Page<Round>>(client,base+'/dot-xet?'+query);
    if(cancelled)return;
    items.push(...result.items);
    if(items.length>=result.totalElements||result.items.length===0)break;
   }
   if(!cancelled)setStaffRounds(items);
  })().catch(e=>{if(!cancelled)setError(errorMessage(e));}).finally(()=>{if(!cancelled)setRoundsLoading(false);});
  return()=>{cancelled=true;};
 },[client,mode,semester]);

 useEffect(()=>{
  let cancelled=false;
  const route=mode==='inbox'?inbox:root;
  setBusy(true);
  const initialRoute=mode==='staff-applications'&&boundRound?route+'?'+new URLSearchParams({roundId:boundRound.id,semesterId:boundRound.semesterId,stage:'online',page:'0'}):route;
  const listRequest=read<Page<Summary|Notice>>(client,initialRoute);
  const roundRequest=mode==='applications'?read<Page<Round>>(client,base+'/dot-xet?size=100'):Promise.resolve(null);
  Promise.all([listRequest,roundRequest]).then(async([result,roundList])=>{
   if(cancelled)return;
   if(mode==='inbox')setMessages(result.items as Notice[]);
   else setRows(result.items as Summary[]);
   if(roundList)setRounds(roundList.items);
   setCount(result.totalElements);
   const requestedRound=new URLSearchParams(location.search).get('dot-xet');
   if(mode==='staff-applications'&&requestedRound&&/^[1-9]\d*$/.test(requestedRound)){const detail=await read<Round>(client,base+'/dot-xet/'+requestedRound);setRoundFilter(requestedRound);setSemester(detail.semesterId);setAcademicYear('');await list(0,false,'',detail.semesterId,requestedRound,'');}
   else if(mode==='staff-applications'&&!requestedRound){
    const initial=await loadOpenRoundFilter(client);if(cancelled)return;
    setAcademicYear(initial.academicYear);setSemester(initial.semesterId);setRoundFilter(initial.roundId);
    if(initial.roundId)await list(0,false,'',initial.semesterId,initial.roundId,initial.academicYear);
   }
   const requestedCase=new URLSearchParams(location.search).get('ho-so');if(mode!=='inbox'&&requestedCase){if(!/^[1-9]\d*$/.test(requestedCase))throw new Error('Liên kết hồ sơ không hợp lệ.');await select(requestedCase);}
   const requested=new URLSearchParams(location.search).get('dot_xet_id');
   if(student&&requested){
    if(!/^[1-9]\d*$/.test(requested))throw new Error('Mã đợt chưa hợp lệ. Hãy chọn đợt từ danh sách đợt xét.');
    await openForm(requested,null);
   }
  }).catch(e=>{if(!cancelled)setError(errorMessage(e));}).finally(()=>{if(!cancelled)setBusy(false);});
  return ()=>{cancelled=true;};
 },[client,mode]);

 async function select(id:string) {
  const r=await client.request(root+'/'+id);
  const value=await r.json() as Detail;
  const latest=value.submittedVersions.find(v=>!v.evidenceContextId);
  const declared=latest?await read<Declaration>(client,root+'/'+id+'/phien-ban/'+latest.id):null;
  if(detail?.id!==id)setReviewSection('info');
  setDetail(value);setDeclaration(declared);setTag(r.headers.get('ETag'));setHistory(null);setReason('');setPreview(null);setHistoryPreview(null);
 }

 function openReviewSection(section:'info'|'review'){
  setReviewSection(section);
  requestAnimationFrame(()=>document.getElementById('staff-overview-'+detail?.id)?.scrollIntoView({block:'start'}));
 }

 async function openForm(round:string,application:Detail|null) {
  setMessage('');
  const fresh=await read<FormContext>(client,base+'/toi/ngu-canh-ke-khai?dot_xet_id='+round);
  const window=submissionWindow(fresh.round);
  if(!window.canStart)throw new Error(window.hint);
  if(application&&application.submittedVersions.length){
   const last=application.submittedVersions.find(v=>!v.evidenceContextId);
   if(!last)throw new Error('Chưa có bản kê khai ban đầu để sử dụng.');
   setPrefill(await read<History>(client,root+'/'+application.id+'/phien-ban/'+last.id));
   setExisting(last.documents);setTarget(application.id);
  }else{setPrefill(null);setExisting([]);setTarget(null);}
  operation.current=null;setContext(fresh);
 }

 async function attach(file:File):Promise<Attachment> {
  const data=new FormData();data.append('file',file);
  const response=await client.request('/api/ctsv/tep/minh-chung',{method:'POST',body:data});
  return response.json() as Promise<Attachment>;
 }

 async function submit(evt:FormEvent,form:SubmissionForm) {
  evt.preventDefault();
  await run(async()=>{
   const canonical=JSON.stringify(form);
   if(operation.current?.json!==canonical)operation.current={json:canonical,id:crypto.randomUUID()};
   const url=target?root+'/'+target+'/ban-nop':root;
   const headers:Record<string,string>={'Content-Type':'application/json'};
   if(target&&tag)headers['If-Match']=tag;
   const result=await client.request(url,{method:'POST',headers,body:JSON.stringify({operationId:operation.current.id,...form})});
   const ack=await result.json() as Ack;
   setContext(null);setCreating(false);clearStartQuery();setTab('overview');setMessage('Đã tiếp nhận hồ sơ.');
   await Promise.all([list(0),select(ack.applicationId)]);
  },submissionErrorMessage);
 }

 async function withdraw() {
  if(!detail||!tag)return;
  const id=detail.id;
  await client.request(root+'/'+id+'/rut',{
   method:'POST',headers:{'Content-Type':'application/json','If-Match':tag},body:JSON.stringify({reason})
  });
  setMessage('Đã rút hồ sơ.');
  await Promise.all([list(),select(id)]);
 }

 async function download(fileId:string) {
  const response=await client.request('/api/ctsv/tep/'+fileId+'/noi-dung');
  const object=URL.createObjectURL(await response.blob());
  const a=document.createElement('a');a.href=object;a.download='minh-chung-'+fileId+'.pdf';a.click();
  setTimeout(()=>URL.revokeObjectURL(object),1000);
 }

 const overviewContent=detail&&<>
     <DeclarationSummary value={declaration} application={detail} showClaims={student} compact={student} staffIntake={!student}/>
     {student&&<section className={styles.contentBlock}><h3>Giấy tờ đính kèm</h3><p className={styles.muted}>Minh chứng của bản nộp mới nhất. Các bản trước nằm trong Lịch sử & minh chứng.</p><ul className={styles.list}>
      {detail.submittedVersions.find(v=>!v.evidenceContextId)?.documents.map((document,index)=><li className={styles.listItem} key={document.id}><div><strong>{detail.documentRequirements?.find(r=>r.id===document.requirementId)?.name||document.documentNumber||'Minh chứng '+(index+1)}</strong>{document.issuer&&<p>Nơi cấp: {document.issuer}</p>}</div><div className={styles.actions}><button type="button" onClick={()=>setPreview(document)}>Xem PDF {index+1}</button><button type="button" disabled={busy} onClick={()=>void run(()=>download(document.fileId))}>Tải PDF {index+1}</button></div></li>)}
     </ul>{preview&&<PdfViewer client={client} fileId={preview.fileId} title={detail.documentRequirements?.find(r=>r.id===preview.requirementId)?.name||'Minh chứng PDF'}/>}</section>}
     <section className={styles.contentBlock}><h3>Trạng thái và thao tác</h3>{detail.councilReason&&<p>Lý do chờ xét đợt sau: {detail.councilReason}</p>}{detail.continuation&&<p>Xét tiếp từ {detail.sourceRoundName} tại {detail.targetRoundName}.</p>}<p><span className={styles.badge}>{applicationStatusLabel(detail,student?'student':'staff')}</span> · {detail.submittedVersions.length} bản nộp</p>
      {!student&&<p>Tiếp nhận: {onlineStatusLabel(detail)} · Bản cứng: {hardCopyStatusLabel(detail)}</p>}
      {detail.rejectionReason&&<p>Lý do từ chối {detail.rejectionStage==='hard_copy'?'bản cứng':'hồ sơ online'}: {detail.rejectionReason}</p>}
      {detail.onlineStatus==='supplementing'&&<button type="button" onClick={()=>setTab('supplement')}>{student?'Xem yêu cầu và trả lời bổ sung':'Xem yêu cầu đã gửi'}</button>}
      {detail.onlineStatus==='supplement_responded'&&<p>Đã nhận bổ sung, đang chờ chuyên viên kiểm tra.</p>}
     {student&&!detail.intakeSealed&&['pending','supplementing','supplement_responded'].includes(detail.onlineStatus??'')&&
      <details className={styles.disclosure}><summary>Rút hồ sơ</summary><p className={styles.muted}>Sau khi rút, hồ sơ dừng xử lý. Các bản nộp đã có được lưu trong lịch sử.</p>
       <label>Lý do rút hồ sơ<textarea value={reason} maxLength={4000} onChange={e=>setReason(e.currentTarget.value)}/></label>
       <button className="danger" disabled={busy||!canInteract||!detail?.allowedActions?.includes('withdraw')||!reason.trim()} onClick={()=>void run(withdraw)}>Rút hồ sơ</button>
      </details>}
     </section>
     {!student&&detail.onlineStatus==='approved'&&(detail.intakeSealed?<p><a href={'/mghp/danh-gia?ho-so='+detail.id}>Đến bước đối chiếu bản cứng</a></p>:<p>Đã duyệt V1. Chờ chốt hồ sơ online của cả đợt để chuyển sang đối chiếu bản cứng.</p>)}
 </>;

 const pagination=(!detail&&!context&&!creating)&&<div className={styles.actions} aria-label="Phân trang">
   <button disabled={busy||offset===0} onClick={()=>void run(()=>list(offset-1))}>Trang trước</button>
   <span>Trang {offset+1}</span>
   <button disabled={busy||(offset+1)*20>=count} onClick={()=>void run(()=>list(offset+1))}>Trang sau</button>
  </div>;
 return <section className={styles.workspace+(personalInbox?' '+styles.compactInbox:'')} aria-busy={busy}>
  <div className={styles.heading}><div><h1>{mode==='inbox'?(mghpAccess(client).student?'Thông báo của tôi':'Thông báo MGHP'):student?(context?'Nộp hồ sơ miễn giảm học phí':'Hồ sơ của tôi'):'Tiếp nhận & bổ sung hồ sơ MGHP'}</h1>
   </div>
   {student&&canInteract&&!context&&!detail&&<button className="primary" disabled={busy} onClick={()=>setCreating(!creating)}><Icon name={creating?'close':'plus'} size={16}/>{creating?'Hủy chọn đợt':'Nộp hồ sơ mới'}</button>}
  </div>
  {error&&<Alert>{error}</Alert>}
  {message&&<ActionFeedback>{message}</ActionFeedback>}
  {exportNotice>0&&<ActionFeedback key={exportNotice} tone="info">Chức năng xuất Excel đang được triển khai.</ActionFeedback>}
  {mode==='inbox'?<>
   {busy&&<p role="status">Đang tải thông báo…</p>}
   <div className={styles.noticeToolbar}><div className={styles.noticeFilters} role="group" aria-label="Lọc thông báo">{[[false,'Tất cả'],[true,'Chưa đọc']].map(([value,title])=><button key={String(value)} type="button" aria-pressed={unread===value} disabled={busy} onClick={()=>{setUnread(value as boolean);void run(()=>list(0,value as boolean));}}>{title}</button>)}</div><span>{count} thông báo{unread?' chưa đọc':''}</span><button type="button" disabled={busy} onClick={()=>void run(()=>list())}>Đọc lại thông báo</button></div>
   {!messages.length&&!busy&&!error&&<div className={styles.noticeEmpty}><h2>{unread?'Bạn đã xem hết thông báo':'Chưa có thông báo'}</h2><p>{unread?'Các thông báo đã đọc vẫn được giữ trong mục Tất cả.':'Thông báo về hồ sơ, lượt ký hoặc kết quả sẽ xuất hiện tại đây.'}</p>{unread&&<button onClick={()=>{setUnread(false);void run(()=>list(0,false));}}>Xem tất cả thông báo</button>}</div>}
   <ul className={styles.noticeList} aria-busy={busy}>{messages.map(n=><li className={styles.noticeCard} data-unread={!n.readAt} key={n.id}>
    <div className={styles.noticeTop}><div className={styles.noticeStatus}><span className={styles.badge}>{n.readAt?'Đã đọc':'Chưa đọc'}</span>{n.important&&<strong>Quan trọng</strong>}</div><time dateTime={n.publishedAt??n.createdAt??undefined}>{dateTime(n.publishedAt??n.createdAt)}</time></div>
    <div className={styles.noticeBody}><h2>{n.title||'Thông báo'}</h2>{(!personalInbox||n.content?.trim()!==n.title?.trim())&&<p className={styles.noticeContent}>{n.content||'Mở nội dung liên quan để xem thông tin chi tiết.'}</p>}
    {n.deadline&&<p className={styles.noticeDeadline}>Hạn bổ sung: <strong>{dateTime(n.deadline)}</strong></p>}</div>
    <div className={styles.noticeActions}>{noticeAction(n.actionUrl)&&<a className={styles.noticeLink} href={noticeAction(n.actionUrl)!.href}>{noticeAction(n.actionUrl)!.label} <span aria-hidden="true">→</span></a>}
    {!n.readAt&&<button disabled={busy} onClick={()=>void run(async()=>{await client.request(inbox+'/'+n.id+'/da-doc',{method:'PUT'});await list();})}>Đánh dấu đã đọc</button>}</div>
   </li>)}</ul>
  </>:<>
   {creating&&!context&&availableRounds.length>0&&<div className={styles.startPanel}><h2>Chọn đợt nộp hồ sơ</h2><p className={styles.muted}>Chọn đợt đang nhận để xem chính sách và chuẩn bị giấy tờ.</p><div className={styles.toolbar}><label>Đợt kê khai <select aria-label="Đợt kê khai" disabled={busy} defaultValue="" onChange={e=>{
    const id=e.currentTarget.value;if(id)void run(()=>openForm(id,null));
   }}><option value="">Chọn đợt đang nhận hồ sơ</option>{availableRounds.map(r=><option key={r.id} value={r.id}>{displayName(r.name,r.code)}</option>)}</select></label><a href="/mghp/dot-xet">Xem lịch tiếp nhận các đợt</a></div></div>}
   {creating&&!availableRounds.length&&!busy&&<p className={styles.empty}>Hiện chưa có đợt trong thời gian nhận hồ sơ. <a href="/mghp/dot-xet">Xem lịch tiếp nhận các đợt</a></p>}
   {context&&<DeclarationForm client={client} key={context.round.id+':'+(target??'new')} context={context}
    initial={prefill} existing={existing} target={target?detail:null} busy={busy} onUpload={attach} onSubmit={submit}
    onCancel={()=>{setContext(null);setCreating(false);clearStartQuery();setError('');}}/>}
   {!context&&!detail&&!creating&&<section className={styles.listPanel}>
    <div data-mghp-stage-toolbar={!student||undefined} className={!student?styles.intakeToolbar:undefined}>
     <RoundFilterBar client={client} value={{academicYear,semesterId:semester,roundId:roundFilter}} disabled={busy||stageBusy||roundsLoading} onChange={v=>{setAcademicYear(v.academicYear);setSemester(v.semesterId);setRoundFilter(v.roundId);void run(()=>list(0,unread,status,v.semesterId,v.roundId,v.academicYear));}}/>
     {!student&&<div className={styles.actions}>
      <button type="button" onClick={()=>setExportNotice(value=>value+1)}>Xuất Excel</button>
      <RoundStagePanel client={client} compact disabled={busy||roundsLoading} stage="online" onBusyChange={setStageBusy} semesterId={semester} round={staffRounds.find(r=>r.id===roundFilter)} revision={rows} onChanged={()=>list(0)} onOpen={id=>select(id)}/>
     </div>}
    </div>
    {student&&<p className={styles.listCount}>{count} hồ sơ phù hợp</p>}
    {!student&&<>
     <div className={styles.statusFilters} aria-label="Lọc trạng thái hồ sơ">{onlineFilters.map(([value,title])=><button type="button" key={value} aria-pressed={status===value} disabled={busy||stageBusy} onClick={()=>{setStatus(value);void run(()=>list(0,unread,value,semester,roundFilter));}}>{title}</button>)}</div>
    </>}
    {!rows.length&&!busy&&<p className={styles.empty}>{student?'Chưa có hồ sơ. Chọn “Nộp hồ sơ mới” để bắt đầu.':'Không có hồ sơ phù hợp với học kỳ, đợt xét và trạng thái đã chọn.'}</p>}
    {!student?<div className={styles.reviewTable}><table aria-label="Danh sách tiếp nhận hồ sơ"><thead><tr><th>MSSV</th><th>Họ và tên</th><th>Lớp</th><th>Diện M</th><th>Trạng thái tiếp nhận</th><th>Thao tác</th></tr></thead><tbody>{rows.map(row=><tr key={row.id}><td>{row.studentCode||'Chưa ghi nhận'}</td><td>{row.fullName||'Chưa ghi nhận'}</td><td>{row.classCode||'Chưa ghi nhận lớp'}</td><td>{row.policyCode||'Chưa ghi nhận'}</td><td><span className={styles.badge}>{row.continuation?applicationStatusLabel(row):onlineStatusLabel(row)}</span>{row.continuation&&<small>Xét tiếp từ {row.sourceRoundName}</small>}</td><td>{row.continuationContextId&&!student?<a href={continuationPath(row.continuationContextId)}>Xem hồ sơ xét tiếp</a>:<button data-application-id={row.id} disabled={busy} onClick={()=>void run(async()=>{await select(row.id);setTab('overview');})}>Xem hồ sơ</button>}</td></tr>)}</tbody></table></div>:
    <ul className={styles.list}>{rows.map(row=><li className={styles.listItem+' '+styles.applicationCard} key={row.id}>
     <div className={styles.applicationInfo}><span className={styles.badge} data-state={row.status}>{applicationStatusLabel(row,'student')}</span><h2>{row.targetRoundName??displayName(rounds.find(r=>r.id===row.roundId)?.name,applicationTitle(row.id,row.code))}</h2><p>{applicationTitle(row.id,row.code)}{row.policyCode?' · '+row.policyCode:''}</p><p>{row.fullName?row.fullName+' · ':''}{row.studentCode?row.studentCode+' · ':''}{row.submittedAt?'Nộp '+dateTime(row.submittedAt):'Chưa ghi nhận thời điểm nộp'}</p></div>
     <button data-application-id={row.id} disabled={busy} onClick={()=>void run(async()=>{await select(row.id);setTab('overview');setCreating(false);})}>Xem hồ sơ <Icon name="arrow" size={16}/></button>
    </li>)}</ul>}
    {pagination}
   </section>}
   {!context&&detail&&<section className={styles.panel} aria-label="Chi tiết hồ sơ">
    <div className={styles.heading}><div><h2>{applicationTitle(detail.id,detail.code)}</h2><span className={styles.badge}>{student?applicationStatusLabel(detail,'student'):onlineStatusLabel(detail)}</span></div>
     <div className={styles.actions}><button disabled={busy} onClick={()=>{setDetail(null);setTab('overview');setHistory(null);}}>Về danh sách</button>
      {!student&&tab==='overview'&&<button type="button" className="primary" onClick={()=>openReviewSection('review')}>Kiểm tra & kết luận</button>}
      <button disabled={busy} onClick={()=>void run(()=>select(detail.id))}>Đọc lại hồ sơ</button></div>
    </div>
    {!!detail.supplementRequests?.some(s=>s.evidenceContextId)&&<section className={styles.contentBlock}><h3>Cập nhật minh chứng sau công bố</h3><p>Các yêu cầu này được xử lý riêng; không thay đổi trạng thái xét duyệt ban đầu.</p>{detail.supplementRequests.filter(s=>s.evidenceContextId).map(s=><p key={s.id}><a href={'/mghp/minh-chung?yeu-cau='+s.id}>{s.reason}</a> · {dateTime(s.deadline)}</p>)}</section>}
    <div className={styles.tabs} aria-label="Nội dung hồ sơ">{[['overview','Tổng quan'],['supplement',student?'Yêu cầu cần trả lời':'Yêu cầu bổ sung'],['history','Lịch sử & minh chứng']].map(([key,title])=>
     <button type="button" key={key} aria-pressed={tab===key} onClick={()=>setTab(key)}>{title}</button>)}</div>
    {tab==='overview'&&<div className={styles.taskGroup}>{!student&&!detail.continuation?<StaffDossierReview key={detail.id} declaredNames={declaration?.claimDisplayNames} client={client} application={detail} rootTag={tag} refresh={async()=>{await Promise.all([list(),select(detail.id)]);}} onSupplement={()=>setTab('supplement')} overview={overviewContent} section={reviewSection} onSectionChange={openReviewSection}/>:overviewContent}</div>}
    {tab==='supplement'&&!student&&<StaffSupplement key={detail.id} client={client} application={detail} rootTag={tag} refresh={async()=>{await Promise.all([list(),select(detail.id)]);}} download={download} onOverview={()=>setTab('overview')}/>}
    {tab==='history'&&<div className={styles.taskGroup}><ContinuationHistory client={client} applicationId={detail.id} staff={!student}/><h3>Lịch sử bản nộp</h3>
     <ul className={styles.history}>{detail.submittedVersions.map(v=><li key={v.id}>
      <div className={styles.historyHeader}><button disabled={busy} onClick={()=>void run(async()=>setHistory(await read<History>(client,root+'/'+detail.id+'/phien-ban/'+v.id)))}>Bản nộp {v.revision}</button>
       {v.evidenceContextId&&<a href={"/mghp/minh-chung?ngu-canh="+v.evidenceContextId}>Cập nhật sau công bố · mở đúng công việc</a>}<time dateTime={v.submittedAt}>{dateTime(v.submittedAt)}</time></div>
      <ul className={styles.documents}>{v.documents.map((d,index)=><li key={d.id}>{student?<button disabled={busy} onClick={()=>void run(()=>download(d.fileId))}>Tải PDF {d.documentNumber || 'minh chứng '+(index+1)}</button>:<button type="button" disabled={busy} aria-pressed={historyPreview?.document.id===d.id} onClick={()=>setHistoryPreview({document:d,revision:v.revision})}>Xem minh chứng PDF {d.documentNumber || (index+1)}</button>}</li>)}</ul>
     </li>)}</ul>
     {!student&&historyPreview&&<section className={styles.panel} aria-label="Minh chứng lịch sử"><div className={styles.heading}><h3>Minh chứng · Bản nộp {historyPreview.revision}</h3><button type="button" onClick={()=>setHistoryPreview(null)}>Đóng phần xem PDF</button></div><PdfViewer key={historyPreview.document.id} client={client} fileId={historyPreview.document.fileId} title={detail.documentRequirements?.find(r=>r.id===historyPreview.document.requirementId)?.name||'Minh chứng PDF'}/></section>}
     {history&&<dl className={styles.details}>{Object.entries(history.claims).map(([field,value])=><div key={field}><dt>{claimLabels[field as keyof typeof claimLabels]??field}</dt><dd>{history.claimDisplayNames?.[field]??value??'—'}</dd></div>)}</dl>}
     <SupplementHistory client={client} application={detail}/>
     {!student&&<OnlineChecklistHistory client={client} applicationId={detail.id}/>}
     {!!detail.dispositionHistory?.length&&<section><h3>Lịch sử kết luận</h3>{detail.dispositionHistory.map(event=><p key={event.id}><strong>{labels[event.result]??event.result}</strong> · {dateTime(event.at)}{event.reason?' — '+event.reason:''}</p>)}</section>}
    </div>}
   </section>}
   {!context&&student&&tab==='supplement'&&<StudentSupplement client={client} application={detail} onOpen={async id=>{if(detail?.id!==id)await select(id);}} onSubmitted={async id=>{await Promise.all([list(0),select(id)]);}}/>}
  </>}
  {mode==='inbox'&&pagination} </section>;
}
