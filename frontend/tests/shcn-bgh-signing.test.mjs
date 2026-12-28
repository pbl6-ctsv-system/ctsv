import test from 'node:test';
import assert from 'node:assert/strict';
import {setImmediate as settle} from 'node:timers/promises';
import fs from 'node:fs';
import path from 'node:path';
import {createRequire} from 'node:module';
import {fileURLToPath} from 'node:url';
import ts from 'typescript';
import React from 'react';
import {renderToStaticMarkup} from 'react-dom/server';
import {initialConsolidatedStatus,initialConsolidatedTab} from '../src/features/shcn/model/consolidated-assignments.mjs';
import {canPlaceBghSignatureBox,isSigningWorking,caErrorMessage,dossierSelectionKey,signingBody,reconciliationBody,createBghSigningSession} from '../src/features/shcn/model/bgh-signing.mjs';

const geometry={page:2,x:340,y:65,width:190,height:65};
const file=(id)=>({id,tenTep:`phan-cong-${id}.pdf`,kichThuoc:1000,sha256:id.repeat(64).slice(0,64),ready:true});
function dossier(patch={}){return {id:'7',version:'AAAAAAAAAAE=',namHoc:'2026-2027',trangThai:'CHO_BGH_KY',tepGoc:file('1'),tepDaKy:null,
 yeuCauKy:{id:'30',status:'prepared',mode:'TEST',errorCode:null,canSign:true,canReconcile:false,step:{status:'waiting',signerName:null,signerEmail:null,signedAt:null,certificateSerial:null,page:null,x:null,y:null,width:null,height:null}},lichSu:[],...patch};}
function working(status='queued'){const d=dossier({version:'AAAAAAAAAAI='});d.yeuCauKy={...d.yeuCauKy,status,canSign:false,step:{...d.yeuCauKy.step,status}};return d;}
function complete(){const d=dossier({version:'AAAAAAAAAAM=',trangThai:'CO_HIEU_LUC',tepDaKy:file('2')});d.yeuCauKy={...d.yeuCauKy,status:'completed',canSign:false,step:{...d.yeuCauKy.step,status:'completed',signerName:'Lãnh đạo synthetic',signerEmail:'synthetic@example.test',signedAt:'2026-12-03T02:00:00Z',certificateSerial:'SYNTH-101'}};return d;}
function failed(status='failed',canReconcile=true){const d=dossier();d.yeuCauKy={...d.yeuCauKy,status,errorCode:status==='unknown'?'SIGNING_RESULT_UNKNOWN':'STORAGE_UNAVAILABLE',canSign:false,canReconcile,step:{...d.yeuCauKy.step,status}};return d;}
const clone=value=>structuredClone(value);
function timerHarness(){let next=0;const tasks=new Map();return {tasks,setTimer(fn,delay){const id=++next;tasks.set(id,{fn,delay});return id;},clearTimer(id){tasks.delete(id);},async tick(){const [id,t]=tasks.entries().next().value??[];assert.ok(t,'one scheduled poll expected');tasks.delete(id);await t.fn();await settle();}};}
function fixture(overrides={}){const clock=timerHarness(),states=[],calls=[];let current=dossier(),refreshes=0;
 const api={signingDossier:async(id,signal)=>{calls.push(['GET',id,signal]);return clone(current);},signPdf:async(id,body)=>{calls.push(['SIGN',id,body]);current=working();return clone(current);},reconcileSigning:async(id,body)=>{calls.push(['RECONCILE',id,body]);current=working();return clone(current);},...overrides};
 const session=createBghSigningSession({api,id:'7',onChange:value=>states.push(value),onRefresh:async()=>{refreshes++;},setTimer:clock.setTimer,clearTimer:clock.clearTimer});
 return {session,api,clock,states,calls,setCurrent:value=>{current=value;},get refreshes(){return refreshes;}};}

