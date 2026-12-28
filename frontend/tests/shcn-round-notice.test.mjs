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

const model=await import('../src/features/shcn/model/round-notice.mjs').catch(()=>({}));
const round={id:'3',version:'ROOT',tenDot:'Đợt synthetic',trangThai:'NHAP',tongSoLop:3,soLopDaXepLich:3,mauBienBanHopLe:true,trangThaiXepLichTongHop:'DA_XEP_LICH',maHocKy:'2610',namHoc:'2026-2027'};
const notice={id:'38',version:'AAAAAAAAAAE=',phienBan:2,phienBanVanBan:1,trangThai:'NHAP',tepPdfId:'21',soTrangThongBao:2,tongSoTrang:3,duLieuLichDaThayDoi:false};
const caps={canPrepare:true,canSubmit:true,canApproveSign:false};
const file={id:'21',name:'synthetic.pdf',sha256:'a'.repeat(64),size:100,ready:true};
const dossier=(patch={})=>({dotId:'3',id:'38',version:notice.version,trangThai:'CHO_PHO_PHONG_DUYET_KY',soTrangThongBao:2,choPhepKy:true,choPhepTraLai:true,choPhepDoiSoat:false,tepGoc:file,tepDaKy:null,yeuCauKy:{id:'30',status:'prepared',mode:'TEST',step:null},lichSu:[],...patch});
const box={page:2,x:20,y:30,width:200,height:60};
function fixture(overrides={}){
 let current={hienHanh:notice,items:[notice],...caps},doc=dossier(),writes=0,refreshes=0,timer=null,aborted;
 const api={list:async(_id,signal)=>{aborted=signal;return structuredClone(current);},dossier:async()=>structuredClone(doc),upload:async()=>{writes++;},submit:async()=>{writes++;},remove:async()=>{writes++;},sign:async()=>{writes++;doc=dossier({choPhepKy:false,choPhepTraLai:false,yeuCauKy:{status:'queued',mode:'TEST'}});},reconcile:async()=>{writes++;},returnNotice:async()=>{writes++;},...overrides};
 const session=model.createRoundNoticeSession({api,dotId:'3',onChange(){},onRefresh:async()=>{refreshes++;},setTimer:fn=>{timer=fn;return 1;},clearTimer:()=>{timer=null;}});
 return {session,api,setCurrent:value=>current=value,setDoc:value=>doc=value,get writes(){return writes;},get refreshes(){return refreshes;},get signal(){return aborted;},get timer(){return timer;},async tick(){const fn=timer;timer=null;assert.ok(fn);await fn();await settle();}};
}
test('CVPP09-01 submit requires complete schedules, current preview, SHA and backend permission',()=>{
 const d=dossier({trangThai:'NHAP'}),key=model.previewKey(notice,d);
 assert.equal(model.canSubmitNotice(round,notice,d,caps,key),true);
 for(const args of [[{...round,soLopDaXepLich:2},notice,d,caps,key],[{...round,tongSoLop:0},notice,d,caps,key],[round,notice,d,caps,''],[round,{...notice,duLieuLichDaThayDoi:true},d,caps,key],[round,notice,d,{...caps,canSubmit:false},key],[round,notice,{...d,tepGoc:{...file,sha256:'b'.repeat(64)}},caps,key]])assert.equal(model.canSubmitNotice(...args),false);
});
test('CVPP09-02 preview consent changes on revision, file, version, hash and readiness',()=>{
 const d=dossier(),key=model.previewKey(notice,d);
 for(const n of [{...notice,version:'NEW'},{...notice,phienBanVanBan:2},{...notice,tepPdfId:'22'}])assert.notEqual(model.previewKey(n,d),key);
 assert.notEqual(model.previewKey(notice,{...d,tepGoc:{...file,sha256:'b'.repeat(64)}}),key);
 assert.equal(model.previewKey(notice,{...d,tepGoc:{...file,ready:false}}),'');
});
test('CVPP09-03 only notice pages allow placement and signing',()=>{
 assert.equal(model.canSelectNoticePage(dossier(),2,true),true);
 for(const page of [0,3,1.5])assert.equal(model.canSelectNoticePage(dossier(),page,true),false);
 assert.equal(model.canSelectNoticePage(dossier(),2,false),false);
 assert.deepEqual(model.noticeSignBody(dossier(),box),{version:notice.version,soTrang:2,x:20,y:30,width:200,height:60});
 for(const geometry of [{...box,page:3},{...box,x:NaN},{...box,width:0}])assert.throws(()=>model.noticeSignBody(dossier(),geometry));
});
test('CVPP09-04 upload validates PDF extension MIME and exact 10,000,000 byte limit',()=>{
 assert.doesNotThrow(()=>model.validateNoticeFile({name:'ok.PDF',type:'application/pdf',size:10000000}));
 for(const f of [{name:'x.txt',type:'application/pdf',size:3},{name:'x.pdf',type:'text/plain',size:3},{name:'x.pdf',type:'application/pdf',size:10000001},{name:'x.pdf',type:'application/pdf',size:0}])assert.throws(()=>model.validateNoticeFile(f));
});
test('CVPP09-05 return/reconcile require a reason containing letters up to 4000 UTF-16',()=>{
 assert.equal(model.noticeReason('  Cần sửa lịch  '),'Cần sửa lịch');
 for(const reason of ['','  ','1234','a'.repeat(4001)])assert.throws(()=>model.noticeReason(reason));
});
test('CVPP09-06 session loads backend capabilities and dossier',async()=>{
 const f=fixture();await f.session.start();assert.equal(f.session.getState().listing.canPrepare,true);assert.equal(f.session.getState().dossier.id,'38');f.session.dispose();
});
test('CVPP09-07 write is single flight and always re-reads list dossier and parent',async()=>{
 let release;const f=fixture({submit:()=>new Promise(resolve=>release=resolve)});await f.session.start();const first=f.session.submit(model.previewKey(notice,dossier()));await settle();assert.equal(await f.session.submit(''),false);release();assert.equal(await first,true);assert.equal(f.refreshes,1);f.session.dispose();
});
test('CVPP09-08 409 reloads real server state and invalidates preview without replay',async()=>{
 let writes=0;const f=fixture({submit:async()=>{writes++;f.setCurrent({hienHanh:{...notice,duLieuLichDaThayDoi:true},items:[],...caps});throw {status:409,code:'SHCN_LICH_DA_THAY_DOI_CAN_GHEP_LAI'};}});await f.session.start();await f.session.submit(model.previewKey(notice,dossier()));assert.equal(writes,1);assert.equal(f.session.getState().listing.hienHanh.duLieuLichDaThayDoi,true);assert.match(f.session.getState().error,/ghép lại/i);f.session.dispose();
});
test('CVPP09-09 accepted signing polls GET only and stops at completion',async()=>{
 const f=fixture();f.setCurrent({hienHanh:{...notice,trangThai:'CHO_PHO_PHONG_DUYET_KY'},items:[],canPrepare:false,canSubmit:false,canApproveSign:true});await f.session.start();await f.session.sign(box,model.previewKey(f.session.getState().listing.hienHanh,f.session.getState().dossier));assert.ok(f.timer);f.setDoc(dossier({trangThai:'DA_DUYET_KY',choPhepKy:false,tepDaKy:{...file,id:'23'},yeuCauKy:{status:'completed'}}));await f.tick();assert.equal(f.timer,null);assert.equal(f.writes,1);assert.equal(f.session.getState().dossier.tepDaKy.id,'23');f.session.dispose();
});
test('CVPP09-10 poll failure stops and manual read resumes GET without signing again',async()=>{
 const f=fixture();f.setDoc(dossier({choPhepKy:false,yeuCauKy:{status:'signing'}}));await f.session.start();const read=f.api.list;f.api.list=async()=>{throw {status:503};};await f.tick();assert.equal(f.timer,null);assert.equal(f.session.getState().blocked,true);f.api.list=read;await f.session.readLatest();assert.ok(f.timer);assert.equal(f.writes,0);f.session.dispose();
});
test('CVPP09-11 dispose aborts pending reads and ignores late completion',async()=>{
 let release;const f=fixture({list:(_id,signal)=>{f.captured=signal;return new Promise(resolve=>release=resolve);}});const read=f.session.start();f.session.dispose();assert.equal(f.captured.aborted,true);release({hienHanh:notice,items:[],...caps});await read;assert.equal(f.session.getState().listing,null);assert.equal(f.timer,null);
});
test('CVPP09-12 lost sign response reloads but blocks a second sign until manual read',async()=>{
 let count=0;const f=fixture({sign:async()=>{count++;throw new TypeError('network');}});f.setCurrent({hienHanh:notice,items:[],...caps,canApproveSign:true});await f.session.start();const key=model.previewKey(notice,dossier());await f.session.sign(box,key);assert.equal(f.session.getState().blocked,true);await f.session.sign(box,key);assert.equal(count,1);f.session.dispose();
});
test('CVPP09-13 forbidden read clears previously authorized files and capabilities',async()=>{
 const f=fixture();await f.session.start();f.api.list=async()=>{throw {status:403,code:'FORBIDDEN'};};await f.session.readLatest();assert.equal(f.session.getState().listing,null);assert.equal(f.session.getState().dossier,null);f.session.dispose();
});
test('CVPP09-14 reconcile uses its own POST and current notice CAS, never sign',async()=>{
 let received;const f=fixture({reconcile:async(_dot,_id,body)=>{received=body;}});f.setCurrent({hienHanh:notice,items:[],...caps,canApproveSign:true});f.setDoc(dossier({choPhepKy:false,choPhepDoiSoat:true,yeuCauKy:{status:'unknown'}}));await f.session.start();await f.session.reconcile('Kiểm tra phiên ký');assert.deepEqual(received,{version:notice.version,lyDo:'Kiểm tra phiên ký'});assert.equal(f.writes,0);f.session.dispose();
});

