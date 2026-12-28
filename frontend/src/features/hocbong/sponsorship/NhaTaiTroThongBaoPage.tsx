import {useListSearch} from '../hooks/useListSearch';
import {HocBongSuggestions} from '../components/HocBongSuggestions';
import {useContext,useEffect,useId,useRef,useState} from 'react';
import type {FeaturePageProps} from '../../../shared/types/module';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {HocBongFeedback as Alert} from '../components/HocBongFeedback';
import {HocBongModalDialog as ModalDialog} from '../components/HocBongModalDialog';
import {DataTable,PaginationBar} from '../../../shared/ui/kit/DataTable';
import {HocBongTabs as EditorialTabs} from '../components/HocBongTabs';
import {HocBongStatus} from '../components/HocBongStatus';
import {useDirtyGuard} from '../../../shared/hooks/useDirtyGuard';
import {HocBongButton as Button} from '../components/HocBongButton';
import {HocBongPermissions} from '../access/HocBongPermissions';
import {FormRenderer} from '../forms/FormRenderer';
import {listForms,readForm} from '../forms/api';
import type {FormField,FormItem} from '../forms/types';
import {listNotices,readNotice,writeNotice,lookupNotice} from './api';
import {NOTICE_STATUS,noticeBody,toLocalInput,noticeError,loadNoticePending,saveNoticePending,clearNoticePending} from './notice-model.mjs';
import type {Sponsor,NoticeItem,NoticeDetail,NoticeEditor,SponsorEditor,Resource,Operation,NoticePending,Receipt,Page} from './types';
import styles from '../components/HocBongPageLayout.module.css';
import workspace from './NoticeEditor.module.css';

const copyNotice=(d:NoticeDetail):NoticeEditor=>({title:d.title,content:d.content,conditions:d.conditions,sponsorId:d.sponsorId,academicYear:d.academicYear,awardAmount:d.awardAmount,annualThreshold:d.annualThreshold,formId:d.formId,opensAt:toLocalInput(d.opensAt),closesAt:toLocalInput(d.closesAt)});
const copySponsor=(d:Sponsor):SponsorEditor=>({name:d.name,contact:d.contact,active:d.active});
const money=(v:string)=>new Intl.NumberFormat('vi-VN').format(BigInt(v))+' VND';
const date=(v:string)=>new Date(v).toLocaleString('vi-VN');
type Preview={editor:NoticeEditor;sponsor:string;formName:string;fields:FormField[]};

