import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import {createRequire} from 'node:module';
import {fileURLToPath} from 'node:url';
import ts from 'typescript';
import React from 'react';
import {renderToStaticMarkup} from 'react-dom/server';
import {attendanceError,validateMinutes,minutesDraft,canEditMinutes,minutesSignStep,minutesFile,minutesSelectionKey,minutesSignBody,minutesFieldErrors,minutesError,createMinutesSigningSession} from '../src/features/shcn/model/class-minutes.mjs';
import {handoverLabel} from '../src/features/shcn/model/my-schedule.mjs';
import {resolveRoute,visibleNavigation} from '../src/app/navigation/modules.mjs';
import {loadShcnNavigation} from '../src/features/shcn/model/navigation.mjs';

const file=id=>({id,tenTep:`bien-ban-${id}.pdf`,sha256:id.repeat(64),ready:true});
const box={page:2,x:60,y:50,width:190,height:65};
const fields=['CHUOI','VAN_BAN','SO_NGUYEN','NGAY','BOOLEAN'].map((k,i)=>({maTruong:'F'+i,nhan:'Trường '+k,kieuDuLieu:k,batBuoc:true,nguonDien:'NGUOI_DUNG'}));
function detail(patch={}){return {id:'7',lichHopId:'17',dotId:'3',maKhoa:'A',version:'AAAAAAAAAAE=',trangThai:'DANG_SOAN',duocSua:true,cheDoBanGiao:false,loaiHienThiGvcn:null,thongTinChot:{tenDot:'Đợt cuối kỳ',tenLop:'26T1',maLop:'26T1',tenKhoa:'Khoa CNTT',tenNganh:'CNTT',khoaHoc:'2026',tenGiaoVien:'Thầy A',tenLopTruong:'Nguyễn An',ngayHop:'2026-12-14',tietDau:11,tietCuoi:12,hinhThuc:'ONLINE'},mauBienBan:{tenMau:'Mẫu đợt',muc:[{maMuc:'ND',tieuDe:'Nội dung sinh hoạt',thuTuHienThi:1,loaiMuc:'NOI_DUNG',cauHinhTruong:fields}]},tongSoSv:30,soSvCoMat:28,soSvVangMat:2,noiDung:{ND:{F0:'Trao đổi',F1:'Kết luận',F2:0,F3:'2026-12-14',F4:false}},kienNghiSinhVien:[{id:'90',noiDung:'Tăng giờ mở thư viện'}],kienNghiGvcn:[],...patch};}
function dossier(patch={}){return {id:'7',version:'AAAAAAAAAAE=',trangThai:'DANG_SOAN',tepGoc:file('1'),tepSauBuoc1:null,tepHoanTat:null,sha256TapDuLieu:'hash',yeuCauKyId:'30',trangThaiKy:'prepared',maLoi:null,choPhepKyLopTruong:true,choPhepKyGvcn:false,choPhepDoiSoat:false,buocKy:[],...patch};}
const working=()=>dossier({trangThai:'CHO_LOP_TRUONG_KY',trangThaiKy:'queued',choPhepKyLopTruong:false,version:'AAAAAAAAAAI='});
const second=()=>dossier({trangThai:'CHO_GVCN_KY',choPhepKyLopTruong:false,choPhepKyGvcn:true,tepSauBuoc1:file('2'),version:'AAAAAAAAAAM='});
const complete=()=>dossier({trangThai:'HOAN_TAT',choPhepKyLopTruong:false,tepSauBuoc1:file('2'),tepHoanTat:file('3'),trangThaiKy:'completed',version:'AAAAAAAAAAQ='});
function fixture(overrides={}){let current=dossier(),refreshes=0;const calls=[],tasks=new Map();let timer=0;const api={dossier:async()=>{calls.push('GET');return structuredClone(current);},sign:async(...args)=>{calls.push(['SIGN',...args]);current=args[1]===1?working():{...second(),choPhepKyGvcn:false,trangThaiKy:'queued'};return structuredClone(current);},preview:async()=>current,reconcile:async(...args)=>{calls.push(['RECONCILE',...args]);return working();},...overrides};const session=createMinutesSigningSession({api,id:'7',onRefresh:async()=>{refreshes++;},setTimer:(fn)=>{tasks.set(++timer,fn);return timer;},clearTimer:id=>tasks.delete(id)});return {session,api,calls,tasks,setCurrent:v=>current=v,get refreshes(){return refreshes;},tick:async()=>{const [id,fn]=tasks.entries().next().value;tasks.delete(id);await fn();}};}

