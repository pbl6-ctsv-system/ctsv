import {useListSearch} from '../../hooks/useListSearch';
import {useEffect,useRef,useState} from 'react';
import type {AuthClient} from '../../../../shared/types/api';
import {ApiError} from '../../../../shared/auth/auth-client.mjs';
import {HocBongFeedback as Alert} from '../../components/HocBongFeedback';
import {HocBongModalDialog as ModalDialog} from '../../components/HocBongModalDialog';
import {DataTable,PaginationBar} from '../../../../shared/ui/kit/DataTable';
import {HocBongTabs as EditorialTabs} from '../../components/HocBongTabs';
import {HocBongStatus} from '../../components/HocBongStatus';
import {useDirtyGuard} from '../../../../shared/hooks/useDirtyGuard';
import {HocBongButton as Button} from '../../components/HocBongButton';
import {FormRenderer} from '../../forms/FormRenderer';
import type {FormIssue,FormField} from '../../forms/types';
import {studentList,studentNotice,studentApplication,applicationByNotice,studentWrite,studentLookup,evidenceUpload,evidenceLookup,evidenceDownload} from './api';
import {APPLICATION_STATUS,noticeFields,fileHash,checkFile,answersFor,readPending,storePending,clearPending,readDraft,storeDraft,clearDraft,studentError} from './student-model.mjs';
import type {PublicNotice,ApplicationDetail,ApplicationItem,StudentPage,Draft,StudentPending,Evidence} from './types';
import styles from '../../components/HocBongPageLayout.module.css';
import {SubmittedAnswers} from '../components/SubmittedAnswers';
import {getWorkspace} from '../supplements/api';
import type {Workspace} from '../supplements/types';
import {SupplementPanel} from '../supplements/SupplementPanel';
import {OwnResultsPanel} from '../publication/OwnResultsPanel';
import {StudentReviewPanel} from '../review/ReviewPanel';