const require=createRequire(import.meta.url),root=path.resolve(path.dirname(fileURLToPath(import.meta.url)),'../src/features/shcn'),cache=new Map();
function load(relative){const filename=path.resolve(root,relative);if(cache.has(filename))return cache.get(filename).exports;const module={exports:{}};cache.set(filename,module);const code=ts.transpileModule(fs.readFileSync(filename,'utf8'),{fileName:filename.replace(/\.mjs$/,'.ts'),compilerOptions:{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX}}).outputText;
 const local=specifier=>{if(specifier.endsWith('.css'))return {__esModule:true,default:new Proxy({},{get:(_,key)=>String(key)})};if(specifier.endsWith('/shared/ui/pdf'))return {PdfViewer:props=>React.createElement('div',{'data-pdf':props.fileId,'data-initial-page':props.initialPage,'data-max-selection-page':props.maxSelectionPage,'data-continuous':props.continuous,'data-compact':props.compact})};if(!specifier.startsWith('.'))return require(specifier);const base=path.resolve(path.dirname(filename),specifier),target=[base,base+'.tsx',base+'.ts',base+'.mjs',path.join(base,'index.ts')].find(v=>fs.existsSync(v)&&fs.statSync(v).isFile());assert.ok(target,specifier);return load(path.relative(root,target));};new Function('require','module','exports',code)(local,module,module.exports);return module.exports;}
