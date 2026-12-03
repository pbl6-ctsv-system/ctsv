import {useEffect,useMemo,useState} from 'react';
import type {AuthClient} from '../../shared/types/api';
import {Icon} from '../../shared/ui/Icon';
import {workspacePresentation} from '../navigation/role-ui.mjs';
import css from './RoleHome.module.css';
type Entry={id:string;label:string;path:string;section:string;group:string};
type Work={key:string;title:string;detail:string;state:string;url:string;action:string};
type Metric={label:string;value:number;url:string};
type Summary={metrics:Metric[];work:Work[];heading:string;empty:string};
type Report={totals:{applicationCount:number;pendingApplicationCount:number;publishedStudentCount:number;completedRoundCount:number}};
type ReportRows={items:{applicationId:string;roundId:string;fullName:string|null;studentCode:string|null;roundName:string;policyCode:string|null;stageLabel:string;applicationUrl:string|null;applicationActionLabel:string|null}[]};
const number=(n:number)=>new Intl.NumberFormat('vi-VN').format(n);
async function read<T>(client:AuthClient,path:string,signal:AbortSignal):Promise<T>{return (await client.request(path,{signal})).json();}
// This is a read-only composition of the existing public APIs. The allowed menu
// entries select which APIs to read; they never grant a backend permission.
async function overview(client:AuthClient,entries:Entry[],signal:AbortSignal):Promise<Summary>{
 const has=(id:string)=>entries.some(e=>e.id===id),link=(id:string)=>entries.find(e=>e.id===id)?.path??'/';
 if(has('mghp-statistics')){
  const [data,rows]=await Promise.all([read<Report>(client,'/api/ctsv/mghp/bao-cao/tong-quan?view=operations',signal),read<ReportRows>(client,'/api/ctsv/mghp/bao-cao/ho-so?view=operations&stage=pending&page=0&size=5',signal)]);
  return {metrics:[{label:'Hồ sơ đã nhận',value:data.totals.applicationCount,url:link('mghp-statistics')},{label:'Hồ sơ chưa kết thúc',value:data.totals.pendingApplicationCount,url:link('mghp-statistics')},{label:'Sinh viên đã công bố hưởng',value:data.totals.publishedStudentCount,url:link('mghp-publication')},{label:'Đợt đã hoàn tất',value:data.totals.completedRoundCount,url:link('mghp-rounds')}],heading:'Hồ sơ đang theo dõi',empty:'Không có hồ sơ chưa kết thúc xử lý.',work:rows.items.map(r=>({key:r.applicationId+'-'+r.roundId,title:r.fullName??r.studentCode??'Hồ sơ MGHP',detail:[r.studentCode,r.policyCode,r.roundName].filter(Boolean).join(' · '),state:r.stageLabel,url:r.applicationUrl??link('mghp-statistics'),action:r.applicationActionLabel??'Xem thống kê'}))};
 }
 if(has('mghp-applications')){
  const data=await read<{items:{id:string;code:string;status:string|null;policyCode?:string}[];totalElements:number}>(client,'/api/ctsv/mghp/ho-so?page=0&size=5',signal);
  return {metrics:[{label:'Hồ sơ của tôi',value:data.totalElements,url:link('mghp-applications')}],heading:'Hồ sơ của tôi',empty:'Bạn chưa có hồ sơ MGHP. Mở Đợt xét MGHP để xem thời gian tiếp nhận.',work:data.items.map(r=>({key:r.id,title:'Đơn đề nghị miễn giảm học phí',detail:[r.policyCode,r.code].filter(Boolean).join(' · '),state:'',url:link('mghp-applications')+'?ho-so='+encodeURIComponent(r.id),action:'Xem hồ sơ'}))};
 }
 if(has('signing-support')){
  const data=await read<{items:{id:string;title:string;roundName:string;message:string;occurredAt:string}[];totalElements:number}>(client,'/api/ctsv/mghp/quan-tri-ky/su-co?status=waiting&page=0&size=5',signal);
  return {metrics:[{label:'Sự cố chờ xử lý',value:data.totalElements,url:link('signing-support')}],heading:'Sự cố ký số cần xử lý',empty:'Không có sự cố ký số đang chờ xử lý.',work:data.items.map(r=>({key:r.id,title:r.title,detail:r.roundName,state:'Chờ xử lý',url:link('signing-support'),action:'Mở quản lý sự cố'}))};
 }
 if(has('mghp-signing')){
  const data=await read<{items:{id:string;title:string;roundName:string;semesterName:string}[];totalElements:number}>(client,'/api/ctsv/tai-lieu-ky?view=waiting&page=0&size=5',signal);
  return {metrics:[{label:'Tài liệu chờ tôi ký',value:data.totalElements,url:link('mghp-signing')}],heading:'Tài liệu chờ bạn ký',empty:'Bạn không có tài liệu đang chờ ký.',work:data.items.map(r=>({key:r.id,title:r.title,detail:r.roundName+' · '+r.semesterName,state:'Đến lượt ký',url:link('mghp-signing')+'?yeu-cau='+encodeURIComponent(r.id),action:'Xem tài liệu'}))};
 }
 return {metrics:[],work:[],heading:'Bắt đầu công việc',empty:'Chọn một chức năng bên dưới để tiếp tục.'};
}
const descriptions:Record<string,string>={'mghp-rounds':'Thiết lập và theo dõi các đợt tiếp nhận hồ sơ.','mghp-casework':'Kiểm tra hồ sơ online, xử lý yêu cầu bổ sung.','mghp-evaluations':'Đối chiếu giấy tờ và ghi nhận kết quả bản cứng.','mghp-evidence':'Theo dõi giấy tờ và yêu cầu cập nhật.','mghp-decisions':'Chuẩn bị Hội đồng, danh sách và quyết định.','mghp-signing':'Xem PDF, ký và theo dõi tiến trình văn bản.','mghp-publication':'Công bố kết quả từ quyết định đã ký đầy đủ.','mghp-statistics':'Theo dõi tiến độ, so sánh đợt và xuất danh sách.','mghp-applications':'Nộp hồ sơ và theo dõi các bước xử lý.','mghp-own-results':'Xem kết quả MGHP đã công bố của bạn.','signing-support':'Tiếp nhận sự cố và ghi nhận quá trình xử lý.','signing-certificates':'Theo dõi chứng thư và yêu cầu gia hạn.','auth':'Quản lý tài khoản và quyền truy cập.','auth-rbac':'Tra cứu vai trò và chức năng của hệ thống.','mghp-backpay':'Rà soát kỳ gợi ý và xác nhận truy lĩnh.','students':'Tra cứu thông tin sinh viên từ dữ liệu nền.'};
export function RoleHome({client,entries,username}:{client:AuthClient;entries:Entry[];username:string}){
 const signature=entries.map(e=>e.id).join(','),space=workspacePresentation(entries);
 const [data,setData]=useState<Summary|null>(null),[error,setError]=useState(false),[retry,setRetry]=useState(0);
 useEffect(()=>{const abort=new AbortController();setData(null);setError(false);void overview(client,entries,abort.signal).then(v=>{if(!abort.signal.aborted)setData(v);}).catch(()=>{if(!abort.signal.aborted)setError(true);});return()=>abort.abort();},[client,signature,retry]);
 const groups=useMemo(()=>[...new Set(entries.map(e=>e.section))].map(section=>({section,items:entries.filter(e=>e.section===section)})),[signature]);
 return <div className={css.page}>
  <header className={css.heading}><div><p>{space.space}</p><h1>Tổng quan công việc</h1><span>Xin chào, <strong>{username}</strong></span></div><span className={css.date}>{new Intl.DateTimeFormat('vi-VN',{dateStyle:'full'}).format(new Date())}</span></header>
  {error?<div className={css.error} role="alert">Chưa tải được số liệu công việc. <button onClick={()=>setRetry(v=>v+1)}>Thử lại</button></div>:!data?<div className={css.loading} role="status">Đang tải công việc của bạn…</div>:<>
   {!!data.metrics.length&&<div className={css.metrics}>{data.metrics.map(m=><a key={m.label} href={m.url}><span>{m.label}</span><strong>{number(m.value)}</strong><Icon name="arrow"/></a>)}</div>}
<section className={css.card}><header><h2>{data.heading}</h2><span>Hiển thị tối đa 5 mục</span></header>{data.work.length?<div className={css.work}>{data.work.map(w=><div key={w.key}><span className={css.workIcon}><Icon name="file"/></span><div><strong>{w.title}</strong><small>{w.detail}</small></div>{w.state&&<span className={css.badge}>{w.state}</span>}<a href={w.url}>{w.action}<Icon name="arrow" size={15}/></a></div>)}</div>:<div className={css.empty}><Icon name="check"/><p>{data.empty}</p></div>}</section>
  </>}
  {groups.map(group=><section className={css.shortcutSection} key={group.section}><h2>{group.section}</h2><div className={css.shortcuts}>{group.items.map(e=><a href={e.path} key={e.id}><span className={css.shortcutIcon}><Icon name={e.section==='Quản trị'?'shield':e.id.includes('signing')?'file':e.id.includes('round')?'calendar':'folder'}/></span><div><strong>{e.label}</strong><small>{descriptions[e.id]??e.group}</small></div><Icon name="arrow" size={16}/></a>)}</div></section>)}
  {!entries.length&&<p>Chưa có chức năng được cấp cho tài khoản này.</p>}
 </div>;
}
