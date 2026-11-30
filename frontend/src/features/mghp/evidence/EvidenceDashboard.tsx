import {useEffect,useState,type FormEvent} from 'react';
import {dateTime} from '../presentation.mjs';
import {Badge,day} from './EvidenceShared';
import {stateLabels,outcomeLabels,workState,paperSignal} from './model.mjs';
import type {Api,Go,Row,Run} from './types';
import css from './Evidence.module.css';
export function EvidenceDashboard({api,own,go,busy,run,failed}:{api:Api;own:boolean;go:Go;busy:boolean;run:Run;failed:(e:unknown)=>void}){
 const [data,setData]=useState<Row|null>(null),[options,setOptions]=useState<Row>({semesters:[],types:[],policies:[]}),[loading,setLoading]=useState(true);
 const [group,setGroup]=useState(false),[page,setPage]=useState(0),[q,setQ]=useState(''),[filter,setFilter]=useState({q:'',semesterId:'',typeId:'',policyCode:'',state:'',due:''}),[retry,setRetry]=useState(0),[scanSummary,setScanSummary]=useState('');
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
   <div className={css.head}><div><h2>{own?'Yêu cầu dành cho bạn':group?'Theo yêu cầu bổ sung':'Công việc cần theo dõi'}</h2><p className={css.muted}>{own?'Mỗi yêu cầu gửi một phản hồi chính thức. Bạn có thể báo giấy chưa cung cấp.':group?'Một yêu cầu có thể gồm nhiều giấy, cùng một học kỳ và hạn nộp.':'Mỗi dòng là một nghĩa vụ. Các kết quả bên dưới áp dụng trên toàn MGHP.'}</p></div>
    {!own&&<div className={css.actions}><button onClick={()=>{setGroup(g=>!g);setPage(0);setFilter(f=>({...f,state:''}));}}>{group?'Xem từng nghĩa vụ':'Nhóm theo yêu cầu'}</button><button className={css.primary} onClick={()=>go('create')}>+ Ghi nhận cập nhật giấy</button></div>}
   </div>
   {!own&&<form className={css.filters} onSubmit={e=>{e.preventDefault();change('q',q);}}>
    <label>MSSV hoặc họ tên<div className={css.actions}><input value={q} placeholder="Tìm sinh viên…" onChange={e=>setQ(e.target.value)}/><button type="submit">Tìm</button></div></label>
    <label>Học kỳ<select value={filter.semesterId} onChange={e=>change('semesterId',e.target.value)}><option value="">Tất cả học kỳ</option>{options.semesters.map((s:Row)=><option key={s.id} value={s.id}>{s.academicYear??'Chưa rõ năm'} · {s.name}</option>)}</select></label>
    {!group&&<label>Diện MGHP<select value={filter.policyCode} onChange={e=>change('policyCode',e.target.value)}><option value="">Tất cả diện</option>{options.policies.map((p:Row)=><option value={p.code} key={p.id}>{p.code} · {p.name}</option>)}</select></label>}
    <label>Tình trạng<select value={filter.state} onChange={e=>change('state',e.target.value)}><option value="">Tất cả tình trạng</option>{(group?['open','responded','expired','completed','cancelled']:['needed','waiting','verification','overdue','expiring','paper_expired','missing_dates','satisfied','unsatisfied']).map(state=><option key={state} value={state}>{stateLabels[state]}</option>)}</select></label>
    {!group&&<label>Loại giấy<select value={filter.typeId} onChange={e=>change('typeId',e.target.value)}><option value="">Tất cả giấy tờ</option>{options.types.map((t:Row)=><option key={t.id} value={t.id}>{t.name}</option>)}</select></label>}
    {!group&&<label>Cần trước ngày<input type="date" value={filter.due} onChange={e=>change('due',e.target.value)}/></label>}
   </form>}
   {!own&&filter.semesterId&&<div className={css.actions}><button disabled={busy} onClick={()=>void run(async()=>{let cursor:string|null=null;let created=0,processed=0,missing=0;do{const r=await api.write('/minh-chung/ra-soat',cursor?{semesterId:filter.semesterId,afterRootId:cursor,size:50}:{semesterId:filter.semesterId});created+=r.data.created;processed+=r.data.processed;missing+=r.data.missingRuleConfiguration;cursor=r.data.nextRootId;}while(cursor);setScanSummary(`Đã rà soát ${processed} hồ sơ, ghi nhận ${created} công việc.${missing?` Có ${missing} hồ sơ chưa có quy tắc từng giấy; chọn phiên bản chính sách phù hợp hoặc ghi nhận thủ công.`:''}`);setRetry(n=>n+1);},'Đã rà soát quy tắc. Nghĩa vụ được ghi nhận riêng, chưa gửi yêu cầu cho sinh viên.')}>Rà soát giấy đến kỳ</button><span className={css.muted}>Chỉ dùng quy tắc từng loại giấy đã được cấu hình.</span></div>}
   {scanSummary&&<p role="status" className={css.notice}>{scanSummary}</p>}
   {loading?<p role="status">Đang tải công việc…</p>:!data?.items.length?<div className={css.empty}><h3>Chưa có công việc phù hợp</h3><p>{own?'Khi có yêu cầu mới, thông báo và giấy cần cập nhật sẽ hiện tại đây.':'Thử đổi bộ lọc hoặc ghi nhận cập nhật cho một hồ sơ đã công bố.'}</p><button onClick={()=>{setFilter({q:'',semesterId:'',typeId:'',policyCode:'',state:'',due:''});setQ('');setRetry(n=>n+1);}}>Đọc lại danh sách</button></div>:<div className={css.scroll}><table className={css.table}><thead><tr><th>{own?'Hồ sơ':'Sinh viên / Hồ sơ'}</th><th>{own||group?'Yêu cầu':'Giấy tờ cần xử lý'}</th><th>Học kỳ</th><th>Tình trạng</th><th>Hạn / Mốc rà soát</th><th>Thao tác</th></tr></thead><tbody>{data.items.map((row:Row)=><tr key={row.id}>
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
 const [options,setOptions]=useState<Row>({applications:[],semesters:[]}),[q,setQ]=useState(''),[root,setRoot]=useState(''),[term,setTerm]=useState(''),[policy,setPolicy]=useState(''),[versions,setVersions]=useState<Row[]>([]),[reason,setReason]=useState(''),[loading,setLoading]=useState(false);
 async function search(){setLoading(true);try{await run(async()=>{const selectedRoot=new URLSearchParams(location.search).get('ho-so');const query=new URLSearchParams({q});if(selectedRoot&&/^[1-9]\d*$/.test(selectedRoot)&&!q)query.set('applicationId',selectedRoot);const r=await api.read('/minh-chung/tuy-chon?'+query);setOptions(r.data);if(selectedRoot&&r.data.applications.some((a:Row)=>a.id===selectedRoot))setRoot(selectedRoot);});}finally{setLoading(false);}}
 useEffect(()=>{void search();},[api]);
 useEffect(()=>{if(!root)return;const selected=options.applications.find((r:Row)=>r.id===root);if(!selected)return;const abort=new AbortController();setPolicy('');setVersions([]);
  void api.read('/chinh-sach/'+selected.policyId+'/phien-ban',abort.signal).then(r=>{if(abort.signal.aborted)return;const choices=(r.data as Row[]).filter(v=>v.selectable);if(!choices.some(v=>v.id===selected.policyVersionId))choices.push({id:selected.policyVersionId,name:'Phiên bản của hồ sơ gốc',selectable:true});setVersions(choices);if(choices.length===1)setPolicy(choices[0].id);}).catch(e=>{if(!abort.signal.aborted)void run(async()=>{throw e;});});return()=>abort.abort();
 },[root,api,options.applications]);
 const existing=options.applications.find((a:Row)=>a.id===root)?.contexts?.find((c:Row)=>c.semesterId===term);
 async function submit(e:FormEvent){e.preventDefault();await run(async()=>{if(!root||!term||!policy)throw new Error('Chọn hồ sơ, học kỳ và chính sách trước khi tiếp tục.');const [source,pv]=await Promise.all([api.read('/ho-so/'+root),api.read('/phien-ban-chinh-sach/'+policy)]);
  const r=await api.write('/ho-so/'+root+'/ngu-canh-minh-chung',{semesterId:term,scopeCode:pv.data.scopeCode,policyVersionId:policy,roundId:null,reason:reason.trim()},source.tag);go('context',r.data.id);});}
 return <section className={css.card}><h2>Ghi nhận cập nhật minh chứng</h2><p className={css.muted}>Chọn hồ sơ đã công bố và học kỳ cần cập nhật. Chưa cần có đợt xét mới, chưa gửi yêu cầu cho sinh viên.</p>
  <form onSubmit={e=>{e.preventDefault();void search();}} className={css.actions}><label>MSSV hoặc họ tên<input value={q} onChange={e=>setQ(e.target.value)} placeholder="Tìm hồ sơ đã công bố"/></label><button disabled={busy||loading}>Tìm hồ sơ</button></form>
  <form onSubmit={submit} className={css.stack}><fieldset disabled={busy||loading}><div className={css.grid}>
   <label>Hồ sơ gốc<select required value={root} onChange={e=>setRoot(e.target.value)}><option value="">Chọn hồ sơ</option>{options.applications.map((r:Row)=><option key={r.id} value={r.id}>{r.studentCode} · {r.studentName} · {r.policyCode} · {r.code}</option>)}</select></label>
   <label>Học kỳ cần cập nhật<select required value={term} onChange={e=>setTerm(e.target.value)}><option value="">Chọn học kỳ</option>{options.semesters.map((s:Row)=><option key={s.id} value={s.id}>{s.academicYear??'Chưa rõ năm'} · {s.name}</option>)}</select></label>
   <label>Phiên bản chính sách áp dụng<select required value={policy} disabled={!root||!versions.length} onChange={e=>setPolicy(e.target.value)}><option value="">Chọn phiên bản</option>{versions.map(v=><option key={v.id} value={v.id}>{v.name} {v.version?'· Bản '+v.version:''}</option>)}</select></label>
  </div><label>Lý do cập nhật<textarea required maxLength={4000} value={reason} onChange={e=>setReason(e.target.value)} placeholder="Ví dụ: cập nhật giấy cho học kỳ mới"/></label></fieldset>
  {existing&&<p className={css.notice}>Đã có công việc của hồ sơ cho học kỳ này. Mở lại để tiếp tục; không tạo ngữ cảnh trùng.</p>}
  {options.applications.length===50&&<p className={css.muted}>Đang hiển thị tối đa 50 hồ sơ. Tìm theo MSSV để thu hẹp kết quả.</p>}
  <div className={css.actions}><button type="button" onClick={()=>go('dashboard')}>Quay lại</button>{existing?<button type="button" className={css.primary} disabled={busy} onClick={()=>go('context',existing.id)}>Mở công việc đã có →</button>:<button className={css.primary} disabled={busy||!root||!term||!policy}>Tiếp tục chọn giấy →</button>}</div></form>
 </section>;
}
