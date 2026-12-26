import React from 'react';import {createRoot} from 'react-dom/client';
import {PublicationPanel} from '../src/features/hocbong/sponsorship/publication/PublicationPanel';
import {OwnResultsPanel} from '../src/features/hocbong/sponsorship/publication/OwnResultsPanel';
import {PublicationReportPage} from '../src/features/hocbong/sponsorship/publication/PublicationReportPage';
import {ApiError} from '../src/shared/auth/auth-client.mjs';
import '../src/shared/styles/tokens.css';
const q=new URLSearchParams(location.search),view=q.get('view')??'publish',mode=q.get('mode')??'',owner='d1400000-1213-4000-8000-000000000001';
const stream='BT /F1 18 Tf 40 740 Td (SYN HBTT PUBLICATION) Tj ET',objects=['<< /Type /Catalog /Pages 2 0 R >>','<< /Type /Pages /Kids [3 0 R] /Count 1 >>','<< /Type /Page /Parent 2 0 R /MediaBox [0 0 600 800] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>','<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>','<< /Length '+stream.length+' >>\nstream\n'+stream+'\nendstream'];
let source='%PDF-1.4\n';const offsets:number[]=[];objects.forEach((o,n)=>{offsets.push(source.length);source+=(n+1)+' 0 obj\n'+o+'\nendobj\n';});const end=source.length;source+='xref\n0 6\n0000000000 65535 f \n'+offsets.map(n=>String(n).padStart(10,'0')+' 00000 n \n').join('')+'trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n'+end+'\n%%EOF\n';
const bytes=new TextEncoder().encode(source),sha=Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',bytes)),n=>n.toString(16).padStart(2,'0')).join('');
const pub={id:'3',noticeId:'2',revisionId:'8',title:'SYN học bổng tài trợ',academicYear:'2026-2027',publishedAt:'2026-12-26T00:00:00Z',recipients:1,totalAmount:'7000000',file:{id:'9',fileName:'SYN-list.pdf',sha256:sha}},second={...pub,id:'4',noticeId:'6',title:'SYN học bổng năm trước',academicYear:'2025-2026',recipients:0,totalAmount:'0'};
const state={calls:[] as any[],posts:[] as any[],publication:mode==='published'?pub:null as typeof pub|null,receipts:new Map<string,typeof pub>(),clock:1,lost:false,ended:new Set<()=>void>(),remount:()=>{},end:()=>{},blocked:false};Object.assign(window,{__hbPublication:state});
if(mode==='blocked-storage')Storage.prototype.setItem=function(){throw Error('SYN storage blocked');};
const base='/api/ctsv/hoc-bong/quan-ly/tai-tro/cong-bo',self='/api/ctsv/hoc-bong/ca-nhan/tai-tro/ket-qua',tag=()=> '"hbtt-publication-'+String(state.clock).padStart(64,'a')+'"';
const client:any={accountId:()=>owner,sessionGeneration:()=>1,onSessionEnded:(fn:()=>void)=>{state.ended.add(fn);return()=>state.ended.delete(fn);},request:async(path:string,init:RequestInit={})=>{
 const method=init.method??'GET',h=new Headers(init.headers);state.calls.push({path,method,accept:h.get('Accept')});if(mode==='denied')throw new ApiError(403,'PERMISSION_DENIED');
 if(path.endsWith('/noi-dung'))return new Response(bytes,{headers:{'Content-Type':'application/pdf'}});
 if(path.includes('/danh-muc-hoc-bong'))return Response.json({items:[pub,second].map(p=>({id:p.noticeId,title:p.title,academicYear:p.academicYear})),page:0,size:50,totalElements:2});
 if(path.startsWith(base+'/lenh/')){const p=state.receipts.get(path.split('/').at(-1)!);if(!p)throw new ApiError(404,'NOT_FOUND');return Response.json(p);}
 if(path.startsWith(base+'/bao-cao')){const query=new URL(path,location.origin).searchParams,year=query.get('academicYear'),notice=query.get('noticeId'),items=mode==='empty'?[]:[pub,second].filter(p=>(!year||p.academicYear===year)&&(!notice||p.noticeId===notice));return Response.json({items,page:Number(query.get('page')??0),size:20,totalElements:items.length,summary:{publications:items.length,recipients:items.reduce((n,p)=>n+p.recipients,0),totalAmount:items.reduce((n,p)=>n+BigInt(p.totalAmount),0n).toString()}});}
 if(path.startsWith(self)){const items=mode==='empty'?[]:[{applicationId:'5',decision:'CAP',amount:'7000000',annualTotal:'7000000',publication:pub},{applicationId:'7',decision:'KHONG_CAP',amount:'0',annualTotal:'0',publication:second}];return Response.json({items,page:0,size:20,totalElements:items.length});}
 if(path===base+'/2'){
  if(method==='POST'){const key=h.get('Idempotency-Key')!;state.posts.push({path,key,etag:h.get('If-Match'),body:init.body,pending:sessionStorage.getItem('ctsv:hbtt:publication:'+owner)});if(mode==='stale')throw new ApiError(412,'VERSION_CONFLICT');if(h.get('If-Match')!==tag())throw new ApiError(412,'VERSION_CONFLICT');state.publication=pub;state.receipts.set(key,pub);state.clock++;if(mode==='lost-ack'&&!state.lost){state.lost=true;throw new ApiError(503,'DEPENDENCY_UNAVAILABLE');}return Response.json(pub,{status:201});}
  return Response.json({noticeId:'2',revisionId:'8',title:pub.title,academicYear:pub.academicYear,minutesCompleted:mode!=='unsigned',awardsCompleted:mode!=='unsigned',canPublish:!state.publication&&!['unsigned','nopublish'].includes(mode),publication:state.publication,etag:tag()},{headers:{ETag:tag()}});
 }
 throw Error('Unstubbed publication fixture '+path);
}};
function App(){const[key,setKey]=React.useState(0);state.remount=()=>setKey(k=>k+1);state.end=()=>state.ended.forEach(fn=>fn());return <main style={{padding:24,maxWidth:1400,margin:'0 auto'}}>{view==='student'?<OwnResultsPanel key={key} client={client}/>:view==='report'?<PublicationReportPage key={key} client={client} view="sponsored-publication-report"/>:<PublicationPanel key={key} client={client} noticeId="2" canPublish={mode!=='nopublish'} onBlockedChange={v=>state.blocked=v} onPublished={()=>{}} onUnavailable={()=>{}}/>}</main>;}
createRoot(document.getElementById('root')!).render(<App/>);
