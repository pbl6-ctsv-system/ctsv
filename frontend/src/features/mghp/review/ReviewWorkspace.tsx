import {ActionFeedback} from '../../../shared/ui/Feedback';
import {useMghpCan} from '../api/MghpPermissions';
import {continuationPath} from '../continuation/model.mjs';
import {RoundFilterBar} from '../filters/RoundFilterBar';
import {loadReviewRoundFilter} from '../filters/model.mjs';
import {useEffect,useRef,useState,type FormEvent} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {Alert} from '../../../shared/ui/Alert';
import {errorMessage} from '../../../shared/api/error-message';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {PdfViewer} from '../../../shared/ui/pdf';
import {hardCopyStatusLabel,hardCopyFilters} from '../presentation.mjs';
import {RoundStagePanel} from '../RoundStagePanel';
import {ReviewComparisons} from './ReviewComparisons';
import {HardCopyAssessment} from './HardCopyAssessment';
import {TrainingSourcePanel} from '../source/TrainingSourcePanel';
import {evaluationContent,resultLabels,reviewDocumentLabel,reviewFormErrors,canStartApplicationReview,canReviseApplicationReview,hardCopyListUrl,applicationReviewHead,applicationReviewDecision} from './model.mjs';
import {prepareHardCopyEvidence} from './hard-copy-model.mjs';
import {applicationTitle,dateTime,displayName} from '../presentation.mjs';
import styles from './ReviewWorkspace.module.css';
type Row=Record<string,any>;
const base='/api/ctsv/mghp';
const labels:Record<string,string>=resultLabels;
function Result({value,change,criterion=false,disabled=false,label='Kết quả'}:{value:string|null;change:(v:string)=>void;criterion?:boolean;disabled?:boolean;label?:string}){
 return <select aria-label={label} disabled={disabled} value={value??''} onChange={e=>change(e.currentTarget.value)}><option value="">Chưa chọn</option>{Object.entries(labels).filter(([key])=>criterion||!['chua_xet','khong_ap_dung'].includes(key)).map(([key,label])=><option value={key} key={key}>{label}</option>)}</select>;
}
function ConfirmedAssessment({value,policy,documents,source,onlineChecklist}:{value:Row;policy:Row|null;documents:Row[];source:Row|null;onlineChecklist?:Row|null}){
 const day=(v:string|null)=>v?v.split('-').reverse().join('/'):'Chưa có căn cứ';
 return <div className={`${styles.card} ${value.applicationId?styles.assessmentSummary:''}`} role="region" aria-label="Kết quả đối chiếu">
  <h3 className={value.result==='khong_dat'?styles.resultRejected:value.result==='dat'?styles.resultApproved:undefined}>{labels[value.result]??'Chưa kết luận'}</h3>
  {value.reason&&<p className={styles.resultReason}><strong>Lý do:</strong> {value.reason}</p>}
  <dl className={styles.details}><div><dt>Chính sách</dt><dd>{displayName(policy?.name)}</dd></div><div><dt>Căn cứ thời gian</dt><dd>{value.timeEvidence??'Chưa xác minh khoảng đủ điều kiện'}</dd></div>
   {value.birthDateUsed&&<div><dt>Ngày sinh đã xác minh</dt><dd>{day(value.birthDateUsed)}</dd></div>}{value.ageReferenceDate&&<div><dt>Ngày tham chiếu tuổi</dt><dd>{day(value.ageReferenceDate)}</dd></div>}
  </dl>
  <details><summary>{value.applicationId?'Giấy tờ đã đối chiếu':'Tiêu chí và minh chứng đã đối chiếu'}</summary>
   {value.criteria.map((c:Row)=><div key={c.criterionId}><strong>{policy?.criteria.find((p:Row)=>p.id===c.criterionId)?.name??'Tiêu chí '+c.criterionId}</strong><p>{labels[c.result]}{c.note?' · '+c.note:''}</p></div>)}
   {value.evidence.map((e:Row,i:number)=><p key={i}>{reviewDocumentLabel(documents.find(d=>d.id===e.documentId)??e,source)} · {labels[e.result]}{e.reason?' · '+e.reason:''}{e.from&&e.to?' · '+day(e.from)+' – '+day(e.to):''}</p>)}
  </details>
  {value.applicationId&&value.result==='dat'&&!value.eligiblePeriods.length&&<p role="status">Đã duyệt bản cứng. Chưa xác định thời gian hưởng; cần bổ sung trước khi chốt chuyển Hội đồng.</p>}
  {value.eligiblePeriods.length>0&&<div><h3>Khoảng đủ điều kiện được xác nhận</h3>{value.eligiblePeriods.map((p:Row,i:number)=><p key={i}>{day(p.from)} – {day(p.to)} · {p.evidence}</p>)}</div>}
  {value.applicationId&&onlineChecklist?.status==='approved'&&<details className={styles.checklistMeta}><summary>Xác nhận điều kiện hồ sơ</summary><p className={styles.hint}>Đã kiểm điều kiện tại V1 · Tài khoản CTSV #{onlineChecklist.actorUserId} · {dateTime(onlineChecklist.recordedAt)}</p></details>}
 </div>;
}
export function ReviewWorkspace({client,view}:{client:AuthClient;view:string}){
 const evaluating=view==='evaluations',staff=view!=='own-benefits';
 const [busy,setBusy]=useState(false),[error,setError]=useState(''),[success,setSuccess]=useState('');
 const inFlight=useRef(false);
 const [declining,setDeclining]=useState(false);
 const [rows,setRows]=useState<Row[]>([]),[semesters,setSemesters]=useState<Row[]>([]),[semester,setSemester]=useState(()=>evaluating?new URLSearchParams(location.search).get('hoc-ky')??'':'');
 const [academicYear,setAcademicYear]=useState('');
 const [stageBusy,setStageBusy]=useState(false);
 const [statusFilter,setStatusFilter]=useState('');
 const [roundFilter,setRoundFilter]=useState(()=>evaluating?new URLSearchParams(location.search).get('dot-xet')??'':''),[rounds,setRounds]=useState<Row[]>([]),[roundsLoading,setRoundsLoading]=useState(false);
 const [record,setRecord]=useState<Row|null>(null),[tag,setTag]=useState(''),[form,setForm]=useState<Row|null>(null),[policy,setPolicy]=useState<Row|null>(null);
 const [benefitDossier,setBenefitDossier]=useState<Row|null>(null),[updates,setUpdates]=useState<Row[]>([]),[processHistory,setProcessHistory]=useState<Row|null>(null),[selectedUpdate,setSelectedUpdate]=useState('');
 const [preview,setPreview]=useState<Row|null>(null);
 const [semesterDetail,setSemesterDetail]=useState<Row|null>(null);
 const [source,setSource]=useState<Row|null>(null),[documents,setDocuments]=useState<Row[]>([]),[evaluations,setEvaluations]=useState<Row[]>([]);
 const [policyChoices,setPolicyChoices]=useState<string[]>([]);
 const [lookup,setLookup]=useState(''),[reason,setReason]=useState(''),[page,setPage]=useState(0),[total,setTotal]=useState(0),[policyCode,setPolicyCode]=useState('');
 const [observation,setObservation]=useState<Row>({nextReviewOn:null,reviewReason:'',cycleVerificationStatus:'unverified',updateMode:null,employmentUnitGroup:null});
 const [newBenefitEvaluation,setNewBenefitEvaluation]=useState(false),[benefitSource,setBenefitSource]=useState<Row|null>(null),[selectedPolicy,setSelectedPolicy]=useState(''),[policyVersions,setPolicyVersions]=useState<Row[]>([]);
 useEffect(()=>{
  setSemesterDetail(null);if(!form?.applicationId||!form.semesterId)return;const abort=new AbortController();
  void client.request('/api/ctsv/nen-tang/hoc-ky/'+form.semesterId,{signal:abort.signal}).then(r=>r.json()).then(value=>{if(!abort.signal.aborted)setSemesterDetail(value);}).catch(e=>{if(!abort.signal.aborted)setError(errorMessage(e));});
  return()=>abort.abort();
 },[client,form?.applicationId,form?.semesterId]);
 async function run(action:()=>Promise<void>){if(inFlight.current)return;inFlight.current=true;setBusy(true);setError('');setSuccess('');try{await action();}catch(e){setError(e instanceof ApiError?({ONLINE_NOT_SEALED:'Đợt chưa chốt hồ sơ online. Hoàn tất tiếp nhận và chốt đợt trước khi đối chiếu bản cứng.',INTAKE_STAGE_CLOSED:'Hồ sơ online đã chốt; chỉ được xem ở bước tiếp nhận.',EVALUATION_SOURCE_CONFLICT:'Hồ sơ cần được duyệt V1 và chưa có kết luận kết thúc mới được đối chiếu bản cứng. Hãy đọc lại hồ sơ.',EVALUATION_IMMUTABLE:'Kết quả đã được xác nhận hoặc hồ sơ đã kết thúc; không thể sửa hay đối chiếu lại.',ONLINE_CHECKLIST_INCOMPLETE:'Chưa có kết quả điều kiện V1 đã duyệt của đúng bản nộp.',ONLINE_CHECKLIST_SOURCE_CONFLICT:'Nguồn xác nhận V1 không khớp bản nộp đang đối chiếu. Hãy đọc lại hồ sơ.',EVALUATION_NOT_READY:'Chưa đủ điều kiện xác nhận. Kiểm tra bản cứng, giấy làm căn cứ và thời gian hưởng.'} as Record<string,string>)[e.code]??errorMessage(e):errorMessage(e));}finally{inFlight.current=false;setBusy(false);}}
 async function get(url:string){const r=await client.request(url);return {data:await r.json(),tag:r.headers.get('ETag')??''};}
 async function load(p=page,term=semester,round=roundFilter,status=statusFilter,year=academicYear){
  const r=await get(evaluating?hardCopyListUrl(p,term,round,status,year):base+'/quyen-huong/can-ra-soat?semesterId='+semester+'&page='+p+(policyCode?'&policyCode='+encodeURIComponent(policyCode):''));
  setRows(r.data.items);setTotal(r.data.totalElements);setPage(p);if(!evaluating)setPolicyChoices(r.data.policyCodes??[]);
 }
 useEffect(()=>{
  if(!staff){void run(async()=>{const r=await get(base+'/toi/quyen-huong?page=0');setRows(r.data.items);setTotal(r.data.totalElements);setPage(0);});return;}let live=true;
  void client.request('/api/ctsv/nen-tang/danh-muc?kind=semesters&size=100').then(r=>r.json()).then(r=>{if(live)setSemesters(r.items);}).catch(e=>{if(live)setError(e instanceof ApiError?({ONLINE_NOT_SEALED:'Đợt chưa chốt hồ sơ online. Hoàn tất tiếp nhận và chốt đợt trước khi đối chiếu bản cứng.',INTAKE_STAGE_CLOSED:'Hồ sơ online đã chốt; chỉ được xem ở bước tiếp nhận.',EVALUATION_SOURCE_CONFLICT:'Hồ sơ cần được duyệt V1 và chưa có kết luận kết thúc mới được đối chiếu bản cứng. Hãy đọc lại hồ sơ.',EVALUATION_IMMUTABLE:'Kết quả đã được xác nhận hoặc hồ sơ đã kết thúc; không thể sửa hay đối chiếu lại.',ONLINE_CHECKLIST_INCOMPLETE:'Chưa có kết quả điều kiện V1 đã duyệt của đúng bản nộp.',ONLINE_CHECKLIST_SOURCE_CONFLICT:'Nguồn xác nhận V1 không khớp bản nộp đang đối chiếu. Hãy đọc lại hồ sơ.',EVALUATION_NOT_READY:'Chưa đủ điều kiện xác nhận. Kiểm tra bản cứng, giấy làm căn cứ và thời gian hưởng.'} as Record<string,string>)[e.code]??errorMessage(e):errorMessage(e));});
  if(evaluating){
   const abort=new AbortController();
   void (async()=>{
    setBusy(true);setError('');
    try{
     const params=new URLSearchParams(location.search),requested=params.get('ho-so'),benefit=params.get('quyen-huong');
     if(requested&&/^[1-9]\d*$/.test(requested))await openApplication({id:requested});
     else if(benefit&&/^[1-9]\d*$/.test(benefit))await openBenefitSource(benefit);
     else {
      let term=params.get('hoc-ky')??'',round=params.get('dot-xet')??'',year='';
      if(!term&&!round){const initial=await loadReviewRoundFilter(client,abort.signal);term=initial.semesterId;round=initial.roundId;year=initial.academicYear;}
      else if(round&&!term){term=(await get(base+'/dot-xet/'+round)).data.semesterId;}
      if(!live)return;setSemester(term);setRoundFilter(round);setAcademicYear(year);await load(0,term,round,'',year);
     }
    }catch(e){if(live)setError(errorMessage(e));}finally{if(live)setBusy(false);}
   })();
   return()=>{live=false;abort.abort();};
  }
  return()=>{live=false;};
 },[client,view]);
 useEffect(()=>{
  if(!evaluating)return;let live=true;setRounds([]);setRoundsLoading(true);
  void (async()=>{
   const items:Row[]=[];
   for(let page=0;;page++){
    const query=new URLSearchParams({page:String(page),size:'100'});if(semester)query.set('semesterId',semester);
    const value=await get(base+'/dot-xet?'+query);if(!live)return;items.push(...value.data.items);
    if(items.length>=value.data.totalElements||value.data.items.length===0)break;
   }
   if(live)setRounds(items);
  })().catch(e=>{if(live)setError(errorMessage(e));}).finally(()=>{if(live)setRoundsLoading(false);});
  return()=>{live=false;};
 },[client,view,semester]);
 async function readEvaluation(id:string){
  const r=await get(base+'/danh-gia/'+id),p=await get(base+'/phien-ban-chinh-sach/'+r.data.policyVersionId);
  if(r.data.applicationId)await openApplication({id:r.data.applicationId},false);else if(r.data.benefitId)await openBenefitSource(r.data.benefitId);
  setRecord(r.data);setTag(r.tag);setForm({...evaluationContent(r.data),trainingSource:r.data.trainingSource});setPolicy(p.data);setLookup(id);setReason('');setDeclining(false);
 }
 async function openApplication(row:Row,enterReview=true){
  if(row.continuationContextId){window.location.assign(continuationPath(row.continuationContextId));return;}
  const [root,context]=await Promise.all([get(base+'/ho-so/'+row.id),get(base+'/ho-so/'+row.id+'/ngu-canh-xet-duyet')]);
  if(root.data.continuationContextId){window.location.assign(continuationPath(root.data.continuationContextId));return;}
  if(!root.data.intakeSealed)throw new Error('Đợt chưa chốt hồ sơ online. Hồ sơ chưa được chuyển sang bước đối chiếu bản cứng.');
  const application={...root.data,comparisons:context.data.comparisons,onlineChecklist:context.data.onlineChecklist,fullName:row.fullName??context.data.comparisons.find((c:Row)=>c.field==='fullName')?.declaredValue,studentCode:row.studentCode??context.data.comparisons.find((c:Row)=>c.field==='studentCode')?.declaredValue};
  setProcessHistory(root.data.studyProcessId?(await get('/api/ctsv/nen-tang/qua-trinh-hoc/'+root.data.studyProcessId+'/lich-su')).data:null);setNewBenefitEvaluation(false);setBenefitDossier(null);setPreview(null);setSource(application);setDocuments(context.data.documents);setEvaluations(context.data.evaluations);setRecord(null);setForm(null);setPolicy(null);
  if(enterReview&&(canReview&&canStartApplicationReview(application)||context.data.evaluations.length))await draft(application,context.data);
 }
 async function openBenefitSource(id:string){
  const [b,c]=await Promise.all([get(base+'/quyen-huong/'+id),get(base+'/quyen-huong/'+id+'/ngu-canh-xet-duyet')]);
  const [versions,history]=await Promise.all([get(base+'/chinh-sach/'+b.data.policyId+'/phien-ban'),b.data.processId?get('/api/ctsv/nen-tang/qua-trinh-hoc/'+b.data.processId+'/lich-su'):Promise.resolve({data:null})]);
  setEvaluations(c.data.evaluations??[]);setBenefitSource(b.data);setBenefitDossier(c.data.application);setDocuments(c.data.documents);setUpdates(c.data.updateSubmissions);setProcessHistory(history.data);setPolicyVersions(versions.data);setNewBenefitEvaluation(true);setSource(null);setForm(null);setRecord(null);setSelectedPolicy('');setSelectedUpdate('');setPreview(null);
 }
 async function draft(application=source,loadedContext?:Row){
  if(!application) return;
  const path=base+'/ho-so/'+application.id;
  const [root,context]=loadedContext?[{data:application},{data:loadedContext}]:await Promise.all([get(path),get(path+'/ngu-canh-xet-duyet')]);
  const fresh={...application,...root.data,onlineChecklist:context.data.onlineChecklist};setSource(fresh);setEvaluations(context.data.evaluations);setDocuments(context.data.documents);
  const version=fresh.submittedVersions[0];
  const declaration=await get(path+'/phien-ban/'+version.id),term=declaration.data.requestedSemesters[0]?.semesterId??'';
  const head=applicationReviewHead(context.data.evaluations,fresh.policyVersionId,term);
  if(head){await readEvaluation(head.id);return;}
  if(!canStartApplicationReview(fresh))throw new Error('Chỉ hồ sơ đã duyệt V1 trong đợt đã chốt online, chưa đóng xét mới được bắt đầu đối chiếu bản cứng.');
  const p=await get(base+'/phien-ban-chinh-sach/'+fresh.policyVersionId);
  setPolicy(p.data);setRecord(null);setTag('');setDeclining(false);setReason('');
  setForm({...evaluationContent(),applicationId:fresh.id,submissionId:version.id,processId:fresh.studyProcessId,semesterId:term,policyVersionId:p.data.id,scopeCode:p.data.scopeCode,trainingSource:declaration.data.trainingSource,
   criteria:[],evidence:[],eligiblePeriods:[]});
 }
 async function persist(content:Row){
  const problems=reviewFormErrors(content);if(problems.length)throw new Error(problems.join(' '));
  const r=await client.request(base+'/danh-gia'+(record?'/'+record.id:''),{method:record?'PUT':'POST',headers:{'Content-Type':'application/json',...(record?{'If-Match':tag}:{})},body:JSON.stringify(evaluationContent(content))});
  const saved=await r.json(),fresh=await get(base+'/danh-gia/'+saved.id);
  setRecord(fresh.data);setTag(fresh.tag);setForm({...evaluationContent(fresh.data),trainingSource:fresh.data.trainingSource});
  return fresh;
 }
 async function save(event:FormEvent){event.preventDefault();await run(async()=>{
  const saved=await persist(form??{});await readEvaluation(saved.data.id);setSuccess('Đã lưu để tiếp tục đối chiếu. Chưa thay đổi kết luận hồ sơ.');
 });}
 async function conclude(result:string,decisionReason=reason){await run(async()=>{
  const reviewed=result==='dat'?prepareHardCopyEvidence(form??{},documents):form??{};
  const content=applicationReviewDecision(reviewed,result,decisionReason),saved=await persist(content);
  await client.request(base+'/danh-gia/'+saved.data.id+'/xac-nhan',{method:'POST',headers:{'Content-Type':'application/json','If-Match':saved.tag},body:JSON.stringify({reason:content.reason})});
  await readEvaluation(saved.data.id);await load(0);
  setSuccess(result==='dat'?'Đã duyệt V2 — bản cứng. Trạng thái hồ sơ đã được cập nhật; chưa phải kết quả công bố.':'Đã từ chối bản cứng. Hồ sơ đã kết thúc, lý do và lịch sử được giữ lại.');
 });}
 async function transition(revision:boolean){await run(async()=>{
  const r=await client.request(base+'/danh-gia/'+record!.id+(revision?'/phien-ban':'/xac-nhan'),{method:'POST',headers:{'Content-Type':'application/json','If-Match':tag},body:JSON.stringify({reason})});
  await readEvaluation((await r.json()).id);setSuccess(revision?'Đã lập lần đối chiếu tiếp theo. Kết quả xác nhận trước được giữ nguyên.':'Đã xác nhận kết quả đối chiếu và cập nhật trạng thái hồ sơ. Chưa cấp quyền hưởng.');
 });}
 function change(key:string,value:unknown){setForm(f=>f?{...f,[key]:value}:f);}
 function changeObservation(key:string,value:unknown){setObservation(row=>({...row,[key]:value}));}
 function changeChild(key:string,index:number,field:string,value:unknown){setForm(f=>f?{...f,[key]:f[key].map((r:Row,i:number)=>i===index?{...r,[field]:value}:r)}:f);}
 async function readBenefit(id:string){const r=await get(base+'/quyen-huong/'+id);setRecord(r.data);setTag(r.tag);setLookup(id);setForm(null);setReason('');}
 async function observe(event:FormEvent){event.preventDefault();await run(async()=>{
  await client.request(base+'/quyen-huong/'+record!.id+'/ghi-nhan-ra-soat',{method:'POST',headers:{'Content-Type':'application/json','If-Match':tag},body:JSON.stringify(observation)});
  await readBenefit(record!.id);if(semester)await load();setSuccess('Đã ghi nhận rà soát. Mức hưởng và các mốc công nhận được giữ nguyên.');
 });}

 const canReview=useMghpCan('mghp.record.review'),canBenefitReview=useMghpCan('mghp.benefit.review');
 const editable=canReview&&!!form&&(!record||record.status==='draft')&&(!form.applicationId||canStartApplicationReview(source));
 const readOnlyApplication=evaluating&&Boolean(form?.applicationId)&&!editable;
 return <section className={`${styles.workspace} ${readOnlyApplication?styles.readOnlyWorkspace:''}`} aria-busy={busy}>
  <header className={styles.header}><div><h1>{evaluating?'Đối chiếu bản cứng hồ sơ MGHP':staff?'Rà soát quyền hưởng MGHP':'Quyền hưởng của tôi'}</h1></div>{evaluating&&!source&&!form&&<button type="button" disabled={busy||stageBusy} onClick={()=>void run(()=>load(0))}>Tải lại danh sách</button>}</header>
  {error&&<Alert>{error}</Alert>}{success&&<ActionFeedback>{success}</ActionFeedback>}{busy&&<p role="status">Đang xử lý…</p>}
  {evaluating?<>
   {!source&&!form&&!newBenefitEvaluation&&<>
    <div data-mghp-stage-toolbar className={styles.toolbar}>
     <RoundFilterBar client={client} value={{academicYear,semesterId:semester,roundId:roundFilter}} disabled={busy||stageBusy||roundsLoading} onChange={v=>{setAcademicYear(v.academicYear);setSemester(v.semesterId);setRoundFilter(v.roundId);void run(()=>load(0,v.semesterId,v.roundId,statusFilter,v.academicYear));}}/>
     <RoundStagePanel client={client} compact disabled={busy||roundsLoading} stage="hard-copy" onBusyChange={setStageBusy} semesterId={semester} round={rounds.find(r=>r.id===roundFilter) as any} revision={rows} applicationLabels={Object.fromEntries(rows.map(row=>[row.id,[row.fullName,row.studentCode].filter(Boolean).join(' · ')]))} onChanged={()=>load(0)} onOpen={id=>openApplication({id})}/>
    </div>
    <div className={styles.statusFilters} aria-label="Lọc trạng thái bản cứng">{hardCopyFilters.map(([value,label])=><button type="button" key={value} aria-pressed={statusFilter===value} disabled={busy||stageBusy} onClick={()=>{setStatusFilter(value);void run(()=>load(0,semester,roundFilter,value));}}>{label}</button>)}</div>
    {!busy&&!rows.length&&<p className={styles.hint}>Chưa có hồ sơ được chuyển sang đối chiếu bản cứng trong bộ lọc này. Đợt phải được chốt hồ sơ online trước.</p>}
   </>}
   {!source&&!form&&<>
    {!newBenefitEvaluation&&<div className={styles.table}><table aria-label="Danh sách đối chiếu bản cứng"><thead><tr><th>MSSV</th><th>Họ tên</th><th>Lớp</th><th>Diện</th><th>Trạng thái bản cứng</th><th>Thao tác</th></tr></thead><tbody>{rows.map(r=><tr key={r.id}><td>{r.studentCode??'Chưa có MSSV'}</td><td>{r.fullName??'Chưa có tên'}</td><td>{r.classCode??'Chưa có thông tin'}</td><td>{r.policyCode??'Chưa có diện'}</td><td>{hardCopyStatusLabel(r)}</td><td><button type="button" disabled={busy} onClick={()=>void run(()=>openApplication(r))}>Xem đối chiếu</button></td></tr>)}</tbody></table></div>}
    {newBenefitEvaluation&&<div className={styles.card}><h2>Đánh giá từ quyền hưởng đã chọn</h2><a href="/mghp/quyen-huong">Chọn quyền hưởng khác</a><h3>Lịch sử đối chiếu</h3>{evaluations.map(e=><button type="button" key={e.id} onClick={()=>void run(()=>readEvaluation(e.id))}>Lần đối chiếu {e.revision} · {labels[e.result]??'Chưa kết luận'}</button>)}
     {benefitSource&&<><p>{benefitSource.code}</p><label>Học kỳ xét<select aria-label="Học kỳ xét" required value={semester} onChange={e=>setSemester(e.currentTarget.value)}><option value="">Chọn học kỳ</option>{semesters.map(s=><option key={s.id} value={s.id}>{s.name??s.code}</option>)}</select></label><label>Phiên bản chính sách đúng kỳ<select aria-label="Phiên bản chính sách đúng kỳ" value={selectedPolicy} onChange={e=>setSelectedPolicy(e.currentTarget.value)}><option value="">Chọn phiên bản đã xác nhận</option>{policyVersions.filter(p=>p.status==='locked').map(p=><option key={p.id} value={p.id}>Bản {p.version} · {p.name}</option>)}</select></label><label>Bản cập nhật minh chứng<select aria-label="Bản cập nhật minh chứng" value={selectedUpdate} onChange={e=>setSelectedUpdate(e.currentTarget.value)}><option value="">Dùng nguồn quyền hưởng hiện có</option>{updates.filter(row=>row.policyVersionId===selectedPolicy).map(row=><option key={row.id} value={row.id}>Bản nộp {row.revision} · {dateTime(row.submittedAt)}</option>)}</select></label><button type="button" className="primary" disabled={busy||!selectedPolicy||!semester} onClick={()=>void run(async()=>{const p=await get(base+'/phien-ban-chinh-sach/'+selectedPolicy);setPolicy(p.data);setRecord(null);setForm({...evaluationContent(),updateSubmissionId:selectedUpdate||null,benefitId:benefitSource.id,processId:benefitSource.processId,semesterId:semester,policyVersionId:p.data.id,scopeCode:p.data.scopeCode,criteria:p.data.criteria.map((c:Row)=>({criterionId:c.id,result:'chua_xet',reasonCode:null,note:null}))});})}>Chuẩn bị đánh giá từ quyền</button></>}
    </div>}
   </>}
   {source&&!form&&<div className={styles.card}><h2>{source.fullName??applicationTitle(source.id,source.code)}</h2><p>{source.studentCode??''} · {source.policyCode??''} · {source.semesterName??'Học kỳ của hồ sơ'}</p><div className={styles.actions}><button type="button" onClick={()=>setSource(null)}>Về danh sách</button><button type="button" className="primary" disabled={busy||(!canReview&&!evaluations.length)||(!canStartApplicationReview(source)&&!evaluations.length)} onClick={()=>void run(draft)}>{evaluations.some(e=>e.status==='draft')?'Tiếp tục đối chiếu':evaluations.length?'Xem kết quả đối chiếu':'Bắt đầu đối chiếu'}</button></div>{evaluations.some(e=>e.status==='draft')&&<p className={styles.hint}>Tiếp tục bản đối chiếu đang làm.</p>}{evaluations.some(e=>e.status!=='draft')&&<details><summary>Lịch sử đối chiếu đã xác nhận</summary>{evaluations.filter(e=>e.status!=='draft').map(e=><button type="button" key={e.id} onClick={()=>void run(()=>readEvaluation(e.id))}>Lần đối chiếu {e.revision} · {labels[e.result]??'Chưa kết luận'}</button>)}</details>}</div>}
   {source&&<><div className={styles.reviewStatus}><p className={styles.hint}>{hardCopyStatusLabel(source)}</p>{!canStartApplicationReview(source)&&<p role="status">{source.hardCopyStatus==='rejected'?'Bản cứng không đáp ứng. Hồ sơ đã kết thúc, không cho đối chiếu lại.':source.onlineStatus!=='approved'?'Hồ sơ chưa được duyệt V1. Hãy hoàn tất bước tiếp nhận và duyệt hồ sơ online trước.':'Nguồn đã đóng xét hoặc đợt đã hoàn tất. Chỉ được xem thông tin và lịch sử.'}</p>}</div>{form?<details className={`${styles.card} ${styles.comparisonDisclosure}`}><summary>Thông tin sinh viên &amp; đối chiếu Đào tạo</summary><ReviewComparisons client={client} rows={source.comparisons??[]}/></details>:<ReviewComparisons client={client} rows={source.comparisons??[]}/>}</>}
   {form&&<><div className={styles.reviewControls}><div className={styles.actions}><button type="button" disabled={busy} onClick={()=>{setForm(null);setRecord(null);setSource(null);}}>Về danh sách</button>{record&&<button type="button" disabled={busy} onClick={()=>void run(()=>readEvaluation(record.id))}>Đọc lại kết quả</button>}</div>
    {record&&<p><span className={styles.badge}>{record.status==='draft'?'Bản nháp':record.status==='confirmed'?'Đã xác nhận':'Đã có bản thay thế'}</span> · {dateTime(record.assessedAt)}</p>}</div>
    {!readOnlyApplication&&(!form.applicationId||!editable)&&form.trainingSource&&<div className={styles.card}><TrainingSourcePanel showSourceDetails={!form.applicationId} source={form.trainingSource} resolution={form.trainingResolution} disabled={busy||!editable} /></div>}
    {form.applicationId&&editable&&source&&policy?<HardCopyAssessment key={source.id+':'+(record?.id??'new')} client={client} form={form} policy={{...policy,policyCode:source.policyCode}} source={source} documents={documents} preview={preview} term={semesterDetail} process={processHistory} busy={busy} error={error} onChange={setForm} onPreview={setPreview} onSave={save} onConclude={conclude}/>:<>
    {readOnlyApplication&&<div className={styles.readOnlyOverview}>
     {form.trainingSource&&form.trainingResolution&&<section className={`${styles.card} ${styles.studySummary}`} aria-label="Thời gian đang học"><h3>Thời gian đang học</h3><TrainingSourcePanel showSourceDetails={false} source={form.trainingSource} resolution={form.trainingResolution}/></section>}
     <ConfirmedAssessment value={form} policy={policy} documents={documents} source={source??benefitDossier} onlineChecklist={record?.onlineChecklist}/>
    </div>}
    <section className={styles.card} aria-label="PDF và nguồn căn cứ"><h3>PDF làm căn cứ đánh giá</h3><div className={styles.actions}>{documents.map(d=><button type="button" key={d.id} aria-pressed={preview?.id===d.id} onClick={()=>setPreview(d)}>{reviewDocumentLabel(d,source??benefitDossier)}</button>)}</div>{preview&&<PdfViewer client={client} fileId={preview.fileId} title={reviewDocumentLabel(preview,source??benefitDossier)}/>}</section>

    {!editable?!readOnlyApplication&&<ConfirmedAssessment value={form} policy={policy} documents={documents} source={source??benefitDossier} onlineChecklist={record?.onlineChecklist}/>:<form onSubmit={save}><fieldset className={styles.card} disabled={busy}><legend>Kết quả đối chiếu</legend><p>{policy&&displayName(policy.name)}</p><div className={styles.grid}>
     <label>Học kỳ xét<select aria-label="Học kỳ xét" value={form.semesterId??''} onChange={e=>change('semesterId',e.currentTarget.value)} required><option value="">Chọn học kỳ</option>{semesters.map(s=><option key={s.id} value={s.id}>{s.name??s.code}</option>)}</select></label>
     {!form.applicationId&&<><label>Kết luận<Result label="Kết luận đối chiếu" value={form.result} change={v=>change('result',v)}/></label>
     <label>Căn cứ kết luận<textarea aria-label="Căn cứ kết luận" value={form.reason??''} onChange={e=>change('reason',e.currentTarget.value||null)}/></label></>}
     <label>Căn cứ mốc nộp và khoảng xét<textarea aria-label="Căn cứ mốc nộp và khoảng xét" value={form.timeEvidence??''} onChange={e=>change('timeEvidence',e.currentTarget.value||null)}/></label>
     {(policy?.minimumAge!=null||policy?.maximumAge!=null||policy?.ageReferenceRule||form.birthDateUsed||form.ageReferenceDate)&&<><label>Ngày sinh đã xác minh<input type="date" value={form.birthDateUsed??''} onChange={e=>change('birthDateUsed',e.currentTarget.value||null)}/></label>
     <label>Ngày tham chiếu tuổi đã xác minh<input type="date" value={form.ageReferenceDate??''} onChange={e=>change('ageReferenceDate',e.currentTarget.value||null)}/></label></>}
    </div><details><summary>Tham chiếu nguồn</summary>{form.processId&&<><label>Lịch sử trạng thái đã xác minh<select aria-label="Lịch sử trạng thái đã xác minh" value={form.statusHistoryId??''} onChange={e=>change('statusHistoryId',e.currentTarget.value||null)}><option value="">Chưa chọn căn cứ trạng thái</option>{processHistory?.statusHistory.filter((h:Row)=>h.semesterId===form.semesterId).map((h:Row)=><option key={h.id} value={h.id}>{h.status} · {h.from} — {h.to??'Còn hiệu lực'}</option>)}</select></label><a href="/du-lieu-nen/xac-minh">Xem và xác minh lịch sử nguồn</a></>}{form.benefitId&&<p>Bản cập nhật đã chọn: {updates.find(row=>row.id===form.updateSubmissionId)?.revision??'Dùng nguồn quyền hưởng hiện có'}</p>}</details>
     <h3>Kết quả từng tiêu chí</h3>{form.criteria.map((c:Row,i:number)=><div key={c.criterionId} className={styles.card}><strong>{policy?.criteria.find((x:Row)=>x.id===c.criterionId)?.name??'Tiêu chí chưa có tên'}</strong><p className={styles.hint}>{policy?.criteria.find((x:Row)=>x.id===c.criterionId)?.assessmentGuidance??policy?.criteria.find((x:Row)=>x.id===c.criterionId)?.applicabilityGuidance}</p><Result criterion label={'Kết quả tiêu chí '+(policy?.criteria.find((x:Row)=>x.id===c.criterionId)?.name??'đang xem')} value={c.result} change={v=>changeChild('criteria',i,'result',v)}/>{(c.result!=='dat'&&c.result!=='chua_xet'||c.note)&&<label>Nhận xét tiêu chí<textarea aria-label="Nhận xét tiêu chí" value={c.note??''} onChange={e=>changeChild('criteria',i,'note',e.currentTarget.value||null)}/></label>}{c.reasonCode&&<small className={styles.technical}>Tham chiếu lý do đã lưu: {c.reasonCode}</small>}</div>)}
    </fieldset>
    <details className={styles.card} open><summary>Giấy tờ làm căn cứ · {form.evidence.length}</summary><p className={styles.hint}>Ghi đúng thời gian từng giấy chứng minh, không kéo dài theo giấy khác.</p><fieldset disabled={busy||!editable}>{form.evidence.map((r:Row,i:number)=><div className={styles.card} key={i}><div className={styles.grid}><label>Giấy đã nộp{documents.length?<select value={r.documentId} onChange={e=>changeChild('evidence',i,'documentId',e.currentTarget.value)}><option value="">Chọn giấy</option>{documents.map(d=><option key={d.id} value={d.id}>{reviewDocumentLabel(d,source)}</option>)}</select>:<span>Chưa có giấy nguồn để chọn. Mở hồ sơ hoặc chọn bản cập nhật hợp lệ trước khi lập đánh giá.</span>}</label><label>Tiêu chí liên quan<select aria-label="Tiêu chí liên quan" value={r.criterionId??''} onChange={e=>changeChild('evidence',i,'criterionId',e.currentTarget.value||null)}><option value="">Căn cứ chung</option>{policy?.criteria.map((c:Row)=><option key={c.id} value={c.id}>{c.name??c.code}</option>)}</select></label><label>Từ ngày<input type="date" value={r.from??''} onChange={e=>changeChild('evidence',i,'from',e.currentTarget.value||null)}/></label><label>Đến ngày<input type="date" value={r.to??''} onChange={e=>changeChild('evidence',i,'to',e.currentTarget.value||null)}/></label><label>Kết quả dùng giấy<select aria-label="Kết quả dùng giấy" value={r.result} onChange={e=>changeChild('evidence',i,'result',e.currentTarget.value)}>{Object.entries(labels).filter(([key])=>key!=='chua_xet').map(([key,label])=><option key={key} value={key}>{label}</option>)}</select></label><label>Lý do dùng giấy{r.result!=='dat'&&' · bắt buộc khi chưa đạt'}<textarea required={r.result!=='dat'} aria-label="Lý do dùng giấy" value={r.reason??''} onChange={e=>changeChild('evidence',i,'reason',e.currentTarget.value||null)}/></label></div><button type="button" onClick={()=>change('evidence',form.evidence.filter((_:Row,n:number)=>n!==i))}>Bỏ căn cứ {i+1}</button></div>)}<button type="button" onClick={()=>change('evidence',[...form.evidence,{documentId:documents[0]?.id??'',criterionId:null,from:null,to:null,result:'can_xac_minh',reason:''}])}>Thêm giấy làm căn cứ</button></fieldset></details>
    <details className={styles.card}><summary>Thời gian đủ điều kiện hưởng · {form.eligiblePeriods.length}</summary><p className={styles.hint}>Chỉ ghi khoảng có căn cứ khi kết luận Đạt. Không lấp thời gian gián đoạn, không cộng tỷ lệ giữa các đối tượng.</p><fieldset disabled={busy||!editable}>{form.eligiblePeriods.map((r:Row,i:number)=><div key={i} className={styles.card}><div className={styles.grid}><label>Từ ngày đủ điều kiện<input type="date" value={r.from??''} onChange={e=>changeChild('eligiblePeriods',i,'from',e.currentTarget.value)}/></label><label>Đến ngày đủ điều kiện<input type="date" value={r.to??''} onChange={e=>changeChild('eligiblePeriods',i,'to',e.currentTarget.value)}/></label></div><label>Căn cứ khoảng ngày<textarea aria-label="Căn cứ khoảng ngày" value={r.evidence} onChange={e=>changeChild('eligiblePeriods',i,'evidence',e.currentTarget.value)}/></label><button type="button" onClick={()=>change('eligiblePeriods',form.eligiblePeriods.filter((_:Row,n:number)=>n!==i))}>Bỏ khoảng {i+1}</button></div>)}<button type="button" onClick={()=>change('eligiblePeriods',[...form.eligiblePeriods,{from:'',to:'',evidence:''}])}>Thêm khoảng đủ điều kiện</button></fieldset></details>
    <section className={styles.card} aria-label="Hoàn tất đối chiếu"><h3>Hoàn tất đối chiếu</h3>{form.applicationId&&<p className={styles.hint}>Duyệt khi đã kiểm đủ tiêu chí, giấy tờ và thời gian hưởng. Từ chối sẽ kết thúc hồ sơ; không tự coi phần cần xác minh là không đạt.</p>}<div className={styles.actions}>{form.applicationId&&<><button type="button" className="primary" disabled={busy||declining} onClick={()=>void conclude('dat')}>Duyệt bản cứng</button><button type="button" className="danger" disabled={busy||declining} onClick={()=>{setReason('');setDeclining(true);}}>Từ chối bản cứng</button></>}<button type="submit" className={styles.secondary} disabled={busy}>Lưu để làm tiếp</button></div>{form.applicationId&&declining&&<div className={styles.card} role="region" aria-label="Từ chối bản cứng"><label>Lý do<textarea aria-label="Lý do" autoFocus maxLength={4000} value={reason} onChange={e=>setReason(e.currentTarget.value)}/></label><p className={styles.hint}>Ghi rõ điều kiện hoặc giấy không đáp ứng. Sau khi xác nhận từ chối, hồ sơ không được đối chiếu lại.</p><div className={styles.actions}><button type="button" className="danger" disabled={busy||!reason.trim()} onClick={()=>void conclude('khong_dat')}>Xác nhận từ chối</button><button type="button" disabled={busy} onClick={()=>{setDeclining(false);setReason('');}}>Hủy từ chối</button></div></div>}</section></form>}
    </>}
    {record&&record.status!=='superseded'&&canReviseApplicationReview(record)&&(!record.applicationId||canStartApplicationReview(source))&&(!record.applicationId||record.status==='confirmed')&&<details className={styles.card}><summary>{record.applicationId?'Bổ sung hoặc điều chỉnh thời gian hưởng':record.status==='draft'?'Hoàn tất đánh giá quyền hưởng':'Xem xét lại kết quả'}</summary><form onSubmit={e=>{e.preventDefault();void transition(record.status==='confirmed');}}><p className={styles.hint}>{record.status==='draft'?'Xác nhận căn cứ đánh giá quyền hưởng.':'Tạo bản nháp tiếp theo, giữ nguyên lịch sử đã xác nhận.'}</p><label>{record.status==='draft'?'Lý do xác nhận quyền hưởng':'Lý do đối chiếu lại'}<textarea aria-label={record.status==='draft'?'Lý do xác nhận quyền hưởng':'Lý do đối chiếu lại'} required value={reason} onChange={e=>setReason(e.currentTarget.value)}/></label><button type="submit" disabled={busy||!reason.trim()}>{record.status==='draft'?'Xác nhận kết quả đánh giá':'Lập lần đối chiếu tiếp theo'}</button></form></details>}
   </>}
  </>:<>
   {!record&&staff&&<><form className={styles.toolbar} onSubmit={e=>{e.preventDefault();void run(()=>load(0));}}><label>Học kỳ rà soát<select aria-label="Học kỳ rà soát" required value={semester} onChange={e=>setSemester(e.currentTarget.value)}><option value="">Chọn học kỳ</option>{semesters.map(s=><option key={s.id} value={s.id}>{s.name??s.code}</option>)}</select></label><label>Đối tượng<select aria-label="Đối tượng" value={policyCode} onChange={e=>setPolicyCode(e.currentTarget.value)}><option value="">Tất cả đối tượng</option>{Array.from(new Set([...policyChoices,...(policyCode?[policyCode]:[])])).map(code=><option key={code}>{code}</option>)}</select></label><button type="submit" disabled={busy}>Xem quyền cần rà soát</button></form><div className={styles.table}><table><thead><tr><th>Sinh viên / Quyền</th><th>Lý do cần rà soát</th><th>Thao tác</th></tr></thead><tbody>{rows.map(r=><tr key={r.id}><td>{r.fullName??r.studentCode}<br/>{r.code}</td><td>{r.reviewReason}</td><td><button type="button" onClick={()=>void run(()=>readBenefit(r.id))}>Xem quyền {r.id}</button></td></tr>)}</tbody></table></div></>}
   {!record&&!staff&&<section className={styles.card}><h2>Quyền hưởng đã ghi nhận của bạn</h2>{!busy&&!rows.length?<p>Chưa có quyền hưởng được ghi nhận. Hồ sơ được đồng ý chưa đồng nghĩa với kết quả đã công bố. <a href="/mghp/ho-so">Xem hồ sơ của tôi</a></p>:<ul>{rows.map(r=><li key={r.id}><strong>{[r.policyCode,r.policyName].filter(Boolean).join(' · ')||'Diện miễn giảm đã ghi nhận'}</strong><p>{r.rate==null?'Chưa có tỷ lệ được xác minh':new Intl.NumberFormat('vi-VN',{style:'percent'}).format(Number(r.rate))} · {r.recognizedFrom??'Chưa có mốc bắt đầu'} — {r.recognizedUntil??'Chưa có mốc kết thúc'}</p><button type="button" disabled={busy} onClick={()=>void run(()=>readBenefit(r.id))}>Xem quyền hưởng</button></li>)}</ul>}{total>20&&<div className={styles.actions}><button disabled={busy||page===0} onClick={()=>void run(async()=>{const r=await get(base+'/toi/quyen-huong?page='+(page-1));setRows(r.data.items);setPage(page-1);})}>Trang trước</button><span>Trang {page+1}</span><button disabled={busy||(page+1)*20>=total} onClick={()=>void run(async()=>{const r=await get(base+'/toi/quyen-huong?page='+(page+1));setRows(r.data.items);setPage(page+1);})}>Trang sau</button></div>}</section>}
   {!record&&staff&&<form className={styles.toolbar} onSubmit={e=>{e.preventDefault();void run(()=>readBenefit(lookup));}}><label>Mã quyền hưởng cần xem<input required value={lookup} onChange={e=>setLookup(e.currentTarget.value)}/></label><button type="submit" disabled={busy}>Đọc quyền hưởng</button></form>}
   {record&&<><div className={styles.header}><h2>{record.code}</h2><button type="button" onClick={()=>setRecord(null)}>Về danh sách</button></div><dl className={styles.details}>{[['Trạng thái',record.status],['Tỷ lệ đã công nhận',record.rate==null?'Chưa xác minh':new Intl.NumberFormat('vi-VN',{style:'percent'}).format(Number(record.rate))],['Công nhận từ',record.recognizedFrom],['Công nhận đến',record.recognizedUntil],['Mốc thu hồi',record.revokedOn],['Rà soát tiếp theo',record.nextReviewOn]].map(([key,value])=><div key={key}><dt>{key}</dt><dd>{value??'Chưa có căn cứ'}</dd></div>)}</dl><details className={styles.card}><summary>Lịch sử quyền hưởng</summary>{record.events.map((e:Row)=><div key={e.id}><strong>Bản {e.revision} · {e.type}</strong><p>{e.effectiveOn??'Chưa có ngày hiệu lực'}{staff&&e.reason?' · '+e.reason:''}</p></div>)}</details>
    {staff&&canBenefitReview&&<><p><a href={'/mghp/danh-gia?quyen-huong='+record.id}>Đánh giá căn cứ của quyền hưởng này</a></p><details className={styles.card}><summary>Ghi nhận rà soát</summary><form onSubmit={observe}><div className={styles.grid}><label>Ngày rà soát tiếp theo<input type="date" value={observation.nextReviewOn??''} onChange={e=>changeObservation('nextReviewOn',e.currentTarget.value||null)}/></label><label>Tình trạng chu kỳ<select aria-label="Tình trạng chu kỳ" value={observation.cycleVerificationStatus} onChange={e=>changeObservation('cycleVerificationStatus',e.currentTarget.value)}><option value="unverified">Cần xác minh</option><option value="verified">Đã có căn cứ</option></select></label><label>Chế độ cập nhật<select aria-label="Chế độ cập nhật" value={observation.updateMode??''} onChange={e=>changeObservation('updateMode',e.currentTarget.value||null)}><option value="">Chưa xác minh</option><option value="mot_lan_cap_nhat_khi_thay_doi">Ban đầu, cập nhật khi thay đổi</option><option value="moi_hoc_ky">Mỗi học kỳ</option><option value="theo_don_vi_cong_tac">Theo đơn vị công tác</option></select></label><label>Nhóm đơn vị đã đối chiếu<select aria-label="Nhóm đơn vị đã đối chiếu" value={observation.employmentUnitGroup??''} onChange={e=>changeObservation('employmentUnitGroup',e.currentTarget.value||null)}><option value="">Chưa có dữ liệu</option><option value="unverified">Cần xác minh</option><option value="dut">DUT</option><option value="udn_member">Đơn vị thành viên ĐHĐN</option><option value="other_verified">Nhóm khác đã xác minh</option></select></label></div><label>Lý do và căn cứ rà soát<textarea aria-label="Lý do và căn cứ rà soát" required value={observation.reviewReason} onChange={e=>changeObservation('reviewReason',e.currentTarget.value)}/></label><button type="submit" disabled={busy}>Lưu quan sát rà soát</button></form></details>
     <section className={styles.card}><h3>Cập nhật minh chứng sau công bố</h3><p>Yêu cầu cập nhật trên hồ sơ gốc.</p><a href={"/mghp/minh-chung?soan=moi"+(record.applicationId?"&ho-so="+record.applicationId:"")}>Mở quản lý minh chứng và yêu cầu bổ sung</a></section></>}
   </>}
  </>}
  {staff&&!record&&!form&&!source&&total>0&&<div className={styles.actions}><button disabled={busy||page===0} onClick={()=>void run(()=>load(page-1))}>Trang trước</button><span>Trang {page+1} · {total} mục</span><button disabled={busy||(page+1)*20>=total} onClick={()=>void run(()=>load(page+1))}>Trang sau</button></div>}
 </section>;
}