test('only a backend-authorized prepared BGH step on a ready original allows placing a box',()=>{
 assert.equal(canPlaceBghSignatureBox(dossier()),true);
 for(const patch of [{trangThai:'CO_HIEU_LUC'},{tepGoc:null},{tepGoc:{...file('1'),ready:false}},{yeuCauKy:null},{yeuCauKy:{...dossier().yeuCauKy,canSign:false}},{yeuCauKy:{...dossier().yeuCauKy,status:'unknown'}},{yeuCauKy:{...dossier().yeuCauKy,mode:'STUB'}},{yeuCauKy:{...dossier().yeuCauKy,step:{status:'completed'}}}])assert.equal(canPlaceBghSignatureBox(dossier(patch)),false,JSON.stringify(patch));
 for(const options of [{busy:true},{blocked:true},{original:false}])assert.equal(canPlaceBghSignatureBox(dossier(),options),false);
});
test('only queued/signing are polled, terminal and unprepared states stop',()=>{
 for(const status of ['queued','signing'])assert.equal(isSigningWorking(working(status)),true);
 for(const status of ['prepared','completed','failed','unknown','cancelled'])assert.equal(isSigningWorking(working(status)),false);
 assert.equal(isSigningWorking(null),false);
});
test('selection key invalidates every consent boundary but ignores unrelated history/name metadata',()=>{
 const d=dossier(),key=dossierSelectionKey(d);
 for(const patch of [{id:'8'},{version:'NEW='},{trangThai:'CO_HIEU_LUC'},{tepGoc:{...d.tepGoc,id:'9'}},{tepGoc:{...d.tepGoc,sha256:'a'.repeat(64)}},{yeuCauKy:{...d.yeuCauKy,mode:'PRODUCTION'}},{yeuCauKy:{...d.yeuCauKy,status:'queued'}},{yeuCauKy:{...d.yeuCauKy,canSign:false}},{yeuCauKy:{...d.yeuCauKy,id:'31'}}])assert.notEqual(dossierSelectionKey({...d,...patch}),key);
 assert.equal(dossierSelectionKey({...d,tepGoc:{...d.tepGoc,tenTep:'Tên mới'},lichSu:[{id:'1'}]}),key);
});
test('sign command is whitelisted, immutable and rejects invalid points and readonly users',()=>{
 assert.deepEqual(signingBody(dossier(),{...geometry,token:'forbidden'}),{expectedVersion:'AAAAAAAAAAE=',geometry});
 for(const patch of [{page:0},{page:1.5},{x:-1},{y:Infinity},{width:0},{height:NaN}])assert.throws(()=>signingBody(dossier(),{...geometry,...patch}),/vùng|Vùng/);
 assert.throws(()=>signingBody(dossier(),null),/vùng|Vùng/);assert.throws(()=>signingBody(failed(),geometry),/quyền|cho phép/);
});
test('reconciliation requires explicit backend permission and a nonblank UTF-16 bounded reason',()=>{
 assert.deepEqual(reconciliationBody(failed(),'Khôi phục PDF'),{expectedVersion:'AAAAAAAAAAE=',reason:'Khôi phục PDF'});
 for(const reason of ['',' \u00a0','😀'.repeat(2001)])assert.throws(()=>reconciliationBody(failed(),reason),/lý do|4000/);
 assert.throws(()=>reconciliationBody(failed('unknown',false),'Kiểm tra'),/cho phép|quyền/);
});
test('CA failures use safe Vietnamese guidance without echoing provider secrets',()=>{
 for(const code of ['SIGNING_CONFIGURATION_REQUIRED','CA_CERTIFICATE_SELECTION_REQUIRED','CA_CERTIFICATE_NOT_READY','CA_SIGNED_HASH_MISMATCH','CA_REVISION_MISMATCH','CA_CRYPTO_NOT_VERIFIED','SIGNING_AUTHORIZATION_REVOKED','STORAGE_UNAVAILABLE','SIGNING_RESULT_UNKNOWN','CA_TIMEOUT']){const text=caErrorMessage(code);assert.ok(text.length>25,code);assert.notEqual(text,code);}
 assert.match(caErrorMessage('SIGNING_CONFIGURATION_REQUIRED'),/BGH/);assert.match(caErrorMessage('SIGNING_RESULT_UNKNOWN'),/[Kk]hông.*ký lại/);
 assert.doesNotMatch(caErrorMessage({code:'UNEXPECTED',message:'Bearer private-secret https://private.invalid'}),/private-secret|https:/);
});
test('initial read is readonly and idle until explicit consent',async()=>{
 const f=fixture();await f.session.start();assert.equal(f.calls.length,1);assert.equal(f.session.getState().dossier.yeuCauKy.status,'prepared');assert.equal(f.clock.tasks.size,0);assert.equal(f.refreshes,0);f.session.dispose();
});
test('accepted sign refreshes parent snapshot once and polls every 2200ms without replay',async()=>{
 const f=fixture();await f.session.start();const result=await f.session.sign(geometry,dossierSelectionKey(dossier()));assert.equal(result,true);
 assert.deepEqual(f.calls.filter(c=>c[0]==='SIGN').map(c=>c.slice(1)),[['7',{expectedVersion:'AAAAAAAAAAE=',geometry}]]);assert.equal(f.refreshes,1);assert.equal([...f.clock.tasks.values()][0].delay,2200);
 f.setCurrent(complete());await f.clock.tick();assert.equal(f.session.getState().dossier.trangThai,'CO_HIEU_LUC');assert.equal(f.refreshes,2);assert.equal(f.clock.tasks.size,0);assert.equal(f.calls.filter(c=>c[0]==='SIGN').length,1);f.session.dispose();
});
test('a slow poll cannot overlap the next GET and dispose aborts and ignores its response',async()=>{
 const f=fixture();f.setCurrent(working());await f.session.start();let finish,signal;
 f.api.signingDossier=async(_id,s)=>{signal=s;return new Promise(resolve=>{finish=resolve;});};
 const polling=f.clock.tick();await settle();assert.equal(f.clock.tasks.size,0);assert.equal(f.session.getState().reading,true);
 const count=f.states.length;f.session.dispose();assert.equal(signal.aborted,true);finish(complete());await polling;assert.equal(f.states.length,count);assert.equal(f.clock.tasks.size,0);
});
test('double click sends one sign command even before React rerenders',async()=>{
 let release;const f=fixture({signPdf:async()=>new Promise(resolve=>{release=()=>resolve(working());})});await f.session.start();
 const a=f.session.sign(geometry,dossierSelectionKey(dossier()));const b=await f.session.sign(geometry,dossierSelectionKey(dossier()));assert.equal(b,false);release();assert.equal(await a,true);f.session.dispose();
});
test('lost sign response locks writes and polling until manual read proves actual state',async()=>{
 let signs=0;const f=fixture({signPdf:async()=>{signs++;throw new TypeError('fetch failed');}});await f.session.start();
 assert.equal(await f.session.sign(geometry,dossierSelectionKey(dossier())),false);assert.equal(f.session.getState().blocked,true);assert.equal(f.clock.tasks.size,0);
 assert.equal(await f.session.sign(geometry,dossierSelectionKey(dossier())),false);assert.equal(signs,1);
 f.setCurrent(working());await f.session.readLatest();assert.equal(f.session.getState().blocked,false);assert.equal(f.session.getState().dossier.yeuCauKy.status,'queued');assert.equal(f.clock.tasks.size,1);f.session.dispose();
});
test('409 cannot silently adopt a new token and requires manual state read',async()=>{
 const f=fixture({signPdf:async()=>{throw {status:409,code:'VERSION_CONFLICT'};}});await f.session.start();
 await f.session.sign(geometry,dossierSelectionKey(dossier()));assert.equal(f.session.getState().blocked,true);assert.equal(f.session.getState().errorCode,'VERSION_CONFLICT');assert.equal(f.clock.tasks.size,0);f.session.dispose();
});
test('poll failure stops the timer; manual read resumes the existing request without a POST',async()=>{
 const f=fixture();f.setCurrent(working());await f.session.start();const get=f.api.signingDossier;f.api.signingDossier=async()=>{throw {status:503,code:'DEPENDENCY_UNAVAILABLE'};};await f.clock.tick();
 assert.equal(f.clock.tasks.size,0);assert.equal(f.session.getState().blocked,true);f.api.signingDossier=get;await f.session.readLatest();assert.equal(f.clock.tasks.size,1);assert.equal(f.calls.filter(c=>c[0]!=='GET').length,0);f.session.dispose();
});
test('reconciliation resumes via its own endpoint, preserves reason and never calls sign',async()=>{
 const f=fixture();f.setCurrent(failed());await f.session.start();assert.equal(await f.session.reconcile('Khôi phục PDF'),true);
 assert.deepEqual(f.calls.filter(c=>c[0]==='RECONCILE')[0].slice(1),['7',{expectedVersion:'AAAAAAAAAAE=',reason:'Khôi phục PDF'}]);assert.equal(f.calls.filter(c=>c[0]==='SIGN').length,0);f.setCurrent(complete());await f.clock.tick();assert.equal(f.session.getState().dossier.tepDaKy.id,'2');f.session.dispose();
});
test('an old dialog selection key never creates a write after the dossier changed',async()=>{
 const f=fixture();await f.session.start();const old=dossierSelectionKey(dossier());f.setCurrent(dossier({version:'AAAAAAAAAAQ='}));await f.session.readLatest();
 assert.equal(await f.session.sign(geometry,old),false);assert.equal(f.calls.filter(c=>c[0]==='SIGN').length,0);f.session.dispose();
});
test('post-write refresh failure is not success and must not retry the write',async()=>{
 const f=fixture();f.session.dispose();let writes=0;const clock=timerHarness();const s=createBghSigningSession({id:'7',api:{...f.api,signPdf:async()=>{writes++;return working();}},onRefresh:async()=>{throw new Error('parent unavailable');},setTimer:clock.setTimer,clearTimer:clock.clearTimer});
 await s.start();assert.equal(await s.sign(geometry,dossierSelectionKey(dossier())),false);assert.equal(s.getState().blocked,true);assert.equal(clock.tasks.size,0);assert.equal(await s.sign(geometry,dossierSelectionKey(dossier())),false);assert.equal(writes,1);s.dispose();
});
test('forbidden reads remove the old dossier and stop displaying previously authorized PDF',async()=>{
 const f=fixture();await f.session.start();f.api.signingDossier=async()=>{throw {status:403,code:'FORBIDDEN'};};await f.session.readLatest();assert.equal(f.session.getState().dossier,null);assert.equal(f.clock.tasks.size,0);f.session.dispose();
});