test('BB03-VAL-01 attendance permits an empty draft and validates all three int32 counts',()=>{
 assert.equal(attendanceError({}), '');assert.match(attendanceError({},true),/đủ/);
 for(const values of [[30,28,1],[30,null,30],[-1,0,-1],[3.5,2,1.5],[2147483648,2147483648,0]])assert.ok(attendanceError({tongSoSv:values[0],soSvCoMat:values[1],soSvVangMat:values[2]}));
 assert.equal(attendanceError({tongSoSv:0,soSvCoMat:0,soSvVangMat:0},true),'');assert.equal(attendanceError(detail(),true),'');
});
test('BB03-VAL-02 five types, false/zero, required and real calendar dates follow BB01',()=>{
 const d=detail();assert.deepEqual(validateMinutes(d,d,true),{});
 for(const [key,value] of [['F0','  '],['F2',1.5],['F3','2026-02-30'],['F4',null]]){const draft=minutesDraft(d);draft.noiDung.ND[key]=value;assert.ok(validateMinutes(d,draft,true)['ND.'+key]);}
 const draft=minutesDraft(d);draft.noiDung.ND.F0=null;assert.deepEqual(validateMinutes(d,draft,false),{});
});
test('BB03-VAL-03 draft preserves recommendation identities and excludes server-only fields',()=>{
 const d=detail(),draft=minutesDraft(d);assert.equal(draft.kienNghiSinhVien[0].id,'90');draft.noiDung.ND.F0='Đổi';assert.equal(d.noiDung.ND.F0,'Trao đổi');assert.deepEqual(Object.keys(draft).sort(),['version','tongSoSv','soSvCoMat','soSvVangMat','noiDung','kienNghiSinhVien','kienNghiGvcn'].sort());
 draft.kienNghiGvcn=[{id:null,noiDung:' '}];assert.ok(validateMinutes(d,draft,false)['kienNghiGvcn.0']);draft.kienNghiGvcn[0].noiDung='x'.repeat(4001);assert.ok(validateMinutes(d,draft,false)['kienNghiGvcn.0']);
});
test('BB03-VAL-04 clearing a date is nullable; malformed date strings are invalid even in a draft',()=>{
 const d=detail(),draft=minutesDraft(d);draft.noiDung.ND.F3=null;assert.deepEqual(validateMinutes(d,draft,false),{});draft.noiDung.ND.F3='';assert.ok(validateMinutes(d,draft,false)['ND.F3']);
 assert.deepEqual(minutesFieldErrors({fields:['diemDanh','noiDung.ND.F3','kienNghiSinhVien[0].noiDung']}),{diemDanh:'Kiểm tra đủ ba số điểm danh và tổng số sinh viên.','ND.F3':'Kiểm tra nội dung và kiểu dữ liệu của trường này.','kienNghiSinhVien.0':'Kiểm tra nội dung kiến nghị, tối đa 4000 ký tự.'});
});
test('BB03-STATE-01 server flags, pinned teacher and file readiness gate both one-way steps',()=>{
 assert.equal(canEditMinutes(detail()),true);
 for(const patch of [{duocSua:false},{cheDoBanGiao:true},{loaiHienThiGvcn:'LICH_SU_DA_PHU_TRACH'},{trangThai:'CHO_GVCN_KY'}])assert.equal(canEditMinutes(detail(patch)),false);
 assert.equal(minutesSignStep(dossier(),detail()),1);assert.equal(minutesSignStep(second(),detail({duocSua:false,trangThai:'CHO_GVCN_KY'})),2);
 for(const d of [detail({cheDoBanGiao:true}),detail({loaiHienThiGvcn:'LICH_SU_DA_PHU_TRACH'}),detail({loaiHienThiGvcn:'HO_SO_BAN_GIAO'})])assert.equal(minutesSignStep(second(),d),0);
 assert.equal(minutesSignStep(complete(),detail()),0);assert.equal(minutesSignStep(dossier({tepGoc:null}),detail()),0);
 assert.equal(minutesFile(second()).id,'2');assert.equal(minutesFile(complete()).id,'3');
});
test('BB03-STATE-02 signature requests bind geometry, current file and version',()=>{
 assert.deepEqual(minutesSignBody(dossier(),box,minutesSelectionKey(dossier()),1),{version:'AAAAAAAAAAE=',soTrang:2,x:60,y:50,width:190,height:65});
 assert.throws(()=>minutesSignBody(second(),box,minutesSelectionKey(dossier()),2));assert.throws(()=>minutesSignBody(dossier(),{...box,width:0},minutesSelectionKey(dossier()),1));
});
test('BB03-SIGN-01 202 is single-flight; GET polling follows both steps and refreshes parent',async()=>{
 const f=fixture();await f.session.start();assert.equal(await f.session.sign(1,box,minutesSelectionKey(dossier())),true);assert.equal(f.tasks.size,1);
 f.setCurrent(second());await f.tick();assert.equal(f.session.getState().dossier.tepSauBuoc1.id,'2');assert.equal(f.tasks.size,0);
 assert.equal(await f.session.sign(2,box,minutesSelectionKey(second())),true);f.setCurrent(complete());await f.tick();assert.equal(f.session.getState().dossier.tepHoanTat.id,'3');assert.equal(f.calls.filter(c=>Array.isArray(c)&&c[0]==='SIGN').length,2);assert.equal(f.tasks.size,0);assert.ok(f.refreshes>=4);f.session.dispose();
});
test('BB03-SIGN-02 lost response and 409 block writes until an explicit read; never replay',async()=>{
 for(const error of [new TypeError('network'),{status:409,code:'VERSION_CONFLICT'},{status:503,code:'DEPENDENCY_UNAVAILABLE'}]){let writes=0;const f=fixture({sign:async()=>{writes++;throw error;}});await f.session.start();assert.equal(await f.session.sign(1,box,minutesSelectionKey(dossier())),false);assert.equal(f.session.getState().blocked,true);assert.equal(await f.session.sign(1,box,minutesSelectionKey(dossier())),false);assert.equal(writes,1);assert.equal(f.tasks.size,0);f.setCurrent(working());await f.session.readLatest();assert.equal(f.tasks.size,1);f.session.dispose();}
});
test('BB03-SIGN-03 stale confirmation, double click and forbidden reads are safe',async()=>{
 let release,writes=0;const f=fixture({sign:async()=>{writes++;return new Promise(resolve=>release=()=>resolve(working()));}});await f.session.start();assert.equal(await f.session.sign(1,box,'stale'),false);assert.equal(writes,0);
 const first=f.session.sign(1,box,minutesSelectionKey(dossier()));assert.equal(await f.session.sign(1,box,minutesSelectionKey(dossier())),false);release();await first;assert.equal(writes,1);
 f.api.dossier=async()=>{throw {status:403};};await f.session.readLatest();assert.equal(f.session.getState().dossier,null);f.session.dispose();
});
test('BB03-SIGN-04 reconcile uses only current version; unknown never automatically signs again',async()=>{
 const f=fixture();f.setCurrent(dossier({trangThaiKy:'unknown',choPhepKyLopTruong:false,choPhepDoiSoat:true}));await f.session.start();assert.equal(f.tasks.size,0);assert.equal(await f.session.reconcile(),true);assert.deepEqual(f.calls.find(c=>Array.isArray(c)&&c[0]==='RECONCILE'),['RECONCILE','7','AAAAAAAAAAE=']);assert.equal(f.calls.filter(c=>Array.isArray(c)&&c[0]==='SIGN').length,0);f.session.dispose();
});
test('BB03-SIGN-05 dispose aborts a slow read and ignores late results',async()=>{
 let release,signal;const f=fixture({dossier:async(_id,s)=>{signal=s;return new Promise(resolve=>release=resolve);}});const pending=f.session.start();f.session.dispose();assert.equal(signal.aborted,true);release(dossier());await pending;assert.equal(f.session.getState().dossier,null);assert.equal(f.tasks.size,0);
});
test('BB03-SIGN-06 preview uses the saved version and refreshes without starting a signing attempt',async()=>{
 const f=fixture({preview:async(id,version)=>{f.calls.push(['PREVIEW',id,version]);return dossier({version:'AAAAAAAAAAI='});}});await f.session.start();assert.equal(await f.session.preview('AAAAAAAAAAE='),true);assert.deepEqual(f.calls.find(c=>Array.isArray(c)),['PREVIEW','7','AAAAAAAAAAE=']);assert.equal(f.calls.filter(c=>Array.isArray(c)&&c[0]==='SIGN').length,0);assert.equal(f.refreshes,1);assert.equal(f.tasks.size,0);f.session.dispose();
});
test('BB03-SIGN-07 failed read-back after acceptance blocks another command',async()=>{
 let writes=0;const session=createMinutesSigningSession({id:'7',api:{dossier:async()=>dossier(),sign:async()=>{writes++;return working();}},onRefresh:async()=>{throw {status:503};}});await session.start();assert.equal(await session.sign(1,box,minutesSelectionKey(dossier())),false);assert.equal(session.getState().blocked,true);assert.equal(await session.sign(1,box,minutesSelectionKey(dossier())),false);assert.equal(writes,1);session.dispose();
});
test('BB03-SIGN-08 poll failure stops polling and an explicit read resumes the existing attempt',async()=>{
 const f=fixture();f.setCurrent(working());await f.session.start();const get=f.api.dossier;f.api.dossier=async()=>{throw {status:503};};await f.tick();assert.equal(f.session.getState().blocked,true);assert.equal(f.tasks.size,0);f.api.dossier=get;await f.session.readLatest();assert.equal(f.tasks.size,1);assert.equal(f.calls.filter(c=>Array.isArray(c)).length,0);f.session.dispose();
});
test('BB03-NAV-01 menu and direct URL require backend-confirmed read capability',async()=>{
 assert.equal(resolveRoute('/shcn/bien-ban-lop',[],{}).kind,'denied');assert.equal(resolveRoute('/shcn/bien-ban-lop',[],{shcnClassMinutesRead:true}).kind,'page');assert.ok(visibleNavigation([],{shcnClassMinutesRead:true}).some(i=>i.id==='shcn-class-minutes'));
 for(const read of [true,false]){const result=await loadShcnNavigation([{code:'shcn.bienBanLop.read',active:true}],{classMinutes:async()=>({read})},new AbortController().signal);assert.equal(result.items.some(i=>i.path==='/shcn/bien-ban-lop'),read);}
});

