// Real HB/Shared React/PDF.js. Only local synthetic accounts, APIs and PDFs; no DB/CA calls.
import React from 'react';import {createRoot} from 'react-dom/client';
import '../src/shared/styles/tokens.css';
import {KyBienBanPage} from '../src/features/hocbong/pages/KyBienBanPage';
import {KetQuaCongBoPage} from '../src/features/hocbong/pages/KetQuaCongBoPage';
import {HocBongPermissions} from '../src/features/hocbong/access/HocBongPermissions';
import {ApiError} from '../src/shared/auth/auth-client.mjs';
import {createHocBongClient} from '../src/features/hocbong/api/authz-client.mjs';
import {apiJson,downloadBlob} from '../src/shared/api/http';
const q=new URLSearchParams(location.search),role=Number(q.get('role')??1),mode=q.get('mode')??'ok';
const accountId='a1290000-1213-4000-8000-00000000000'+role;
function pdf(label:string){
 const stream='BT /F1 18 Tf 40 740 Td ('+label+') Tj ET',objects=['<< /Type /Catalog /Pages 2 0 R >>','<< /Type /Pages /Kids [3 0 R] /Count 1 >>','<< /Type /Page /Parent 2 0 R /MediaBox [0 0 600 800] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>','<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>','<< /Length '+stream.length+' >>\nstream\n'+stream+'\nendstream'];
 let text='%PDF-1.4\n';const offsets:number[]=[];objects.forEach((o,n)=>{offsets.push(text.length);text+=(n+1)+' 0 obj\n'+o+'\nendobj\n';});const xref=text.length;text+='xref\n0 6\n0000000000 65535 f \n'+offsets.map(n=>String(n).padStart(10,'0')+' 00000 n \n').join('')+'trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n'+xref+'\n%%EOF\n';return new TextEncoder().encode(text);
}