const require=createRequire(import.meta.url),feature=path.resolve(path.dirname(fileURLToPath(import.meta.url)),'../src/features/shcn'),cache=new Map(),pdfProps=[];
function load(relative){
 const filename=path.resolve(feature,relative);if(cache.has(filename))return cache.get(filename).exports;
 const module={exports:{}};cache.set(filename,module);
 const code=ts.transpileModule(fs.readFileSync(filename,'utf8'),{fileName:filename.replace(/\.mjs$/,'.ts'),compilerOptions:{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX}}).outputText;
 const local=specifier=>{if(specifier.endsWith('.css'))return {__esModule:true,default:new Proxy({},{get:(_,key)=>String(key)})};
  // PDF networking/canvas is exercised by the browser suite, not SSR. All SHCN UI stays real.
  if(specifier.endsWith('/shared/ui/pdf'))return {PdfViewer:props=>{pdfProps.push(props);return null;}};
  if(!specifier.startsWith('.'))return require(specifier);
  const base=path.resolve(path.dirname(filename),specifier),target=[base,base+'.tsx',base+'.ts',base+'.mjs',path.join(base,'index.ts')].find(value=>fs.existsSync(value)&&fs.statSync(value).isFile());assert.ok(target,specifier);return load(path.relative(feature,target));};
 new Function('require','module','exports',code)(local,module,module.exports);return module.exports;
}
const detail=()=>({id:'7',version:'AAAAAAAAAAE=',namHoc:'2026-2027',phienBan:2,trangThai:'CHO_BGH_KY',canSign:true,tepGoc:file('1'),ngayCoHieuLuc:null});
function viewProps(d=dossier(),extra={}){return {client:{},signingAccess:true,detail:detail(),state:{dossier:d,reading:false,busy:false,blocked:false,synced:true,error:'',fields:[]},selection:geometry,view:'signed',reason:'',validation:'',externalBusy:false,externalBlocked:false,onSelectionChange(){},onViewChange(){},onReadLatest(){},onOpenSign(){},onReasonChange(){},onReconcile(){},...extra};}
function renderView(d,extra){const {BghSigningView}=load('components/consolidated-assignments/BghSigningPanel.tsx');return renderToStaticMarkup(React.createElement(BghSigningView,viewProps(d,extra)));}

