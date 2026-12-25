import {useContext,useEffect,useMemo,useRef,useState} from 'react';
import type {FeaturePageProps} from '../../../shared/types/module';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {Alert} from '../../../shared/ui/Alert';
import {ModalDialog} from '../../../shared/ui/kit/ModalDialog';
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

type Editor={name:string;fields:FormField[]};
const copyEditor=(d:FormDetail):Editor=>({name:d.name,fields:structuredClone(d.fields)});

export function BieuMauPage({client}:FeaturePageProps){
 const permissions=useContext(HocBongPermissions),owner=client.accountId()??'';
 const permissionKey=permissions.filter(p=>Object.values(FORM_PERMISSIONS).includes(p)).sort().join('|');
 const kinds=useMemo(()=>(Object.keys(FORM_KINDS) as FormKind[]).filter(k=>permissionKey.split('|').includes(FORM_PERMISSIONS[k])),[permissionKey]);
 const [expanded,setExpanded]=useState<string|null>(null);
 const [kind,setKind]=useState<FormKind>(kinds[0]??'TAI_TRO_HO_SO'),[page,setPage]=useState(0),[reload,setReload]=useState(0);
 const [list,setList]=useState<FormPage|null>(null),[loading,setLoading]=useState(false),[reading,setReading]=useState(false);
 const [detail,setDetail]=useState<FormDetail|null>(null),[editor,setEditor]=useState<Editor|null>(null),[needRefresh,setNeedRefresh]=useState(false);
 const [error,setError]=useState(''),[notice,setNotice]=useState(''),[busy,setBusy]=useState(false),[ended,setEnded]=useState(false);
 const [pending,setPending]=useState<FormPending|null>(null),[storageError,setStorageError]=useState(false),[confirmRelease,setConfirmRelease]=useState(false);
 const [preview,setPreview]=useState<FormField[]|null>(null),[values,setValues]=useState<Record<string,unknown>>({}),[files,setFiles]=useState<Record<string,File[]>>({}),[issues,setIssues]=useState<FormIssue[]>([]),[checking,setChecking]=useState(false),[previewNotice,setPreviewNotice]=useState('');
 const heading=useRef<HTMLHeadingElement>(null);
 const alive=useRef(true),epoch=useRef(0),endedRef=useRef(false),working=useRef(false),storage=useRef<Storage|null>(null),detailAbort=useRef<AbortController|null>(null),previewAbort=useRef<AbortController|null>(null);
 const dirty=!!editor&&(!detail||JSON.stringify(editor)!==JSON.stringify(copyEditor(detail)));
 const confirmDiscard=useDirtyGuard(dirty||!!pending||busy);
 const locked=busy||reading||!!pending||storageError||ended||needRefresh;
 const editable=!locked&&!!editor&&(!detail||detail.status==='NHAP');
 const live=(stamp:number)=>alive.current&&!endedRef.current&&epoch.current===stamp&&client.accountId()===owner;
 function stop(message:string){
  endedRef.current=true;epoch.current++;detailAbort.current?.abort();previewAbort.current?.abort();setEnded(true);setList(null);setDetail(null);setEditor(null);setPreview(null);setError(message);setLoading(false);setReading(false);setChecking(false);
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
   if(saved&&kinds.includes(saved.kind))setKind(saved.kind);
  }catch{setStorageError(true);setError('Không đọc được thông tin phục hồi trong phiên. Chưa gửi thao tác mới.');}
 }
 useEffect(()=>{
  epoch.current++;detailAbort.current?.abort();previewAbort.current?.abort();
  setDetail(null);setEditor(null);setPreview(null);setReading(false);setNeedRefresh(false);
  restore();
 },[owner,permissionKey]);
 useEffect(()=>{
  if(!kinds.includes(kind)&&kinds.length){setKind(kinds[0]);return;}
  const controller=new AbortController();setList(null);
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
 function clearEditor(){epoch.current++;detailAbort.current?.abort();setDetail(null);setEditor(null);setReading(false);setNeedRefresh(false);setError('');setNotice('');}
 function changeKind(next:FormKind){if(!mayLeave())return;clearEditor();setKind(next);setPage(0);}
 async function select(id:string){
  if(!mayLeave())return;clearEditor();const stamp=epoch.current,controller=new AbortController();detailAbort.current=controller;setReading(true);
  try{const d=await readForm(client,id,controller.signal);if(live(stamp)&&!controller.signal.aborted){if(d.kind!==kind)throw new Error('Phiên biểu mẫu không đúng loại đang chọn.');setDetail(d);setEditor(copyEditor(d));setExpanded(d.fields[0]?.code??null);}}
  catch(e){if(!controller.signal.aborted&&live(stamp)){if(e instanceof ApiError&&e.status===403)stop('Không còn quyền đọc phiên biểu mẫu này.');else setError(formError(e));}}
  finally{if(live(stamp)&&!controller.signal.aborted)setReading(false);}
 }
 function create(){if(!mayLeave())return;clearEditor();const field=newDraftField();setEditor({name:'',fields:[field]});setExpanded(field.code);}
 function patchField(index:number,change:Partial<FormField>){setEditor(current=>current?{...current,fields:current.fields.map((f,i)=>i===index?{...f,...change}:f)}:current);}
 function moveField(index:number,direction:number){setEditor(current=>{
  if(!current)return current;const fields=[...current.fields],other=index+direction;
  if(other<0||other>=fields.length)return current;[fields[index],fields[other]]=[fields[other],fields[index]];return {...current,fields};
 });}
 function addField(){if(!editor||editor.fields.length>=50)return;const field=newDraftField();setEditor({...editor,fields:[...editor.fields,field]});setExpanded(field.code);}
 async function finish(result:FormDetail,p:FormPending,stamp:number){
  if(!live(stamp))return;
  try{clearFormPending(storage.current!,owner);}catch(e){setError(formError(e));return;}
  setPending(null);setKind(result.kind);setDetail(result);setEditor(copyEditor(result));setExpanded(result.fields[0]?.code??null);setNeedRefresh(true);setReload(v=>v+1);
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
   else if(e instanceof ApiError&&e.status>=400&&e.status<500&&![408,429].includes(e.status)){
    try{clearFormPending(storage.current!,owner);setPending(null);}catch{setStorageError(true);}
    setError(formError(e));
   }else setError('Chưa xác định được kết quả thao tác. Đối chiếu hoặc gửi lại đúng thao tác đã lưu dưới đây.');
  }}finally{working.current=false;if(alive.current)setBusy(false);}
 }
 function start(operation:FormOperation){
  if(locked||!editor||!owner)return;
  try{
   const fields=parseFields(editor.fields);if(!editor.name.trim()||editor.name.trim().length>200)throw new Error('Nhập tên biểu mẫu, tối đa 200 ký tự.');
   if(operation!=='create'&&!detail)return;
   const body=operation==='create'?{kind,name:editor.name.trim(),fields:formInputFields(fields,[])}:operation==='update'?{name:editor.name.trim(),fields:formInputFields(fields,detail!.fields)}:{};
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
 useEffect(()=>{heading.current?.focus({preventScroll:true});heading.current?.closest('[data-hb-viewport]')?.scrollTo({top:0});},[!!editor,detail?.id]);
 if(!kinds.length)return <Alert>Bạn chưa có quyền cấu hình biểu mẫu Học bổng.</Alert>;
 return <section className={pageStyles.page} data-hbtt-page>
  <header className={pageStyles.pageHeader}><div><h1 ref={heading} tabIndex={-1}>{editor?detail?detail.name||'Chi tiết biểu mẫu':'Tạo biểu mẫu':'Cấu hình biểu mẫu Học bổng'}</h1><p className={pageStyles.muted}>{editor?'Thiết lập các trường thông tin sinh viên cần cung cấp.':'Quản lý các phiên biểu mẫu đăng ký và nội dung thông báo.'}</p></div><div className={pageStyles.actions}>{editor?<Button icon="back" variant="secondary" disabled={busy||!!pending||reading} onClick={()=>{if(mayLeave())clearEditor();}}>Quay lại danh sách</Button>:<Button icon="create" disabled={locked} onClick={create}>Tạo biểu mẫu</Button>}</div></header>
  {error&&<Alert>{error}</Alert>}{notice&&<p role="status" className={pageStyles.success}>{notice}</p>}
  {storageError&&<Button icon="reload" variant="secondary" disabled={busy||ended} onClick={restore}>Thử đọc thông tin phục hồi</Button>}
  {pending&&<aside className={pageStyles.pending} aria-label="Thao tác biểu mẫu cần đối chiếu"><strong>Có thao tác cần đối chiếu</strong><p>Giữ đúng nội dung và mã thao tác trước khi tiếp tục chỉnh sửa.</p><div className={pageStyles.actions}><Button icon="reload" variant="secondary" disabled={busy||ended||!kinds.includes(pending.kind)} onClick={()=>void reconcile()}>Đối chiếu kết quả thao tác</Button><Button icon="send" disabled={busy||ended||!kinds.includes(pending.kind)} onClick={()=>void send(pending)}>Gửi lại đúng thao tác</Button></div></aside>}
  {!ended&&<><div className={pageStyles.filters}><label>Loại biểu mẫu<select aria-label="Loại biểu mẫu" value={kind} disabled={busy||!!pending||ended} onChange={e=>changeKind(e.target.value as FormKind)}>{kinds.map(k=><option key={k} value={k}>{FORM_KINDS[k]}</option>)}</select></label><Button icon="reload" variant="secondary" disabled={busy||ended} onClick={()=>{setError('');setReload(v=>v+1);}}>Tải lại danh sách</Button></div>
  {reading&&<p role="status">Đang đọc phiên biểu mẫu…</p>}
  {!editor?<section className={pageStyles.listPage} aria-label="Danh sách phiên biểu mẫu">{loading&&<p role="status">Đang tải biểu mẫu…</p>}{list&&!list.items.length&&<div className={pageStyles.emptyState}><h2>Chưa có biểu mẫu thuộc loại này</h2><p>Tạo biểu mẫu đầu tiên để cấu hình các thông tin cần thu thập.</p></div>}{!!list?.items.length&&<DataTable ariaLabel="Các phiên biểu mẫu" busy={loading}><thead><tr><th>Tên biểu mẫu</th><th>Phiên</th><th>Trạng thái</th><th>Cập nhật</th><th>Thao tác</th></tr></thead><tbody>{list.items.map(row=><tr key={row.id}><td data-label="Tên biểu mẫu"><strong>{row.name}</strong></td><td data-label="Phiên">{row.version}</td><td data-label="Trạng thái"><HocBongStatus tone={row.status==='PHAT_HANH'?'success':'warning'}>{row.status==='NHAP'?'Nháp':'Đã phát hành'}</HocBongStatus></td><td data-label="Cập nhật">{new Date(row.updatedAt).toLocaleString('vi-VN')}</td><td data-label="Thao tác"><Button icon={row.status==='NHAP'?'edit':'view'} variant="secondary" aria-label={'Mở biểu mẫu '+row.name} disabled={busy||!!pending||ended||reading} onClick={()=>void select(row.id)}>{row.status==='NHAP'?'Chỉnh sửa':'Xem biểu mẫu'}</Button></td></tr>)}</tbody></DataTable>}{list&&<PaginationBar page={{number:page,size:list.size,totalElements:list.totalElements,totalPages:Math.ceil(list.totalElements/list.size)}} disabled={loading||busy||!!pending||ended} onPageChange={setPage}/>}</section>:<section className={pageStyles.editorPage}>
   <div className={pageStyles.sectionHeading}><h2>Phiên {detail?.version??1}</h2><HocBongStatus tone={detail?.status==='PHAT_HANH'?'success':'warning'}>{detail?.status==='PHAT_HANH'?'Đã phát hành':'Bản nháp'}{dirty?' · Chưa lưu':''}</HocBongStatus></div>{detail?.status==='PHAT_HANH'&&<p className={pageStyles.status}>Phiên đã phát hành được giữ nguyên. Tạo phiên kế thừa để thay đổi nội dung.</p>}
    <div className={styles.editor}><div><label>Tên biểu mẫu<input aria-label="Tên biểu mẫu" value={editor.name} maxLength={200} disabled={!editable} onChange={e=>setEditor({...editor,name:e.target.value})}/></label></div>
    <div className={styles.fields}>{editor.fields.map((field,index)=><details className={styles.fieldDisclosure} key={field.code} open={expanded===field.code} onToggle={e=>{if(e.currentTarget.open&&expanded!==field.code)setExpanded(field.code);else if(!e.currentTarget.open&&expanded===field.code)setExpanded(null);}}><summary><span>Trường {index+1}: {field.label||'Chưa đặt nhãn'}</span><small>{FIELD_TYPES[field.type]}{field.required?' · Bắt buộc':''}</small></summary><fieldset className={styles.field} disabled={!editable}><legend className={styles.fieldLegend}>Trường {index+1}</legend>
     <div><label>Nhãn trường<input aria-label={`Nhãn trường ${index+1}`} value={field.label} maxLength={120} onChange={e=>patchField(index,{label:e.target.value})}/></label></div>
     <div className={styles.row}><label>Kiểu dữ liệu<select aria-label={`Kiểu trường ${index+1}`} value={field.type} onChange={e=>{const next=blankField(index+1,e.target.value as FieldType);patchField(index,{type:next.type,rules:next.rules,options:next.options});}}>{Object.entries(FIELD_TYPES).map(([value,label])=><option key={value} value={value}>{label}</option>)}</select></label><label>Hướng dẫn<input aria-label={`Hướng dẫn trường ${index+1}`} value={field.help} maxLength={500} onChange={e=>patchField(index,{help:e.target.value})}/></label></div>
     <label className={styles.check}><input type="checkbox" checked={field.required} onChange={e=>patchField(index,{required:e.target.checked})}/>Bắt buộc nhập</label>
     {['TEXT','TEXTAREA'].includes(field.type)&&<label>Độ dài tối đa<input type="number" min={1} max={4000} value={field.rules.maxLength??500} onChange={e=>patchField(index,{rules:{maxLength:Number(e.target.value)}})}/></label>}
     {field.type==='FILE'&&<label>Số PDF tối đa<input type="number" min={1} max={5} value={field.rules.maxFiles??1} onChange={e=>patchField(index,{rules:{maxFiles:Number(e.target.value)}})}/><small>Tối đa 10 MB mỗi PDF; tệp được tải ở bước nộp hồ sơ sau này.</small></label>}
     {(['NUMBER','DATE'].includes(field.type))&&<div className={styles.row}>{(field.type==='NUMBER'?['min','max']:['minDate','maxDate']).map((key,i)=><label key={key}>{i===0?'Giới hạn nhỏ nhất':'Giới hạn lớn nhất'}<input type={field.type==='DATE'?'date':'text'} inputMode={field.type==='NUMBER'?'decimal':undefined} value={field.rules[key]??''} onChange={e=>{const rules={...field.rules};if(e.target.value==='')delete rules[key];else rules[key]=e.target.value;patchField(index,{rules});}}/></label>)}</div>}
     {['SELECT','MULTISELECT'].includes(field.type)&&<div className={styles.options}>{field.options.map((option,i)=><div className={styles.option} key={i}><label>Giá trị lựa chọn {i+1}<input value={option.value} maxLength={64} onChange={e=>patchField(index,{options:field.options.map((o,n)=>n===i?{...o,value:e.target.value}:o)})}/></label><label>Nhãn lựa chọn {i+1}<input value={option.label} maxLength={200} onChange={e=>patchField(index,{options:field.options.map((o,n)=>n===i?{...o,label:e.target.value}:o)})}/></label><Button icon="delete" variant="secondary" tone="danger" onClick={()=>patchField(index,{options:field.options.filter((_,n)=>n!==i)})}>Xóa lựa chọn {i+1}</Button></div>)}<Button icon="create" variant="secondary" disabled={field.options.length>=100} onClick={()=>patchField(index,{options:[...field.options,{value:`lua_chon_${field.options.length+1}`,label:''}]})}>Thêm lựa chọn</Button></div>}
     <div className={styles.actions}><Button icon="previous" variant="secondary" disabled={index===0} aria-label={`Chuyển trường ${index+1} lên`} onClick={()=>moveField(index,-1)}>Lên</Button><Button icon="next" variant="secondary" disabled={index===editor.fields.length-1} aria-label={`Chuyển trường ${index+1} xuống`} onClick={()=>moveField(index,1)}>Xuống</Button><Button icon="delete" variant="secondary" tone="danger" onClick={()=>setEditor({...editor,fields:editor.fields.filter((_,i)=>i!==index)})}>Xóa trường {index+1}</Button></div>
    </fieldset></details>)}</div>
    <footer className={pageStyles.formFooter}>{(!detail||detail.status==='NHAP')&&<><Button icon="create" variant="secondary" disabled={!editable||editor.fields.length>=50} onClick={addField}>Thêm trường</Button><Button icon="save" disabled={!editable||!dirty} onClick={()=>start(detail?'update':'create')}>Lưu bản nháp</Button></>}<Button icon="view" variant="secondary" disabled={busy||ended} onClick={openPreview}>Xem trước biểu mẫu</Button>
     {detail?.status==='NHAP'&&<Button icon="check" disabled={locked||dirty} onClick={()=>setConfirmRelease(true)}>Phát hành</Button>}
     {detail?.status==='PHAT_HANH'&&<Button icon="create" disabled={locked} onClick={()=>start('inherit')}>Tạo phiên kế thừa</Button>}
     {detail&&<Button icon="reload" variant="secondary" disabled={busy||!!pending||ended} onClick={()=>void select(detail.id)}>Đối chiếu phiên hiện tại</Button>}
    </footer></div>
  </section>}</>}
  {confirmRelease&&<ModalDialog title="Phát hành biểu mẫu" onClose={()=>setConfirmRelease(false)} footer={<><Button icon="close" variant="secondary" onClick={()=>setConfirmRelease(false)}>Đóng</Button><Button icon="check" onClick={()=>{setConfirmRelease(false);start('release');}}>Xác nhận phát hành</Button></>}><p>Phát hành phiên {detail?.version} của “{editor?.name}”? Phiên này sẽ được giữ nguyên; khi cần thay đổi hãy tạo phiên kế thừa.</p></ModalDialog>}
  {preview&&<ModalDialog title="Xem trước biểu mẫu" size="lg" busy={checking} onClose={()=>{previewAbort.current?.abort();setChecking(false);setPreview(null);}} footer={<><Button icon="close" variant="secondary" disabled={checking} onClick={()=>setPreview(null)}>Đóng</Button><Button icon="check" disabled={checking||ended} onClick={()=>void check()}>Kiểm tra giá trị xem trước</Button></>}><div className={styles.panel}><p>Đây là bản xem trước, chưa tạo hồ sơ. Tệp được kiểm cục bộ và chưa tải lên.</p><FormRenderer fields={preview} values={values} files={files} issues={issues} disabled={checking||ended} onChange={(code,value)=>{setValues(current=>({...current,[code]:value}));setPreviewNotice('');}} onFiles={(code,value)=>{setFiles(current=>({...current,[code]:value}));setPreviewNotice('');}}/>{previewNotice&&<p role="status">{previewNotice}</p>}</div></ModalDialog>}
 </section>;
}