const date=(v:string)=>new Date(v).toLocaleString('vi-VN');
export function StudentApplicationsPage({client,canInteract}:{client:AuthClient;canInteract:boolean}){
 const owner=client.accountId()??'';
 const [supplementLocked,setSupplementLocked]=useState(false),[editing,setEditing]=useState(false);
 const heading=useRef<HTMLHeadingElement>(null);
 const [noticeSearch,setNoticeSearch]=useState(''),[noticeQuery,setNoticeQuery]=useState(''),[section,setSection]=useState<'notices'|'applications'|'results'>('notices'),[page,setPage]=useState(0),[reload,setReload]=useState(0),[list,setList]=useState<StudentPage<PublicNotice|ApplicationItem>|null>(null);
 const [initialWorkspace,setInitialWorkspace]=useState<Workspace|null>(null);
 const [notice,setNotice]=useState<PublicNotice|null>(null),[application,setApplication]=useState<ApplicationDetail|null>(null),[draft,setDraft]=useState<Draft|null>(null),[localFiles,setLocalFiles]=useState<Record<string,File[]>>({});
 const [pending,setPending]=useState<StudentPending|null>(null),[busy,setBusy]=useState(false),[loading,setLoading]=useState(false),[reading,setReading]=useState(false),[ended,setEnded]=useState(false),[barrier,setBarrier]=useState(false),[storageError,setStorageError]=useState(false);
 const [error,setError]=useState(''),[success,setSuccess]=useState(''),[issues,setIssues]=useState<FormIssue[]>([]),[confirm,setConfirm]=useState<'submit'|'withdraw'|null>(null),[reason,setReason]=useState('');
 const alive=useRef(true),epoch=useRef(0),stopped=useRef(false),working=useRef(false),storage=useRef<Storage|null>(null),readAbort=useRef<AbortController|null>(null),retryFile=useRef<File|null>(null),downloads=useRef(new Set<AbortController>());
 const fields:FormField[]=notice?.form?noticeFields(notice.form):[];const dirty=!!draft&&(Object.keys(draft.values).length>0||draft.uploaded.length>0)||Object.values(localFiles).some(f=>f.length>0);
 const discard=useDirtyGuard(dirty||busy||!!pending),locked=busy||reading||ended||!!pending||storageError||barrier||supplementLocked;
 const live=(stamp:number)=>alive.current&&!stopped.current&&epoch.current===stamp&&client.accountId()===owner;
 function stop(message:string){stopped.current=true;epoch.current++;readAbort.current?.abort();downloads.current.forEach(c=>c.abort());downloads.current.clear();setEnded(true);setList(null);setNotice(null);setInitialWorkspace(null);setApplication(null);setDraft(null);setLocalFiles({});setConfirm(null);setReading(false);setLoading(false);setError(message);}
 function fail(e:unknown){if(e instanceof ApiError&&[401,403].includes(e.status))stop('Phiên làm việc hoặc quyền Học bổng đã thay đổi. Đăng nhập hoặc tải lại quyền.');else setError(studentError(e));}
 const searchEvents=useListSearch(noticeSearch,noticeQuery,setNoticeQuery,setPage,section!=='notices'||ended||busy||!!pending);
 useEffect(()=>{alive.current=true;stopped.current=false;setEnded(false);const off=client.onSessionEnded?.(()=>stop('Phiên làm việc đã kết thúc. Đăng nhập lại để tiếp tục.'));return()=>{alive.current=false;epoch.current++;readAbort.current?.abort();downloads.current.forEach(c=>c.abort());downloads.current.clear();off?.();};},[client,owner]);
 useEffect(()=>{
  try{storage.current=window.sessionStorage;const p=readPending(storage.current,owner) as StudentPending|null,saved=(p?.draft??readDraft(storage.current,owner)) as Draft|null;setPending(p);setStorageError(false);if(saved){setDraft(saved);void openNotice(saved.noticeId,saved,true,true);}else if(p?.operation==='withdraw'){setSection('applications');}}
  catch{setStorageError(true);setError('Không đọc được thông tin phục hồi. Chưa gửi thao tác mới.');}
 },[owner]);
 useEffect(()=>{
  const controller=new AbortController();setList(null);if(ended||section==='results'){setLoading(false);return;}setLoading(true);const current=()=>!controller.signal.aborted&&alive.current&&!stopped.current&&client.accountId()===owner;
  studentList(client,section,page,controller.signal,noticeQuery).then(v=>{if(current())setList(v);}).catch(e=>{if(current())fail(e);}).finally(()=>{if(current())setLoading(false);});return()=>controller.abort();
 },[client,section,page,reload,ended,owner,noticeQuery]);
 function saveDraft(d:Draft){setDraft(d);try{storeDraft(storage.current!,owner,d);}catch(e){setStorageError(true);setError(studentError(e));}}
 function mayLeave(){return !busy&&!reading&&!pending&&!supplementLocked&&discard();}
 function clearEditor(){epoch.current++;readAbort.current?.abort();setNotice(null);setInitialWorkspace(null);setApplication(null);setDraft(null);setLocalFiles({});setEditing(false);setReading(false);setBarrier(false);setIssues([]);setReason('');setError('');setSuccess('');}
 function switchSection(next:'notices'|'applications'|'results'){if(!mayLeave())return;try{clearDraft(storage.current!,owner);}catch(e){fail(e);return;}clearEditor();setSection(next);setPage(0);}
 async function openNotice(id:string,saved?:Draft|null,force=false,showForm=false){
  if(!force&&!mayLeave())return;const kept=saved===undefined?(draft?.noticeId===id?draft:null):saved,oldNotice=notice?.id===id?notice:null;clearEditor();setEditing(showForm);if(kept)setDraft(kept);const stamp=epoch.current,controller=new AbortController();readAbort.current=controller;setReading(true);
  try{const existing=await applicationByNotice(client,id,controller.signal);if(!live(stamp)||controller.signal.aborted)return;if(existing){setApplication(existing);setNotice(null);setDraft(null);return;}const n=await studentNotice(client,id,controller.signal);if(live(stamp)&&!controller.signal.aborted){setNotice(n);if(kept&&kept.formId!==n.formId){setDraft(kept);setBarrier(true);setError('Thông báo đã đổi biểu mẫu. Xóa bản nhập cũ rồi đọc lại để tiếp tục.');}else setDraft(kept??{noticeId:id,formId:n.formId,values:{},uploaded:[]});}}
  catch(e){if(live(stamp)&&!controller.signal.aborted){if(kept){setDraft(kept);setNotice(oldNotice);setBarrier(true);}fail(e);}}finally{if(live(stamp)&&!controller.signal.aborted)setReading(false);}
 }
 async function openApplication(id:string,force=false){
  if(!force&&!mayLeave())return;const keptReason=application?.id===id?reason:'';clearEditor();setReason(keptReason);const stamp=epoch.current,controller=new AbortController();readAbort.current=controller;setReading(true);
  try{const workspace=await getWorkspace(client,id,false,controller.signal);
   if(live(stamp)&&!controller.signal.aborted){setInitialWorkspace(workspace);setApplication(workspace.application);}}catch(e){if(live(stamp)&&!controller.signal.aborted)fail(e);}finally{if(live(stamp)&&!controller.signal.aborted)setReading(false);}
 }
 async function finish(d:ApplicationDetail,p:StudentPending,stamp:number){
  if(!live(stamp))return;
  try{clearPending(storage.current!,owner);clearDraft(storage.current!,owner);}catch(e){setStorageError(true);setError(studentError(e));return;}
  setPending(null);setDraft(null);setNotice(null);setLocalFiles({});setEditing(false);setSection('applications');setPage(0);setApplication(d);setBarrier(true);setReload(v=>v+1);setSuccess(p.operation==='submit'?'Đã nộp hồ sơ. Nội dung và tệp được giữ nguyên.':'Đã rút hồ sơ. Lịch sử vẫn được lưu.');setError('');
  try{const latest=await studentApplication(client,d.id);if(live(stamp)){setApplication(latest);setBarrier(false);}}catch(e){if(live(stamp)){fail(e);if(!(e instanceof ApiError&&[401,403].includes(e.status)))setError('Đã lưu thao tác nhưng chưa đọc lại được hồ sơ. Bấm Đọc lại để đối chiếu.');}}
 }
 async function send(p:StudentPending){
  if(working.current||stopped.current||!canInteract||p.operation==='upload')return;working.current=true;setBusy(true);setError('');const stamp=epoch.current;
  try{await finish(await studentWrite(client,p),p,stamp);}catch(e){if(live(stamp)){
   if(e instanceof ApiError&&[401,403].includes(e.status))fail(e);
   else if(e instanceof ApiError&&e.status>=400&&e.status<500&&![408,429].includes(e.status)&&e.code!=='KEY_REUSED'){
    try{clearPending(storage.current!,owner);setPending(null);}catch{setStorageError(true);}if([409,412,428].includes(e.status))setBarrier(true);fail(e);
   }else setError('Chưa xác định được kết quả. Đối chiếu hoặc gửi lại đúng thao tác đã lưu.');
  }}finally{working.current=false;if(alive.current)setBusy(false);}
 }
 function start(operation:'submit'|'withdraw'){
  if(locked||!canInteract)return;
  try{
   let p:StudentPending;if(operation==='submit'){
    if(!notice?.accepting||!draft||draft.formId!==notice.formId)return;
    if(Object.values(localFiles).some(v=>v.length))throw new Error('Tải các tệp đã chọn lên trước khi nộp hồ sơ.');
    const checked=answersFor(fields,draft.values,draft.uploaded);setIssues(checked.issues);if(checked.issues.length){setConfirm(null);return;}
    p={owner,key:crypto.randomUUID(),operation,targetId:notice.id,etag:null,body:{formId:draft.formId,answers:checked.answers,files:draft.uploaded.map(l=>({fieldCode:l.fieldCode,fileId:l.file.id,sha256:l.file.sha256}))}};
   }else{if(!application?.canWithdraw||!reason.trim()||reason.length>2000)throw new Error('Nhập lý do rút hồ sơ, tối đa 2.000 ký tự.');p={owner,key:crypto.randomUUID(),operation,targetId:application.id,etag:application.etag,body:{reason:reason.trim()}};}
   storePending(storage.current!,owner,p);setPending(p);setConfirm(null);void send(p);
  }catch(e){setConfirm(null);setError(studentError(e));}
 }
 function uploaded(p:StudentPending,file:Evidence,stamp:number){
  if(!live(stamp)||!p.draft)return;
  if(file.sha256!==p.fileMeta?.sha256||file.size!==String(p.fileMeta.size))throw new Error('Tệp tải lên không khớp dữ liệu đã chọn.');
  const d={...p.draft,uploaded:[...p.draft.uploaded.filter(l=>l.file.id!==file.id),{fieldCode:p.fieldCode!,file}]};
  storeDraft(storage.current!,owner,d);clearPending(storage.current!,owner);setDraft(d);setPending(null);setLocalFiles(current=>{const list=current[p.fieldCode!]??[],index=list.findIndex(f=>f.name===p.fileMeta?.name&&f.size===p.fileMeta?.size);return {...current,[p.fieldCode!]:list.filter((_,i)=>i!==index)};});setSuccess('Đã tải minh chứng. Bấm Nộp hồ sơ sau khi hoàn tất câu trả lời.');setError('');return d;
 }
 function uploadFailure(e:unknown){
  if(e instanceof ApiError&&[400,413,415].includes(e.status)){try{clearPending(storage.current!,owner);setPending(null);}catch{setStorageError(true);}}fail(e);
 }
 async function uploadField(fieldCode:string){
  if(locked||working.current||!draft||!notice?.accepting||!canInteract)return;
  const selected=localFiles[fieldCode]??[];const f=fields.find(f=>f.code===fieldCode);if(!selected.length||!f)return;
  if(selected.length+draft.uploaded.filter(l=>l.fieldCode===fieldCode).length>Number(f.rules.maxFiles??1)){setError('Số tệp vượt giới hạn của trường. Xóa minh chứng cũ nếu muốn thay.');return;}
  working.current=true;setBusy(true);const stamp=epoch.current;let current=draft;
  try{for(const file of selected){checkFile(file);const sha256=await fileHash(file);if(!live(stamp))return;
    const p:StudentPending={owner,key:crypto.randomUUID(),operation:'upload',targetId:notice.id,etag:null,body:{},fieldCode,fileMeta:{name:file.name,size:file.size,sha256},draft:current};
    storePending(storage.current!,owner,p);setPending(p);retryFile.current=file;
    const next=uploaded(p,await evidenceUpload(client,p,file),stamp);if(next)current=next;
   }}catch(e){if(live(stamp))uploadFailure(e);}finally{working.current=false;if(alive.current)setBusy(false);}
 }
 async function reconcile(){
  if(!pending||working.current||stopped.current||reading||!canInteract)return;working.current=true;setBusy(true);const stamp=epoch.current;
  try{if(pending.operation==='upload'){const result=await evidenceLookup(client,pending);if(!live(stamp))return;if(result.file)uploaded(pending,result.file,stamp);else setError('Kho tệp đang đối chiếu. Giữ nguyên mã thao tác, thử đối chiếu lại sau.');}else await finish(await studentLookup(client,pending),pending,stamp);}
  catch(e){if(live(stamp)){if(e instanceof ApiError&&e.status===404)setError('Chưa tìm thấy biên nhận. Có thể gửi lại đúng thao tác đã lưu.');else fail(e);}}finally{working.current=false;if(alive.current)setBusy(false);}
 }
 async function retryUpload(){
  const p=pending,file=retryFile.current;if(!p||p.operation!=='upload'||!file||working.current||reading||!canInteract)return;working.current=true;setBusy(true);const stamp=epoch.current;
  try{checkFile(file);if(file.name!==p.fileMeta?.name||file.size!==p.fileMeta.size||await fileHash(file)!==p.fileMeta.sha256)throw new Error('Chọn lại đúng tệp đã tải (tên, dung lượng và nội dung phải khớp).');if(live(stamp))uploaded(p,await evidenceUpload(client,p,file),stamp);}catch(e){if(live(stamp))uploadFailure(e);}finally{working.current=false;if(alive.current)setBusy(false);}
 }
 function refresh(){if(busy||pending||reading)return;if(application)void openApplication(application.id);else if(notice){if(!discard())return;const id=notice.id,saved=draft;void openNotice(id,saved,true,editing);}else if(draft)void openNotice(draft.noticeId,draft,true,true);setReload(v=>v+1);}
 async function downloadEvidence(file:Evidence){const stamp=epoch.current,controller=new AbortController();downloads.current.add(controller);try{await evidenceDownload(client,file.id,file.fileName,()=>live(stamp),controller.signal);}catch(e){if(live(stamp)&&!controller.signal.aborted)fail(e);}finally{downloads.current.delete(controller);}}
 function resetDraft(){if(!notice||!mayLeave())return;try{clearDraft(storage.current!,owner);void openNotice(notice.id,null,true,true);}catch(e){fail(e);}}
 const [supplementEditing,setSupplementEditing]=useState(false);
 const inDetail=!!notice||!!application||reading||!!draft;
 const notices=(list?.items??[]).filter((v):v is PublicNotice=>'sponsorName' in v);
 const applications=(list?.items??[]).filter((v):v is ApplicationItem=>'status' in v);
 function back(){
  if(editing&&notice){if(busy||reading||pending||supplementLocked)return;setEditing(false);return;}
  if(!mayLeave())return;try{clearDraft(storage.current!,owner);}catch(e){fail(e);return;}clearEditor();
 }
 useEffect(()=>{heading.current?.focus({preventScroll:true});heading.current?.closest('[data-hb-viewport]')?.scrollTo({top:0});},[editing,notice?.id,application?.id]);
 return <section className={styles.page} data-hbtt-page>
  <header className={styles.pageHeader} data-hb-page-header><div><h1 ref={heading} tabIndex={-1}>{editing?'Đăng ký học bổng':inDetail?application?'Hồ sơ đã nộp':'Chi tiết học bổng':'Học bổng Tài trợ'}</h1>{inDetail&&<p className={styles.muted}>{application?.title??notice?.title??'Thông báo học bổng'}</p>}{!inDetail&&<p className={styles.muted}>Tìm hiểu học bổng và theo dõi hồ sơ đăng ký của bạn.</p>}</div><div className={styles.actions}>{inDetail&&<Button icon="back" variant="secondary" disabled={busy||reading||!!pending||supplementLocked} onClick={back}>{editing?'Quay lại thông báo':'Quay lại danh sách'}</Button>}<Button icon="reload" variant="secondary" disabled={supplementLocked||busy||!!pending||ended} onClick={refresh}>Đọc lại</Button></div></header>
  {error&&<Alert>{error}</Alert>}{success&&!ended&&<p className={styles.success} role="status">{success}</p>}
  {pending&&!ended&&<div className={styles.pending}><strong>Có thao tác cần đối chiếu</strong><p>Giữ nguyên mã thao tác cho tới khi biết kết quả.</p><div className={styles.actions}><Button disabled={busy||reading||!canInteract} onClick={()=>void reconcile()}>Đối chiếu kết quả</Button>{pending.operation!=='upload'?<Button variant="secondary" disabled={busy||reading||!canInteract} onClick={()=>void send(pending)}>Gửi lại đúng thao tác</Button>:<><label>Chọn lại tệp đã tải<input type="file" accept="application/pdf" disabled={busy||reading} onChange={e=>{retryFile.current=e.target.files?.[0]??null;}}/></label><Button variant="secondary" disabled={busy||reading||!canInteract} onClick={()=>void retryUpload()}>Gửi lại đúng tệp</Button></>}</div></div>}
  {!ended&&!inDetail&&<><EditorialTabs baseId="hbtt-student" ariaLabel="Hồ sơ và thông báo Tài trợ" tabs={[{id:'notices',label:'Thông báo học bổng',disabled:busy||!!pending},{id:'applications',label:'Hồ sơ Tài trợ của tôi',disabled:busy||!!pending},{id:'results',label:'Kết quả đã công bố',disabled:busy||!!pending}]} activeTab={section} onSelect={switchSection}/><section id={'hbtt-student-panel-'+section} role="tabpanel" aria-labelledby={'hbtt-student-tab-'+section} className={styles.listPage}>
   {section==='notices'&&<form className={styles.searchTools} data-hb-filter-toolbar role="search" aria-label="Tìm thông báo học bổng" onSubmit={e=>{e.preventDefault();if(busy||!!pending||ended)return;setPage(0);setNoticeQuery(noticeSearch.trim());}}><label>Tên học bổng<input type="search" maxLength={200} value={noticeSearch} {...searchEvents} onKeyDown={e=>{if(e.key==='Enter'&&e.nativeEvent.isComposing)e.preventDefault();}} disabled={busy||!!pending} onChange={e=>setNoticeSearch(e.target.value)}/></label><Button type="submit" disabled={busy||!!pending}>Tìm học bổng</Button><Button variant="secondary" tone="danger" icon="filterClear" disabled={busy||!!pending||!noticeSearch&&!noticeQuery} onClick={()=>{setNoticeSearch('');setNoticeQuery('');setPage(0);}}>Xóa bộ lọc</Button></form>}
   {section==='results'?<OwnResultsPanel key={owner+':'+reload} client={client}/>:<>
   {loading&&<p role="status">Đang đọc danh sách…</p>}{list&&!list.items.length&&<div className={styles.emptyState}><h2>{section==='notices'?(noticeQuery?'Không tìm thấy học bổng phù hợp':'Chưa có thông báo học bổng'):'Bạn chưa nộp hồ sơ Tài trợ'}</h2><p>{section==='notices'?(noticeQuery?'Thử từ khóa khác hoặc xóa bộ lọc.':'Các thông báo được đăng sẽ hiển thị tại đây.'):'Mở mục Thông báo học bổng để tìm học bổng phù hợp.'}</p></div>}
   {section==='notices'?<div className={styles.noticeGrid}>{notices.map(row=><article key={row.id} className={styles.noticeCard}><div className={styles.cardTop}><span className={styles.eyebrow}>{row.sponsorName}</span><HocBongStatus tone={row.accepting?'success':'neutral'}>{row.accepting?'Đang nhận hồ sơ':'Chưa mở hoặc đã hết hạn'}</HocBongStatus></div><h2>{row.title}</h2><p className={styles.awardAmount}>{new Intl.NumberFormat('vi-VN').format(BigInt(row.awardAmount))}<span> VND / sinh viên</span></p><dl className={styles.cardFacts}><div><dt>Năm học</dt><dd>{row.academicYear}</dd></div><div><dt>Hạn nộp</dt><dd>{new Date(row.closesAt).toLocaleDateString('vi-VN')}</dd></div></dl><footer><Button icon="fileText" variant="secondary" aria-label={'Xem thông báo '+row.title} disabled={busy||reading||!!pending} onClick={()=>void openNotice(row.id)}>Xem chi tiết</Button></footer></article>)}</div>:!!applications.length&&<DataTable ariaLabel="Hồ sơ Tài trợ của tôi"><thead><tr><th>Học bổng</th><th>Trạng thái</th><th>Nộp lúc</th><th>Thao tác</th></tr></thead><tbody>{applications.map(row=><tr key={row.id}><td data-label="Học bổng"><strong>{row.title}</strong></td><td data-label="Trạng thái"><HocBongStatus tone={row.status==='DA_RUT'?'neutral':'info'}>{APPLICATION_STATUS[row.status]}</HocBongStatus></td><td data-label="Nộp lúc">{date(row.submittedAt)}</td><td data-label="Thao tác"><Button icon="fileText" variant="secondary" aria-label={'Xem hồ sơ '+row.title} disabled={busy||reading||!!pending} onClick={()=>void openApplication(row.id)}>Xem hồ sơ</Button></td></tr>)}</tbody></DataTable>}
   {list&&<PaginationBar page={{number:page,size:list.size,totalElements:list.totalElements,totalPages:Math.ceil(list.totalElements/list.size)}} disabled={loading||busy||!!pending} onPageChange={setPage}/>}</>}</section></>}
  {!ended&&inDetail&&<div className={styles.detailPage}>{reading&&<p role="status">Đang đọc dữ liệu…</p>}{barrier&&<p className={styles.status}>Cần đọc lại dữ liệu trước khi tiếp tục thao tác.</p>}
   {notice&&!editing&&<><header className={styles.noticeHeadline}><div><HocBongStatus tone={notice.accepting?'success':'neutral'}>{notice.accepting?'Đang nhận hồ sơ':'Chưa mở hoặc đã hết hạn'}</HocBongStatus><h2>{notice.title}</h2><p className={styles.muted}>{notice.sponsorName} · {notice.academicYear}</p></div><Button icon="edit" disabled={locked||!canInteract||!notice.accepting} onClick={()=>setEditing(true)}>Đăng ký học bổng</Button></header><dl className={styles.summaryFacts}><div><dt>Giá trị mỗi suất</dt><dd>{new Intl.NumberFormat('vi-VN').format(BigInt(notice.awardAmount))} VND</dd></div><div><dt>Mở nhận</dt><dd>{date(notice.opensAt)}</dd></div><div><dt>Hạn nộp</dt><dd>{date(notice.closesAt)}</dd></div></dl><section className={styles.readSection}><h3>Nội dung thông báo</h3><div className={styles.prose}>{notice.content}</div></section><section className={styles.readSection}><h3>Điều kiện nhận học bổng</h3><div className={styles.prose}>{notice.conditions}</div></section></>}
   {notice&&editing&&<form className={styles.applicationForm} onSubmit={e=>{e.preventDefault();if(!locked&&canInteract&&notice.accepting)setConfirm('submit');}}><div className={styles.formIntro}><h2>{notice.title}</h2><p className={styles.muted}>Các mục có dấu * là bắt buộc. Chọn và tải minh chứng tại từng mục trước khi nộp.</p></div>{!notice.accepting&&<p className={styles.status}>Thông báo hiện không nhận hồ sơ. Bạn vẫn có thể xem thông tin.</p>}
    <FormRenderer fields={fields} values={draft?.values??{}} files={localFiles} issues={issues} disabled={locked||!canInteract||!notice.accepting} onChange={(code,value)=>{if(draft)saveDraft({...draft,values:{...draft.values,[code]:value}});}} onFiles={(code,files)=>setLocalFiles(v=>({...v,[code]:files}))} fileActions={f=><div className={styles.fileActions}>{draft?.uploaded.filter(l=>l.fieldCode===f.code).map(l=><div className={styles.uploadedFile} key={l.file.id}><span>{l.file.fileName}</span><Button icon="close" variant="secondary" disabled={locked} aria-label={'Bỏ minh chứng '+l.file.fileName} onClick={()=>{if(draft)saveDraft({...draft,uploaded:draft.uploaded.filter(x=>x.file.id!==l.file.id)});}}>Bỏ minh chứng</Button></div>)}<Button icon="send" variant="secondary" disabled={locked||!canInteract||!notice.accepting||!localFiles[f.code]?.length} onClick={()=>void uploadField(f.code)}>Tải tệp cho {f.label}</Button></div>}/>
    <footer className={styles.formFooter}><Button type="submit" icon="send" busy={busy} disabled={locked||!canInteract||!notice.accepting}>Nộp hồ sơ</Button><Button variant="secondary" disabled={supplementLocked||busy||!!pending} onClick={resetDraft}>Xóa bản nhập</Button></footer></form>}
   {application&&<><header className={styles.noticeHeadline}><div><h2>{application.title}</h2><p className={styles.muted}>Nộp lúc {date(application.submittedAt)}</p></div><HocBongStatus tone={application.status==='DA_RUT'?'neutral':'info'}>{APPLICATION_STATUS[application.status]}</HocBongStatus></header><dl className={styles.summaryFacts}><div><dt>Sinh viên</dt><dd>{application.profile.mssv} · {application.profile.fullName??'—'}</dd></div><div><dt>Lớp</dt><dd>{application.profile.className??'—'}</dd></div><div><dt>Khoa</dt><dd>{application.profile.facultyName??'—'}</dd></div></dl>{application.reason&&<p>Lý do rút: {application.reason}</p>}{application.withdrawnAt&&<p>Rút lúc {date(application.withdrawnAt)}</p>}{!supplementEditing&&<><section className={styles.readSection}><h3>Thông tin đã nộp · Phiên {application.form.version}</h3><SubmittedAnswers client={client} fields={noticeFields(application.form)} values={application.answers} files={application.files} disabled={busy} onDownload={file=>void downloadEvidence(file)} downloadLabel="Tải PDF minh chứng"/></section>{application.status==='DA_NOP'&&!application.canWithdraw&&<p className={styles.status}>Chuyên viên đã khóa danh sách trước Hội đồng. Hồ sơ không còn được rút.</p>}{application.canWithdraw&&<div><Button variant="secondary" tone="danger" disabled={locked||!canInteract} onClick={()=>setConfirm('withdraw')}>Rút hồ sơ</Button></div>}</>}<StudentReviewPanel client={client} id={application.id} etag={application.etag} onAccessLost={stop}/><SupplementPanel key={application.id} initialWorkspace={initialWorkspace} client={client} id={application.id} etag={application.etag} canInteract={canInteract} externalBlocked={busy||reading||!!pending||barrier||storageError} onUpdated={setApplication} onLockedChange={setSupplementLocked} onEditingChange={setSupplementEditing} onAccessLost={stop}/></>}
  </div>}
  {confirm&&!ended&&<ModalDialog title={confirm==='submit'?'Nộp hồ sơ Tài trợ':'Rút hồ sơ Tài trợ'} onClose={()=>setConfirm(null)} footer={<><Button variant="secondary" onClick={()=>setConfirm(null)}>Đóng</Button><Button onClick={()=>start(confirm)}>{confirm==='submit'?'Xác nhận nộp':'Xác nhận rút'}</Button></>}>{confirm==='submit'?<p>Hệ thống sẽ lưu nguyên câu trả lời và minh chứng theo phiên biểu mẫu này. Mỗi thông báo chỉ có một hồ sơ ban đầu.</p>:<label>Lý do rút<textarea rows={4} maxLength={2000} value={reason} onChange={e=>setReason(e.target.value)}/><small>Hồ sơ đã rút giữ lịch sử và không nộp lại trong thông báo này.</small></label>}</ModalDialog>}
 </section>;
}
