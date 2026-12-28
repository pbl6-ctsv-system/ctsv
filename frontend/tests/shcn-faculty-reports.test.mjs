import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import {createRequire} from 'node:module';
import {fileURLToPath} from 'node:url';
import ts from 'typescript';
import React from 'react';
import {renderToStaticMarkup} from 'react-dom/server';
import {canCreateFacultyReport,reportSections,reportDraft,validateReportDraft,copyReportRecommendation,reportPdfOutdated,reportRefreshConflict,reportSignStep,reportFile,reportSelectionKey,reportSignBody,reportError,createFacultyReportSigningSession} from '../src/features/shcn/model/faculty-reports.mjs';
import {resolveRoute,visibleNavigation} from '../src/app/navigation/modules.mjs';
import {loadShcnNavigation} from '../src/features/shcn/model/navigation.mjs';

const file=id=>({id,tenTep:'bao-cao.pdf',sha256:id.repeat(64),ready:true});
const content=()=>({tinhHinhThucHien:'Đã triển khai',yKienSvVoiKhoa:null,yKienSvVoiTruong:'',kienNghiGvcn:null,kienNghiKhoaVoiTruong:null,ketLuanChung:'Đề nghị thực hiện'});
const access={read:true,canPrepare:true,canSignThuKy:true,canSignTruongKhoa:false};
const progress=(done=38,total=41)=>({dotId:'3',maKhoa:'CNTT',tongSoLop:total,soLopHoanTat:done,tyLeHoanTat:'92.68',nhanTienDo:`${done}/${total} lớp đã có biên bản`,duDieuKienLapBaoCao:total>0&&done===total,danhSachLop:[{lichHopId:'1',bienBanId:null,maLop:'26T1',tenLop:'26T1',trangThaiBienBan:'CHUA_LAP'}]});
const detail=patch=>({id:'7',dotId:'3',maKhoa:'CNTT',tenKhoa:'Công nghệ thông tin',tenDot:'Đợt 2',tenHocKy:'Học kỳ 1',namHoc:'2026-2027',version:'AAAAAAAAAAE=',trangThai:'DANG_SOAN',duocSua:true,mucIiNoiDung:content(),mucITongHop:{tongSoLop:1,lanSinhHoat:'2',canCuThongBao:'42/TB-ĐHBK',danhSachLop:[{tt:1,maLop:'26T1',tenGiaoVien:'Thầy A',thoiGianSinhHoat:{ngayHop:'2026-12-15',tietDau:11,tietCuoi:12},tongSoSv:40,soSvCoMat:38,soSvVangMat:2,ghiChu:'F101'}]},...patch});
const dossier=(patch={})=>({id:'7',version:'AAAAAAAAAAE=',trangThai:'DANG_SOAN',sha256TapDuLieu:'hash',tepGoc:file('1'),tepSauBuoc1:null,tepHoanTat:null,yeuCauKyId:'30',trangThaiKy:'prepared',maLoi:null,choPhepKyThuKy:true,choPhepKyTruongKhoa:false,choPhepDoiSoat:false,buocKy:[],...patch});
const second=()=>dossier({trangThai:'CHO_TRUONG_KHOA_KY',tepSauBuoc1:file('2'),choPhepKyThuKy:false,choPhepKyTruongKhoa:true});
const complete=()=>dossier({trangThai:'HOAN_TAT_DA_GUI_CTSV',tepSauBuoc1:file('2'),tepHoanTat:file('3'),trangThaiKy:'completed',choPhepKyThuKy:false});
const box={page:2,x:320,y:60,width:180,height:70};