const files=await Promise.all([0,1,2].map(async n=>{const bytes=pdf('SYN FINAL LIST '+n);return{id:String(9000+n),fileName:'SYN-final-list-'+n+'.pdf',sha256:Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',bytes)),n=>n.toString(16).padStart(2,'0')).join(''),bytes};}));
const file=(n:number)=>({id:files[n].id,fileName:files[n].fileName,sha256:files[n].sha256});
const states=mode==='completed'||mode==='lost-publish'?['completed','completed']:role===3?['completed','waiting']:['waiting','waiting'];
const state={accountId,calls:[] as {path:string;method:string}[],posts:[] as {path:string;body:unknown;key:string|null;tag:string|null;pending:unknown}[],hasFile:!['empty','minutes-pending','lost-upload','partial-upload'].includes(mode),prepared:!['empty','minutes-pending','lost-upload','partial-upload'].includes(mode),minutes:mode!=='minutes-pending',clock:1,published:false,stored:false,lastUpload:null as string|null,lastKey:null as string|null,lastOrder:0,lost:false,bytes:Array.from(files[0].bytes),ended:()=>{}};
Object.assign(window,{__final:state});
const pub=()=>({id:'9',reviewId:'8',roundName:'SYN Đợt cuối',publishedAt:'2026-12-24T07:00:00Z',file:file(2)});
function detail(){const current=state.prepared?states.findIndex(s=>s!=='completed')+1:1;return{reviewId:'8',roundId:'1',runId:'2',roundName:'SYN Đợt cuối',requestId:state.prepared?'129':null,mode:'TEST',state:state.prepared?(current?states[current-1]:'completed'):'unprepared',etag:'"hb-awards-8-'+(state.prepared?'':'new-')+String(state.clock).padStart(11,'A')+'"',currentStep:current,canPrepare:state.hasFile&&!state.prepared&&role===1&&state.minutes,canSign:state.prepared&&role>1&&current===role-1&&states[current-1]==='waiting',canRecover:false,configured:true,original:state.hasFile?file(0):null,input:state.hasFile?file(current===0?2:current-1):null,steps:state.prepared?[1,2].map(order=>({order,role:order===1?'pho_truong_phong':'pho_hieu_truong',email:order===1?'staff.c@dut.udn.vn':'officer.e@dut.udn.vn',state:states[order-1],actorId:states[order-1]==='waiting'?null:String(11+order),signedAt:states[order-1]==='completed'?'2026-12-24T06:00:00Z':null,output:states[order-1]==='completed'?file(order):null,geometry:null,errorCode:null})):[]};}
const json=(v:unknown)=>Response.json(v,{headers:{ETag:detail().etag}});
const client={accountId:()=>accountId,sessionGeneration:()=>1,onSessionEnded:(f:()=>void)=>{state.ended=f;return()=>{};},request:async(path:string,options:RequestInit={})=>{
 const method=options.method??'GET';state.calls.push({path,method});
 if(path==='/api/xac-thuc/toi')return Response.json({accountId});
 if(path.endsWith('/noi-dung')){if(new Headers(options.headers).get('Accept')!=='application/pdf')throw new ApiError(400,'VALIDATION_ERROR');const id=path.includes('ket-qua-cong-bo')?'9002':path.split('/').at(-2),f=files.find(f=>f.id===id);if(!f)throw new ApiError(404,'NOT_FOUND');return new Response(f.bytes.slice(),{headers:{'Content-Type':'application/pdf'}});}
 if(path.includes('/ket-qua-cong-bo?'))return json({items:state.published||mode==='public'?[pub()]:[],page:0,size:20,totalElements:state.published||mode==='public'?1:0});
 if(path.includes('/tep/lenh-tai/'))return json({requestId:state.lastUpload,state:state.stored?'ready':'pending',file:state.stored?{...file(0),contentType:'application/pdf',size:String(files[0].bytes.length),state:'ready'}:null});
 if(path.endsWith('/hoan-tat'))return json({reviewId:'8',minutesCompleted:state.minutes,canUpload:state.minutes&&role===1&&!state.prepared,canPublish:role===1&&states.every(s=>s==='completed')&&!state.published,publication:state.published?pub():null,etag:detail().etag});
 if(path.includes('/lenh/')){if(!state.lastKey)throw new ApiError(404,'NOT_FOUND');return json({requestId:state.lastKey,reviewId:'8',order:state.lastOrder});}
 if(method==='POST'){
  const headers=new Headers(options.headers),key=headers.get('Idempotency-Key'),body=options.body instanceof FormData?{multipart:true}:JSON.parse(String(options.body));
  const pending=sessionStorage.getItem('ctsv:hb:final-list-command:'+accountId)??sessionStorage.getItem('ctsv:hb:awards-signing:'+accountId)??'null';state.posts.push({path,key,tag:headers.get('If-Match'),body,pending:JSON.parse(pending)});
  if(path.endsWith('/tai-len')){if(!state.minutes)throw new ApiError(409,'MINUTES_NOT_SIGNED');state.stored=true;state.lastUpload=key;if(mode==='partial-upload'&&!state.lost){state.lost=true;throw new ApiError(503,'DEPENDENCY_UNAVAILABLE');}state.hasFile=true;state.clock++;if(mode==='lost-upload'&&!state.lost){state.lost=true;throw new ApiError(503,'DEPENDENCY_UNAVAILABLE');}return json(detail());}
  if(path.endsWith('/gan-tep-da-tai')){state.hasFile=true;state.clock++;return json(detail());}
  if(path.endsWith('/cong-bo')){if(!states.every(s=>s==='completed')||role!==1)throw new ApiError(409,'SIGNING_NOT_READY');state.published=true;if(mode==='lost-publish'&&!state.lost){state.lost=true;throw new ApiError(503,'DEPENDENCY_UNAVAILABLE');}return json(pub());}
  if(path.endsWith('/chuan-bi')){state.prepared=true;state.lastOrder=0;}
  else{const n=Number(path.split('/').at(-1));if(n!==role-1||n!==detail().currentStep)throw new ApiError(409,'SIGNING_STEP_NOT_READY');states[n-1]='queued';state.lastOrder=n;}
  state.lastKey=key;state.clock++;
 }
 if(path.includes('?')){const d=detail();return json({items:[{reviewId:'8',roundId:'1',runId:'2',roundName:d.roundName,state:d.state,currentStep:d.currentStep}],page:0,size:20,totalElements:1});}
 return json(detail());
}};
const publicationsClient=createHocBongClient(client,{apiJson,downloadBlob},{student:q.get('entry')==='student'});
createRoot(document.getElementById('root')!).render(q.get('view')==='publications'?<KetQuaCongBoPage client={publicationsClient as never}/>:<HocBongPermissions.Provider value={['hocbong.kkht.signing.sign',...(role===1?['hocbong.kkht.result.publish','ctsv.files.uploadDocument']:[])]}><KyBienBanPage client={client as never} view="awards-signing" kind="awards"/></HocBongPermissions.Provider>);
