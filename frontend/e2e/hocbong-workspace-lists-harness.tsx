import {RoundPreparation} from '../src/features/hocbong/components/RoundPreparation';
import {newCouncilMemory} from '../src/features/hocbong/components/HoiDong';
import {HocBongViewport} from '../src/features/hocbong/HocBongWorkspace';
import {HocBongProcessNavigation} from '../src/features/hocbong/components/HocBongProcessNavigation';
// Real components, synthetic reads only. No HTTP forwarding, DB or provider calls.
import React,{useState} from 'react';
import {createRoot} from 'react-dom/client';
import {KkhtRoundsPage} from '../src/features/hocbong/pages/KkhtRoundsPage';
import {KiemTraPage} from '../src/features/hocbong/pages/KiemTraPage';
import {SponsoredOverview} from '../src/features/hocbong/sponsorship/SponsoredOverview';
import {HocBongTabs} from '../src/features/hocbong/components/HocBongTabs';
import {HocBongPermissions} from '../src/features/hocbong/access/HocBongPermissions';
import {STAGES} from '../src/features/hocbong/sponsorship/review/review-model.mjs';
import {ApiError} from '../src/shared/auth/auth-client.mjs';
import {semester,round as exampleRound} from '../tests/fixtures/hocbong-grouped.mjs';
import palette from '../src/features/hocbong/HocBongWorkspace.module.css';
import layout from '../src/features/hocbong/components/HocBongPageLayout.module.css';
import '../src/shared/styles/tokens.css';
import '../src/shared/styles/editorial-tokens.css';
import '../src/shared/styles/global.css';
const view=location.pathname.includes('preparation')?'preparation':location.pathname.includes('review-list')?'review':location.pathname.includes('overview')?'overview':location.pathname.includes('tabs')?'tabs':location.pathname.includes('cards')?'cards':'rounds';
const state=(window as any).__listUx={calls:[],opened:[],ended:new Set<()=>void>(),delay:false,deny:false};
const notices=[{id:'1',title:'Học bổng A',academicYear:'2026-2027'},{id:'2',title:'Học bổng B',academicYear:'2025-2026'},{id:'3',title:'Học bổng C',academicYear:'2026-2027'}];
const counts=(n:number)=>({...Object.fromEntries(Object.keys(STAGES).map(k=>[k,0])),ALL:n,CHUA_SO_DUYET:n});
const client:any={accountId:()=> 'af270000-1213-4000-8000-000000000001',sessionGeneration:()=>1,onSessionEnded:(fn:()=>void)=>{state.ended.add(fn);return()=>state.ended.delete(fn);},request:async(path:string,options:any={})=>{
 const u=new URL(path,location.origin),q=u.searchParams;state.calls.push({path,method:options.method??'GET'});if(state.deny)throw new ApiError(403,'PERMISSION_DENIED',[]);
 if(u.pathname==='/api/xac-thuc/toi')return Response.json({accountId:client.accountId(),username:'SYN',functions:[]});
 if(u.pathname.endsWith('/tong-quan')){if(state.delay&&q.has('academicYear'))await new Promise(r=>setTimeout(r,450));const matching=notices.filter(n=>(!q.has('noticeId')||n.id===q.get('noticeId'))&&(!q.has('academicYear')||n.academicYear===q.get('academicYear')));return Response.json({noticeId:q.get('noticeId'),academicYear:q.get('academicYear'),stageCounts:counts(matching.length),scholarships:matching.map(n=>({noticeId:n.id,stageCounts:counts(1)}))});}
 if(u.pathname.endsWith('/danh-muc-hoc-bong'))return Response.json({items:notices,page:0,size:50,totalElements:3});
 if(u.pathname.endsWith('/moi-nhat')){const year=q.get('academicYear'),status=q.get('state'),page=Number(q.get('page')??0);const rows=Array.from({length:23},(_,i)=>{const state=i%2?'confirmed':'submitted';return{id:String(i+1),roundId:String(i+1),runId:String(i+101),revisionId:'3',documentId:'4',documentVersionId:'5',state,submittedBy:'6',submittedAt:'2026-12-20T00:00:00Z',reviewedBy:state==='confirmed'?'7':null,reviewedAt:state==='confirmed'?'2026-12-21T00:00:00Z':null,reason:null,display:{roundName:'Tên đợt không chứa năm '+i,roundNumber:i+1,runNumber:1,academicYear:i%2?'2025-2026':'2026-2027'}};}).filter(r=>(!year||r.display.academicYear===year)&&(!status||r.state===status));return Response.json({items:rows.slice(page*20,page*20+20),page,size:20,totalElements:rows.length});}
 if(u.pathname.endsWith('/dot-xet')){const page=Number(q.get('page')??0),size=Number(q.get('size')??20),period=q.get('semesterId');let items=Array.from({length:23},(_,i)=>({id:String(100-i),semesterId:i%2?'22':semester.id,number:23-i,name:'Đợt gần đây '+(23-i),status:'draft',inputModel:'GROUPED'}));if(period)items=items.filter(r=>r.semesterId===period);return Response.json({items:items.slice(page*size,(page+1)*size),page,size,totalElements:items.length,allowedActions:['round.create']});}
 if(u.pathname.endsWith('/hoc-ky'))return Response.json({items:[semester,{...semester,id:'22',name:'Học kỳ 22'}],page:0,size:20,totalElements:2});
 if(u.pathname.includes('/hoc-ky/'))return Response.json({...semester,id:u.pathname.split('/').at(-1)});
 throw new ApiError(404,'NOT_FOUND',[]);
}};
function App(){const [tab,setTab]=useState('tt'),[processTab,setProcessTab]=useState('ho-so');return <div className={palette.workspace}><HocBongPermissions.Provider value={['hocbong.kkht.round.read','hocbong.kkht.round.manage','hocbong.kkht.decision.manage','hocbong.kkht.decision.confirm','hocbong.taitro.record.manage']}>
 {view==='preparation'?<HocBongViewport><RoundPreparation client={client} round={exampleRound} etag={'"grouped-v1"'} screen="overview" fundMemory={{unknownGroupKey:null}} councilMemory={()=>newCouncilMemory()} onNavigate={screen=>state.opened.push({screen})} onReload={()=>{}} onForbidden={()=>{}} onBusy={()=>{}} onRunLocked={()=>{}}/></HocBongViewport>:view==='rounds'?<KkhtRoundsPage client={client}/>:view==='review'?<KiemTraPage client={client}/>:view==='overview'?<HocBongViewport><SponsoredOverview client={client} active onOpenWorkflow={(id,stage)=>state.opened.push({id,stage})}/></HocBongViewport>:view==='tabs'?<HocBongViewport><HocBongTabs baseId="demo" ariaLabel="Loại học bổng" tabs={[{id:'tt',label:'Học bổng Tài trợ'},{id:'kkht',label:'Kết quả KKHT đã công bố'},{id:'history',label:'Hồ sơ Tài trợ của tôi'}]} activeTab={tab} onSelect={setTab}/><HocBongProcessNavigation baseId="process" label="Quy trình mẫu" items={[{id:'ho-so',label:'1. Hồ sơ và sơ duyệt'},{id:'trinh-hoi-dong',label:'2. Danh sách trình Hội đồng'},{id:'ket-qua-hoi-dong',label:'3. Kết quả Hội đồng'},{id:'ky-bien-ban',label:'4. Ký biên bản'},{id:'danh-sach-nhan',label:'5. Danh sách nhận học bổng'},{id:'cong-bo',label:'6. Công bố'}]} active={processTab} onSelect={setProcessTab} progressId="ket-qua-hoi-dong" progressLabel="Đã chốt danh sách trình Hội đồng" completedThrough={2}/></HocBongViewport>:<div className={layout.noticeGrid}>{notices.map(n=><article key={n.id} className={layout.noticeCard}><div className={layout.cardTop}>Nhà tài trợ</div><h2>{n.title}</h2><p className={layout.awardAmount}>13.000.000<span> VND / sinh viên</span></p><dl className={layout.cardFacts}><div><dt>Năm học</dt><dd>{n.academicYear}</dd></div><div><dt>Hạn nộp</dt><dd>9/1/2027</dd></div></dl><footer><button>Xem chi tiết</button></footer></article>)}</div>}
 </HocBongPermissions.Provider></div>;}
createRoot(document.getElementById('root')!).render(<App/>);