test('CVPP09-15 transport follows CV08/PP03 URLs, bodies, multipart and If-Match',async()=>{
 const {roundNoticesApi}=load('api/round-notices.ts'),calls=[],controller=new AbortController(),signal=controller.signal;const api=roundNoticesApi({request:async(url,options={})=>{calls.push({url,options});return {status:200,json:async()=>({}),blob:async()=>new Blob()};}});
 await api.list('3',signal);await api.upload('3',new File(['%PDF-'],'notice.pdf',{type:'application/pdf'}));await api.remove('3','38',notice.version);await api.submit('3','38',{version:notice.version,daXemTruocPdf:true});await api.dossier('3','38',signal);await api.sign('3','38',model.noticeSignBody(dossier(),box));await api.returnNotice('3','38',{version:notice.version,lyDo:'Sửa'});await api.reconcile('3','38',{version:notice.version,lyDo:'Đọc'});await api.excel('3');
 assert.deepEqual(calls.map(c=>c.url),['/api/shcn/dot-sinh-hoat/3/thong-bao','/api/shcn/dot-sinh-hoat/3/thong-bao','/api/shcn/dot-sinh-hoat/3/thong-bao/38','/api/shcn/dot-sinh-hoat/3/thong-bao/38/trinh-pho-phong','/api/shcn/dot-sinh-hoat/3/thong-bao/38/ho-so-ky','/api/shcn/dot-sinh-hoat/3/thong-bao/38/duyet-ky','/api/shcn/dot-sinh-hoat/3/thong-bao/38/tra-lai','/api/shcn/dot-sinh-hoat/3/thong-bao/38/doi-soat-ky','/api/shcn/dot-sinh-hoat/3/lich-hop/xuat-excel']);assert.equal(calls[0].options.signal.aborted,false);controller.abort();assert.equal(calls[0].options.signal.aborted,true);assert.equal(calls[4].options.signal.aborted,true);assert.deepEqual([...calls[1].options.body.keys()],['file']);assert.equal(calls[2].options.headers['If-Match'],'"'+notice.version+'"');assert.deepEqual(JSON.parse(calls[3].options.body),{version:notice.version,daXemTruocPdf:true});
});
function props(extra={}){return {client:{},round,state:{listing:{hienHanh:notice,items:[notice],...caps},dossier:dossier({trangThai:'NHAP'}),reading:false,busy:false,blocked:false,error:'',epoch:0},preview:'',selection:null,page:2,view:'signed',onPreview(){},onUpload(){},onSubmit(){},onDelete(){},onRead(){},onExcel(){},onSelection(){},onPage(){},onView(){},onSign(){},onReturn(){},onReconcile(){},...extra};}