test('specialist read-only signed PDFs can scroll continuously while signature placement stays paged',()=>{
 renderView(complete(),{continuousReadOnly:true,signingAccess:false});assert.equal(pdfProps.at(-1).continuous,true);assert.equal(pdfProps.at(-1).selectable,false);
 renderView(dossier(),{continuousReadOnly:true,signingAccess:true,view:'original'});assert.equal(pdfProps.at(-1).continuous,false);assert.equal(pdfProps.at(-1).selectable,true);
});
test('sign capability defaults to BGH queue and completed/awaiting dossiers open the PDF tab',()=>{
 assert.equal(initialConsolidatedStatus({canSign:true}),'CHO_BGH_KY');assert.equal(initialConsolidatedStatus({canSign:true,canConfirm:true}),'CHO_PHO_PHONG_XAC_NHAN');
 assert.equal(initialConsolidatedStatus({canConfirm:true}),'CHO_PHO_PHONG_XAC_NHAN');assert.equal(initialConsolidatedStatus({canPrepare:true}),'');
 for(const trangThai of ['CHO_BGH_KY','CO_HIEU_LUC','DA_THAY_THE'])assert.equal(initialConsolidatedTab({...detail(),trangThai}),'pdf');
});
test('adapter uses three exact BGH contracts, abortable GET and no retry on failed writes',async()=>{
 const {consolidatedAssignmentsApi}=load('api/consolidated-assignments.ts');const calls=[],signal=new AbortController().signal;
 const api=consolidatedAssignmentsApi({request:async(url,options={})=>{calls.push({url,options});return {status:options.method?202:200,json:async()=>dossier()};}});
 await api.signingDossier('7',signal);await api.signPdf('7',signingBody(dossier(),geometry));await api.reconcileSigning('7',reconciliationBody(failed(),'Khôi phục PDF'));
 assert.deepEqual(calls.map(c=>c.url),['/api/shcn/phan-cong-tong-hop/7/ho-so-ky','/api/shcn/phan-cong-tong-hop/7/ky-so','/api/shcn/phan-cong-tong-hop/7/ky-so/doi-soat']);assert.equal(calls[0].options.signal,signal);
 assert.deepEqual(JSON.parse(calls[1].options.body),{expectedVersion:'AAAAAAAAAAE=',geometry});assert.deepEqual(JSON.parse(calls[2].options.body),{expectedVersion:'AAAAAAAAAAE=',reason:'Khôi phục PDF'});
 let attempts=0;const error=Object.assign(new Error('VERSION_CONFLICT'),{code:'VERSION_CONFLICT',status:409});const failedApi=consolidatedAssignmentsApi({request:async()=>{attempts++;throw error;}});
 await assert.rejects(()=>failedApi.signPdf('7',{expectedVersion:'TOKEN',geometry}),e=>e===error);assert.equal(attempts,1);
});
test('BGH signing UI focuses on status, title and placement without TEST or certificate email',()=>{
 const html=renderView(dossier());assert.doesNotMatch(html,/Ký thử nghiệm trên CA DUT thật|Email chứng thư|<dt>Năm học<|<dt>Phiên bản</);assert.match(html,/Ký số BGH/);assert.match(html,/PHÓ HIỆU TRƯỞNG/);assert.match(html,/Trang 2/);assert.doesNotMatch(html,/name="(?:x|y|width|height|token|expectedVersion)"|Tạo bản tổng hợp|Trả lại Chuyên viên/);
});
test('specialist and deputy see full-width PDFs with no BGH sidebar in every signing state',()=>{
 for(const d of [dossier(),working(),failed('unknown',false),complete()]){
  const html=renderView(d,{signingAccess:false,detail:{...detail(),version:d.version,trangThai:d.trangThai,canSign:false}});
  assert.doesNotMatch(html,/<aside|Hồ sơ ký Ban Giám hiệu|Lý do đối soát|>Ký số BGH<|<progress|Ký thử nghiệm|Email chứng thư/);
  assert.match(html,/class="documentOnly"/);
  if(d.tepDaKy)assert.match(html,/Bản PDF đã ký số|Xem đối chiếu PDF gốc trước ký/);
 }
});
test('read-only dossier can recover a polling failure without showing signing controls',()=>{
 const state={...viewProps().state,error:'Không đọc được trạng thái',errorSource:'poll',blocked:true};
 const html=renderView(dossier(),{signingAccess:false,detail:{...detail(),canSign:false},state});
 assert.match(html,/Không đọc được trạng thái/);assert.match(html,/Đọc lại trạng thái/);assert.doesNotMatch(html,/<aside|>Ký số BGH</);
});
test('BGH confirmation retains scope and page but omits certificate email',()=>{
 const {BghSigningConfirmDialog}=load('components/consolidated-assignments/BghSigningPanel.tsx');
 const html=renderToStaticMarkup(React.createElement(BghSigningConfirmDialog,{scope:{key:'scope',dossierKey:'dossier',geometry,year:'2026-2027',version:2,email:'hidden@example.invalid'},currentKey:'scope',busy:false,error:'',onClose(){},onConfirm(){},onReadLatest(){}}));
 assert.match(html,/2026-2027|PHÓ HIỆU TRƯỞNG/);assert.match(html,/Trang 2/);assert.doesNotMatch(html,/Email chứng thư|hidden@example.invalid/);
});

