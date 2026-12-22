// Browser-only fixture: real CouncilDocuments/PDF.js, synthetic PDFs, no backend/DB.
import React from 'react';
import {createRoot} from 'react-dom/client';
import '../src/shared/styles/tokens.css';
import workspace from '../src/features/hocbong/HocBongWorkspace.module.css';
import {CouncilDocuments} from '../src/features/hocbong/components/CouncilDocuments';
import {ReviewSubmit} from '../src/features/hocbong/components/ReviewSubmit';
import {PdfViewer} from '../src/shared/ui/pdf';
import {HocBongPermissions} from '../src/features/hocbong/access/HocBongPermissions';
import {ApiError} from '../src/shared/auth/auth-client.mjs';
import {round} from '../tests/fixtures/hocbong-grouped.mjs';
import {run,rev,summary} from '../tests/fixtures/hocbong-runs.mjs';

function pdf(label:string,count:number){
 const objects=['<< /Type /Catalog /Pages 2 0 R >>',''],kids:string[]=[];
 for(let n=0;n<count;n++){
  const page=objects.length+1,font=page+1,content=page+2;kids.push(page+' 0 R');
  const height=mode==='tall'||mode==='submit-preview-tall'?1600:300;
  const stream='BT /F1 20 Tf 40 '+(height-80)+' Td ('+label+' PAGE '+(n+1)+') Tj ET\nBT /F1 20 Tf 40 40 Td (SYN BOTTOM OF PAGE) Tj ET';
  objects.push('<< /Type /Page /Parent 2 0 R /MediaBox [0 0 450 '+height+'] /Resources << /Font << /F1 '+font+' 0 R >> >> /Contents '+content+' 0 R >>','<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>','<< /Length '+stream.length+' >>\nstream\n'+stream+'\nendstream');
 }
 objects[1]='<< /Type /Pages /Kids ['+kids.join(' ')+'] /Count '+count+' >>';
 let text='%PDF-1.4\n';const offsets:number[]=[];
 objects.forEach((o,n)=>{offsets.push(text.length);text+=(n+1)+' 0 obj\n'+o+'\nendobj\n';});
 const xref=text.length;text+='xref\n0 '+(objects.length+1)+'\n0000000000 65535 f \n'+offsets.map(n=>String(n).padStart(10,'0')+' 00000 n \n').join('')+'trailer\n<< /Size '+(objects.length+1)+' /Root 1 0 R >>\nstartxref\n'+xref+'\n%%EOF\n';
 return new TextEncoder().encode(text);
}
const mode=new URL(location.href).searchParams.get('mode');
const payload=await Promise.all([pdf('SYN HISTORICAL ONE',1),pdf('SYN CURRENT TWO',3)].map(async(bytes,n)=>({
 id:String(9001+n),fileName:n?'SYN-current-two.pdf':'SYN-historical-one.pdf',contentType:'application/pdf',size:String(bytes.length),
 sha256:Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',bytes)),n=>n.toString(16).padStart(2,'0')).join(''),state:'ready',bytes
})));
const accountId='a0860000-1213-4000-8000-000000000081';
const state={sent:0,submissions:[] as {body:unknown;etag:string|null;key:string|null;pending:unknown}[],calls:[] as {path:string;method:string}[],closed:0,fail:mode==='error',delay:mode==='delay',invalidContext:mode==='submit-error',files:payload,ended:()=>{}};
Object.assign(window,{__councilPdf:state});
const versions=payload.map((p,n)=>({id:String(8001+n),number:n+1,file:Object.fromEntries(Object.entries(p).filter(([k])=>k!=='bytes')),createdAt:'2026-12-18T00:00:00Z',lockedAt:null}));
const revision={id:'501',number:1,runId:run.id,resultHash:rev,parentRevisionId:null,sourceExportId:null,datasetHash:'a'.repeat(64),state:'draft',createdBy:'81',createdAt:'2026-12-18T00:00:00Z',eligibleCount:1,grantedCount:1,totalAmount:'100',groups:[{...summary,studentCount:1,eligibleCount:1,failedCount:0,notAssessedCount:0,selectedCount:1,totalAmount:'100',remaining:'900'}],documentIds:['701'],allowedActions:mode==='readonly'?[]:['council.document.create']};
if(mode==='submit-empty')revision.documentIds=[];
const doc={id:'701',roundId:round.id,runId:run.id,type:'BIEN_BAN_HOI_DONG',scope:{kind:'round'},state:mode==='readonly'?'locked':'draft',version:versions[1]};
const client={accountId:()=>accountId,sessionGeneration:()=>1,onSessionEnded:(fn:()=>void)=>{state.ended=fn;return()=>{};},request:async(path:string,options:RequestInit={})=>{
 state.calls.push({path,method:options.method??'GET'});let body,etag;
 if(path==='/api/xac-thuc/toi')body={accountId};
 else if(path.endsWith('/hoi-dong/kiem-tra')&&options.method==='POST'){
  const input=JSON.parse(String(options.body)),headers=new Headers(options.headers);
  state.submissions.push({body:input,etag:headers.get('If-Match'),key:headers.get('Idempotency-Key'),pending:JSON.parse(sessionStorage.getItem('hocbong:review:1:'+accountId)??'null')});
  return Response.json({review:{id:'901',roundId:round.id,runId:run.id,revisionId:revision.id,documentId:input.documentId,documentVersionId:input.documentVersionId,state:'submitted',submittedBy:'81',submittedAt:'2026-12-18T00:00:00Z',reviewedBy:null,reviewedAt:null,reason:null},council:revision,documentVersion:{...versions[1],lockedAt:'2026-12-18T00:00:00Z'},effectivity:{rowCount:0,grantedCount:0,totalAmount:'0'}},{status:201,headers:{ETag:'"hb-review-901-AAAAAAAAAAE"','Idempotency-Replayed':'false'}});
 }
 else if(path.endsWith('/hoi-dong/kiem-tra')){
  etag='"hb-review-context-'+'A'.repeat(state.invalidContext?64:43)+'"';
  body={roundId:round.id,runId:run.id,revisionId:revision.id,current:null,workflowEtag:etag,canSubmit:true,blockingReasons:[],allowedActions:['review.submit']};
 }
 else if(path.endsWith('/hoi-dong/phien/501')){body=revision;etag='"hb-council-'+run.id+'-501-'+revision.datasetHash+'"';}
 else if(path.endsWith('/tai-lieu/701')){body=doc;etag='"hb-document-701-2"';}
 else if(path.includes('/tai-lieu/701/phien?'))body={items:[...versions].reverse(),page:0,size:20,totalElements:2};
 else if(/^\/api\/ctsv\/hoc-bong\/tep\/900[12]\/noi-dung$/.test(path)){
  if(state.fail)throw new ApiError(503,'STORAGE_UNAVAILABLE');
  const p=payload.find(p=>path.includes('/'+p.id+'/'))!;
  if(state.delay&&p.id==='9001')await new Promise(r=>setTimeout(r,500));
  if(options.signal?.aborted)throw new DOMException('Aborted','AbortError');
  return new Response(mode==='corrupt'?payload[0].bytes:p.bytes,{headers:{'Content-Type':'application/pdf','Content-Disposition':'attachment; filename="'+p.fileName+'"'}});
 }else throw Error('Unexpected PDF harness request '+path);
 return Response.json(body,{headers:etag?{ETag:etag}:{}});
}};
const legacyClient={...client,request:(path:string,options?:RequestInit)=>client.request(path.replace('/api/ctsv/tep/','/api/ctsv/hoc-bong/tep/'),options)};
function Fixture(){
 const [open,setOpen]=React.useState(false);
 return <section className={workspace.workspace}>{mode==='legacy'?<PdfViewer client={legacyClient as never} fileId="9002" title="SYN legacy default viewer" fileName={payload[1].fileName}/>:<><button type="button" onClick={()=>setOpen(true)}>Mở biên bản</button>{open&&(mode?.startsWith('submit-')?<ReviewSubmit client={client as never} roundId={round.id} runId={run.id} revisionId={revision.id} onClose={()=>setOpen(false)} onSent={()=>{state.sent++;setOpen(false);}} onForbidden={()=>{}}/>:<CouncilDocuments client={client as never} roundId={round.id} runId={run.id} revision={revision as never} onClose={()=>{state.closed++;setOpen(false);}} onForbidden={()=>{}}/>)}</>}</section>;
}
createRoot(document.getElementById('root')!).render(<HocBongPermissions.Provider value={mode==='readonly'?['hocbong.kkht.round.read']:['hocbong.kkht.round.read','hocbong.kkht.decision.manage','ctsv.files.uploadDocument']}><Fixture/></HocBongPermissions.Provider>);