test('PPUI-FE05 Excel is available only with current prepare capability, including combined permissions',()=>{
 const {RoundNoticeView}=load('components/notices/RoundNoticePanel.tsx');
 for(const canPrepare of [false,true]){const p=props();p.round={...round,trangThai:'CHO_PHO_PHONG_DUYET_KY'};p.state.dossier=dossier();p.state.listing={...p.state.listing,hienHanh:{...notice,trangThai:'CHO_PHO_PHONG_DUYET_KY'},canPrepare,canSubmit:canPrepare,canApproveSign:true};const html=renderToStaticMarkup(React.createElement(RoundNoticeView,p));assert.equal(html.includes('Xuất Excel lịch họp'),canPrepare);assert.doesNotMatch(html,/Tải PDF &amp; ghép Phụ lục lịch/);assert.match(html,/Duyệt &amp; ký số/);}
});
test('PPUI-FE06 unsubmitted draft tells readonly reviewer that the specialist is preparing it',()=>{
 const {RoundNoticeView}=load('components/notices/RoundNoticePanel.tsx'),p=props();p.state.listing={hienHanh:null,items:[],canPrepare:false,canSubmit:false,canApproveSign:true};p.state.dossier=null;
 const html=renderToStaticMarkup(React.createElement(RoundNoticeView,p));assert.match(html,/Đợt đang được Chuyên viên chuẩn bị, chưa trình duyệt ký\./);assert.doesNotMatch(html,/Xuất Excel lịch họp|type="file"/);
});
test('CVPP09-16 specialist sees full PDF upload and submit without deputy controls',()=>{
 const {RoundNoticeView}=load('components/notices/RoundNoticePanel.tsx');const html=renderToStaticMarkup(React.createElement(RoundNoticeView,props()));assert.match(html,/Tải PDF &amp; ghép Phụ lục lịch/);assert.match(html,/Trình Phó phòng duyệt/);assert.doesNotMatch(html,/Duyệt &amp; ký số|Đối soát phiên ký|TEST|synthetic@example/);
});

