import {HocBongSuggestions} from '../components/HocBongSuggestions';
import {useContext,useEffect,useId,useLayoutEffect,useMemo,useRef,useState} from 'react';
import type {FeaturePageProps} from '../../../shared/types/module';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {HocBongFeedback as Alert} from '../components/HocBongFeedback';
import {HocBongModalDialog as ModalDialog} from '../components/HocBongModalDialog';
import {DataTable,PaginationBar} from '../../../shared/ui/kit/DataTable';
import {HocBongStatus} from '../components/HocBongStatus';
import pageStyles from '../components/HocBongPageLayout.module.css';
import {useDirtyGuard} from '../../../shared/hooks/useDirtyGuard';
import {HocBongButton as Button} from '../components/HocBongButton';
import {HocBongPermissions} from '../access/HocBongPermissions';
import {FORM_KINDS,FORM_PERMISSIONS,FIELD_TYPES,blankField,newDraftField,formInputFields,parseFields,checkPreviewFiles,formError,
 loadFormPending,saveFormPending,clearFormPending} from './form-model.mjs';
import {listForms,readForm,writeForm,lookupForm,previewForm} from './api';
import {FormRenderer} from './FormRenderer';
import type {FieldType,FormDetail,FormField,FormKind,FormPage,FormPending,FormOperation,FormIssue} from './types';
import styles from './Forms.module.css';
import workspace from './FormEditor.module.css';

type Editor={name:string;fields:FormField[]};
const copyEditor=(d:FormDetail):Editor=>({name:d.name,fields:structuredClone(d.fields)});

