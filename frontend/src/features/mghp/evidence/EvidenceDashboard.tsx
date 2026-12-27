import {ActionFeedback} from '../../../shared/ui/Feedback';
import {useMghpCan} from '../api/MghpPermissions';
import {useEffect,useState,type FormEvent} from 'react';
import {dateTime} from '../presentation.mjs';
import {errorMessage} from '../../../shared/api/error-message';
import {Badge,day} from './EvidenceShared';
import {stateLabels,outcomeLabels,workState,paperSignal,registeredPolicyVersion} from './model.mjs';
import type {Api,Go,Row,Run} from './types';
import css from './Evidence.module.css';
export function EvidenceDashboard({api,own,go,busy,run,failed}:{api:Api;own:boolean;go:Go;busy:boolean;run:Run;failed:(e:unknown)=>void}){
 const canAdjust=useMghpCan('mghp.record.adjust');
 const [data,setData]=useState<Row|null>(null),[options,setOptions]=useState<Row>({semesters:[],types:[],policies:[]}),[loading,setLoading]=useState(true);
 const [group,setGroup]=useState(false),[page,setPage]=useState(0),[filter,setFilter]=useState({semesterId:'',policyCode:'',state:''}),[retry,setRetry]=useState(0),[scanSummary,setScanSummary]=useState<{message:string;warning:boolean}|null>(null);
 useEffect(()=>{if(own)return;const abort=new AbortController();void api.read('/minh-chung/tuy-chon',abort.signal).then(r=>{if(!abort.signal.aborted)setOptions(r.data);}).catch(e=>{if(!abort.signal.aborted)failed(e);});return()=>abort.abort();},[api,own,failed,retry]);
 useEffect(()=>{const abort=new AbortController();setLoading(true);const params=new URLSearchParams({page:String(page),size:'20'});
  if(!own)for(const [key,value] of Object.entries(filter))if(value&&(group?['q','semesterId','state'].includes(key):true))params.set(key,value);
  void api.read((own?'/toi/minh-chung':group?'/minh-chung/yeu-cau':'/minh-chung/nghia-vu')+'?'+params,abort.signal).then(r=>{if(!abort.signal.aborted)setData(r.data);}).catch(e=>{if(!abort.signal.aborted)failed(e);}).finally(()=>{if(!abort.signal.aborted)setLoading(false);});return()=>abort.abort();
 },[api,own,group,page,filter,retry,failed]);
 function change(key:string,value:string){setFilter(f=>({...f,[key]:value}));setPage(0);}
 const total=Number(data?.totalElements??0),counts=Object.fromEntries((data?.counts??[]).map((c:Row)=>[c.status,Number(c.total)]));
 return <>
  {!own&&!group&&<div className={css.stats}>{['needed','waiting','verification','satisfied','unsatisfied'].map(state=><button key={state} onClick={()=>change('state',filter.state===state?'':state)} aria-pressed={filter.state===state}><span>{stateLabels[state]}</span><strong>{loading?'—':counts[state]??0}</strong></button>)}</div>}
  <section className={css.card} aria-busy={loading}>
   <div className={css.head}><h2>{own?'Yêu cầu dành cho bạn':group?'Yêu cầu bổ sung':'Công việc cần xử lý'}</h2>
    {!own&&<div className={css.actions}><button onClick={()=>{setGroup(g=>!g);setPage(0);setFilter(f=>({...f,state:''}));}}>{group?'Xem theo giấy':'Nhóm theo yêu cầu'}</button><button disabled={!canAdjust} className={css.primary} onClick={()=>go('create')}>+ Ghi nhận cập nhật giấy</button></div>}
   </div>
   {!own&&<div className={css.filters}>
    <label>Học kỳ<select value={filter.semesterId} onChange={e=>change('semesterId',e.target.value)}><option value="">Tất cả học kỳ</option>{options.semesters.map((s:Row)=><option key={s.id} value={s.id}>{s.academicYear??'Chưa rõ năm'} · {s.name}</option>)}</select></label>
    {!group&&<label>Diện MGHP<select value={filter.policyCode} onChange={e=>change('policyCode',e.target.value)}><option value="">Tất cả diện</option>{options.policies.map((p:Row)=><option value={p.code} key={p.id}>{p.code} · {p.name}</option>)}</select></label>}
    <label>Tình trạng<select value={filter.state} onChange={e=>change('state',e.target.value)}><option value="">Tất cả tình trạng</option>{(group?['open','responded','expired','completed','cancelled']:['needed','waiting','verification','overdue','expiring','paper_expired','missing_dates','satisfied','unsatisfied']).map(state=><option key={state} value={state}>{stateLabels[state]}</option>)}</select></label>
   </div>}
   {!own&&canAdjust&&filter.semesterId&&<div className={css.actions}><button disabled={busy} onClick={()=>void run(async()=>{setScanSummary(null);let cursor:string|null=null;let created=0,processed=0,missing=0;do{const r=await api.write('/minh-chung/ra-soat',cursor?{semesterId:filter.semesterId,afterRootId:cursor,size:50}:{semesterId:filter.semesterId});created+=r.data.created;processed+=r.data.processed;missing+=r.data.missingRuleConfiguration;cursor=r.data.nextRootId;}while(cursor);setScanSummary({message:`Đã rà soát ${processed} hồ sơ, ghi nhận ${created} công việc. Chưa gửi yêu cầu cho sinh viên.${missing?` Có ${missing} hồ sơ chưa có quy tắc từng giấy; kiểm tra cấu hình quy tắc hoặc ghi nhận thủ công.`:''}`,warning:missing>0});setRetry(n=>n+1);})}>Rà soát giấy đến kỳ</button><span className={css.muted}>Chỉ dùng quy tắc từng loại giấy đã được cấu hình.</span></div>}
   {scanSummary&&<ActionFeedback tone={scanSummary.warning?'warning':'success'}>{scanSummary.message}</ActionFeedback>}
   {loading?<p role="status">Đang tải công việc…</p>:!data?.items.length?<div className={css.empty}><h3>{own?'Bạn chưa có yêu cầu bổ sung':'Chưa có công việc phù hợp'}</h3><p>{own?'Khi chuyên viên yêu cầu cập nhật giấy tờ, bạn có thể xem nội dung và gửi phản hồi tại đây.':'Thử đổi bộ lọc hoặc ghi nhận cập nhật cho một hồ sơ đã công bố.'}</p><button onClick={()=>{setFilter({semesterId:'',policyCode:'',state:''});setRetry(n=>n+1);}}>Đọc lại danh sách</button></div>:own?<ul className={css.personalRequests}>{data.items.map((row:Row)=><li key={row.id}>
    <div className={css.bar}><Badge state={row.status}/><span className={css.muted}>{row.policyCode}</span></div>
    <h3>{row.typeName??row.reason}</h3>{row.typeName&&<p>{row.reason}</p>}
    <dl className={css.meta}><div><dt>Hồ sơ</dt><dd>{row.applicationCode??row.studentName??'Hồ sơ MGHP'}{row.studentCode?' · '+row.studentCode:''}</dd></div><div><dt>Học kỳ</dt><dd>{row.semesterName} · {row.academicYear}</dd></div><div><dt>Hạn bổ sung</dt><dd>{row.deadline?dateTime(row.deadline):row.neededBy?day(row.neededBy):'Chưa phát hành'}</dd></div>{row.itemCount!=null&&<div><dt>Giấy cần bổ sung</dt><dd>{row.itemCount} loại giấy</dd></div>}</dl>
    {row.expiresOn&&<p className={css.muted}>Giấy hết hạn: {day(row.expiresOn)}</p>}{row.outcome&&<p>{outcomeLabels[row.outcome]}</p>}
    <div className={css.personalRequestFoot}><button onClick={()=>go('request',row.id)}>Xem yêu cầu →</button></div>
   </li>)}</ul>:<div className={css.scroll}><table className={css.table}><thead><tr><th>Sinh viên / Hồ sơ</th><th>{group?'Yêu cầu':'Giấy tờ cần xử lý'}</th><th>Học kỳ</th><th>Tình trạng</th><th>Hạn / Mốc rà soát</th><th>Thao tác</th></tr></thead><tbody>{data.items.map((row:Row)=><tr key={row.id}>
    <td><strong>{row.studentName??row.applicationCode}</strong>{row.studentCode&&<small>{row.studentCode}</small>}<small>{row.policyCode??''}</small></td>
    <td><strong>{row.typeName??row.reason}</strong>{row.itemCount!=null?<small>{row.itemCount} loại giấy</small>:<small>{row.reason}</small>}{!own&&!group&&paperSignal(row,data?.today)&&<small>{stateLabels[paperSignal(row,data?.today)!]}</small>}</td>
    <td>{row.semesterName}<small>{row.academicYear}</small></td>
    <td><Badge state={own||group?row.status:workState(row)}/>{row.outcome&&<small>{outcomeLabels[row.outcome]}</small>}</td>
    <td>{row.deadline?dateTime(row.deadline):row.neededBy?day(row.neededBy):'Chưa phát hành'}{row.expiresOn&&<small>Giấy hết hạn: {day(row.expiresOn)}</small>}</td>
    <td><button onClick={()=>go(own||group?'request':'duty',row.id)}>{own?'Xem yêu cầu':'Mở công việc'}</button></td>
   </tr>)}</tbody></table></div>}
   <div className={css.footer}><span className={css.muted}>{total?`${page*20+1}–${Math.min((page+1)*20,total)} / ${total}`:'0 kết quả'}</span><div className={css.actions}><button disabled={loading||page===0} onClick={()=>setPage(p=>p-1)}>← Trang trước</button><span>Trang {page+1}</span><button disabled={loading||(page+1)*20>=total} onClick={()=>setPage(p=>p+1)}>Trang tiếp →</button></div></div>
  </section>
 </>;
}
export function EvidenceCreate({api,go,busy,run}:{api:Api;go:Go;busy:boolean;run:Run}){
 const [options,setOptions]=useState<Row>({applications:[],semesters:[]}),[q,setQ]=useState(''),[root,setRoot]=useState(''),[term,setTerm]=useState(''),[reason,setReason]=useState(''),[loading,setLoading]=useState(true),[readError,setReadError]=useState('');
 async function search(signal?:AbortSignal){setLoading(true);setReadError('');try{const selectedRoot=new URLSearchParams(location.search).get('ho-so');const query=new URLSearchParams();if(q)query.set('q',q);if(selectedRoot&&/^[1-9]\d*$/.test(selectedRoot)&&!q)query.set('applicationId',selectedRoot);const r=await api.read('/minh-chung/tuy-chon'+(query.size?'?'+query:''),signal);if(signal?.aborted)return;setOptions(r.data);if(selectedRoot&&r.data.applications.some((a:Row)=>a.id===selectedRoot))setRoot(selectedRoot);}catch(e){if(!signal?.aborted)setReadError(errorMessage(e));}finally{if(!signal?.aborted)setLoading(false);}}
 useEffect(()=>{const abort=new AbortController();void search(abort.signal);return()=>abort.abort();},[api]);
 const selected=options.applications.find((a:Row)=>a.id===root);
 const policy=selected?.policyVersionId;
 const existing=options.applications.find((a:Row)=>a.id===root)?.contexts?.find((c:Row)=>c.semesterId===term);
 async function submit(e:FormEvent){e.preventDefault();await run(async()=>{if(!root||!term)throw new Error('Chọn hồ sơ và học kỳ trước khi tiếp tục.');const registered=registeredPolicyVersion(selected);const [source,pv]=await Promise.all([api.read('/ho-so/'+root),api.read('/phien-ban-chinh-sach/'+registered)]);
  const r=await api.write('/ho-so/'+root+'/ngu-canh-minh-chung',{semesterId:term,scopeCode:pv.data.scopeCode,policyVersionId:registered,roundId:null,reason:reason.trim()},source.tag);go('context',r.data.id);});}
 return <section className={css.card}><h2>Ghi nhận cập nhật giấy</h2>
  {loading&&<p role="status">Đang tải hồ sơ và học kỳ…</p>}
  {readError&&<div role="alert"><p>{readError}</p><button type="button" disabled={loading||busy} onClick={()=>void search()}>Tải lại danh sách hồ sơ</button></div>}
  {(options.applications.length===50||q)&&<form onSubmit={e=>{e.preventDefault();void search();}} className={css.actions}><label>MSSV hoặc họ tên<input value={q} onChange={e=>setQ(e.target.value)} placeholder="Tìm hồ sơ đã công bố"/></label><button disabled={busy||loading}>Tìm hồ sơ</button></form>}
  <form onSubmit={submit} className={css.stack}><fieldset disabled={busy||loading}><div className={css.createFields}>
   <label>Hồ sơ gốc<select required value={root} onChange={e=>setRoot(e.target.value)}><option value="">Chọn hồ sơ</option>{options.applications.map((r:Row)=><option key={r.id} value={r.id}>{r.studentCode} · {r.studentName} · {r.policyCode} · {r.code}</option>)}</select></label>
   <label>Học kỳ cần cập nhật<select required value={term} onChange={e=>setTerm(e.target.value)}><option value="">Chọn học kỳ</option>{options.semesters.map((s:Row)=><option key={s.id} value={s.id}>{s.academicYear??'Chưa rõ năm'} · {s.name}</option>)}</select></label>
  </div><label>Lý do cập nhật<textarea required maxLength={4000} value={reason} onChange={e=>setReason(e.target.value)} placeholder="Ví dụ: cập nhật giấy cho học kỳ mới"/></label></fieldset>
  {existing&&<p className={css.notice}>Hồ sơ đã có công việc trong học kỳ này. Mở lại để tiếp tục xử lý.</p>}
  {options.applications.length===50&&<p className={css.muted}>Đang hiển thị tối đa 50 hồ sơ. Tìm theo MSSV để thu hẹp kết quả.</p>}
  <div className={css.actions}><button type="button" onClick={()=>go('dashboard')}>Quay lại</button>{existing?<button type="button" className={css.primary} disabled={busy} onClick={()=>go('context',existing.id)}>Mở công việc đã có →</button>:<button className={css.primary} disabled={busy||!root||!term||!policy}>Tiếp tục chọn giấy →</button>}</div></form>
 </section>;
}