const require=createRequire(import.meta.url),root=path.resolve(path.dirname(fileURLToPath(import.meta.url)),'../src/features/shcn'),cache=new Map();
function load(relative){const filename=path.resolve(root,relative);if(cache.has(filename))return cache.get(filename).exports;const module={exports:{}};cache.set(filename,module);const result=ts.transpileModule(fs.readFileSync(filename,'utf8'),{reportDiagnostics:true,fileName:filename.replace(/\.mjs$/,'.ts'),compilerOptions:{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX}});assert.deepEqual(result.diagnostics?.filter(d=>d.category===ts.DiagnosticCategory.Error)??[],[],filename);const code=result.outputText;
 const local=specifier=>{if(specifier.endsWith('.css'))return {__esModule:true,default:new Proxy({},{get:(_,key)=>String(key)})};if(specifier.includes('shared/ui/pdf'))return {PdfViewer:()=>React.createElement('div',{'data-pdf-viewer':true})};if(!specifier.startsWith('.'))return require(specifier);const base=path.resolve(path.dirname(filename),specifier),target=[base,base+'.tsx',base+'.ts',base+'.mjs',path.join(base,'index.ts')].find(v=>fs.existsSync(v)&&fs.statSync(v).isFile());assert.ok(target,specifier);return load(path.relative(root,target));};new Function('require','module','exports',code)(local,module,module.exports);return module.exports;}