const untouchedOptions=(field:FormField)=>field.options.length===0||field.options.length===1&&field.options[0].value==='lua_chon_1'&&!field.options[0].label;
function reusableOptions(field:FormField):FormField['options']{try{return ['SELECT','MULTISELECT'].includes(field.type)?parseFields([field])[0].options:[];}catch{return [];}}
export function BieuMauPage({client}:FeaturePageProps){
 const quickId=useId();
 const permissions=useContext(HocBongPermissions),owner=client.accountId()??'';
 const permissionKey=permissions.filter(p=>Object.values(FORM_PERMISSIONS).includes(p)).sort().join('|');
 const kinds=useMemo(()=>(Object.keys(FORM_KINDS) as FormKind[]).filter(k=>permissionKey.split('|').includes(FORM_PERMISSIONS[k])),[permissionKey]);
 const [dialogOpen,setDialogOpen]=useState(false),[target,setTarget]=useState<string|null>(null);
 const listKey=useRef(''),feedbackRef=useRef<HTMLDivElement>(null),editorRoot=useRef<HTMLDivElement>(null);
 const [expanded,setExpanded]=useState<string|null>(null);
 const [kind,setKind]=useState<FormKind>(kinds[0]??'TAI_TRO_HO_SO'),[page,setPage]=useState(0),[reload,setReload]=useState(0);
 const [list,setList]=useState<FormPage|null>(null),[loading,setLoading]=useState(false),[reading,setReading]=useState(false);
 const [detail,setDetail]=useState<FormDetail|null>(null),[editor,setEditor]=useState<Editor|null>(null),[needRefresh,setNeedRefresh]=useState(false);
 const [error,setError]=useState(''),[notice,setNotice]=useState(''),[busy,setBusy]=useState(false),[ended,setEnded]=useState(false);
 const [pending,setPending]=useState<FormPending|null>(null),[storageError,setStorageError]=useState(false),[confirmRelease,setConfirmRelease]=useState(false),[confirmDelete,setConfirmDelete]=useState(false);
 const [preview,setPreview]=useState<FormField[]|null>(null),[values,setValues]=useState<Record<string,unknown>>({}),[files,setFiles]=useState<Record<string,File[]>>({}),[issues,setIssues]=useState<FormIssue[]>([]),[checking,setChecking]=useState(false),[previewNotice,setPreviewNotice]=useState('');
 const alive=useRef(true),epoch=useRef(0),endedRef=useRef(false),working=useRef(false),storage=useRef<Storage|null>(null),detailAbort=useRef<AbortController|null>(null),previewAbort=useRef<AbortController|null>(null);
 useEffect(()=>{if(dialogOpen&&(error||storageError)){feedbackRef.current?.focus({preventScroll:true});feedbackRef.current?.scrollIntoView({block:'start'});}},[dialogOpen,error,storageError]);
 const dirty=!!editor&&(!detail||JSON.stringify(editor)!==JSON.stringify(copyEditor(detail)));
 const confirmDiscard=useDirtyGuard(dirty||!!pending||busy);
 const locked=busy||reading||!!pending||storageError||ended||needRefresh;
 const editable=!locked&&!!editor&&(!detail||detail.status==='NHAP');
 const live=(stamp:number)=>alive.current&&!endedRef.current&&epoch.current===stamp&&client.accountId()===owner;
 function stop(message:string){
  endedRef.current=true;epoch.current++;detailAbort.current?.abort();previewAbort.current?.abort();setEnded(true);setDialogOpen(false);setList(null);setDetail(null);setEditor(null);setPreview(null);setError(message);setLoading(false);setReading(false);setChecking(false);
 }
 useEffect(()=>{
  alive.current=true;endedRef.current=false;
  const unsubscribe=client.onSessionEnded?.(()=>stop('Phiên làm việc đã kết thúc. Đăng nhập lại để tiếp tục.'));
  return()=>{alive.current=false;epoch.current++;detailAbort.current?.abort();previewAbort.current?.abort();unsubscribe?.();};
 },[client]);
 function restore(){
  try{
   storage.current=window.sessionStorage;
   const saved=loadFormPending(storage.current,owner) as FormPending|null;
   setPending(saved);setStorageError(false);
   if(saved&&kinds.includes(saved.kind)){setKind(saved.kind);setDialogOpen(true);setTarget(saved.targetId);}
  }catch{setStorageError(true);setError('Không đọc được thông tin phục hồi trong phiên. Chưa gửi thao tác mới.');}
 }
 useEffect(()=>{
  epoch.current++;detailAbort.current?.abort();previewAbort.current?.abort();
  setDetail(null);setEditor(null);setPreview(null);setChecking(false);setConfirmRelease(false);setConfirmDelete(false);setDialogOpen(false);setTarget(null);setReading(false);setNeedRefresh(false);setError('');setNotice('');
  restore();
 },[owner,permissionKey]);
 useEffect(()=>{
  if(!kinds.includes(kind)&&kinds.length){setKind(kinds[0]);return;}
  const controller=new AbortController();const key=JSON.stringify([owner,kind,page]);if(listKey.current!==key){setList(null);listKey.current=key;}
  if(ended||!kinds.includes(kind))return;
  setLoading(true);
  const current=()=>!controller.signal.aborted&&alive.current&&!endedRef.current&&client.accountId()===owner;
  listForms(client,kind,page,controller.signal).then(result=>{if(current())setList(result);}).catch(e=>{
   if(!current())return;
   if(e instanceof ApiError&&e.status===403)stop('Quyền biểu mẫu đã thay đổi. Cần tải lại quyền trước khi tiếp tục.');else setError(formError(e));
  }).finally(()=>{if(current())setLoading(false);});
  return()=>controller.abort();
 },[client,kind,page,reload,permissionKey,ended]);
 function mayLeave(){return !busy&&!pending&&confirmDiscard();}
 function clearEditor(){epoch.current++;detailAbort.current?.abort();previewAbort.current?.abort();setChecking(false);setPreviewNotice('');setPreview(null);setConfirmRelease(false);setConfirmDelete(false);setDialogOpen(false);setTarget(null);setDetail(null);setEditor(null);setReading(false);setNeedRefresh(false);setError('');setNotice('');}
 function changeKind(next:FormKind){if(!mayLeave())return;clearEditor();setKind(next);setPage(0);}
 async function select(id:string,deleting=false){
  if(!mayLeave())return;clearEditor();setDialogOpen(true);setTarget(id);const stamp=epoch.current,controller=new AbortController();detailAbort.current=controller;setReading(true);
  try{const d=await readForm(client,id,controller.signal);if(live(stamp)&&!controller.signal.aborted){if(d.kind!==kind)throw new Error('Phiên biểu mẫu không đúng loại đang chọn.');setDetail(d);setEditor(copyEditor(d));setExpanded(d.fields[0]?.code??null);setConfirmDelete(deleting&&d.status==='NHAP');}}
  catch(e){if(!controller.signal.aborted&&live(stamp)){if(e instanceof ApiError&&e.status===403)stop('Không còn quyền đọc phiên biểu mẫu này.');else setError(formError(e));}}
  finally{if(live(stamp)&&!controller.signal.aborted)setReading(false);}
 }
 function create(){if(!mayLeave())return;clearEditor();setDialogOpen(true);const field=newDraftField();setEditor({name:'',fields:[field]});setExpanded(field.code);}
 function patchField(index:number,change:Partial<FormField>){setEditor(current=>current?{...current,fields:current.fields.map((f,i)=>i===index?{...f,...change}:f)}:current);}
 function moveField(index:number,direction:number){setEditor(current=>{
  if(!current)return current;const fields=[...current.fields],other=index+direction;
  if(other<0||other>=fields.length)return current;[fields[index],fields[other]]=[fields[other],fields[index]];return {...current,fields};
 });}
 function addField(){if(!editor||editor.fields.length>=50)return;const field=newDraftField();setEditor({...editor,fields:[...editor.fields,field]});setExpanded(field.code);}
 async function finish(result:FormDetail,p:FormPending,stamp:number){
  if(!live(stamp))return;
  try{clearFormPending(storage.current!,owner);}catch(e){setError(formError(e));return;}
  if(p.operation==='delete'){setPending(null);clearEditor();setPage(0);setReload(v=>v+1);setNotice('Đã xóa bản nháp biểu mẫu. Các phiên đã phát hành được giữ nguyên.');return;}
  setPending(null);setDialogOpen(true);setTarget(result.id);setKind(result.kind);setDetail(result);setEditor(copyEditor(result));setExpanded(result.fields[0]?.code??null);setNeedRefresh(true);setReload(v=>v+1);
  setNotice(p.operation==='release'?'Đã phát hành biểu mẫu. Nội dung phiên này được giữ nguyên.':p.operation==='inherit'?'Đã tạo bản nháp kế thừa.':'Đã lưu bản nháp.');setError('');
  try{const latest=await readForm(client,result.id);if(live(stamp)){setDetail(latest);setEditor(copyEditor(latest));setNeedRefresh(false);}}
  catch(e){if(live(stamp)){if(e instanceof ApiError&&e.status===403)stop('Không còn quyền đọc phiên biểu mẫu này.');else setError('Thao tác đã được lưu, nhưng chưa đọc được phiên hiện tại. Hãy đối chiếu lại trước khi sửa tiếp.');}}
 }
 async function send(p:FormPending){
  if(working.current||!kinds.includes(p.kind)||endedRef.current)return;
  working.current=true;setBusy(true);setError('');const stamp=epoch.current;
  try{await finish(await writeForm(client,p),p,stamp);}
  catch(e){if(live(stamp)){
   if(e instanceof ApiError&&e.status===403)stop('Quyền biểu mẫu đã thay đổi. Chưa thể tiếp tục thao tác.');
   else if(e instanceof ApiError&&e.status>=400&&e.status<500&&![408,429].includes(e.status)&&e.code!=='KEY_REUSED'){
    try{clearFormPending(storage.current!,owner);setPending(null);}catch{setStorageError(true);}
    if([409,412,428].includes(e.status))setNeedRefresh(true);setError(formError(e));
   }else setError('Chưa xác định được kết quả thao tác. Đối chiếu hoặc gửi lại đúng thao tác đã lưu dưới đây.');
  }}finally{working.current=false;if(alive.current)setBusy(false);}
 }
 function start(operation:FormOperation){
  if(working.current||locked||!editor||!owner)return;
  try{
   if(operation!=='create'&&!detail)return;
   let body:Record<string,unknown>={};
   if(operation==='delete'){if(detail?.status!=='NHAP')throw new Error('Chỉ xóa được bản nháp chưa phát hành.');}
   else{const fields=parseFields(editor.fields);if(!editor.name.trim()||editor.name.trim().length>200)throw new Error('Nhập tên biểu mẫu, tối đa 200 ký tự.');
    body=operation==='create'?{kind,name:editor.name.trim(),fields:formInputFields(fields,[])}:operation==='update'?{name:editor.name.trim(),fields:formInputFields(fields,detail!.fields)}:{};
   }
   const p:FormPending={owner,key:crypto.randomUUID(),kind,operation,targetId:operation==='create'?null:detail!.id,etag:operation==='create'?null:detail!.etag,body};
   saveFormPending(storage.current!,owner,p);setPending(p);void send(p);
  }catch(e){setError(formError(e));}
 }
 async function reconcile(){
  if(!pending||working.current||endedRef.current||!kinds.includes(pending.kind))return;
  working.current=true;setBusy(true);const stamp=epoch.current;
  try{await finish(await lookupForm(client,pending),pending,stamp);}
  catch(e){if(live(stamp)){if(e instanceof ApiError&&e.status===403)stop('Quyền biểu mẫu đã thay đổi. Chưa thể đối chiếu thao tác.');else setError(e instanceof ApiError&&e.status===404?'Chưa tìm thấy kết quả. Có thể gửi lại đúng thao tác với cùng mã đã lưu.':formError(e));}}
  finally{working.current=false;if(alive.current)setBusy(false);}
 }
 function openPreview(){
  try{const fields=parseFields(editor?.fields);setPreview(fields);setValues({});setFiles({});setIssues([]);setPreviewNotice('');}
  catch(e){setError(formError(e));}
 }
 async function check(){
  if(!preview||checking)return;
  const controller=new AbortController();previewAbort.current=controller;const stamp=epoch.current;setChecking(true);setPreviewNotice('');
  try{
   const result=await previewForm(client,kind,formInputFields(preview,detail?.fields??[]),values,controller.signal);
   if(!controller.signal.aborted&&live(stamp)){
    const fileCodes=new Set(preview.filter(f=>f.type==='FILE').map(f=>f.code));
    const all=[...result.issues.filter(i=>!fileCodes.has(i.field)),...checkPreviewFiles(preview,files)];setIssues(all);
    setPreviewNotice(all.length?'Cần kiểm tra các trường được đánh dấu.':'Các giá trị xem trước hợp lệ. Chưa tạo hồ sơ hoặc tải tệp lên.');
   }
  }catch(e){if(!controller.signal.aborted&&live(stamp)){if(e instanceof ApiError&&e.status===403)stop('Không còn quyền xem trước biểu mẫu.');else setPreviewNotice(formError(e));}}
  finally{if(!controller.signal.aborted&&live(stamp))setChecking(false);}
 }

 const activeField=(editor?.fields.some(f=>f.code===expanded)?expanded:editor?.fields[0]?.code)??'';
 const modalTitle=confirmDelete||pending?.operation==='delete'?'Xóa biểu mẫu chưa phát hành':preview?'Xem trước biểu mẫu':confirmRelease?'Phát hành biểu mẫu':detail?detail.status==='NHAP'?'Chỉnh sửa biểu mẫu':'Chi tiết biểu mẫu':'Tạo biểu mẫu';
 const formView=confirmRelease||confirmDelete||pending?.operation==='delete'?'confirm':preview?'preview':'editor';
 useLayoutEffect(()=>{const root=editorRoot.current,dialog=root?.closest('dialog');if(dialog?.open){root?.parentElement?.scrollTo({top:0});const heading=dialog.querySelector<HTMLElement>('h2');if(heading){heading.tabIndex=-1;heading.focus({preventScroll:true});}}},[modalTitle,dialogOpen]);
 const feedback=<>{error&&<Alert>{error}</Alert>}{notice&&<p role="status" className={pageStyles.success}>{notice}</p>}
  {storageError&&<Button icon="reload" variant="secondary" disabled={busy||ended} onClick={restore}>Thử đọc thông tin phục hồi</Button>}
  {pending&&<aside className={pageStyles.pending} aria-label="Thao tác biểu mẫu cần đối chiếu"><strong>Có thao tác cần đối chiếu</strong><p>Giữ đúng nội dung và mã thao tác trước khi tiếp tục chỉnh sửa.</p><div className={pageStyles.actions}><Button icon="reload" variant="secondary" disabled={busy||ended||!kinds.includes(pending.kind)} onClick={()=>void reconcile()}>Đối chiếu kết quả thao tác</Button><Button icon="send" disabled={busy||ended||!kinds.includes(pending.kind)} onClick={()=>void send(pending)}>Gửi lại đúng thao tác</Button></div></aside>}
 </>;
 if(!kinds.length)return <Alert>Bạn chưa có quyền cấu hình biểu mẫu Học bổng.</Alert>;
 return <section className={pageStyles.page} data-hbtt-page>
  <header className={pageStyles.pageHeader} data-hb-page-header><div><h1>Cấu hình biểu mẫu Học bổng</h1><p className={pageStyles.muted}>Quản lý các phiên biểu mẫu đăng ký và nội dung thông báo.</p></div><Button id="hbtt-create-form" icon="create" disabled={locked} onClick={create}>Tạo biểu mẫu</Button></header>
  {!dialogOpen&&feedback}
  {!ended&&<div className={pageStyles.collection} data-hb-collection><div className={pageStyles.filters} data-hb-filter-toolbar role="group" aria-label="Bộ lọc biểu mẫu"><label>Loại biểu mẫu<select aria-label="Loại biểu mẫu" value={kind} disabled={busy||!!pending||ended} onChange={e=>changeKind(e.target.value as FormKind)}>{kinds.map(k=><option key={k} value={k}>{FORM_KINDS[k]}</option>)}</select></label>{error&&!dialogOpen&&<Button icon="reload" variant="secondary" disabled={busy||ended} onClick={()=>{setError('');setReload(v=>v+1);}}>Tải lại danh sách</Button>}</div>
   <section className={pageStyles.listPage} aria-label="Danh sách phiên biểu mẫu">{loading&&!list&&<p role="status">Đang tải biểu mẫu…</p>}{list&&!list.items.length&&<div className={pageStyles.emptyState}><h2>Chưa có biểu mẫu thuộc loại này</h2><p>Tạo biểu mẫu đầu tiên để cấu hình các thông tin cần thu thập.</p></div>}{!!list?.items.length&&<DataTable ariaLabel="Các phiên biểu mẫu" busy={loading}><thead><tr><th>Tên biểu mẫu</th><th>Phiên</th><th>Trạng thái</th><th>Cập nhật</th><th>Thao tác</th></tr></thead><tbody>{list.items.map(row=><tr key={row.id}><td data-label="Tên biểu mẫu"><strong>{row.name}</strong></td><td data-label="Phiên">{row.version}</td><td data-label="Trạng thái"><HocBongStatus tone={row.status==='PHAT_HANH'?'success':'warning'}>{row.status==='NHAP'?'Nháp':'Đã phát hành'}</HocBongStatus></td><td data-label="Cập nhật">{new Date(row.updatedAt).toLocaleString('vi-VN')}</td><td data-label="Thao tác"><div className={pageStyles.actions}><Button icon={row.status==='NHAP'?'edit':'fileText'} iconOnly variant="secondary" aria-label={'Mở biểu mẫu '+row.name} disabled={busy||!!pending||ended||reading} onClick={()=>void select(row.id)}>{row.status==='NHAP'?'Chỉnh sửa':'Xem biểu mẫu'}</Button>{row.status==='NHAP'&&<Button icon="delete" variant="secondary" tone="danger" aria-label={'Xóa bản nháp '+row.name} disabled={busy||!!pending||ended||reading} onClick={()=>void select(row.id,true)}>Xóa</Button>}</div></td></tr>)}</tbody></DataTable>}{list&&<div className={pageStyles.collectionFooter}><PaginationBar page={{number:page,size:list.size,totalElements:list.totalElements,totalPages:Math.ceil(list.totalElements/list.size)}} disabled={loading||busy||!!pending||ended} onPageChange={setPage}/></div>}</section>
  </div>}
  {dialogOpen&&!ended&&<ModalDialog returnFocusId="hbtt-create-form" title={modalTitle} size={confirmRelease||confirmDelete||pending?.operation==='delete'?'md':'lg'} busy={busy||!!pending} onClose={()=>{if(mayLeave())clearEditor();}} footer={confirmDelete?<><Button variant="secondary" disabled={busy||!!pending} onClick={()=>setConfirmDelete(false)}>Quay lại</Button><Button icon="delete" variant="danger" busy={busy} disabled={locked||detail?.status!=='NHAP'} onClick={()=>start('delete')}>Xác nhận xóa bản nháp</Button></>:preview?<div className={workspace.footer}><Button icon="back" variant="secondary" disabled={checking} onClick={()=>{previewAbort.current?.abort();setChecking(false);setPreview(null);}}>Về biểu mẫu</Button><Button icon="check" disabled={checking||ended} onClick={()=>void check()}>Kiểm tra giá trị xem trước</Button></div>:confirmRelease?<><Button variant="secondary" onClick={()=>setConfirmRelease(false)}>Quay lại</Button><Button icon="check" onClick={()=>{setConfirmRelease(false);start('release');}}>Xác nhận phát hành</Button></>:<div className={workspace.footer}><Button variant="secondary" disabled={busy||!!pending} onClick={()=>{if(mayLeave())clearEditor();}}>Đóng</Button><div className={workspace.footerActions}><Button icon="fileText" aria-label="Xem trước biểu mẫu" variant="secondary" disabled={!editor||busy||reading||!!pending||ended} onClick={openPreview}>Xem trước</Button>{editor&&(!detail||detail.status==='NHAP')&&<Button icon="save" busy={busy} disabled={!editable||!dirty} onClick={()=>start(detail?'update':'create')}>Lưu bản nháp</Button>}</div></div>}>
   <div ref={editorRoot} className={workspace.workspace} data-hb-form-view={formView}>{(error||notice||storageError||pending)&&<div tabIndex={-1} ref={feedbackRef}>{feedback}</div>}{reading&&<p role="status">Đang đọc phiên biểu mẫu…</p>}
    {pending?.operation==='delete'&&!detail?<p>Đối chiếu thao tác xóa đã gửi để xác định kết quả. Chưa gửi thêm lệnh xóa mới.</p>:confirmDelete?<><p>Xóa bản nháp “<strong>{detail?.name}</strong>”?</p><p>Thao tác này xóa bản nháp đang lưu. Các phiên đã phát hành và hồ sơ dùng những phiên đó được giữ nguyên.</p>{dirty&&<p className={pageStyles.status}>Các chỉnh sửa chưa lưu trong bản nháp này cũng sẽ được bỏ.</p>}</>:preview?<><p className={workspace.help}>Bản xem trước; chưa tạo hồ sơ và chưa tải tệp lên.</p><div className={workspace.preview}><FormRenderer fields={preview} values={values} files={files} issues={issues} disabled={checking||ended} onChange={(code,value)=>{setValues(current=>({...current,[code]:value}));setPreviewNotice('');}} onFiles={(code,value)=>{setFiles(current=>({...current,[code]:value}));setPreviewNotice('');}}/></div>{previewNotice&&<p role="status" className={pageStyles.status}>{previewNotice}</p>}</>:confirmRelease?<p>Phát hành phiên {detail?.version} của “{editor?.name}”? Phiên này sẽ được giữ nguyên; khi cần thay đổi hãy tạo phiên kế thừa.</p>:editor?<>
     <div className={workspace.intro}><div><h3>Phiên {detail?.version??1}</h3><HocBongStatus tone={detail?.status==='PHAT_HANH'?'success':'warning'}>{detail?.status==='PHAT_HANH'?'Đã phát hành':'Bản nháp'}{dirty?' · Chưa lưu':''}</HocBongStatus></div><div>{detail&&needRefresh&&<Button icon="reload" variant="secondary" disabled={busy||!!pending||reading||ended} onClick={()=>void select(detail.id)}>Đối chiếu phiên hiện tại</Button>}{detail?.status==='NHAP'&&<Button icon="delete" variant="secondary" tone="danger" disabled={locked} onClick={()=>setConfirmDelete(true)}>Xóa bản nháp</Button>}{detail?.status==='NHAP'&&<Button icon="check" disabled={locked||dirty} onClick={()=>setConfirmRelease(true)}>Phát hành</Button>}{detail?.status==='PHAT_HANH'&&<Button icon="create" disabled={locked} onClick={()=>start('inherit')}>Tạo phiên kế thừa</Button>}</div></div>
     {detail?.status==='PHAT_HANH'&&<p className={`${pageStyles.status} ${workspace.readonlyNotice}`}>Phiên đã phát hành được giữ nguyên. Tạo phiên kế thừa để thay đổi nội dung.</p>}
     {needRefresh&&<p className={pageStyles.status}>Cần đối chiếu phiên hiện tại trước khi sửa tiếp.</p>}
     <label>Tên biểu mẫu<input aria-label="Tên biểu mẫu" value={editor.name} maxLength={200} disabled={!editable} onChange={e=>setEditor({...editor,name:e.target.value})}/></label>
     <div className={workspace.builder}><aside className={workspace.fieldNav} aria-label="Các trường biểu mẫu"><div className={workspace.fieldNavHeading}><h3>Các trường ({editor.fields.length}/50)</h3>{detail?.status!=='PHAT_HANH'&&<Button icon="create" iconOnly aria-label="Thêm trường" variant="secondary" disabled={!editable||editor.fields.length>=50} onClick={addField}>Thêm trường</Button>}</div><div className={workspace.fieldList}>{editor.fields.map((f,i)=><button key={f.code} type="button" className={workspace.fieldLink} aria-current={activeField===f.code} onClick={()=>setExpanded(f.code)}><span>{i+1}. {f.label||'Chưa đặt nhãn'}</span><small>{FIELD_TYPES[f.type]}{f.required?' · Bắt buộc':''}</small></button>)}</div></aside>
      <div className={workspace.fieldEditor}><div className={workspace.fieldPicker}><label>Trường đang chỉnh sửa<select aria-label="Trường đang chỉnh sửa" value={activeField} onChange={e=>setExpanded(e.target.value)}>{editor.fields.map((f,i)=><option key={f.code} value={f.code}>{i+1}. {f.label||'Chưa đặt nhãn'}</option>)}</select></label>{detail?.status!=='PHAT_HANH'&&<Button icon="create" variant="secondary" disabled={!editable||editor.fields.length>=50} onClick={addField}>Thêm trường</Button>}</div>
    {!editor.fields.length&&<section className={workspace.builderEmpty}><h3>Thêm trường đầu tiên</h3><p>Tạo các mục sinh viên cần điền, chọn kiểu dữ liệu và đánh dấu những mục bắt buộc.</p><Button icon="create" disabled={!editable} onClick={addField}>Thêm trường đầu tiên</Button></section>}
    <div className={styles.fields}>{editor.fields.map((field,index)=>activeField===field.code&&<section className={styles.fieldDisclosure} key={field.code}><header className={styles.fieldSummary}><span>Trường {index+1}: {field.label||'Chưa đặt nhãn'}</span><small>{FIELD_TYPES[field.type]}{field.required?' · Bắt buộc':''}</small></header><fieldset className={styles.field} disabled={!editable}><legend className={styles.fieldLegend}>Trường {index+1}</legend>
     <div><label>Nhãn trường<input aria-label={`Nhãn trường ${index+1}`} value={field.label} maxLength={120} onChange={e=>patchField(index,{label:e.target.value})}/></label></div>
     <div className={styles.row}><label>Kiểu dữ liệu<select aria-label={`Kiểu trường ${index+1}`} value={field.type} onChange={e=>{const next=blankField(index+1,e.target.value as FieldType);patchField(index,{type:next.type,rules:next.rules,options:next.options});}}>{Object.entries(FIELD_TYPES).map(([value,label])=><option key={value} value={value}>{label}</option>)}</select></label><label>Hướng dẫn<input aria-label={`Hướng dẫn trường ${index+1}`} value={field.help} maxLength={500} onChange={e=>patchField(index,{help:e.target.value})}/></label></div>
     <label className={styles.check}><input type="checkbox" checked={field.required} onChange={e=>patchField(index,{required:e.target.checked})}/>Bắt buộc nhập</label>
     {['TEXT','TEXTAREA'].includes(field.type)&&<label>Độ dài tối đa<input type="number" min={1} max={4000} value={field.rules.maxLength??500} onChange={e=>patchField(index,{rules:{maxLength:Number(e.target.value)}})}/></label>}
     {field.type==='FILE'&&<label>Số PDF tối đa<input type="number" min={1} max={5} value={field.rules.maxFiles??1} onChange={e=>patchField(index,{rules:{maxFiles:Number(e.target.value)}})}/><small>Tối đa 10 MB mỗi PDF; tệp được tải ở bước nộp hồ sơ sau này.</small></label>}
     {(['NUMBER','DATE'].includes(field.type))&&<div className={styles.row}>{(field.type==='NUMBER'?['min','max']:['minDate','maxDate']).map((key,i)=><label key={key}>{i===0?'Giới hạn nhỏ nhất':'Giới hạn lớn nhất'}<input type={field.type==='DATE'?'date':'text'} inputMode={field.type==='NUMBER'?'decimal':undefined} value={field.rules[key]??''} onChange={e=>{const rules={...field.rules};if(e.target.value==='')delete rules[key];else rules[key]=e.target.value;patchField(index,{rules});}}/></label>)}</div>}
     {['SELECT','MULTISELECT'].includes(field.type)&&<div className={styles.options}><HocBongSuggestions focusTargetId={quickId+field.code+'-option'} label="Dùng bộ lựa chọn từ trường khác" disabled={!editable||!untouchedOptions(field)} choices={editor.fields.filter(f=>f.code!==field.code&&reusableOptions(f).length).map(f=>({id:f.code,label:f.label,detail:f.options.length+' lựa chọn'}))} onChoose={code=>{if(!editable)return;setEditor(current=>{const target=current?.fields.find(f=>f.code===field.code),source=current?.fields.find(f=>f.code===code);if(!current||!target||!['SELECT','MULTISELECT'].includes(target.type)||!untouchedOptions(target)||!source)return current;const options=reusableOptions(source);return options.length?{...current,fields:current.fields.map(f=>f.code===target.code?{...f,options:options.map(o=>({...o}))}:f)}:current;});}}/>{field.options.map((option,i)=><div className={styles.option} key={i}><label>Giá trị lựa chọn {i+1}<input id={i===0?quickId+field.code+'-option':undefined} value={option.value} maxLength={64} onChange={e=>patchField(index,{options:field.options.map((o,n)=>n===i?{...o,value:e.target.value}:o)})}/></label><label>Nhãn lựa chọn {i+1}<input value={option.label} maxLength={200} onChange={e=>patchField(index,{options:field.options.map((o,n)=>n===i?{...o,label:e.target.value}:o)})}/></label><Button icon="delete" variant="secondary" tone="danger" onClick={()=>patchField(index,{options:field.options.filter((_,n)=>n!==i)})}>Xóa lựa chọn {i+1}</Button></div>)}<Button icon="create" variant="secondary" disabled={field.options.length>=100} onClick={()=>patchField(index,{options:[...field.options,{value:`lua_chon_${field.options.length+1}`,label:''}]})}>Thêm lựa chọn</Button></div>}
     {detail?.status!=='PHAT_HANH'&&<div className={styles.actions}><Button icon="previous" variant="secondary" disabled={index===0} aria-label={`Chuyển trường ${index+1} lên`} onClick={()=>moveField(index,-1)}>Lên</Button><Button icon="next" variant="secondary" disabled={index===editor.fields.length-1} aria-label={`Chuyển trường ${index+1} xuống`} onClick={()=>moveField(index,1)}>Xuống</Button><Button icon="delete" variant="secondary" tone="danger" onClick={()=>setEditor({...editor,fields:editor.fields.filter((_,i)=>i!==index)})}>Xóa trường {index+1}</Button></div>}
    </fieldset></section>)}</div>

       {!editor.fields.length&&<p className={pageStyles.status}>Chưa có trường thông tin. Thêm trường để tiếp tục cấu hình.</p>}
      </div>
     </div>
    </>:target?<Button icon="reload" variant="secondary" disabled={reading||busy||!!pending} onClick={()=>void select(target)}>Thử đọc lại biểu mẫu</Button>:null}
   </div>
  </ModalDialog>}
 </section>;
}