test('unknown without a receipt gives safe guidance and no form for forbidden reconciliation',()=>{
 const html=renderView(failed('unknown',false));assert.match(html,/[Kk]hông ký lại/);assert.match(html,/Đọc lại trạng thái/);assert.doesNotMatch(html,/<textarea|>Ký số BGH</);
});
test('permitted reconciliation has a required reason and retains it after a failure',()=>{
 const html=renderView(failed(),{reason:'Kiểm tra PDF đã ký',validation:'Hãy kiểm tra lý do'});assert.match(html,/Lý do đối soát/);assert.match(html,/Kiểm tra PDF đã ký/);assert.match(html,/Hãy kiểm tra lý do/);assert.match(html,/<textarea[^>]*required/);assert.doesNotMatch(html,/>Ký số BGH</);
});
test('completed result defaults to signed PDF and exposes an accessible original comparison and audit timeline',()=>{
 const d=complete(),html=renderView(d,{detail:{...detail(),version:d.version,trangThai:'CO_HIEU_LUC',ngayCoHieuLuc:'2026-12-03T02:01:00Z',canSign:false}});
 assert.match(html,/Bản PDF đã ký số \(Hiện hành\)/);assert.match(html,/Xem đối chiếu PDF gốc trước ký/);assert.match(html,/aria-pressed="true"/);assert.match(html,/Lãnh đạo synthetic/);assert.match(html,/SYNTH-101/);assert.match(html,/Lịch sử xử lý/);assert.doesNotMatch(html,/>Ký số BGH</);
});
test('409 clears consent action and shows the mandatory latest-data read action',()=>{
 const state={...viewProps().state,blocked:true,errorCode:'VERSION_CONFLICT',error:caErrorMessage('VERSION_CONFLICT')};const html=renderView(dossier(),{state,selection:null});assert.match(html,/Đọc lại dữ liệu mới nhất/);assert.match(html,/disabled=""/);
});