test('CVUI14-FE01 approved, published and pending notices omit upload and administrative cards',()=>{
 const {RoundNoticeView}=load('components/notices/RoundNoticePanel.tsx');
 for(const trangThai of ['CHO_PHO_PHONG_DUYET_KY','DA_DUYET_KY','DA_PHAT_HANH']){const p=props({round:{...round,trangThai}});const html=renderToStaticMarkup(React.createElement(RoundNoticeView,p));assert.doesNotMatch(html,/Tải PDF &amp; ghép Phụ lục lịch|Thông tin Thông báo|Căn cứ thông báo|Hệ thống tự ghép|Chọn PDF Thông báo →/);assert.match(html,/Xuất Excel lịch họp/);}
});
test('CVUI14-FE02 PDF uses continuous compact preview for specialist and signed deputy, paged mode for signing',()=>{
 const {RoundNoticeView}=load('components/notices/RoundNoticePanel.tsx');
 const p=props();let html=renderToStaticMarkup(React.createElement(RoundNoticeView,p));assert.match(html,/data-continuous="true"/);assert.match(html,/data-compact="true"/);assert.match(html,/Thông báo: 2 trang · Phụ lục: 1 trang · Phiên bản 2/);
 p.state.listing={...p.state.listing,canPrepare:false,canSubmit:false,canApproveSign:true};p.state.dossier=dossier();html=renderToStaticMarkup(React.createElement(RoundNoticeView,p));assert.match(html,/data-continuous="false"/);assert.match(html,/data-initial-page="2"/);
 p.state.dossier=dossier({trangThai:'DA_DUYET_KY',choPhepKy:false,tepDaKy:{...file,id:'23'}});html=renderToStaticMarkup(React.createElement(RoundNoticeView,p));assert.match(html,/data-continuous="true"/);
});
test('CVPP09-17 read-only capability hides all write controls',()=>{
 const {RoundNoticeView}=load('components/notices/RoundNoticePanel.tsx');const p=props();p.state.listing={...p.state.listing,canPrepare:false,canSubmit:false};const html=renderToStaticMarkup(React.createElement(RoundNoticeView,p));assert.doesNotMatch(html,/Tải lên PDF Thông báo|Trình Phó phòng duyệt|Duyệt &amp; ký số|Xóa nháp|Trả lại kèm lý do/);
});
test('CVPP09-18 deputy viewer starts at notice last page and completed file is fixed',()=>{
 const {RoundNoticeView}=load('components/notices/RoundNoticePanel.tsx');const p=props();p.state.listing={...p.state.listing,canPrepare:false,canSubmit:false,canApproveSign:true};p.state.dossier=dossier();const html=renderToStaticMarkup(React.createElement(RoundNoticeView,p));assert.match(html,/data-initial-page="2"/);assert.match(html,/data-max-selection-page="2"/);assert.match(html,/Duyệt &amp; ký số/);assert.match(html,/Trả lại kèm lý do/);
 p.state.dossier=dossier({trangThai:'DA_DUYET_KY',choPhepKy:false,choPhepTraLai:false,tepDaKy:{...file,id:'23'}});const done=renderToStaticMarkup(React.createElement(RoundNoticeView,p));assert.match(done,/File PDF đã ký được lưu trữ cố định tại bước Phó phòng/);assert.match(done,/data-pdf="23"/);assert.doesNotMatch(done,/Trả lại kèm lý do|Duyệt &amp; ký số/);
});
test('CVUI14-FE05 automatic preview has both form modes without a redundant generation action',()=>{
 const {TemplatePdfPreview}=load('components/minutes-templates/TemplatePdfPreview.tsx');const html=renderToStaticMarkup(React.createElement(TemplatePdfPreview,{api:{},dotId:'3',version:'V'}));assert.doesNotMatch(html,/>Xem trước PDF</);assert.match(html,/Biên bản lớp \(BM_CNL_01\)/);assert.match(html,/Báo cáo Khoa \(BM_CNL_02\)/);assert.doesNotMatch(html,/Xem PDF mẫu đã lưu|Xem trước thay đổi bằng PDF|không lưu thay đổi hoặc tạo yêu cầu ký/i);
});
test('CVUI14-FE06 draft submit and deletion share one horizontal action group after consent',()=>{
 const {RoundNoticeView}=load('components/notices/RoundNoticePanel.tsx');const html=renderToStaticMarkup(React.createElement(RoundNoticeView,props()));assert.match(html,/class="noticeActions"[^>]*>[\s\S]*?Trình Phó phòng duyệt[\s\S]*?Xóa nháp Thông báo/);assert.doesNotMatch(html,/Thông tin Thông báo|Căn cứ thông báo/);
});
test('CVPP09-20 basis PATCH whitelists expectedVersion and canCuThongBao',async()=>{
 const {minutesTemplatesApi}=load('api/minutes-templates.ts');let call;const api=minutesTemplatesApi({request:async(url,options)=>{call={url,options};return {json:async()=>({})};}});await api.patchAdministration('3','ROOT','');assert.equal(call.url,'/api/shcn/dot-sinh-hoat/3/mau-bien-ban/hanh-chinh');assert.equal(call.options.method,'PATCH');assert.deepEqual(JSON.parse(call.options.body),{expectedVersion:'ROOT',canCuThongBao:''});
});
test('CVPP09-21 413 keeps the previous notice and shows the upload size limit',async()=>{
 const f=fixture({upload:async()=>{throw {status:413,code:'SHCN_PDF_VUOT_DUNG_LUONG'};}});await f.session.start();await f.session.upload({name:'sample.pdf',type:'application/pdf',size:100});assert.equal(f.session.getState().listing.hienHanh.id,'38');assert.match(f.session.getState().error,/10 MB/);f.session.dispose();
});
test('CVPP09-22 stale selection cannot sign after a SHA or CAS change',async()=>{
 const f=fixture();f.setCurrent({hienHanh:notice,items:[],...caps,canApproveSign:true});await f.session.start();const old=model.previewKey(notice,dossier());f.setDoc(dossier({tepGoc:{...file,sha256:'b'.repeat(64)}}));await f.session.readLatest();assert.equal(await f.session.sign(box,old),false);assert.equal(f.writes,0);f.session.dispose();
});
test('CVPP09-23 deputy must not submit or upload even through session handlers',async()=>{
 const f=fixture();f.setCurrent({hienHanh:notice,items:[],canPrepare:false,canSubmit:false,canApproveSign:true});await f.session.start();await f.session.upload({name:'sample.pdf',type:'application/pdf',size:100});await f.session.submit(model.previewKey(notice,dossier()));assert.equal(f.writes,0);f.session.dispose();
});
test('CVPP09-24 PDF extension requires a literal dot',()=>{
 assert.throws(()=>model.validateNoticeFile({name:'noticeXpdf',type:'application/pdf',size:100}));
});
test('CVPP09-25 preview acknowledgement and submit remain disabled until PDF bytes are verified',()=>{
 const {RoundNoticeView}=load('components/notices/RoundNoticePanel.tsx'),p=props({verifiedFile:'',preview:model.previewKey(notice,dossier({trangThai:'NHAP'}))});
 const html=renderToStaticMarkup(React.createElement(RoundNoticeView,p));assert.match(html,/<input[^>]*type="checkbox"[^>]*disabled=""/);assert.match(html,/<button[^>]*disabled=""[^>]*><span>Trình Phó phòng duyệt/);
});
test('CVUI14-FE07 approved specialist sees the signed document without an upload restriction card',()=>{
 const {RoundNoticeView}=load('components/notices/RoundNoticePanel.tsx'),p=props({round:{...round,trangThai:'DA_DUYET_KY'}});p.state.dossier=dossier({trangThai:'DA_DUYET_KY',choPhepKy:false,tepDaKy:{...file,id:'23'}});p.state.listing.hienHanh={...notice,trangThai:'DA_DUYET_KY'};
 const html=renderToStaticMarkup(React.createElement(RoundNoticeView,p));assert.match(html,/PDF Thông báo đã ký/);assert.doesNotMatch(html,/Tải PDF &amp; ghép Phụ lục lịch|Hệ thống tự ghép|type="file"/);
});
test('CVPP09-FIX06 draft has a named upload-and-merge action and selection is explicit',()=>{
 const {RoundNoticeView}=load('components/notices/RoundNoticePanel.tsx'),html=renderToStaticMarkup(React.createElement(RoundNoticeView,props()));assert.match(html,/Tải PDF &amp; ghép Phụ lục lịch/);assert.match(html,/type="file"/);assert.match(html,/<button[^>]*type="submit"[^>]*disabled=""[^>]*>[\s\S]*?Tải PDF &amp; ghép Phụ lục/);
});

test('canonical AUTHZ failures explain revocation and disabled features',()=>{
 for(const code of ['PERMISSION_DENIED','PERMISSION_REVOKED_OR_CHANGED','FEATURE_DISABLED_BY_KILLSWITCH']){
  assert.doesNotMatch(model.roundNoticeError({status:403,code}),/Chưa xác định kết quả/);
 }
});
