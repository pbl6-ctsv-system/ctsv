// Shared signing layout regression with actual MGHP state machine and local PDF/API fixtures.
import React from 'react';
import {createRoot} from 'react-dom/client';
import '../src/shared/styles/tokens.css';
import {SigningWorkspace} from '../src/features/mghp/signing/SigningWorkspace';
import {ApiError} from '../src/shared/auth/auth-client.mjs';
const mode=new URLSearchParams(location.search).get('mode')??'minutes';
function pdf(label:string){
 const stream='BT /F1 18 Tf 40 740 Td ('+label+') Tj ET',objects=['<< /Type /Catalog /Pages 2 0 R >>','<< /Type /Pages /Kids [3 0 R] /Count 1 >>','<< /Type /Page /Parent 2 0 R /MediaBox [0 0 600 800] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>','<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>','<< /Length '+stream.length+' >>\nstream\n'+stream+'\nendstream'];
 let text='%PDF-1.4\n';const offsets:number[]=[];objects.forEach((o,n)=>{offsets.push(text.length);text+=(n+1)+' 0 obj\n'+o+'\nendobj\n';});const at=text.length;text+='xref\n0 6\n0000000000 65535 f \n'+offsets.map(n=>String(n).padStart(10,'0')+' 00000 n \n').join('')+'trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n'+at+'\n%%EOF\n';return new TextEncoder().encode(text);
}
const files=await Promise.all([1,2,3].map(async n=>{const bytes=pdf('SYN MGHP PDF '+n);return{id:String(700+n),fileName:'SYN-mghp-'+n+'.pdf',sha256:Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',bytes)),n=>n.toString(16).padStart(2,'0')).join(''),bytes};}));
const file=(i:number)=>({id:files[i].id,fileName:files[i].fileName,sha256:files[i].sha256});
const state={clock:1,posts:[] as {path:string;body:unknown;tag:string|null}[],calls:[] as string[],status:mode==='working'?'queued':mode==='pht'?'waiting_next':'prepared'};Object.assign(window,{__mghp:state});
const firstRole=mode==='pp'?'pho_phong':'chuyen_vien',pht=mode==='pht';
function request(){return{id:'901',document:{id:'801',title:'SYN Biên bản MGHP',version:1,isCurrent:mode!=='readonly',documentType:mode==='pp'?'quyet_dinh':'bien_ban',file:file(0),createdAt:'2026-12-24T03:00:00Z'},inputFile:file(pht?1:0),currentStep:pht?2:1,status:state.status,phase:'awaiting_consent',mode:'TEST',allowedActions:mode==='waiting'?[]:['sign'],roundName:'SYN Đợt MGHP',semesterName:'2025/2026 - Học kỳ 2',history:[],signingPlannedStartAt:null,signingPlannedEndAt:null,steps:[{id:'911',order:1,role:firstRole,signerName:'Người ký đầu tiên',signerEmail:'first@example.test',status:pht?'completed':'waiting',signedAt:pht?'2026-12-24T03:00:00Z':null,outputFile:pht?file(1):null},{id:'912',order:2,role:'pho_hieu_truong',signerName:'Phó Hiệu trưởng',signerEmail:'second@example.test',status:'waiting',signedAt:null,outputFile:null}]};}
const client={mghpCapabilities:{canRead:mode!=='denied',canManage:false,canSign:true,canPrepare:false},request:async(path:string,options:RequestInit={})=>{
 state.calls.push(path);
 if(path.endsWith('/noi-dung')){const f=files.find(f=>f.id===path.split('/').at(-2));if(!f)throw Error('Unexpected PDF');return new Response(f.bytes.slice(),{headers:{'Content-Type':'application/pdf'}});}
 if(path.startsWith('/api/ctsv/tai-lieu-ky?'))return Response.json({items:[],page:0,size:20,totalElements:0,hasMore:false});
 if(path==='/api/ctsv/yeu-cau-ky/901/gui-ky'&&options.method==='POST'){state.posts.push({path,body:JSON.parse(String(options.body)),tag:new Headers(options.headers).get('If-Match')});if(mode==='stale')throw new ApiError(412,'VERSION_CONFLICT');state.clock++;state.status='queued';}
 else if(path!=='/api/ctsv/yeu-cau-ky/901')throw Error('Unexpected fixture API '+path);
 return Response.json(request(),{headers:{ETag:'"mghp-test-'+state.clock+'"'}});
}};
createRoot(document.getElementById('root')!).render(<SigningWorkspace client={client as never}/>);