test('BCK03-PROGRESS creation requires positive 100% progress and prepare capability',()=>{
 assert.equal(canCreateFacultyReport(progress(),access),false);assert.equal(canCreateFacultyReport(progress(0,0),access),false);
 assert.equal(canCreateFacultyReport(progress(41),access),true);assert.equal(canCreateFacultyReport(progress(41),{...access,canPrepare:false}),false);
});
test('BCK03-CONTENT six fields and required sections 1 and 6 only',()=>{
 assert.equal(reportSections.length,6);assert.deepEqual(reportSections.filter(s=>s.required).map(s=>s.key),['tinhHinhThucHien','ketLuanChung']);
 const d=reportDraft(detail());assert.deepEqual(validateReportDraft(d),{});d.tinhHinhThucHien=' ';assert.equal(Object.keys(validateReportDraft(d)).length,1);assert.equal(detail().mucIiNoiDung.tinhHinhThucHien,'Đã triển khai');
});
test('BCK4 head sees only the empty presentation state before secretary handoff',()=>{
 const {FacultyReportReadView}=load('pages/FacultyReportsPage.tsx');
 for(const row of [null,detail(),detail({trangThai:'CHO_THU_KY_KHOA_KY'})]){
  const html=render(FacultyReportReadView,{detail:row,pdf:React.createElement('div',null,'PRIVATE_PDF')});
  assert.match(html,/Chưa có báo cáo tổng hợp trình ký/);assert.match(html,/Báo cáo PDF sẽ hiển thị tại đây sau khi Thư ký khoa hoàn tất tổng hợp và ký gửi/);
  assert.doesNotMatch(html,/PRIVATE_PDF|<textarea|<progress|<table|role="tab|Nội dung báo cáo/);
 }
});
test('BCK4 presented and completed head view renders the PDF directly without tabs or draft form',()=>{
 const {FacultyReportReadView}=load('pages/FacultyReportsPage.tsx');
 for(const state of ['CHO_TRUONG_KHOA_KY','HOAN_TAT_DA_GUI_CTSV']){
  const html=render(FacultyReportReadView,{detail:detail({trangThai:state}),pdf:React.createElement('div',{'data-pdf-panel':true},'PDF BM_CNL_02')});
  assert.match(html,/PDF BM_CNL_02/);assert.match(html,/Chờ Trưởng khoa ký|Hoàn tất, đã gửi CTSV/);assert.doesNotMatch(html,/role="tab|<textarea|<progress|Nội dung báo cáo/);
 }
});
test('BCK03-COPY copy and selection are independent, nullable content appends safely',()=>{
 const row={kienNghiId:'91',tenLop:'26T1',maLop:'26T1',loaiNguoiDeXuat:'SINH_VIEN',noiDung:'Mở cửa thư viện',duocChonGuiCtsv:false};
 const rows=[row],draft=content(),copied=copyReportRecommendation(draft,row,'yKienSvVoiKhoa');
 assert.equal(copied.yKienSvVoiKhoa,'- [26T1] Mở cửa thư viện');assert.equal(rows[0].duocChonGuiCtsv,false);assert.equal(draft.yKienSvVoiKhoa,null);
 assert.equal(copyReportRecommendation(copied,{...row,tenLop:'26T2'},'yKienSvVoiKhoa').yKienSvVoiKhoa,'- [26T1] Mở cửa thư viện\n- [26T2] Mở cửa thư viện');
 assert.throws(()=>copyReportRecommendation(draft,row,'ketLuanChung'));
});
test('BCK03-PDF only printed content invalidates PDF, selected flags do not',()=>{
 const before=detail(),after={...before,version:'new',duocChonGuiCtsv:true};assert.equal(reportPdfOutdated(before.mucIiNoiDung,after.mucIiNoiDung),false);
 assert.equal(reportPdfOutdated(before.mucIiNoiDung,{...content(),ketLuanChung:'Thay đổi'}),true);
});
test('BCK03-SIGN one-way state and ready files gate both steps',()=>{
 assert.equal(reportSignStep(dossier(),access),1);assert.equal(reportSignStep(second(),{...access,canSignTruongKhoa:true}),2);
 assert.equal(reportSignStep(second(),access),0);assert.equal(reportSignStep(complete(),access),0);assert.equal(reportFile(complete()).id,'3');
 assert.equal(reportSignStep(dossier({trangThaiKy:'unknown'}),access),0);assert.equal(reportSignStep(dossier({tepGoc:{...file('1'),ready:false}}),access),0);
 assert.deepEqual(reportSignBody(second(),box,reportSelectionKey(second()),2),{version:'AAAAAAAAAAE=',soTrang:2,x:320,y:60,width:180,height:70});
 assert.throws(()=>reportSignBody(second(),box,'old',2));
});

const require=createRequire(import.meta.url),root=path.resolve(path.dirname(fileURLToPath(import.meta.url)),'../src/features/shcn'),cache=new Map();
function load(relative){const filename=path.resolve(root,relative);if(cache.has(filename))return cache.get(filename).exports;const module={exports:{}};cache.set(filename,module);const result=ts.transpileModule(fs.readFileSync(filename,'utf8'),{reportDiagnostics:true,fileName:filename.replace(/\.mjs$/,'.ts'),compilerOptions:{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX}});assert.deepEqual(result.diagnostics?.filter(d=>d.category===ts.DiagnosticCategory.Error)??[],[],filename);
 const local=specifier=>{if(specifier.endsWith('.css'))return {__esModule:true,default:new Proxy({},{get:(_,key)=>String(key)})};if(specifier.includes('shared/ui/pdf'))return {PdfViewer:()=>React.createElement('div',{'data-pdf-viewer':true})};if(!specifier.startsWith('.'))return require(specifier);const base=path.resolve(path.dirname(filename),specifier),target=[base,base+'.tsx',base+'.ts',base+'.mjs',path.join(base,'index.ts')].find(v=>fs.existsSync(v)&&fs.statSync(v).isFile());assert.ok(target,specifier);return load(path.relative(root,target));};new Function('require','module','exports',result.outputText)(local,module,module.exports);return module.exports;
}
const render=(Component,props)=>renderToStaticMarkup(React.createElement(Component,props));
test('BCK03-SSR progress renders concrete X/Y, missing classes and locked create button',()=>{
 const {FacultyProgressCard}=load('components/faculty-reports/FacultyProgressCard.tsx');const html=render(FacultyProgressCard,{progress:progress(),access,onCreate(){}});
 assert.match(html,/38\/41 lớp đã hoàn tất biên bản/);assert.match(html,/<progress[^>]+max="41"/);assert.match(html,/26T1/);assert.match(html,/disabled=""[^>]*>.*?Khởi tạo báo cáo/s);
 assert.doesNotMatch(render(FacultyProgressCard,{progress:progress(41),access:{...access,canPrepare:false},onCreate(){}}),/Khởi tạo báo cáo/);
});
test('BCK-UPDATE eight readonly columns, six compact textareas and one shared note',()=>{
 const {FacultyReportEditor}=load('components/faculty-reports/FacultyReportEditor.tsx');const html=render(FacultyReportEditor,{detail:detail(),draft:content(),readOnly:false,onChange(){}});
 assert.equal((html.match(/<th /g)??[]).length,8);assert.equal((html.match(/<textarea/g)??[]).length,6);assert.equal((html.match(/required=""/g)??[]).length,2);
 assert.equal((html.match(/Mục có dấu \* là bắt buộc/g)??[]).length,1);assert.doesNotMatch(html,/Bắt buộc trước khi tạo PDF|Để trống sẽ tự in/);
 assert.equal((html.match(/rows="4"/g)??[]).length,2);assert.equal((html.match(/rows="3"/g)??[]).length,4);
 assert.match(html,/F101/);assert.match(html,/Tổng số lớp: 1/);
 const locked=render(FacultyReportEditor,{detail:detail({trangThai:'HOAN_TAT_DA_GUI_CTSV'}),draft:content(),readOnly:true,onChange(){}});assert.doesNotMatch(locked,/<textarea|<input/);
});
test('BCK-UPDATE recommendations have no selection controls, retain copy destinations and copied badge',()=>{
 const {FacultyRecommendationsPicker}=load('components/faculty-reports/FacultyRecommendationsPicker.tsx');const props={items:[{kienNghiId:'91',maLop:'26T1',tenLop:'26T1',loaiNguoiDeXuat:'SINH_VIEN',noiDung:'Nội dung gốc',duocChonGuiCtsv:false}],readOnly:false,onSelect(){},onCopy(){},onSave(){}};
 const html=render(FacultyRecommendationsPicker,props);assert.match(html,/Kiến nghị từ các lớp trong Khoa/);assert.match(html,/Toàn bộ kiến nghị được gửi kèm báo cáo lên CTSV/);
 assert.match(html,/Chép vào Mục II/);assert.match(html,/<option value="yKienSvVoiKhoa" selected=""/);assert.equal((html.match(/<th /g)??[]).length,4);
 assert.doesNotMatch(html,/<input|Gửi CTSV|Lưu thay đổi kiến nghị|Bỏ chọn|được chọn gửi CTSV/);
 const copied=render(FacultyRecommendationsPicker,{...props,copiedIds:new Set(['91'])});assert.match(copied,/Đã chép/);
 const teacher=render(FacultyRecommendationsPicker,{...props,items:[{...props.items[0],loaiNguoiDeXuat:'GVCN'}]});assert.match(teacher,/<option value="kienNghiGvcn" selected=""/);
 const locked=render(FacultyRecommendationsPicker,{...props,readOnly:true});assert.equal((locked.match(/<th /g)??[]).length,3);assert.doesNotMatch(locked,/<input|<select|<button/);
 assert.equal(render(FacultyRecommendationsPicker,{...props,items:[]}), '');
});
test('BCK-UPDATE head sees all original recommendations and only forward signing; completed has no commands',()=>{
 const {FacultyReportSigningControls}=load('components/faculty-reports/FacultyReportSigningPanel.tsx');const props={dossier:second(),access:{...access,canSignTruongKhoa:true},disabled:false,selection:box,page:2,selectedCount:3,totalCount:5,onSign(){},onReconcile(){}};
 const html=render(FacultyReportSigningControls,props);assert.match(html,/Toàn bộ 5 kiến nghị/);assert.match(html,/Ký số &amp; gửi CTSV/);assert.doesNotMatch(html,/được chọn gửi|Trả lại|TEST|staff\.c|officer\.e|email/);
 assert.equal(render(FacultyReportSigningControls,{...props,dossier:complete()}),'');
 const blocked=render(FacultyReportSigningControls,{...props,blocked:true});assert.match(blocked,/Đối soát phiên ký/);assert.doesNotMatch(blocked,/Ký số &amp; gửi CTSV/);
});
test('BCK-RECOVERY failed head attempt exposes reconciliation beside its error without offering another signature',()=>{
 const {FacultyReportSigningFailure,FacultyReportSigningControls}=load('components/faculty-reports/FacultyReportSigningPanel.tsx');
 const props={dossier:{...second(),trangThaiKy:'failed',maLoi:'SIGNING_INTERNAL_ERROR',choPhepKyTruongKhoa:false,choPhepDoiSoat:true},access:{...access,canSignThuKy:false,canSignTruongKhoa:true},disabled:false,onReconcile(){}};
 const html=render(FacultyReportSigningFailure,props);assert.match(html,/Đối soát phiên ký/);assert.match(html,/<button/);assert.doesNotMatch(html,/Ký số &amp; gửi CTSV|Chưa xác định kết quả thao tác/);
 assert.equal(render(FacultyReportSigningControls,{...props,selection:null,page:1,totalCount:3,onSign(){}}),'');
 assert.doesNotMatch(render(FacultyReportSigningFailure,{...props,dossier:{...props.dossier,choPhepDoiSoat:false}}),/<button/);
 assert.doesNotMatch(render(FacultyReportSigningFailure,{...props,access:{...props.access,canSignTruongKhoa:false}}),/<button/);
 assert.match(reportError({code:'SIGNING_INTERNAL_ERROR'}),/Đối soát phiên ký/);
});
test('BCK-UPDATE created report progress is a compact badge without a card or progress bar',()=>{
 const {FacultyProgressCard}=load('components/faculty-reports/FacultyProgressCard.tsx');
 const html=render(FacultyProgressCard,{progress:progress(41),access,hasReport:true,onCreate(){}});
 assert.match(html,/41\/41 lớp hoàn tất/);assert.doesNotMatch(html,/<progress|ds-card|Khởi tạo báo cáo/);
});
test('BCK-UPDATE editor places recommendations between Mục I and II and never renders a blank Lần',()=>{
 const {FacultyReportEditor}=load('components/faculty-reports/FacultyReportEditor.tsx'),{FacultyRecommendationsPicker}=load('components/faculty-reports/FacultyRecommendationsPicker.tsx');
 const recommendations=React.createElement(FacultyRecommendationsPicker,{items:[{kienNghiId:'91',maLop:'26T1',loaiNguoiDeXuat:'SINH_VIEN',noiDung:'Mở thư viện'}],readOnly:false,onCopy(){}});
 const html=render(FacultyReportEditor,{detail:detail(),draft:content(),readOnly:false,recommendations,onChange(){}});
 assert.ok(html.indexOf('I. Thông tin chung')<html.indexOf('Kiến nghị từ các lớp trong Khoa'));
 assert.ok(html.indexOf('Kiến nghị từ các lớp trong Khoa')<html.indexOf('II. Tình hình kết quả'));
 assert.match(html,/Lần 2/);
 const blank=render(FacultyReportEditor,{detail:detail({mucITongHop:{...detail().mucITongHop,lanSinhHoat:' '}}),draft:content(),readOnly:true,onChange(){}});assert.doesNotMatch(blank,/Lần\s*·/);
});
test('BCK03-SSR one faculty hides faculty select, multiple faculties have explicit choice',()=>{
 const {FacultyReportContextPicker}=load('pages/FacultyReportsPage.tsx');const c={dotId:'3',tenDot:'Đợt 2',maKhoa:'CNTT',tenKhoa:'Công nghệ thông tin'};
 const one=render(FacultyReportContextPicker,{contexts:[c],faculty:'CNTT',dotId:'3',onChange(){}});assert.equal((one.match(/<select/g)??[]).length,1);assert.match(one,/Công nghệ thông tin/);
 const many=render(FacultyReportContextPicker,{contexts:[c,{...c,maKhoa:'D',tenKhoa:'Điện'}],faculty:'',dotId:'',onChange(){}});assert.equal((many.match(/<select/g)??[]).length,2);assert.match(many,/Chọn Khoa/);
});
test('BCK03-API exact report routes, explicit faculty, CSRF, versions and string bigint IDs',async()=>{
 const calls=[],api=load('api/faculty-reports.ts').facultyReportsApi({request:async(url,options={})=>{calls.push({url,options});return {json:async()=>({})};}});
 await api.progress('9007199254740993','CNTT');await api.detail('3','CNTT');await api.create('3','CNTT');await api.save('7','v',content());await api.originals('7');await api.preview('7','v');await api.sign('7',1,{version:'v',soTrang:2,x:60,y:60,width:180,height:70});await api.sign('7',2,{version:'v',soTrang:2,x:320,y:60,width:180,height:70});await api.dossier('7');await api.reconcile('7','v');
 assert.equal(calls[0].url,'/api/shcn/dot-sinh-hoat/9007199254740993/bao-cao-khoa/tien-do?maKhoa=CNTT');assert.equal(calls[1].url,'/api/shcn/dot-sinh-hoat/3/bao-cao-khoa?maKhoa=CNTT');
 assert.deepEqual(JSON.parse(calls[2].options.body),{maKhoa:'CNTT'});assert.equal(calls[3].options.method,'PUT');assert.equal(calls[4].url,'/api/shcn/bao-cao-khoa/7/kien-nghi-goc');assert.equal(calls.some(c=>c.options.method==='PATCH'),false);assert.match(calls[6].url,/thu-ky-ky$/);assert.match(calls[7].url,/truong-khoa-ky$/);
 for(const call of calls.filter(c=>c.options.body)){assert.equal(call.options.headers['X-CSRF-Protection'],'1');assert.equal(call.options.headers['Content-Type'],'application/json');}assert.deepEqual(JSON.parse(calls[9].options.body),{version:'v'});
});
test('BCK4 report contexts come from the authorized report boundary without class minutes access',async()=>{
 const calls=[],c={dotId:'3',tenDot:'Đợt 2',maKhoa:'CNTT',tenKhoa:'CNTT'};
 const api=load('api/faculty-reports.ts').facultyReportsApi({request:async(url)=>{calls.push(url);if(url!=='/api/shcn/bao-cao-khoa/ngu-canh')throw {status:403};return {json:async()=>({items:[c,{...c,dotId:'4',tenDot:'Đợt 3'}]})};}});
 const contexts=await api.contexts();assert.deepEqual(contexts.map(c=>c.dotId),['4','3']);assert.deepEqual(calls,['/api/shcn/bao-cao-khoa/ngu-canh']);
});
test('BCK03-NAV sidebar and direct route use the same confirmed report capability',async()=>{
 assert.equal(resolveRoute('/shcn/bao-cao-khoa',[],{}).kind,'denied');assert.equal(resolveRoute('/shcn/bao-cao-khoa',[],{shcnFacultyReportRead:true}).entry.view,'faculty-reports');
 assert.equal(visibleNavigation([{code:'shcn.baoCaoKhoa.read',active:true}],{}).some(i=>i.id==='shcn-faculty-reports'),false);
 const functions=[{code:'shcn.baoCaoKhoa.read',active:true}],signal=new AbortController().signal;
 assert.equal((await loadShcnNavigation(functions,{facultyReports:async()=>({read:true})},signal)).items[0].path,'/shcn/bao-cao-khoa');assert.deepEqual((await loadShcnNavigation(functions,{facultyReports:async()=>({read:false})},signal)).items,[]);
});
test('BCK03-SESSION two one-way consents select correct files and stop after completion',async()=>{
 let timer,reads=0;const commands=[];let current=dossier();
 const api={dossier:async()=>{reads++;return current;},sign:async(id,step,body)=>{commands.push({id,step,body});current=step===1?dossier({trangThai:'CHO_THU_KY_KHOA_KY',trangThaiKy:'queued',choPhepKyThuKy:false}):complete();return current;}};
 const s=createFacultyReportSigningSession({api,id:'7',setTimer:fn=>(timer=fn,1),clearTimer(){}});await s.start();await s.sign(1,{...box,x:60},reportSelectionKey(current));assert.equal(commands.length,1);current=second();await timer();assert.equal(reportFile(s.getState().dossier).id,'2');await s.sign(2,box,reportSelectionKey(current));assert.equal(reportFile(s.getState().dossier).id,'3');assert.deepEqual(commands.map(c=>c.step),[1,2]);assert.equal(reads,2);assert.equal(await s.sign(2,box,reportSelectionKey(current)),false);s.dispose();
});
test('BCK03-SESSION lost polling freezes signature, exposes recovery, never replays second POST',async()=>{
 let timer,fail=false,signs=0,reconciles=0,current=second();
 const api={dossier:async()=>{if(fail)throw new TypeError('offline');return current;},sign:async()=>{signs++;current=dossier({trangThai:'CHO_TRUONG_KHOA_KY',trangThaiKy:'signing',choPhepKyThuKy:false});return current;},reconcile:async()=>{reconciles++;return complete();}};
 const s=createFacultyReportSigningSession({api,id:'7',setTimer:fn=>(timer=fn,1),clearTimer(){}});await s.start();await s.sign(2,box,reportSelectionKey(current));fail=true;await timer();assert.equal(s.getState().blocked,true);assert.equal(await s.sign(2,box,reportSelectionKey(current)),false);assert.equal(signs,1);
 fail=false;current=second();current.choPhepDoiSoat=true;await s.reconcile();assert.equal(reconciles,1);assert.equal(signs,1);assert.equal(s.getState().dossier.trangThai,'HOAN_TAT_DA_GUI_CTSV');s.dispose();
});
test('BCK03-SESSION lost POST and double click cannot dispatch an extra command',async()=>{
 let release,signs=0;const api={dossier:async()=>second(),sign:()=>{signs++;return new Promise((resolve,reject)=>{release=reject;});}};
 const s=createFacultyReportSigningSession({api,id:'7'});await s.start();const pending=s.sign(2,box,reportSelectionKey(second()));assert.equal(await s.sign(2,box,reportSelectionKey(second())),false);release(new TypeError('offline'));await pending;assert.equal(s.getState().blocked,true);assert.equal(await s.sign(2,box,reportSelectionKey(second())),false);assert.equal(signs,1);s.dispose();
});
test('BCK03-API revoked and inactive write capabilities stay disabled although read remains allowed',async()=>{
 const api=load('api/faculty-reports.ts').facultyReportsApi({request:async(url)=>({json:async()=>url==='/api/xac-thuc/toi'?{functions:[{code:'shcn.baoCaoKhoa.prepare',active:false},{code:'shcn.baoCaoKhoa.signTruongKhoa',active:true}]}:{baoCaoKhoa:true,kyBaoCaoKhoa:true}})});
 assert.deepEqual(await api.access(),{read:true,canPrepare:false,canSignThuKy:false,canSignTruongKhoa:true});
 const probe=load('api/faculty-reports.ts').probeFacultyReportAccess;
 for(const status of [401,403,503]){const result=await probe({request:async()=>{throw {status};}});assert.equal(result.read,false);assert.equal(result.sessionEnded,status===401);assert.equal(result.error,status===503);}
});
test('BCK4 class-read permission does not substitute for denied report context scope',async()=>{
 const calls=[],api=load('api/faculty-reports.ts').facultyReportsApi({request:async(url)=>{calls.push(url);throw {status:403};}});
 await assert.rejects(()=>api.contexts(),error=>error.status===403);assert.deepEqual(calls,['/api/shcn/bao-cao-khoa/ngu-canh']);
});
test('report lookup skips missing contexts in order and stops at the first match', async () => {
  const contexts = ['A', 'B', 'C', 'D'].map(maKhoa => ({ dotId: '3', maKhoa }));
  const calls = [];
  const api = load('api/faculty-reports.ts').facultyReportsApi({
    async request(url) {
      calls.push(url);
      if (url.endsWith('=A')) throw { status: 404 };
      return { json: async () => ({ id: url.endsWith('=C') ? '7' : '8' }) };
    },
  });
  assert.equal(await api.findContext('7', contexts), contexts[2]);
  assert.deepEqual(calls, [
    '/api/shcn/bao-cao-khoa/7/ho-so-ky',
    ...['A', 'B', 'C'].map(code => '/api/shcn/dot-sinh-hoat/3/bao-cao-khoa?maKhoa=' + code),
  ]);
});

test('report lookup propagates a forbidden detail without probing the next context', async () => {
  const denied = { status: 403 };
  const calls = [];
  const api = load('api/faculty-reports.ts').facultyReportsApi({
    async request(url) {
      calls.push(url);
      if (url.endsWith('=A')) throw denied;
      return { json: async () => dossier() };
    },
  });
  const contexts = ['A', 'B'].map(maKhoa => ({ dotId: '3', maKhoa }));
  await assert.rejects(api.findContext('7', contexts), error => error === denied);
  assert.equal(calls.length, 2);
});

test('BCK03-API deep link resolves an authorized report without adding a detail-by-ID endpoint',async()=>{
 const c={dotId:'3',tenDot:'Đợt',maKhoa:'CNTT',tenKhoa:'CNTT'},calls=[];
 const api=load('api/faculty-reports.ts').facultyReportsApi({request:async(url)=>{calls.push(url);return {json:async()=>url.includes('ho-so-ky')?dossier():detail()};}});
 assert.deepEqual(await api.findContext('7',[c]),c);assert.deepEqual(calls,['/api/shcn/bao-cao-khoa/7/ho-so-ky','/api/shcn/dot-sinh-hoat/3/bao-cao-khoa?maKhoa=CNTT']);
});
test('BCK03-SESSION wrong dossier ID or a revoked scope blocks commands and clears sensitive dossier',async()=>{
 let failed=false;const api={dossier:async()=>{if(failed)throw {status:404,code:'NOT_FOUND'};return dossier();}};
 const s=createFacultyReportSigningSession({api,id:'7'});await s.start();failed=true;await s.readLatest();assert.equal(s.getState().dossier,null);assert.equal(s.getState().blocked,true);s.dispose();
 const other=createFacultyReportSigningSession({api:{dossier:async()=>dossier({id:'99'})},id:'7'});assert.equal(await other.start(),false);assert.equal(other.getState().blocked,true);other.dispose();
});
test('BCK03-SESSION late reads after disposal cannot replace the current report',async()=>{
 let resolve;const changes=[],s=createFacultyReportSigningSession({api:{dossier:()=>new Promise(r=>{resolve=r;})},id:'7',onChange:value=>changes.push(value)});
 const pending=s.start();s.dispose();const before=changes.length;resolve(dossier());assert.equal(await pending,false);assert.equal(changes.length,before);
});
test('BCK03-SSR existing academic year is displayed once and report headings keep all six sections',()=>{
 const {FacultyReportEditor}=load('components/faculty-reports/FacultyReportEditor.tsx');const html=render(FacultyReportEditor,{detail:detail({tenHocKy:'Học kỳ 1 năm học 2026-2027'}),draft:content(),readOnly:true,onChange(){}});
 assert.equal((html.match(/2026-2027/g)??[]).length,1);assert.equal((html.match(/<h4>/g)??[]).length,6);
});
test('BCK03-RECOVERY external content or state changes preserve unsaved text behind an explicit reload',()=>{
 const before={detail:detail(),textDirty:true,changes:{},originals:{items:[]}};
 assert.equal(reportRefreshConflict(before,{detail:detail({version:'next'}),originals:{items:[]}}),false);
 assert.equal(reportRefreshConflict(before,{detail:detail({mucIiNoiDung:{...content(),ketLuanChung:'Người khác sửa'}}),originals:{items:[]}}),true);
 assert.equal(reportRefreshConflict(before,{detail:detail({trangThai:'CHO_TRUONG_KHOA_KY'}),originals:{items:[]}}),true);
 assert.equal(reportRefreshConflict({...before,textDirty:false},{detail:detail(),originals:{items:[{kienNghiId:'91',duocChonGuiCtsv:true}]}}),false);
});

test('canonical head signing comes from backend and legacy IAM cannot restore revoked signing',async()=>{
 for(const allowed of [true,false]){
  const api=load('api/faculty-reports.ts').facultyReportsApi({request:async(url)=>({json:async()=>url==='/api/xac-thuc/toi'?{functions:allowed?[]:[{code:'shcn.baoCaoKhoa.signTruongKhoa',active:true}]}:{baoCaoKhoa:true,kyBaoCaoKhoa:allowed}})});
  assert.equal((await api.access()).canSignTruongKhoa,allowed);
 }
});

test('degraded report discovery is retryable and does not block a verified manager',async()=>{
 const probe=load('api/faculty-reports.ts').probeFacultyReportAccess;
 for(const allowed of [true,false]){
  const result=await probe({request:async()=>({json:async()=>({vaiTroDongSanSang:false,baoCaoKhoa:allowed})})});
  assert.equal(result.read,allowed);assert.equal(result.error,!allowed);assert.equal(result.sessionEnded,false);
 }
});


test('SK06 report timeout tells the user to read current state before continuing',()=>{
 const error=new DOMException('signal timed out','TimeoutError');
 assert.match(reportError(error),/Quá thời gian chờ/);
 assert.doesNotMatch(reportError(error),/signal timed out/);
});


test('specialist report view shows only PDF even if a caller requests inline content',()=>{
 const {FacultyReportReadView}=load('pages/FacultyReportsPage.tsx');
 const html=render(FacultyReportReadView,{detail:detail({trangThai:'HOAN_TAT_DA_GUI_CTSV'}),showContent:true,originals:[],pdf:React.createElement('p',null,'Chưa có PDF sẵn sàng')});
 assert.match(html,/Chưa có PDF sẵn sàng/);
 assert.doesNotMatch(html,/Nội dung báo cáo|I\. Thông tin chung|Đã triển khai|Đề nghị thực hiện|role="tab"/);
 assert.doesNotMatch(html,/<textarea|Lưu nháp|Tạo &amp; Xem trước PDF|Ký số chuyển Trưởng khoa/);
});
test('specialist content view never exposes a report before it has been submitted',()=>{
 const {FacultyReportReadView}=load('pages/FacultyReportsPage.tsx');
 for(const state of ['DANG_SOAN','CHO_THU_KY_KHOA_KY','CHO_TRUONG_KHOA_KY']){
  const html=render(FacultyReportReadView,{detail:detail({trangThai:state}),showContent:true,pdf:React.createElement('p',null,'PDF')});
  assert.doesNotMatch(html,/Đã triển khai|Đề nghị thực hiện|Nội dung báo cáo/);
 }
});
test('report selection guidance follows the enabled field instead of implying data is missing',()=>{
 const {FacultyReportSelectionState,FacultyReportContextPicker}=load('pages/FacultyReportsPage.tsx');
 const first=render(FacultyReportSelectionState,{faculty:''});assert.match(first,/Chọn Khoa để xem báo cáo/);assert.doesNotMatch(first,/Dữ liệu sẽ xuất hiện/);
 const next=render(FacultyReportSelectionState,{faculty:'CNTT'});assert.match(next,/Chọn đợt SHCN/);
 const c={dotId:'3',tenDot:'Đợt',maKhoa:'CNTT',tenKhoa:'CNTT'};
 const picker=render(FacultyReportContextPicker,{contexts:[c,{...c,maKhoa:'D',tenKhoa:'Điện'}],faculty:'',dotId:'',onChange(){}});
 assert.match(picker,/Chọn Khoa trước/);
});
test('PDF-only report access uses backend read capability without a separate content-review flag',async()=>{
 for(const allowed of [true,false]){
  const api=load('api/faculty-reports.ts').facultyReportsApi({request:async(url)=>({json:async()=>url==='/api/xac-thuc/toi'?{functions:[{code:'shcn.kienNghi.manage',active:true}]}:{baoCaoKhoa:allowed,kienNghi:true}})});
  const access=await api.access();assert.equal(access.read,allowed);assert.equal(Object.hasOwn(access,'canReview'),false);
 }
});

const bootstrapPath='/api/ctsv/nen-tang/toi/quyen-han';
const secretaryBootstrap=(patch={})=>({contextualAreas:{SHCN:{DON_VI:{mode:'ACTIVE',navPermissions:['shcn.baoCaoKhoa.manage']}}},degradedModules:[],...patch});
test('canonical secretary permission enables report preparation and signing without IAM legacy functions',async()=>{
 const calls=[];
 const api=load('api/faculty-reports.ts').facultyReportsApi({request:async(url)=>{calls.push(url);return {json:async()=>url===bootstrapPath?secretaryBootstrap():{baoCaoKhoa:true,vaiTroDongSanSang:true}};}});
 assert.deepEqual(await api.access(),{read:true,canPrepare:true,canSignThuKy:true,canSignTruongKhoa:false});
 assert.deepEqual(calls.sort(),['/api/shcn/lich-cua-toi/quyen',bootstrapPath].sort());
});
test('secretary write controls fail closed on revoked, historical, degraded or wrong-area permissions',async()=>{
 const cases=[
  {bootstrap:secretaryBootstrap({contextualAreas:{}}),scope:{baoCaoKhoa:true}},
  {bootstrap:secretaryBootstrap({contextualAreas:{SHCN:{DON_VI:{mode:'ACTIVE',navPermissions:[]}}}}),scope:{baoCaoKhoa:true}},
  {bootstrap:secretaryBootstrap({contextualAreas:{SHCN:{DON_VI:{mode:'HISTORY_ONLY',navPermissions:['shcn.baoCaoKhoa.manage']}}}}),scope:{baoCaoKhoa:true}},
  {bootstrap:secretaryBootstrap({contextualAreas:{SHCN:{CA_NHAN:{mode:'ACTIVE',navPermissions:['shcn.baoCaoKhoa.manage']}}}}),scope:{baoCaoKhoa:true}},
  {bootstrap:secretaryBootstrap({degradedModules:['SHCN']}),scope:{baoCaoKhoa:true}},
  {bootstrap:secretaryBootstrap(),scope:{baoCaoKhoa:false}},
  {bootstrap:secretaryBootstrap(),scope:{baoCaoKhoa:true,vaiTroDongSanSang:false}},
 ];
 for(const fixture of cases){
  const api=load('api/faculty-reports.ts').facultyReportsApi({request:async(url)=>({json:async()=>url===bootstrapPath?fixture.bootstrap:url==='/api/xac-thuc/toi'?{functions:[{code:'shcn.baoCaoKhoa.prepare',active:true},{code:'shcn.baoCaoKhoa.signThuKy',active:true},{code:'shcn.baoCaoKhoa.manage',active:true}]}:fixture.scope})});
  const rights=await api.access();assert.equal(rights.canPrepare,false);assert.equal(rights.canSignThuKy,false);
 }
});
test('faculty-scoped preparation also requires report evidence and never converts a head reader into an editor',()=>{
 const {facultyReportWorkspaceAccess}=load('pages/FacultyReportsPage.tsx');
 assert.equal(facultyReportWorkspaceAccess(access,progress(41),null).canPrepare,true);
 assert.equal(facultyReportWorkspaceAccess(access,null,null).canPrepare,false);
 assert.equal(facultyReportWorkspaceAccess(access,progress(41),detail()).canPrepare,true);
 assert.equal(facultyReportWorkspaceAccess(access,progress(41),detail({duocSua:false,trangThai:'CHO_THU_KY_KHOA_KY'})).canPrepare,true);
 for(const trangThai of ['DANG_SOAN','CHO_TRUONG_KHOA_KY','HOAN_TAT_DA_GUI_CTSV']){
  const scoped=facultyReportWorkspaceAccess({...access,canSignTruongKhoa:true},progress(41),detail({duocSua:false,trangThai}));
  assert.equal(scoped.canPrepare,false);assert.equal(scoped.canSignTruongKhoa,true);
 }
 assert.equal(facultyReportWorkspaceAccess({...access,canPrepare:false},progress(41),detail()).canPrepare,false);
});