export function NhaTaiTroThongBaoPage({client}:FeaturePageProps){
 const quickId=useId();
 const permissions=useContext(HocBongPermissions),owner=client.accountId()??'';
 const manage=permissions.includes('hocbong.taitro.notice.manage'),publish=permissions.includes('hocbong.taitro.notice.publish');
 const [dialogOpen,setDialogOpen]=useState(false),[target,setTarget]=useState<string|null>(null);
 const listKey=useRef(''),feedbackRef=useRef<HTMLDivElement>(null);
 const [resource,setResource]=useState<Resource>('notice'),[page,setPage]=useState(0),[status,setStatus]=useState(''),[query,setQuery]=useState(''),[reload,setReload]=useState(0);
 const [list,setList]=useState<Page<Sponsor|NoticeItem>|null>(null),[loading,setLoading]=useState(false),[reading,setReading]=useState(false);
 const [sponsor,setSponsor]=useState<Sponsor|null>(null),[notice,setNotice]=useState<NoticeDetail|null>(null),[sponsorEdit,setSponsorEdit]=useState<SponsorEditor|null>(null),[noticeEdit,setNoticeEdit]=useState<NoticeEditor|null>(null);
 const [error,setError]=useState(''),[success,setSuccess]=useState(''),[busy,setBusy]=useState(false),[ended,setEnded]=useState(false),[needRefresh,setNeedRefresh]=useState(false);
 const [pending,setPending]=useState<NoticePending|null>(null),[storageError,setStorageError]=useState(false),[confirmation,setConfirmation]=useState<Operation|null>(null);
 const [sponsors,setSponsors]=useState<Sponsor[]>([]),[forms,setForms]=useState<FormItem[]>([]),[sponsorPage,setSponsorPage]=useState(-1),[formPage,setFormPage]=useState(-1),[moreSponsors,setMoreSponsors]=useState(false),[moreForms,setMoreForms]=useState(false),[optionsBusy,setOptionsBusy]=useState(false);
 const [yearEdited,setYearEdited]=useState(false);
 const [preview,setPreview]=useState<Preview|null>(null);
 const [optionsFailed,setOptionsFailed]=useState(false);
 const [optionsReload,setOptionsReload]=useState(0),[searchQuery,setSearchQuery]=useState('');
 const searchEvents=useListSearch(query,searchQuery,setSearchQuery,setPage,resource!=='notice');
 const alive=useRef(true),epoch=useRef(0),stopped=useRef(false),working=useRef(false),storage=useRef<Storage|null>(null),detailAbort=useRef<AbortController|null>(null),optionAbort=useRef<AbortController|null>(null);
 useEffect(()=>{if(dialogOpen&&(error||storageError)){feedbackRef.current?.focus({preventScroll:true});feedbackRef.current?.scrollIntoView({block:'start'});}},[dialogOpen,error,storageError]);
 const selected=resource==='sponsor'?sponsor:notice;
 const dirty=resource==='sponsor'?!!sponsorEdit&&(!sponsor||JSON.stringify(sponsorEdit)!==JSON.stringify(copySponsor(sponsor))):!!noticeEdit&&(!notice||JSON.stringify(noticeEdit)!==JSON.stringify(copyNotice(notice)));
 const discard=useDirtyGuard(dirty||!!pending||busy);
 const locked=busy||reading||!!pending||storageError||ended||needRefresh;
 const live=(stamp:number)=>alive.current&&!stopped.current&&epoch.current===stamp&&client.accountId()===owner;
 function stop(message:string){stopped.current=true;epoch.current++;detailAbort.current?.abort();optionAbort.current?.abort();setEnded(true);setDialogOpen(false);setList(null);setSponsor(null);setNotice(null);setSponsorEdit(null);setNoticeEdit(null);setSponsors([]);setForms([]);setPreview(null);setConfirmation(null);setLoading(false);setReading(false);setOptionsBusy(false);setError(message);}
 function fail(e:unknown){if(e instanceof ApiError&&[401,403].includes(e.status))stop('Phiên làm việc hoặc quyền Học bổng đã thay đổi. Tải lại quyền trước khi tiếp tục.');else setError(noticeError(e));}
 useEffect(()=>{alive.current=true;stopped.current=false;setEnded(false);const off=client.onSessionEnded?.(()=>stop('Phiên làm việc đã kết thúc. Đăng nhập lại để tiếp tục.'));return()=>{alive.current=false;epoch.current++;detailAbort.current?.abort();optionAbort.current?.abort();off?.();};},[client,owner]);
 function restore(){try{storage.current=window.sessionStorage;const p=loadNoticePending(storage.current,owner) as NoticePending|null;setPending(p);setStorageError(false);if(p){setResource(p.resource);setDialogOpen(true);setTarget(p.targetId);}}catch{setStorageError(true);setError('Không đọc được thông tin phục hồi trong phiên. Chưa gửi thao tác mới.');}}
 useEffect(()=>{epoch.current++;detailAbort.current?.abort();optionAbort.current?.abort();setSponsor(null);setNotice(null);setSponsorEdit(null);setNoticeEdit(null);setPreview(null);setConfirmation(null);setDialogOpen(false);setTarget(null);setReading(false);setNeedRefresh(false);setError('');setSuccess('');restore();},[owner,manage,publish]);
 useEffect(()=>{
  const controller=new AbortController();const key=JSON.stringify([owner,resource,page,status,searchQuery]);if(listKey.current!==key){setList(null);listKey.current=key;}if(ended||!manage)return;setLoading(true);
  const current=()=>!controller.signal.aborted&&alive.current&&!stopped.current&&client.accountId()===owner;
  listNotices(client,resource,page,status,searchQuery,controller.signal).then(v=>{if(current())setList(v);}).catch(e=>{if(current())fail(e);}).finally(()=>{if(current())setLoading(false);});return()=>controller.abort();
 },[client,resource,page,status,searchQuery,reload,ended,manage,owner]);
 const hasNoticeEditor=!!noticeEdit;
 useEffect(()=>{
  const controller=new AbortController();optionAbort.current=controller;setSponsors([]);setForms([]);setSponsorPage(-1);setFormPage(-1);setMoreSponsors(false);setMoreForms(false);setOptionsBusy(false);setOptionsFailed(false);
  if(!hasNoticeEditor||ended||!manage||resource!=='notice')return;
  setOptionsBusy(true);const current=()=>!controller.signal.aborted&&alive.current&&!stopped.current&&client.accountId()===owner;
  Promise.all([listNotices(client,'sponsor',0,'','',controller.signal),listForms(client,'TAI_TRO_HO_SO',0,controller.signal)]).then(([ss,fs])=>{
   if(current()){setSponsors(ss.items);setSponsorPage(0);setMoreSponsors(ss.totalElements>ss.items.length);setForms(fs.items.filter(f=>f.status==='PHAT_HANH'));setFormPage(0);setMoreForms(fs.totalElements>fs.items.length);}
  }).catch(e=>{if(current()){setOptionsFailed(true);fail(e);}}).finally(()=>{if(current())setOptionsBusy(false);});
  return()=>controller.abort();
 },[client,resource,hasNoticeEditor,ended,manage,owner,optionsReload]);
 function clear(){epoch.current++;detailAbort.current?.abort();setDialogOpen(false);setTarget(null);setConfirmation(null);setSponsor(null);setNotice(null);setSponsorEdit(null);setNoticeEdit(null);setPreview(null);setReading(false);setNeedRefresh(false);setError('');setSuccess('');}
 function mayLeave(){return !busy&&!pending&&discard();}
 function changeResource(r:Resource){if(!mayLeave())return;clear();setResource(r);setPage(0);setStatus('');setQuery('');setSearchQuery('');}
 async function select(id:string){
  if(!mayLeave())return;clear();setDialogOpen(true);setTarget(id);setReading(true);const stamp=epoch.current,controller=new AbortController();detailAbort.current=controller;
  try{const d=await readNotice(client,resource,id,controller.signal);if(live(stamp)&&!controller.signal.aborted){if(resource==='sponsor'){setSponsor(d);setSponsorEdit(copySponsor(d));}else{setNotice(d);setNoticeEdit(copyNotice(d));}}}catch(e){if(live(stamp)&&!controller.signal.aborted)fail(e);}finally{if(live(stamp)&&!controller.signal.aborted)setReading(false);}
 }
 function create(){if(!mayLeave())return;setYearEdited(false);clear();setDialogOpen(true);if(resource==='sponsor')setSponsorEdit({name:'',contact:'',active:true});else{const now=new Date(),year=now.getFullYear();setNoticeEdit({title:'',content:'',conditions:'',sponsorId:'',academicYear:`${year}-${year+1}`,awardAmount:'',annualThreshold:'5000000',formId:'',opensAt:toLocalInput(now.toISOString()),closesAt:toLocalInput(new Date(+now+7*86400000).toISOString())});}}
 async function more(kind:'sponsor'|'form'){
  if(locked||optionsBusy)return;setOptionsBusy(true);const signal=optionAbort.current?.signal;const current=()=>alive.current&&!stopped.current&&!signal?.aborted&&client.accountId()===owner;
  try{if(kind==='sponsor'){const p=sponsorPage+1,v=await listNotices(client,'sponsor',p,'','',signal);if(current()){setSponsors(old=>[...old,...v.items.filter((x:Sponsor)=>!old.some(o=>o.id===x.id))]);setSponsorPage(p);setMoreSponsors((p+1)*v.size<v.totalElements);}}
   else{const p=formPage+1,v=await listForms(client,'TAI_TRO_HO_SO',p,signal);if(current()){setForms(old=>[...old,...v.items.filter(x=>x.status==='PHAT_HANH'&&!old.some(o=>o.id===x.id))]);setFormPage(p);setMoreForms((p+1)*v.size<v.totalElements);}}}catch(e){if(current()&&!signal?.aborted)fail(e);}finally{if(current())setOptionsBusy(false);}
 }
 async function finish(receipt:Receipt,p:NoticePending,stamp:number){
  if(!live(stamp))return;
  try{clearNoticePending(storage.current!,owner);}catch(e){setStorageError(true);setError(noticeError(e));return;}
  setPending(null);setDialogOpen(true);setNeedRefresh(true);setReload(v=>v+1);setSuccess(p.operation==='publish'?'Đã đăng thông báo.':p.operation==='hide'?'Đã ẩn thông báo.':'Đã lưu dữ liệu.');setError('');
  const saved=receipt.sponsor??receipt.notice!;
  if(receipt.sponsor){setSponsor(receipt.sponsor);setSponsorEdit(copySponsor(receipt.sponsor));}else if(receipt.notice){setNotice(receipt.notice);setNoticeEdit(copyNotice(receipt.notice));}
  try{const latest=await readNotice(client,p.resource,saved.id);if(live(stamp)){if(p.resource==='sponsor'){setSponsor(null);setSponsorEdit(null);setDialogOpen(false);}else{setNotice(latest);setNoticeEdit(copyNotice(latest));}setNeedRefresh(false);}}
  catch(e){if(live(stamp)){fail(e);if(!(e instanceof ApiError&&[401,403].includes(e.status)))setError('Đã lưu nhưng chưa đọc được dữ liệu hiện tại. Bấm Đọc lại trước khi sửa tiếp.');}}
 }
 async function send(p:NoticePending){
  if(working.current||stopped.current||!manage)return;working.current=true;setBusy(true);setError('');const stamp=epoch.current;
  try{await finish(await writeNotice(client,p),p,stamp);}catch(e){if(live(stamp)){
   if(e instanceof ApiError&&[401,403].includes(e.status))fail(e);
   else if(e instanceof ApiError&&e.status>=400&&e.status<500&&![408,429].includes(e.status)){
    try{clearNoticePending(storage.current!,owner);setPending(null);}catch{setStorageError(true);}if([409,412,428].includes(e.status))setNeedRefresh(true);fail(e);
   }else setError('Chưa xác định được kết quả. Đối chiếu hoặc gửi lại đúng thao tác đã lưu.');
  }}finally{working.current=false;if(alive.current)setBusy(false);}
 }
 function start(operation:Operation){
  if(locked||!owner||!manage)return;
  try{
   if(['publish','hide'].includes(operation)&&(!publish||dirty))return;
   let body:Record<string,unknown>={};if(['create','update'].includes(operation)){
    if(resource==='sponsor'){if(!sponsorEdit?.name.trim()||sponsorEdit.name.length>200||sponsorEdit.contact.length>2000)throw new Error('Nhập tên nhà tài trợ (tối đa 200 ký tự) và liên hệ (tối đa 2.000 ký tự).');body={...sponsorEdit,name:sponsorEdit.name.trim(),contact:sponsorEdit.contact.trim()};}
    else{if(!noticeEdit||notice?.usedAt)return;body=noticeBody(noticeEdit);}
   }
   const p:NoticePending={owner,key:crypto.randomUUID(),resource,operation,targetId:operation==='create'?null:selected!.id,etag:operation==='create'?null:selected!.etag,body};
   saveNoticePending(storage.current!,owner,p);setPending(p);setConfirmation(null);void send(p);
  }catch(e){setError(noticeError(e));}
 }
 async function reconcile(){
  if(!pending||working.current||stopped.current)return;working.current=true;setBusy(true);const stamp=epoch.current;
  try{await finish(await lookupNotice(client,pending),pending,stamp);}catch(e){if(live(stamp)){if(e instanceof ApiError&&e.status===404)setError('Chưa tìm thấy biên nhận. Bạn có thể gửi lại đúng thao tác đã lưu.');else fail(e);}}finally{working.current=false;if(alive.current)setBusy(false);}
 }
 async function showPreview(){
  if(locked||!noticeEdit)return;const stamp=epoch.current,controller=new AbortController();detailAbort.current=controller;
  try{noticeBody(noticeEdit);setReading(true);const form=await readForm(client,noticeEdit.formId,controller.signal);if(live(stamp)){if(form.kind!=='TAI_TRO_HO_SO'||form.status!=='PHAT_HANH')throw new Error('Chọn biểu mẫu hồ sơ Tài trợ đã phát hành.');setPreview({editor:{...noticeEdit},sponsor:sponsors.find(s=>s.id===noticeEdit.sponsorId)?.name??notice?.sponsorName??'',formName:`${form.name} · Phiên ${form.version}`,fields:form.fields});}}
  catch(e){if(live(stamp))fail(e);}finally{if(live(stamp))setReading(false);}
 }
 function refresh(){if(busy||pending||reading)return;const id=selected?.id;if(id){void select(id);setReload(v=>v+1);}else if(mayLeave()){clear();setReload(v=>v+1);}}
 const patch=(change:Partial<NoticeEditor>)=>setNoticeEdit(v=>v?{...v,...change}:null);
 const frozen=!!notice?.usedAt;
 const yearChoices=[...new Set((list?.items??[]).flatMap(row=>'academicYear' in row?[row.academicYear]:[]))].filter(y=>/^\d{4}-\d{4}$/.test(y));
 function quickNotice(field:'sponsorId'|'formId'|'academicYear',id:string){
  if(locked||frozen||optionsBusy||!live(epoch.current))return;
  if(field==='sponsorId'&&!sponsors.some(s=>s.active&&s.id===id)||field==='formId'&&!forms.some(f=>f.id===id)||field==='academicYear'&&!yearChoices.includes(id))return;
  setNoticeEdit(old=>old&&(!old[field]||field==='academicYear'&&!notice&&!yearEdited)?{...old,[field]:id}:old);if(field==='academicYear')setYearEdited(true);
 }


 const modalTitle=preview?'Xem trước thông báo':confirmation?confirmation==='hide'?'Ẩn thông báo':'Đăng thông báo':resource==='sponsor'?sponsor?'Sửa nhà tài trợ':'Thêm nhà tài trợ':notice?'Chi tiết thông báo':'Tạo thông báo';
 const feedback=<>{error&&<Alert>{error}</Alert>}{success&&!ended&&<p className={styles.success} role="status">{success}</p>}{storageError&&!ended&&<Button variant="secondary" onClick={restore}>Đọc lại thông tin phục hồi</Button>}{pending&&!ended&&<div className={styles.pending}><strong>Có thao tác cần đối chiếu</strong><p>Giữ nguyên nội dung và mã thao tác cho tới khi xác định được kết quả.</p><div className={styles.actions}><Button disabled={busy} icon="reload" onClick={()=>void reconcile()}>Đối chiếu kết quả</Button><Button disabled={busy} variant="secondary" onClick={()=>void send(pending)}>Gửi lại đúng thao tác</Button></div></div>}</>;
 if(!manage)return <Alert>Bạn chưa có quyền quản lý nhà tài trợ và thông báo HBTT.</Alert>;
 return <section className={styles.page} data-hbtt-page>
  <header className={styles.pageHeader} data-hb-page-header><div><h1>Nhà tài trợ và thông báo</h1><p className={styles.muted}>Quản lý nhà tài trợ và các thông báo học bổng Tài trợ.</p></div><div className={styles.actions}><Button id="hbtt-create-notice" icon="create" disabled={locked} onClick={create}>{resource==='sponsor'?'Thêm nhà tài trợ':'Tạo thông báo'}</Button></div></header>
  {!dialogOpen&&feedback}{!dialogOpen&&error&&!ended&&<Button icon="reload" variant="secondary" onClick={refresh}>Tải lại danh sách</Button>}
  {!ended&&<><EditorialTabs baseId="hbtt-management" ariaLabel="Danh mục Tài trợ" tabs={[{id:'notice',label:'Thông báo học bổng',disabled:busy||!!pending},{id:'sponsor',label:'Nhà tài trợ',disabled:busy||!!pending}]} activeTab={resource} onSelect={changeResource}/><section className={`${styles.listPage} ${styles.collection}`} data-hb-collection id={'hbtt-management-panel-'+resource} role="tabpanel" aria-labelledby={'hbtt-management-tab-'+resource}>
   {resource==='notice'&&<div className={styles.filters} data-hb-filter-toolbar role="search" aria-label="Tìm và lọc thông báo học bổng"><label className={styles.search}>Tìm tên học bổng<input type="search" value={query} maxLength={200} disabled={busy||!!pending} {...searchEvents} onChange={e=>setQuery(e.target.value)}/></label><label>Hiển thị<select aria-label="Hiển thị" value={status} disabled={busy||!!pending} onChange={e=>{setPage(0);setStatus(e.target.value);}}><option value="">Tất cả</option>{Object.entries(NOTICE_STATUS).map(([k,v])=><option key={k} value={k}>{v}</option>)}</select></label><Button icon="filterClear" variant="secondary" disabled={busy||!!pending||!query&&!status} onClick={()=>{setQuery('');setSearchQuery('');setStatus('');setPage(0);}}>Xóa bộ lọc</Button></div>}
   {loading&&!list&&<p role="status">Đang đọc danh sách…</p>}{list&&!list.items.length&&<div className={styles.emptyState}><h2>Chưa có dữ liệu phù hợp</h2><p>{resource==='notice'?'Tạo thông báo mới hoặc điều chỉnh bộ lọc.':'Thêm nhà tài trợ đầu tiên vào danh mục.'}</p></div>}
   {!!list?.items.length&&<DataTable ariaLabel={resource==='notice'?'Danh sách thông báo học bổng':'Danh sách nhà tài trợ'} busy={loading}><thead><tr>{resource==='notice'?<><th>Học bổng</th><th>Nhà tài trợ</th><th>Năm học</th><th>Giá trị mỗi suất</th><th>Trạng thái</th></>:<><th>Nhà tài trợ</th><th>Thông tin liên hệ</th><th>Trạng thái</th></>}<th>Thao tác</th></tr></thead><tbody>{list.items.map(row=><tr key={row.id}>{'title' in row?<><td data-label="Học bổng"><strong>{row.title}</strong></td><td data-label="Nhà tài trợ">{row.sponsorName}</td><td data-label="Năm học">{row.academicYear}</td><td data-label="Giá trị mỗi suất">{money(row.awardAmount)}</td><td data-label="Trạng thái"><HocBongStatus tone={row.status==='DANG_HIEN'?'success':row.status==='NHAP'?'warning':'neutral'}>{NOTICE_STATUS[row.status]}</HocBongStatus></td></>:<><td data-label="Nhà tài trợ"><strong>{row.name}</strong></td><td data-label="Thông tin liên hệ">{row.contact||'—'}</td><td data-label="Trạng thái"><HocBongStatus tone={row.active?'success':'neutral'}>{row.active?'Đang sử dụng':'Ngừng sử dụng'}</HocBongStatus></td></>}<td data-label="Thao tác"><Button icon={'title' in row?'fileText':'edit'} iconOnly variant="secondary" aria-label={'title' in row?'Mở thông báo '+row.title:'Sửa nhà tài trợ '+row.name} disabled={busy||!!pending||reading} onClick={()=>void select(row.id)}>{'title' in row?'Chi tiết':'Chỉnh sửa'}</Button></td></tr>)}</tbody></DataTable>}
   {list&&<div className={styles.collectionFooter}><PaginationBar page={{number:page,size:list.size,totalElements:list.totalElements,totalPages:Math.ceil(list.totalElements/list.size)}} disabled={loading||busy||!!pending} onPageChange={setPage}/></div>}</section></>}

  {dialogOpen&&!ended&&<ModalDialog returnFocusId="hbtt-create-notice" title={modalTitle} size={resource==='sponsor'||confirmation?'md':'lg'} busy={busy||!!pending} onClose={()=>{if(mayLeave())clear();}} footer={confirmation?<><Button variant="secondary" onClick={()=>setConfirmation(null)}>Quay lại</Button><Button onClick={()=>start(confirmation)}>{confirmation==='hide'?'Xác nhận ẩn':'Xác nhận đăng'}</Button></>:preview?<div className={workspace.footer}><Button icon="back" variant="secondary" onClick={()=>setPreview(null)}>Về thông báo</Button><Button variant="secondary" disabled={busy||!!pending} onClick={()=>{if(mayLeave())clear();}}>Đóng</Button></div>:<div className={workspace.footer}><Button variant="secondary" disabled={busy||!!pending} onClick={()=>{if(mayLeave())clear();}}>Đóng</Button><div className={workspace.footerActions}>{resource==='notice'&&noticeEdit&&<Button icon="fileText" variant="secondary" disabled={locked} onClick={()=>void showPreview()}>Xem trước</Button>}{resource==='notice'&&noticeEdit&&!frozen&&<Button type="submit" form="hbtt-notice-editor" icon="save" busy={busy} disabled={locked||!dirty}>Lưu thông báo</Button>}{resource==='sponsor'&&sponsorEdit&&<Button type="submit" form="hbtt-sponsor-editor" icon="save" busy={busy} disabled={locked||!dirty}>Lưu nhà tài trợ</Button>}</div></div>}>
   <div className={workspace.workspace} data-hb-notice-editor={resource==='notice'&&!confirmation||undefined}>{(error||success||storageError||pending)&&<div tabIndex={-1} ref={feedbackRef}>{feedback}</div>}{reading&&<p role="status">Đang đọc dữ liệu…</p>}
    {confirmation?<p>{confirmation==='hide'?'Sinh viên sẽ không còn đọc được tin này. Các hồ sơ đã có và lịch sử được giữ nguyên.':'Thông báo đã lưu sẽ hiển thị cho sinh viên. Hệ thống kiểm lại hạn nhận, nhà tài trợ và phiên biểu mẫu trước khi đăng.'}</p>:preview?<article className={styles.preview}><h2>{preview.editor.title}</h2><p>{preview.sponsor} · {preview.editor.academicYear} · {money(preview.editor.awardAmount)}/sinh viên</p><p>{date(preview.editor.opensAt)} → {date(preview.editor.closesAt)}</p><h3>Nội dung</h3><div className={styles.prose}>{preview.editor.content}</div><h3>Điều kiện</h3><div className={styles.prose}>{preview.editor.conditions}</div><h3>{preview.formName}</h3><p className={workspace.help}>Bản xem trước; chưa nhận hồ sơ hoặc tải tệp lên.</p><FormRenderer fields={preview.fields} values={{}} files={{}} disabled onChange={()=>{}} onFiles={()=>{}}/></article>:resource==='sponsor'&&sponsorEdit?<>
     {needRefresh&&<div className={styles.status}><p>Cần đọc lại dữ liệu trước khi sửa tiếp.</p><Button icon="reload" variant="secondary" disabled={busy||!!pending||reading} onClick={refresh}>Đọc lại nhà tài trợ</Button></div>}
     <form id="hbtt-sponsor-editor" className={workspace.group} onSubmit={e=>{e.preventDefault();start(sponsor?'update':'create');}}><fieldset disabled={locked} className={workspace.group}><label>Tên nhà tài trợ<input required maxLength={200} value={sponsorEdit.name} onChange={e=>setSponsorEdit({...sponsorEdit,name:e.target.value})}/></label><label>Thông tin liên hệ<textarea rows={4} maxLength={2000} value={sponsorEdit.contact} onChange={e=>setSponsorEdit({...sponsorEdit,contact:e.target.value})}/></label><label className={styles.check}><input type="checkbox" checked={sponsorEdit.active} onChange={e=>setSponsorEdit({...sponsorEdit,active:e.target.checked})}/>Đang sử dụng</label></fieldset></form>
    </>:resource==='notice'&&noticeEdit?<>
     <div className={workspace.intro}><div>{notice?<HocBongStatus tone={notice.status==='DANG_HIEN'?'success':notice.status==='NHAP'?'warning':'neutral'}>{NOTICE_STATUS[notice.status]} · {notice.accepting?'Đang nhận hồ sơ':'Chưa mở hoặc đã dừng nhận'}</HocBongStatus>:<span className={workspace.help}>Thông báo mới được lưu dưới dạng nháp.</span>}{dirty&&<span className={workspace.help}>Có thay đổi chưa lưu</span>}</div><div>{needRefresh&&<Button icon="reload" variant="secondary" disabled={busy||!!pending||reading} onClick={refresh}>Đọc lại</Button>}{notice&&publish&&<Button icon={notice.status==='DANG_HIEN'?'close':'send'} variant="secondary" disabled={locked||dirty} onClick={()=>setConfirmation(notice.status==='DANG_HIEN'?'hide':'publish')}>{notice.status==='DANG_HIEN'?'Ẩn thông báo':'Đăng thông báo'}</Button>}</div></div>
     {frozen&&<p className={`${styles.status} ${workspace.readonlyNotice}`}>Đã nhận hồ sơ: nội dung và căn cứ được khóa. Bạn vẫn có thể đăng hoặc ẩn thông báo.</p>}{needRefresh&&<p className={styles.status}>Cần bấm Đọc lại để đối chiếu dữ liệu mới nhất.</p>}
     <form id="hbtt-notice-editor" className={workspace.workspace} onSubmit={e=>{e.preventDefault();start(notice?'update':'create');}}><fieldset disabled={locked||frozen} className={workspace.group}>
      <div className={workspace.columns}><section className={workspace.group} aria-label="Thông tin học bổng"><h3>Thông tin học bổng</h3><div className={workspace.fields}>
       <label className={workspace.wide}>Tên học bổng<input required maxLength={200} value={noticeEdit.title} onChange={e=>patch({title:e.target.value})}/></label>
       <div className={workspace.labelAction}><label>Nhà tài trợ<select id={quickId+'-sponsor'} aria-label="Nhà tài trợ" required value={noticeEdit.sponsorId} onChange={e=>patch({sponsorId:e.target.value})}><option value="">Chọn nhà tài trợ</option>{notice&&notice.sponsorId===noticeEdit.sponsorId&&!sponsors.some(s=>s.id===notice.sponsorId)&&<option value={notice.sponsorId}>{notice.sponsorName}</option>}{sponsors.map(s=><option key={s.id} value={s.id} disabled={!s.active}>{s.name}{s.active?'':' (ngừng sử dụng)'}</option>)}</select></label><HocBongSuggestions focusTargetId={quickId+'-sponsor'} label="Nhà tài trợ đã tải" disabled={locked||frozen||optionsBusy||!!noticeEdit.sponsorId} choices={sponsors.filter(s=>s.active).map(s=>({id:s.id,label:s.name}))} onChoose={id=>quickNotice('sponsorId',id)}/>{moreSponsors&&<Button type="button" variant="secondary" disabled={optionsBusy} onClick={()=>void more('sponsor')}>Tải thêm nhà tài trợ</Button>}</div>
       <div className={workspace.labelAction}><label>Năm học<input id={quickId+'-year'} required placeholder="2025-2026" maxLength={9} value={noticeEdit.academicYear} onChange={e=>{setYearEdited(true);patch({academicYear:e.target.value});}}/></label><HocBongSuggestions focusTargetId={quickId+'-year'} label="Năm học từ thông báo đã tải" disabled={locked||frozen||!!notice||yearEdited&&!!noticeEdit.academicYear} choices={yearChoices.filter(y=>y!==noticeEdit.academicYear).map(y=>({id:y,label:y}))} onChoose={id=>quickNotice('academicYear',id)}/></div>
       <label>Giá trị học bổng mỗi sinh viên (VND)<input required inputMode="numeric" maxLength={15} value={noticeEdit.awardAmount} onChange={e=>patch({awardAmount:e.target.value})}/></label><label>Ngưỡng tổng HBTT trong năm (VND)<input required inputMode="numeric" maxLength={15} value={noticeEdit.annualThreshold} onChange={e=>patch({annualThreshold:e.target.value})}/></label>
       <p className={workspace.help+' '+workspace.wide}>Ngưỡng phục vụ gắn nhãn chờ Hội đồng khi xét hồ sơ, không tự loại sinh viên.</p>
      </div></section><section className={workspace.group} aria-label="Tiếp nhận hồ sơ"><h3>Tiếp nhận hồ sơ</h3><div className={workspace.fields}><label>Mở nhận hồ sơ<input required type="datetime-local" value={noticeEdit.opensAt} onChange={e=>patch({opensAt:e.target.value})}/></label><label>Hạn nộp hồ sơ<input required type="datetime-local" value={noticeEdit.closesAt} onChange={e=>patch({closesAt:e.target.value})}/></label><p className={workspace.help+' '+workspace.wide}>Các mốc hiển thị theo múi giờ trình duyệt hiện tại.</p></div>
       <label>Biểu mẫu đăng ký<select id={quickId+'-form'} aria-label="Biểu mẫu đăng ký" required value={noticeEdit.formId} onChange={e=>patch({formId:e.target.value})}><option value="">Chọn biểu mẫu đã phát hành</option>{notice&&noticeEdit.formId===notice.formId&&!forms.some(f=>f.id===notice.formId)&&<option value={notice.formId}>{notice.form.name}</option>}{forms.map(f=><option key={f.id} value={f.id}>{f.name}</option>)}</select></label><HocBongSuggestions focusTargetId={quickId+'-form'} label="Biểu mẫu đã phát hành trong danh mục đã tải" disabled={locked||frozen||optionsBusy||!!noticeEdit.formId} choices={forms.map(f=>({id:f.id,label:f.name,detail:forms.filter(x=>x.name===f.name).length>1?'Cập nhật '+date(f.updatedAt):undefined}))} onChoose={id=>quickNotice('formId',id)}/>{moreForms&&<div><Button type="button" variant="secondary" disabled={optionsBusy} onClick={()=>void more('form')}>Tải thêm biểu mẫu</Button></div>}<p className={workspace.help}>Chỉ dùng biểu mẫu hồ sơ Tài trợ đã phát hành.</p>
      </section></div>
      <section className={`${workspace.group} ${workspace.contentGroup}`}><h3>Nội dung và điều kiện</h3><label>Nội dung thông báo<textarea required rows={4} maxLength={20000} value={noticeEdit.content} onChange={e=>patch({content:e.target.value})}/></label><label>Điều kiện nhận học bổng<textarea required rows={4} maxLength={10000} value={noticeEdit.conditions} onChange={e=>patch({conditions:e.target.value})}/></label></section>
     </fieldset><div className={styles.actions}>{optionsBusy&&<span role="status">Đang đọc danh mục…</span>}{optionsFailed&&<Button type="button" icon="reload" variant="secondary" disabled={locked||optionsBusy} onClick={()=>{setError('');setOptionsReload(v=>v+1);}}>Tải lại danh mục</Button>}{dirty&&notice&&<small>Lưu thay đổi trước khi đăng hoặc ẩn.</small>}</div></form>
    </>:target?<Button icon="reload" variant="secondary" disabled={reading||busy||!!pending} onClick={()=>void select(target)}>Thử đọc lại dữ liệu</Button>:null}
   </div>
  </ModalDialog>}
 </section>;
}