test('BB03-API-01 exact list, draft and signing contracts retain bigint IDs as strings',async()=>{
 const calls=[],api=load('api/class-minutes.ts').classMinutesApi({request:async(url,options={})=>{calls.push({url,options});return {json:async()=>({items:[]})};}});await api.list({dotId:'9007199254740993',trangThai:'CHO_GVCN_KY',cheDo:'HO_SO_BAN_GIAO'},1);await api.detail('17');await api.save('17',minutesDraft(detail()));await api.preview('7','v');await api.sign('7',2,{version:'v',soTrang:2,x:0,y:0,width:10,height:10});await api.reconcile('7','v');
 const q=new URL(calls[0].url,'https://local').searchParams;assert.equal(q.get('dotId'),'9007199254740993');assert.equal(q.get('page'),'1');assert.equal(q.get('size'),'25');assert.equal(calls[1].url,'/api/shcn/bien-ban-lop/theo-lich/17');assert.equal(calls[2].options.method,'PUT');assert.equal(calls[4].url,'/api/shcn/bien-ban-lop/7/gvcn-ky');assert.deepEqual(JSON.parse(calls[5].options.body),{version:'v'});assert.equal(calls[3].options.headers['X-CSRF-Protection'],'1');
});
test('BB03-API-02 access is verified by the existing scoped list, not an invented permission endpoint',async()=>{
 const {probeClassMinutesAccess}=load('api/class-minutes.ts');let called='';assert.equal((await probeClassMinutesAccess({request:async(url)=>{called=url;return {json:async()=>({items:[]})};}})).read,true);assert.equal(called,'/api/shcn/bien-ban-lop?page=0&size=1');
 for(const status of [401,403,503]){const result=await probeClassMinutesAccess({request:async()=>{throw {status};}});assert.equal(result.read,false);assert.equal(result.sessionEnded,status===401);assert.equal(result.error,status===503);}
});
test('BCK4 direct class minutes route stays forbidden for a head denied by the backend preflight',async()=>{
 const {probeClassMinutesAccess}=load('api/class-minutes.ts'),calls=[];
 const result=await probeClassMinutesAccess({request:async url=>{calls.push(url);throw {status:403,code:'FORBIDDEN'};}});
 assert.deepEqual(result,{read:false,error:false,sessionEnded:false});
 assert.equal(resolveRoute('/shcn/bien-ban-lop',[{code:'shcn.bienBanLop.read',active:true}],{shcnClassMinutesRead:result.read}).kind,'denied');
 assert.equal(calls.length,1);assert.match(calls[0],/^\/api\/shcn\/bien-ban-lop\?/);
});
test('BB03-SSR-01 five dynamic inputs, required marks, readonly snapshot and separate recommendations',()=>{
 const {MinutesFormPanel}=load('components/class-minutes/MinutesFormPanel.tsx');const html=renderToStaticMarkup(React.createElement(MinutesFormPanel,{detail:detail(),draft:minutesDraft(detail()),disabled:false,errors:{},onChange(){}}));
 for(const type of ['text','number','date'])assert.match(html,new RegExp('type="'+type+'"'));assert.match(html,/<textarea/);assert.match(html,/<select/);assert.match(html,/<option value="false" selected="">Không/);assert.match(html,/Trường CHUOI \*/);assert.match(html,/Kiến nghị của Sinh viên/);assert.match(html,/Kiến nghị của GVCN/);assert.match(html,/Trực tuyến \/ Ms Teams/);assert.match(html,/Nguyễn An/);assert.doesNotMatch(html,/linkMinhChung|video|Trả lại/);
});
test('BB03-SSR-02 handover/history lock content and preserve exact pinned teacher labels',()=>{
 const {MinutesFormPanel}=load('components/class-minutes/MinutesFormPanel.tsx');for(const mode of ['LICH_SU_DA_PHU_TRACH','HO_SO_BAN_GIAO']){const d=detail({duocSua:false,loaiHienThiGvcn:mode,cheDoBanGiao:mode==='HO_SO_BAN_GIAO'});const html=renderToStaticMarkup(React.createElement(MinutesFormPanel,{detail:d,draft:minutesDraft(d),disabled:false,errors:{},onChange(){}}));assert.ok(handoverLabel({...d,tenGiaoVien:d.thongTinChot.tenGiaoVien}).includes('(chỉ đọc)'));assert.doesNotMatch(html,/<input|<textarea|Thêm kiến nghị|Xóa kiến nghị/);assert.match(html,/Tăng giờ mở thư viện/);}
});
test('BB03-SSR-03 signing controls are absent for readonly and complete dossiers',()=>{
 const {MinutesSigningControls}=load('components/class-minutes/MinutesSigningPanel.tsx');for(const [d,info] of [[complete(),detail({trangThai:'HOAN_TAT',duocSua:false})],[second(),detail({cheDoBanGiao:true,duocSua:false})]]){const html=renderToStaticMarkup(React.createElement(MinutesSigningControls,{dossier:d,detail:info,disabled:false,selection:box,page:2,onSign(){},onRead(){},onReconcile(){}}));assert.doesNotMatch(html,/Ký số hoàn tất|Ký số biên bản|chọn vùng|Trả lại|TEST|@/);}
});
test('BB03-SSR-04 the second step names GVCN and renders no return or certificate banner',()=>{
 const {MinutesSigningControls}=load('components/class-minutes/MinutesSigningPanel.tsx');const html=renderToStaticMarkup(React.createElement(MinutesSigningControls,{dossier:second(),detail:detail({duocSua:false,trangThai:'CHO_GVCN_KY'}),disabled:false,selection:box,page:2,onSign(){},onRead(){},onReconcile(){}}));assert.match(html,/GVCN ký hoàn tất/);assert.match(html,/Ký số hoàn tất/);assert.doesNotMatch(html,/Trả lại|Ký số biên bản|TEST|@/);
});
test('BB03-SSR-05 list preserves both rule 9 labels and opens the schedule ID, not minutes ID',()=>{
 const {ClassMinutesTable}=load('pages/ClassMinutesPage.tsx');const items=['LICH_SU_DA_PHU_TRACH','HO_SO_BAN_GIAO'].map((mode,i)=>({...detail(),lichHopId:String(17+i),tenDot:'Đợt đầu kỳ',tenLop:'26T1',tenKhoa:'Khoa A',tenGiaoVien:'Thầy A',ngayHop:'2026-12-14',duocSua:false,loaiHienThiGvcn:mode}));const html=renderToStaticMarkup(React.createElement(ClassMinutesTable,{items,onOpen(){}}));assert.match(html,/Lịch sử đã phụ trách \(chỉ đọc\)/);assert.match(html,/Hồ sơ bàn giao \(chỉ đọc\) · GVCN đợt này: Thầy A/);assert.doesNotMatch(html,/Soạn biên bản|Trả lại/);
});
test('BB03-UPDATE-01 semester information contains an existing academic year only once',()=>{
 const model=load('model/class-minutes.mjs');assert.equal(model.formatSemester('Học kỳ 1 năm học 2026-2027','2026-2027'),'Học kỳ 1 năm học 2026-2027');assert.equal(model.formatSemester('Học kỳ 1','2026-2027'),'Học kỳ 1 (2026-2027)');
 const {MinutesFormPanel}=load('components/class-minutes/MinutesFormPanel.tsx'),d=detail();d.thongTinChot.tenHocKy='Học kỳ 1 năm học 2026-2027';d.thongTinChot.namHoc='2026-2027';const html=renderToStaticMarkup(React.createElement(MinutesFormPanel,{detail:d,draft:minutesDraft(d),disabled:false,errors:{},onChange(){}}));assert.equal((html.match(/2026-2027/g)??[]).length,1);assert.doesNotMatch(html,/Học kỳ \/ Năm học/);assert.equal((html.match(/<dt>/g)??[]).length,6);
});
test('BB03-UPDATE-02 untouched attendance is quiet; a submitted error appears once and clears when valid',()=>{
 const {MinutesFormPanel}=load('components/class-minutes/MinutesFormPanel.tsx'),d=detail({id:null,trangThai:'CHUA_LAP'}),draft=minutesDraft(d);draft.soSvCoMat=27;
 const render=submitted=>renderToStaticMarkup(React.createElement(MinutesFormPanel,{detail:d,draft,disabled:false,errors:{},submitted,onChange(){}}));
 assert.doesNotMatch(render(false),/role="alert"|aria-invalid="true"/);assert.equal((render(true).match(/Có mặt \+ Vắng mặt phải bằng Tổng số SV\./g)??[]).length,1);assert.equal((render(true).match(/aria-invalid="true"/g)??[]).length,3);draft.soSvVangMat=3;assert.doesNotMatch(render(true),/role="alert"|aria-invalid="true"/);
});
test('BB03-UPDATE-03 quick attendance follows a previous automatic value and preserves a manual override',()=>{
 const {updateMinutesAttendance}=load('model/class-minutes.mjs');const empty={...minutesDraft(detail()),tongSoSv:null,soSvCoMat:null,soSvVangMat:null};const total=updateMinutesAttendance(empty,'tongSoSv',30,false);const present=updateMinutesAttendance(total,'soSvCoMat',28,false);assert.equal(present.soSvVangMat,2);
 assert.equal(updateMinutesAttendance(present,'tongSoSv',31,true).soSvVangMat,3);const manual={...present,soSvVangMat:7};assert.equal(updateMinutesAttendance(manual,'soSvCoMat',27,true).soSvVangMat,7);assert.equal(updateMinutesAttendance(present,'soSvVangMat',5,true).soSvVangMat,5);assert.equal(updateMinutesAttendance(present,'soSvCoMat',35,false).soSvVangMat,2);
});
test('BB03-UPDATE-04 two tabs select content only for an authorized draft editor',()=>{
 const {MinutesDetailTabs}=load('pages/ClassMinutesPage.tsx');for(const d of [detail({trangThai:'CHUA_LAP'}),detail(),detail({trangThai:'CHO_LOP_TRUONG_KY',duocSua:false}),detail({trangThai:'CHO_GVCN_KY',duocSua:false}),detail({trangThai:'HOAN_TAT',duocSua:false}),detail({duocSua:false}),detail({cheDoBanGiao:true})]){
  const html=renderToStaticMarkup(React.createElement(MinutesDetailTabs,{detail:d,content:React.createElement('p',null,'Nội dung'),pdf:React.createElement('p',null,'PDF'),onChange(){}}));assert.equal((html.match(/role="tab"/g)??[]).length,2);const expected=canEditMinutes(d)?'Nội dung biên bản':'Xem PDF &amp; Ký số';assert.match(html,new RegExp('aria-selected="true"[^>]*>'+expected));
 }
 const html=renderToStaticMarkup(React.createElement(MinutesDetailTabs,{detail:detail(),value:'pdf',content:'Nội dung',pdf:'PDF',onChange(){}}));assert.match(html,/aria-selected="true"[^>]*>Xem PDF &amp; Ký số/);
});
test('BB03-UPDATE-05 new recommendation rows have compact labels and wait for submit errors',()=>{
 const {MinutesRecommendationsEditor}=load('components/class-minutes/MinutesRecommendationsEditor.tsx');const props={title:'Kiến nghị của Sinh viên',group:'kienNghiSinhVien',items:[{id:null,noiDung:''}],readOnly:false,disabled:false,errors:{},onChange(){}};
 const html=renderToStaticMarkup(React.createElement(MinutesRecommendationsEditor,props));assert.match(html,/Kiến nghị 1/);assert.match(html,/rows="2"/);assert.match(html,/0\/4000/);assert.doesNotMatch(html,/role="alert"|Kiến nghị của Sinh viên 1/);
 const invalid=renderToStaticMarkup(React.createElement(MinutesRecommendationsEditor,{...props,errors:{'kienNghiSinhVien.0':'Nhập kiến nghị.'}}));assert.equal((invalid.match(/Nhập kiến nghị\./g)??[]).length,1);
});
test('a timed out dossier read is explained and recovers through a fresh read without writes',async()=>{
 const timeout=new DOMException('signal timed out','TimeoutError');
 assert.match(minutesError(timeout),/Quá thời gian chờ/);assert.doesNotMatch(minutesError(timeout),/signal timed out/);
 const f=fixture();const original=f.api.dossier;
 f.api.dossier=async()=>{throw timeout;};
 await f.session.start();
 assert.equal(f.session.getState().blocked,true);
 assert.match(f.session.getState().error,/Tải lại trạng thái/);
 f.api.dossier=original;
 await f.session.readLatest();
 assert.equal(f.session.getState().blocked,false);
 assert.equal(f.session.getState().error,'');
 assert.equal(f.calls.filter(c=>Array.isArray(c)).length,0);
 f.session.dispose();
});
