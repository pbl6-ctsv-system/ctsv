// Real page/dialog/PDF.js; synthetic API, accounts and PDFs. No CA/Cloudinary/DB calls.
import React from 'react';
import {createRoot} from 'react-dom/client';
import '../src/shared/styles/tokens.css';
import {KyBienBanPage} from '../src/features/hocbong/pages/KyBienBanPage';
import {HocBongPermissions} from '../src/features/hocbong/access/HocBongPermissions';
import {ApiError} from '../src/shared/auth/auth-client.mjs';
const q=new URL(location.href).searchParams,role=Number(q.get('role')??1),mode=q.get('mode')??'ok';
const accountId='a1210000-1213-4000-8000-00000000000'+role;
function pdf(label:string){
 const stream='BT /F1 18 Tf 40 740 Td ('+label+') Tj ET',objects=['<< /Type /Catalog /Pages 2 0 R >>','<< /Type /Pages /Kids [3 0 R] /Count 1 >>','<< /Type /Page /Parent 2 0 R /MediaBox [0 0 600 800] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>','<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>','<< /Length '+stream.length+' >>\nstream\n'+stream+'\nendstream'];
 let text='%PDF-1.4\n';const offsets:number[]=[];objects.forEach((o,n)=>{offsets.push(text.length);text+=(n+1)+' 0 obj\n'+o+'\nendobj\n';});const xref=text.length;text+='xref\n0 6\n0000000000 65535 f \n'+offsets.map(n=>String(n).padStart(10,'0')+' 00000 n \n').join('')+'trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n'+xref+'\n%%EOF\n';return new TextEncoder().encode(text);
}
const files=await Promise.all([0,1,2,3].map(async n=>{const bytes=pdf('SYN MINUTES OUTPUT '+n);return{id:String(9000+n),fileName:'SYN-minutes-step-'+n+'.pdf',sha256:Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',bytes)),n=>n.toString(16).padStart(2,'0')).join(''),bytes};}));
const file=(n:number)=>({id:files[n].id,fileName:files[n].fileName,sha256:files[n].sha256});
const states=['waiting','waiting','waiting'];for(let i=0;i<role-1;i++)states[i]='completed';
const state={calls:[] as {path:string;method:string}[],posts:[] as {path:string;key:string|null;tag:string|null;body:unknown;pending:unknown}[],prepared:mode!=='unprepared',clock:1,unknown:false,ended:()=>{},release:()=>{},lastKey:null as string|null,lastOrder:0,deny:false,readError:false,finish(){const i=states.findIndex(s=>s!=='completed');if(i>=0){states[i]='completed';state.clock++;}}};
Object.assign(window,{__minutes:state});
function detail(){
 const current=state.prepared?states.findIndex(s=>s!=='completed')+1:1,active=current?states[current-1]:null;
 return{reviewId:'8',roundId:'1',runId:'2',roundName:'SYN Đợt KKHT',requestId:state.prepared?'100':null,mode:'TEST',state:state.prepared?(current?active:'completed'):'unprepared',etag:'"hb-minutes-8-'+(state.prepared?'':'new-')+String(state.clock).padStart(11,'A')+'"',currentStep:current,
  canPrepare:!state.prepared&&role===1,canSign:mode!=='config'&&state.prepared&&current===role&&active==='waiting'&&!state.deny,canRecover:false,configured:mode!=='config',original:file(0),input:file(current===0?3:current-1),
  steps:state.prepared?[1,2,3].map(order=>({order,role:['cv_ctsv','pho_truong_phong','pho_hieu_truong'][order-1],email:states[order-1]==='waiting'?null:'member'+order+'@example.test',state:states[order-1],actorId:states[order-1]==='waiting'?null:String(10+order),signedAt:states[order-1]==='completed'?'2026-12-22T00:00:00Z':null,output:states[order-1]==='completed'?file(order):null,geometry:null,errorCode:null})):[]};
}
const client={accountId:()=>accountId,sessionGeneration:()=>1,onSessionEnded:(fn:()=>void)=>{state.ended=fn;return()=>{};},request:async(path:string,options:RequestInit={})=>{
 const method=options.method??'GET';state.calls.push({path,method});if(path==='/api/xac-thuc/toi')return Response.json({accountId});
 if(state.deny)throw new ApiError(403,'PERMISSION_DENIED');
 if(state.readError&&method==='GET'&&path.endsWith('/8'))throw new ApiError(503,'DEPENDENCY_UNAVAILABLE');
 if(path.endsWith('/noi-dung')){const id=path.split('/').at(-2),f=files.find(f=>f.id===id);if(!f)throw new ApiError(404,'NOT_FOUND');return new Response(f.bytes,{headers:{'Content-Type':'application/pdf'}});}
 if(path.includes('/lenh/')){if(!state.lastKey)throw new ApiError(404,'NOT_FOUND');return Response.json({requestId:state.lastKey,reviewId:'8',order:state.lastOrder});}
 if(method==='POST'){
  const h=new Headers(options.headers),body=JSON.parse(String(options.body));state.posts.push({path,key:h.get('Idempotency-Key'),tag:h.get('If-Match'),body,pending:JSON.parse(sessionStorage.getItem('ctsv:hb:minutes-signing:'+accountId)??'null')});
  if(mode==='stale'){state.clock++;throw new ApiError(412,'VERSION_CONFLICT');}
  if(mode==='busy')await new Promise<void>(resolve=>{state.release=resolve;});
  if(mode==='missing-ack'&&!state.unknown){state.unknown=true;throw new ApiError(503,'DEPENDENCY_UNAVAILABLE');}
  if(path.endsWith('/chuan-bi')){state.prepared=true;state.lastOrder=0;}else{const order=Number(path.split('/').at(-1));if(order!==detail().currentStep||order!==role)throw new ApiError(409,'SIGNING_STEP_NOT_READY');states[order-1]='queued';state.lastOrder=order;}
  state.lastKey=h.get('Idempotency-Key');state.clock++;
  if(mode==='lost-ack'&&!state.unknown){state.unknown=true;throw new ApiError(503,'DEPENDENCY_UNAVAILABLE');}
 }
 if(path.includes('?')){const d=detail();return Response.json({items:[{reviewId:'8',roundId:'1',runId:'2',roundName:d.roundName,state:d.state,currentStep:d.currentStep}],page:0,size:20,totalElements:1});}
 const d=detail();return Response.json(d,{status:method==='POST'?202:200,headers:{ETag:d.etag}});
}};
createRoot(document.getElementById('root')!).render(<HocBongPermissions.Provider value={mode==='denied'?[]:['hocbong.kkht.signing.sign']}><KyBienBanPage client={client as never} view="signing"/></HocBongPermissions.Provider>);
