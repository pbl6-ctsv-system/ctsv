import {useHocBongAction} from '../access/HocBongPermissions';
import {useEffect,useRef,useState} from 'react';
import type {FeaturePageProps} from '../../../shared/types/module';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {errorMessage} from '../../../shared/api/error-message';
import {Alert} from '../../../shared/ui/Alert';
import {HocBongButton as Button} from '../components/HocBongButton';
import {listRuleVersions,readRuleView} from '../api/rules';
import type {RuleVersionPage,RuleView} from '../types/rule';
import {RuleSummary} from '../components/RuleConfiguration';
import {QuyTacForm,type RuleFormMode} from './QuyTacForm';
import styles from './QuyTacPage.module.css';
import palette from '../HocBongWorkspace.module.css';

function selectionFromUrl(){
 const params=new URLSearchParams(window.location.search),id=params.get('phienQuyTacId');
 return params.getAll('phienQuyTacId').length>1||id!==null&&(!/^[1-9][0-9]{0,18}$/.test(id)||BigInt(id)>9223372036854775807n)?'invalid':id;
}
function writeSelection(id:string){
 const url=new URL(window.location.href);url.searchParams.set('phienQuyTacId',id);
 window.history.pushState(null,'',url.pathname+url.search);
}
export function QuyTacPage({client}:FeaturePageProps){
 const [format,setFormat]=useState<1|2>(2),[page,setPage]=useState(0),[selected,setSelected]=useState(selectionFromUrl);
 const [list,setList]=useState<RuleVersionPage|null>(null),[listError,setListError]=useState(''),[loading,setLoading]=useState(true),[reload,setReload]=useState(0);
 const [detail,setDetail]=useState<RuleView|null>(null),[detailError,setDetailError]=useState(''),[reading,setReading]=useState(false),[readAgain,setReadAgain]=useState(0);
 const [form,setForm]=useState<{mode:RuleFormMode;initial:RuleView|null;generation:number}|null>(null),[forbidden,setForbidden]=useState(false),[notice,setNotice]=useState('');
 const heading=useRef<HTMLHeadingElement>(null),alive=useRef(true),generation=useRef(0);
 const hydratedList=useRef<{format:1|2;page:number;reload:number;data:RuleVersionPage}|null>(null);
 const hydratedDetail=useRef<{id:string;again:number;data:RuleView}|null>(null);
 useEffect(()=>{alive.current=true;const back=()=>{generation.current++;setSelected(selectionFromUrl());setForm(null);setNotice('');};window.addEventListener('popstate',back);return()=>{alive.current=false;window.removeEventListener('popstate',back);};},[]);
 useEffect(()=>{
  if(forbidden)return;
  const ready=hydratedList.current;if(ready&&ready.format===format&&ready.page===page&&ready.reload===reload){hydratedList.current=null;setList(ready.data);setLoading(false);setListError('');return;}
  const abort=new AbortController();setLoading(true);setList(null);setListError('');
  void listRuleVersions(client,format,page,20,abort.signal).then(data=>{if(!abort.signal.aborted)setList(data);}).catch(e=>{if(!abort.signal.aborted){if(e instanceof ApiError&&e.status===403)setForbidden(true);setListError(errorMessage(e));}}).finally(()=>{if(!abort.signal.aborted)setLoading(false);});
  return()=>abort.abort();
 },[client,format,page,reload,forbidden]);
 useEffect(()=>{
  const ready=hydratedDetail.current;if(ready&&ready.id===selected&&ready.again===readAgain){hydratedDetail.current=null;setDetail(ready.data);setReading(false);setDetailError('');heading.current?.focus();return;}
  setDetail(null);setDetailError('');
  if(!selected||selected==='invalid'||forbidden){setReading(false);return;}
  const abort=new AbortController();setReading(true);
  void readRuleView(client,selected,abort.signal).then(value=>{if(!abort.signal.aborted){setDetail(value);heading.current?.focus();}}).catch(e=>{if(!abort.signal.aborted){if(e instanceof ApiError&&e.status===403)setForbidden(true);setDetailError(errorMessage(e));}}).finally(()=>{if(!abort.signal.aborted)setReading(false);});
  return()=>abort.abort();
 },[client,selected,readAgain,forbidden]);
 function choose(id:string){generation.current++;setSelected(id);writeSelection(id);setForm(null);setNotice('');}
 function openForm(mode:RuleFormMode,initial:RuleView|null){setNotice('');setForm({mode,initial,generation:++generation.current});}
 async function saved(view:RuleView,expectedGeneration:number){
  if(!alive.current||expectedGeneration!==generation.current)return;
  // Read both persisted detail/tag and list before reporting success, never repeat the write.
  const [current,rows]=await Promise.all([readRuleView(client,view.rule.id),listRuleVersions(client,2,0,20)]);
  if(!alive.current||expectedGeneration!==generation.current)return;
  hydratedList.current={format:2,page:0,reload:reload+1,data:rows};hydratedDetail.current={id:current.rule.id,again:readAgain+1,data:current};
  setFormat(2);setPage(0);setList(rows);setDetail(current);setSelected(current.rule.id);writeSelection(current.rule.id);setForm(null);
  setNotice('Đã tải lại phiên '+current.rule.version+' và cập nhật danh sách.');
  setReload(reload+1);setReadAgain(readAgain+1);
 }
 const canCreate=useHocBongAction(list,'rule.create','hocbong.kkht.config.manage'),canInherit=useHocBongAction(detail?.rule,'rule.inherit','hocbong.kkht.config.manage'),canUpdate=useHocBongAction(detail?.rule,'rule.update','hocbong.kkht.config.manage');
 const value=detail?.rule,locked=value?.formatVersion===1?'Quy tắc lịch sử chỉ được đọc. Chọn một phiên hiện hành để tạo phiên kế thừa.':
  value?.lockReason==='USED'?'Phiên đã áp dụng được giữ nguyên. Tạo phiên kế thừa để thay đổi quy định cho lần áp dụng tiếp theo.':
  value?.lockReason==='HAS_DESCENDANTS'?'Phiên đã có phiên con nên nội dung được giữ nguyên. Bạn có thể tạo thêm phiên kế thừa.':null;
 if(forbidden)return <section className={`${styles.workspace} ${palette.workspace}`}><h1>Quyết định và phiên quy tắc</h1><Alert>Bạn không có quyền quản lý quy tắc Học bổng.</Alert></section>;
 return <section className={`${styles.workspace} ${palette.workspace}`}>
  <header><h1>Quyết định và phiên quy tắc</h1><p className={styles.muted}>Đối chiếu quy định, kế thừa phiên và chuẩn bị nội dung áp dụng cho đợt xét.</p></header>
  {notice&&<p role="status" className={styles.notice}>{notice}</p>}
  <div className={styles.layout}>
   <section className={styles.panel} aria-label="Danh sách phiên quy tắc">
    <h2>Danh sách phiên</h2>
    <label>Danh mục<select aria-label="Danh mục" value={format} disabled={!!form} onChange={e=>{setFormat(Number(e.target.value) as 1|2);setPage(0);}}><option value="2">Quy tắc hiện hành</option><option value="1">Quy tắc lịch sử</option></select></label>
    <div className={styles.actions}><Button icon="reload" variant="secondary" disabled={loading||!!form} onClick={()=>setReload(n=>n+1)}>Làm mới danh mục</Button></div>
    {loading&&<p role="status">Đang tải danh mục phiên…</p>}
    {listError&&<Alert>{listError}</Alert>}
    {!loading&&list?.items.length===0&&<p role="status">Chưa có phiên trong danh mục này.</p>}
    {!loading&&list&&<><p className={styles.count}>{list.totalElements} phiên · Trang {page+1}</p>
     <div className={styles.list}>{list.items.map(row=><button key={row.id} type="button" className={styles.item} disabled={!!form} aria-pressed={selected===row.id} onClick={()=>choose(row.id)}>
      <span>{row.formatVersion===2?row.decisionNumber:'Quy tắc lịch sử'} · Phiên {row.version}</span>
      <span className={styles.muted}>{row.formatVersion===1?'Chỉ đọc':row.lockReason==='USED'?'Đã áp dụng':row.lockReason==='HAS_DESCENDANTS'?'Đã có phiên con':'Chưa áp dụng · có thể sửa'}</span>
     </button>)}</div>
     {list.totalElements>20&&<div className={styles.actions}><Button icon="previous" variant="secondary" disabled={!!form||page===0} onClick={()=>setPage(n=>n-1)}>Trang trước</Button><Button icon="next" variant="secondary" disabled={!!form||(page+1)*20>=list.totalElements||((page+1)*20>100000)} onClick={()=>setPage(n=>n+1)}>Trang sau</Button></div>}
     {canCreate&&format===2&&list.totalElements===0&&!form&&<Button icon="create" onClick={()=>openForm('bootstrap',null)}>Chuẩn bị bộ quy tắc 1414</Button>}
    </>}
   </section>
   {form?<QuyTacForm canWrite={form.mode==='bootstrap'?canCreate:form.mode==='edit'?canUpdate:canInherit} client={client} {...form} onCancel={()=>{generation.current++;setForm(null);setReload(n=>n+1);setReadAgain(n=>n+1);}} onSaved={view=>saved(view,form.generation)} onForbidden={()=>setForbidden(true)}/>:<section className={styles.panel} aria-label="Chi tiết phiên quy tắc">
    <h2 ref={heading} tabIndex={-1}>Chi tiết phiên</h2>
    {!selected&&<p>Chọn một phiên trong danh sách để xem nội dung hoặc tạo phiên kế thừa.</p>}
    {selected==='invalid'&&<Alert>Đường dẫn phiên quy tắc không hợp lệ. Chọn lại phiên trong danh sách.</Alert>}
    {reading&&<p role="status">Đang đọc nội dung phiên…</p>}
    {detailError&&<><Alert>{detailError}</Alert><Button icon="reload" variant="secondary" onClick={()=>setReadAgain(n=>n+1)}>Tải lại</Button></>}
    {value&&!reading&&<><RuleSummary rule={value}/>
     {value.formatVersion===2&&value.parentVersionId&&<Button variant="secondary" onClick={()=>choose(value.parentVersionId!)}>Xem phiên cha</Button>}
     {locked&&<p className={styles.lock}>{locked}</p>}
     {canInherit&&value.formatVersion===2&&<div className={styles.actions}><Button icon="create" onClick={()=>openForm('inherit',detail)}>Tạo phiên kế thừa</Button>{canUpdate&&value.editable&&<Button icon="edit" variant="secondary" onClick={()=>openForm('edit',detail)}>Sửa phiên</Button>}</div>}
    </>}
   </section>}
  </div>
 </section>;
}
