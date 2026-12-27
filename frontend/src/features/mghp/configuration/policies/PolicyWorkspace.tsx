import {ActionFeedback} from '../../../../shared/ui/Feedback';
import {useMghpCan} from '../../api/MghpPermissions';
import {useEffect,useRef,useState} from 'react';
import {Icon} from '../../../../shared/ui/Icon';
import type {AuthClient} from '../../../../shared/types/api';
import {ApiError} from '../../../../shared/auth/auth-client.mjs';
import {errorMessage} from '../../../../shared/api/error-message';
import {Alert} from '../../../../shared/ui/Alert';
import {PolicyDialog} from './PolicyDialog';
import {PolicyVersionEditor} from './PolicyVersionEditor';
import {BASE,editable,deletable,rootContent,versionPath,availabilityLabel,percentInput} from './model.mjs';
import {newVersionForm} from './editor-model.mjs';
import styles from './PolicyWorkspace.module.css';
type Item=Record<string,any>;type Value={data:Item;tag:string};
function failure(e:unknown){if(e instanceof ApiError){const messages:Record<string,string>={POLICY_UNFINISHED_ROUND:'Không thể sửa: còn đợt liên quan chưa Hoàn tất. Hãy đọc lại thông tin để xem đợt đang sử dụng.',POLICY_CODE_CONFLICT:'Mã chính sách đã tồn tại. Hãy dùng mã khác.',POLICY_REFERENCED:'Mục này đã có tham chiếu nên không thể xóa. Hãy đọc lại dữ liệu và dùng Ngừng sử dụng nếu phù hợp.',POLICY_REVISION_CHANGED:'Nội dung đã có revision mới. Hãy mở lại phiên bản trước khi chọn cho đợt.',VERSION_CONFLICT:'Dữ liệu đã thay đổi. Nội dung đang nhập vẫn được giữ; quay lại và mở bản mới để đối chiếu trước khi lưu.',PRECONDITION_REQUIRED:'Thiếu thông tin phiên bản dữ liệu. Hãy mở lại mục này trước khi thao tác.',POLICY_NOT_READY:'Chưa đủ cấu hình hoặc căn cứ để lưu. Kiểm tra thời gian hiệu lực, chu kỳ, điều kiện và bộ giấy.',POLICY_INACTIVE:'Chính sách đã ngừng sử dụng cho lựa chọn mới.',FORBIDDEN:'Bạn không có quyền quản lý chính sách MGHP.'};return messages[e.code]??errorMessage(e);}return errorMessage(e);}
function selection(policy?:string,version?:number){const u=new URL(window.location.href);u.searchParams.delete('policyId');u.searchParams.delete('policyVersion');if(policy)u.searchParams.set('policyId',policy);if(version!=null)u.searchParams.set('policyVersion',String(version));window.history.replaceState(null,'',u);}
export function PolicyWorkspace({client}:{client:AuthClient}){
 const canManage=useMghpCan('mghp.config.manage');
 const[items,setItems]=useState<Item[]|null>(null),[root,setRoot]=useState<Value|null>(null),[versions,setVersions]=useState<Item[]>([]),[record,setRecord]=useState<Value|null>(null),[editor,setEditor]=useState(false),[dialog,setDialog]=useState<{mode:'create'|'edit'|'delete'|'retire';value:Value;kind:'root'|'version'}|null>(null);
 const[q,setQ]=useState(''),[status,setStatus]=useState('all'),[loading,setLoading]=useState(false),[error,setError]=useState(''),[success,setSuccess]=useState('');const generation=useRef(0),running=useRef(false);
 const [initialContent,setInitialContent]=useState<Item|null>(null);
 async function read(url:string,signal?:AbortSignal):Promise<Value>{const r=await client.request(url,{signal});return {data:await r.json(),tag:r.headers.get('ETag')??''};}
 async function catalog(signal?:AbortSignal){const r=await client.request(BASE,{signal});const data=await r.json();setItems(data);}
 async function detail(id:string,ticket:number){const [r,v]=await Promise.all([read(BASE+'/'+id),client.request(BASE+'/'+id+'/phien-ban').then(r=>r.json())]);if(generation.current!==ticket)return;setRoot(r);setVersions(v);setEditor(false);setRecord(null);selection(id);}
 async function run(action:()=>Promise<void>){if(running.current)return;running.current=true;setLoading(true);setError('');setSuccess('');try{await action();}catch(e){setError(failure(e));if(e instanceof ApiError&&e.status===403){setItems(null);setRoot(null);}}finally{running.current=false;setLoading(false);}}
 useEffect(()=>{const abort=new AbortController(),ticket=++generation.current;const u=new URL(window.location.href),id=u.searchParams.get('policyId'),number=u.searchParams.get('policyVersion');setLoading(true);void (async()=>{await catalog(abort.signal);if(id&&/^[1-9]\d*$/.test(id)){const [r,v]=await Promise.all([read(BASE+'/'+id,abort.signal),client.request(BASE+'/'+id+'/phien-ban',{signal:abort.signal}).then(r=>r.json())]);if(generation.current!==ticket)return;setRoot(r);setVersions(v);if(number&&/^[1-9]\d*$/.test(number)){const version=await read(versionPath(id,Number(number)),abort.signal);if(generation.current===ticket){setRecord(version);setEditor(true);}}}})().catch(e=>{if(!abort.signal.aborted)setError(failure(e));}).finally(()=>{if(!abort.signal.aborted)setLoading(false);});return()=>abort.abort();},[client]);
 function back(){++generation.current;setRecord(null);setEditor(false);setRoot(null);setError('');setSuccess('');selection();}
 async function openRoot(id:string){const ticket=++generation.current;await run(()=>detail(id,ticket));}
 async function openVersion(number:number){if(!root)return;const ticket=++generation.current;await run(async()=>{const v=await read(versionPath(root.data.id,number));if(ticket!==generation.current)return;setRecord(v);setEditor(true);selection(root.data.id,number);});}
 async function newVersion(){
  if(!root)return;
  const selectedRoot=root;
  const ticket=++generation.current;
  await run(async()=>{
   const latest=versions.reduce<Item|null>((result,item)=>!result||item.version>result.version?item:result,null);
   const previous=latest?(await read(versionPath(selectedRoot.data.id,latest.version))).data.content:{};
   if(ticket!==generation.current)return;
   setInitialContent(newVersionForm(selectedRoot.data,previous));
   setRecord(null);setEditor(true);selection(selectedRoot.data.id);
  });
 }
 async function rootDialog(id:string,mode:'edit'|'delete'|'retire'){await run(async()=>{const value=await read(BASE+'/'+id);if(mode==='edit'&&!editable(value.data))throw new Error('Chính sách còn đợt chưa Hoàn tất nên không được sửa.');if(mode==='delete'&&!deletable(value.data))throw new Error('Chính sách đã được sử dụng hoặc có dữ liệu tham chiếu nên không thể xóa.');setDialog({mode,value,kind:'root'});});}
 async function versionDialog(v:Item,mode:'delete'|'retire'){if(!root)return;await run(async()=>{const value=await read(versionPath(root.data.id,v.version));if(mode==='delete'&&!deletable(value.data))throw new Error('Phiên bản đã được sử dụng hoặc có dữ liệu tham chiếu nên không thể xóa.');setDialog({mode,value,kind:'version'});});}
 async function command(url:string,method:string,tag?:string,body?:Item){return client.request(url,{method,headers:{...(body?{'Content-Type':'application/json'}:{}),...(tag?{'If-Match':tag}:{})},...(body?{body:JSON.stringify(body)}:{})});}
 async function submitDialog(content:Item){if(!dialog)return;try{const {mode,value,kind}=dialog,id=value.data.id;let nextId=root?.data.id;
  if(mode==='create'){const r=await command(BASE,'POST',undefined,rootContent(content));const data=await r.json();nextId=data.id;}
  else if(kind==='root'){if(mode==='edit')await command(BASE+'/'+id,'PUT',value.tag,rootContent(content));else await command(BASE+'/'+id+(mode==='retire'?'/ngung-su-dung':''),mode==='retire'?'POST':'DELETE',value.tag);if(mode==='delete'&&root?.data.id===id)nextId=null;}
  else{if(!root)return;await command(versionPath(root.data.id,value.data.version)+(mode==='retire'?'/ngung-su-dung':''),mode==='retire'?'POST':'DELETE',value.tag);}
  setDialog(null);await catalog();if(nextId){await detail(nextId,++generation.current);}else back();setSuccess(mode==='delete'?'Đã xóa mục chưa sử dụng.':mode==='retire'?'Đã ngừng sử dụng cho lựa chọn mới; lịch sử vẫn được giữ.':'Đã lưu chính sách.');
 }catch(e){throw new Error(failure(e));}}
 async function saveVersion(content:Item){if(!root)return;try{const path=record?versionPath(root.data.id,record.data.version):BASE+'/'+root.data.id+'/phien-ban';await command(path,record?'PUT':'POST',record?.tag??root.tag,content);await Promise.all([catalog(),detail(root.data.id,++generation.current)]);setSuccess('Đã lưu trực tiếp nội dung phiên bản.');}catch(e){throw new Error(failure(e));}}
 const filtered=(items??[]).filter(p=>(p.code+' '+p.name).toLocaleLowerCase('vi').includes(q.trim().toLocaleLowerCase('vi'))&&(status==='all'||p.active===(status==='active')));
 return <section className={styles.workspace} aria-busy={loading}>
  {error&&<Alert>{error}</Alert>}{success&&<ActionFeedback>{success}</ActionFeedback>}{loading&&<p role="status">Đang tải chính sách…</p>}
  {!items&&!loading&&<><h1>Chính sách MGHP</h1><button onClick={()=>void run(()=>catalog())}>Thử lại</button></>}
  {items&&!root&&<>
   <header className={styles.title}><div><h1>Chính sách MGHP</h1><p className={styles.muted}>{items.length} chính sách</p></div><button className={styles.primary} disabled={loading||!canManage} onClick={()=>setDialog({mode:'create',value:{data:{},tag:''},kind:'root'})}><Icon name="plus" size={16}/>Thêm chính sách</button></header>
   <div className={styles.panel+' '+styles.panelFlush}>
    <div className={styles.filters}><label>Tìm chính sách<input type="search" placeholder="Nhập mã hoặc tên chính sách…" value={q} onChange={e=>setQ(e.target.value)}/></label><label>Trạng thái<select aria-label="Trạng thái chính sách" value={status} onChange={e=>setStatus(e.target.value)}><option value="all">Tất cả trạng thái</option><option value="active">Đang sử dụng</option><option value="inactive">Ngừng sử dụng</option></select></label><span className={styles.resultCount}>{filtered.length} kết quả</span></div>
    {filtered.length>0?<div className={styles.tableWrap}><table><thead><tr><th>Mã chính sách</th><th>Tên chính sách</th><th>Phiên bản</th><th>Trạng thái</th><th>Thao tác</th></tr></thead><tbody>{filtered.map(p=><tr key={p.id}>
     <td><span className={styles.code}>{p.code}</span></td><td><strong>{p.name}</strong>{!editable(p)&&<small>Đang được áp dụng trong đợt chưa hoàn tất</small>}</td><td>{p.versionCount} phiên bản</td><td><span className={styles.badge} data-state={p.active===false?'inactive':p.selectable===false?'blocked':'active'}>{availabilityLabel(p)}</span></td>
     <td><div className={styles.actions}><button onClick={()=>void openRoot(p.id)} disabled={loading}>Xem phiên bản<Icon name="chevron" size={14}/></button><button disabled={loading||!canManage||!editable(p)} title={!editable(p)?'Còn đợt liên quan chưa hoàn tất.':undefined} onClick={()=>void rootDialog(p.id,'edit')}><Icon name="pencil" size={14}/>Sửa</button><button className={styles.danger} disabled={loading||!canManage||!deletable(p)} title={!deletable(p)?'Đã được sử dụng hoặc có dữ liệu tham chiếu.':undefined} onClick={()=>void rootDialog(p.id,'delete')}>Xóa chính sách</button>{p.active!==false&&<button disabled={loading||!canManage} onClick={()=>void rootDialog(p.id,'retire')}>Ngừng sử dụng</button>}</div></td>
    </tr>)}</tbody></table></div>:<div className={styles.empty}><Icon name="book" size={34}/><h3>{items.length?'Không tìm thấy chính sách':'Chưa có chính sách MGHP'}</h3><p>{items.length?'Thử đổi từ khóa hoặc trạng thái.':'Thêm chính sách để cấu hình mức hưởng và giấy tờ cần nộp.'}</p></div>}
   </div>
  </>}
  {root&&!editor&&<>
   <div className={styles.toolbar}><button className={styles.backLink} onClick={back}><Icon name="chevron-left" size={16}/>Về danh sách chính sách</button><div className={styles.actions}><button disabled={loading||!canManage||!editable(root.data)} onClick={()=>void rootDialog(root.data.id,'edit')}><Icon name="pencil" size={14}/>Sửa chính sách</button><button className={styles.danger} disabled={loading||!canManage||!deletable(root.data)} title={!deletable(root.data)?'Đã được sử dụng hoặc có dữ liệu tham chiếu.':undefined} onClick={()=>void rootDialog(root.data.id,'delete')}>Xóa chính sách</button>{root.data.active!==false&&<button disabled={loading||!canManage} onClick={()=>void rootDialog(root.data.id,'retire')}>Ngừng sử dụng</button>}{canManage&&root.data.active!==false&&<button className={styles.primary} disabled={loading} onClick={()=>void newVersion()}><Icon name="plus" size={16}/>Thêm phiên bản</button>}</div></div>
   <header className={styles.title}><div><h1>{root.data.name}</h1><p className={styles.muted}><span className={styles.code}>{root.data.code}</span> · {versions.length} phiên bản</p></div><span className={styles.badge} data-state={root.data.active===false?'inactive':'active'}>{availabilityLabel(root.data)}</span></header>
   {!editable(root.data)&&<p className={styles.note} data-tone="warning">Chưa thể chỉnh sửa. Chính sách đang được dùng trong: {(root.data.unfinishedRounds??[]).map((r:Item)=>r.name||r.code).join('; ')}.</p>}
   <div className={styles.panel+' '+styles.panelFlush}><div className={styles.tableHeading}><h2>Phiên bản áp dụng</h2><span className={styles.muted}>Mức hưởng, thời gian hiệu lực và quy định</span></div>
    {versions.length>0?<div className={styles.tableWrap}><table><thead><tr><th>Phiên bản</th><th>Tên phiên bản</th><th>Miễn giảm</th><th>Thời gian hiệu lực</th><th>Tình trạng</th><th>Thao tác</th></tr></thead><tbody>{versions.map(v=><tr key={v.configurationId??v.id}><td><span className={styles.code}>Bản {v.version}</span></td><td><strong>{v.name}</strong></td><td><strong>{percentInput(v.rate)}%</strong></td><td>{v.effectiveFrom??'Chưa có ngày'}<small>Đến {v.effectiveUntil??'khi có thay đổi'}</small></td><td><span className={styles.badge} data-state={v.active===false?'inactive':v.selectable===false?'blocked':'active'}>{availabilityLabel(v)}</span><small>{editable(v)?'Có thể chỉnh sửa':'Đang áp dụng · chỉ xem'}</small></td><td><div className={styles.actions}><button onClick={()=>void openVersion(v.version)} disabled={loading}>Xem phiên bản<Icon name="chevron" size={14}/></button><button className={styles.danger} disabled={loading||!canManage||!deletable(v)} title={!deletable(v)?'Đã được sử dụng hoặc có dữ liệu tham chiếu.':undefined} onClick={()=>void versionDialog(v,'delete')}>Xóa phiên bản</button>{v.active!==false&&<button disabled={loading||!canManage} onClick={()=>void versionDialog(v,'retire')}>Ngừng sử dụng</button>}</div></td></tr>)}</tbody></table></div>:<div className={styles.empty}><Icon name="layers" size={34}/><h3>Chưa có phiên bản áp dụng</h3><p>Mỗi phiên bản quy định mức hưởng, điều kiện và giấy tờ.</p>{canManage&&root.data.active!==false&&<button className={styles.primary} disabled={loading} onClick={()=>void newVersion()}>Thêm phiên bản đầu tiên</button>}</div>}
   </div>
  </>}
  {root&&editor&&<PolicyVersionEditor key={root.data.id+':'+(record?.data.version??'new')+':'+(record?.tag??'')} root={root.data} record={record?.data??null} initialContent={initialContent} onBack={()=>{const id=root.data.id;selection(id);void run(()=>detail(id,++generation.current));}} onSave={saveVersion}/>}
  {dialog&&canManage&&<PolicyDialog key={dialog.mode+':'+dialog.value.data.id+':'+dialog.value.data.version} mode={dialog.mode} value={dialog.value.data} onClose={()=>setDialog(null)} onSubmit={submitDialog}/>}
 </section>;
}
