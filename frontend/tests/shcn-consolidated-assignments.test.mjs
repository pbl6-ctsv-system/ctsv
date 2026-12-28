import test from 'node:test';
import assert from 'node:assert/strict';
import {statusLabels,statusTones,submissionReadiness,detailActions,canCreate,facultyState,requiresReadBack} from '../src/features/shcn/model/consolidated-assignments.mjs';
import {visibleNavigation,resolveRoute} from '../src/app/navigation/modules.mjs';
import {createBody,saveBody,inheritable,managedFacultyView,readConsolidatedSnapshot} from '../src/features/shcn/model/consolidated-assignments.mjs';
import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import {createRequire} from 'node:module';
import ts from 'typescript';
import React from 'react';
import {renderToStaticMarkup} from 'react-dom/server';

const ready=()=>({trangThai:'NHAP',canEdit:true,canDelete:true,canSubmit:true,duDieuKienTrinh:true,
 soKhoaDaGom:2,tongSoKhoaCoLop:2,soLopDaPhanCong:3,tongSoLopToanTruong:3,cacKhoaThieu:[],cacLopThieu:[],
 nguonKhoa:[{maKhoa:'A',trangThai:'DA_GUI_CHUYEN_VIEN',coBanMoiHon:false},{maKhoa:'B',trangThai:'DA_GUI_CHUYEN_VIEN',coBanMoiHon:false}]});

test('selected semester reaches the coverage API query',async()=>{
 const {consolidatedAssignmentsApi}=load('api/consolidated-assignments.ts');let requested='';
 const api=consolidatedAssignmentsApi({request:async url=>{requested=url;return {json:async()=>({})};}});
 await api.coverage('2025-2026',undefined,'2520');
 const query=new URL(requested,'https://localhost').searchParams;
 assert.equal(query.get('namHoc'),'2025-2026');assert.equal(query.get('maHocKy'),'2520');
});
test('read-back coverage uses the semester saved on the selected consolidated version',async()=>{
 const api={detail:async()=>({...ready(),id:'75',namHoc:'2025-2026',maHocKy:'2520'}),list:async()=>({items:[],capabilities:{canRead:true,canPrepare:true}}),coverage:async(year,signal,semester)=>{assert.equal(year,'2025-2026');assert.equal(semester,'2520');return {};}};
 await readConsolidatedSnapshot(api,{id:'75',year:'2026-2027',status:'',page:0},undefined);
});

test('December update blocks creation from server eligibility independently of visible list filters',()=>{
 const caps={canRead:true,canPrepare:true};
 for(const trangThai of ['NHAP','CHO_PHO_PHONG_XAC_NHAN','CHO_BGH_KY'])assert.equal(canCreate(caps,null,{banDangXuLy:{id:'8',trangThai},duDieuKienTaoMoi:false}),false);
 assert.equal(canCreate(caps,null,{banDangXuLy:null,coThayDoiSoVoiBanHieuLuc:false,duDieuKienTaoMoi:false}),false);
 assert.equal(canCreate(caps,null,{banDangXuLy:null,duDieuKienTaoMoi:true}),true);
});
test('December update readonly snapshot avoids specialist coverage and draft requests',async()=>{
 const calls=[];const api={detail:async()=>({...ready(),id:'8',namHoc:'2026-2027',trangThai:'CHO_BGH_KY'}),list:async filters=>{calls.push(filters);return {items:[],capabilities:{canRead:true,canSign:true}};},coverage:async()=>{assert.fail('BGH must not load specialist intake');}};
 const snapshot=await readConsolidatedSnapshot(api,{id:'8',year:'2026-2027',status:'CHO_BGH_KY',page:0},undefined);
 assert.equal(calls.length,1);assert.equal(snapshot.coverage,null);assert.equal(snapshot.draft,null);
});
test('December update received faculties stay sent when new classes require an update',()=>{
 const row={daGui:true,soLopHoatDong:2,soLopDaPhanCong:1};
 assert.equal(facultyState(row).label,'Đã gửi');assert.equal(facultyState(row).group,'sent');assert.equal(facultyState(row).needsUpdate,true);
});
test('December update selects newest year without mutating the catalog',()=>{
 const {latestAcademicYear}=load('model/consolidated-assignments.mjs');const years=['2025-2026','2027-2028','2026-2027'];
 assert.equal(latestAcademicYear(years),'2027-2028');assert.equal(years[0],'2025-2026');assert.equal(latestAcademicYear([]),'');
});
test('December update role queues use a single server filter including grouped history states',()=>{
 const {reviewFilters,consolidatedRole}=load('model/consolidated-assignments.mjs');
 assert.equal(consolidatedRole({canPrepare:true,canConfirm:true,canSign:true}),'specialist');
 assert.deepEqual(reviewFilters('deputy').map(item=>item.id),['CHO_PHO_PHONG_XAC_NHAN','CHO_BGH_KY,CO_HIEU_LUC,DA_THAY_THE','BI_TRA_LAI']);
 assert.deepEqual(reviewFilters('bgh').map(item=>item.id),['CHO_BGH_KY','CO_HIEU_LUC,DA_THAY_THE']);
});
test('December update reviewer lists do not render specialist intake tabs, create buttons or status dropdown',()=>{
 const {ConsolidatedVersionList}=load('components/consolidated-assignments/ConsolidatedVersionList.tsx');
 for(const role of ['deputy','bgh']){
  const capabilities={canRead:true,canPrepare:false,canConfirm:role==='deputy',canSign:role==='bgh'};
  const html=render(ConsolidatedVersionList,{capabilities,snapshot:{list:{items:[],totalElements:0,page:0,size:25},coverage:null},years:['2026-2027'],year:'2026-2027',status:role==='bgh'?'CHO_BGH_KY':'CHO_PHO_PHONG_XAC_NHAN'});
  assert.match(html,role==='bgh'?/Ký số phân công GVCN/:/Xác nhận phân công GVCN/);
  assert.doesNotMatch(html,/role="tablist"|Tiến độ tiếp nhận|Tạo bản tổng hợp|>Trạng thái<\/label>|>Nháp<\/option>/);
  assert.equal((html.match(/aria-pressed=/g)||[]).length,role==='deputy'?3:2);
 }
});
test('December update specialist list uses a disabled create tooltip without a redundant pending banner',()=>{
 const {ConsolidatedVersionList}=load('components/consolidated-assignments/ConsolidatedVersionList.tsx');
 const html=render(ConsolidatedVersionList,{capabilities:{canRead:true,canPrepare:true},snapshot:{draft:null,list:{items:[],totalElements:0,page:0,size:25},coverage:{namHoc:'2026-2027',cacKhoa:[],soKhoaDaGui:0,tongSoKhoaCoLop:0,duDieuKienTaoMoi:false,banDangXuLy:{id:'8',phienBan:2,trangThai:'CHO_BGH_KY'},lyDoChanTaoMoi:'SHCN_DA_CO_BAN_DANG_XU_LY'}},years:['2026-2027'],year:'2026-2027',status:''});
 assert.equal((html.match(/role="tab"/g)||[]).length,2);assert.doesNotMatch(html,/Mở bản đang xử lý|Phiên bản 2 đang được xử lý/);assert.match(html,/<button[^>]*title="[^"]*đang[^"]*"[^>]*disabled=""[^>]*>[\s\S]*?Tạo bản tổng hợp mới/);
});

test('intake keeps the submitted badge and marks only a faculty with a new published update',()=>{
 const {FacultyCoverageTable}=load('components/consolidated-assignments/FacultyCoverageTable.tsx');
 const row={maKhoa:'A',tenKhoa:'Khoa A',soLopHoatDong:1,soLopDaPhanCong:1,daGui:true,phienBanHienHanh:2,ngayGuiChuyenVien:null,cacLopThieu:[]};
 const data={namHoc:'2026-2027',tongSoKhoaCoLop:1,soKhoaDaGui:1,tongSoLopToanTruong:1,soLopDaPhanCong:1,cacKhoa:[{...row,coBanCapNhatMoi:true}]};
 const updated=render(FacultyCoverageTable,{data});assert.match(updated,/Đã gửi/);assert.match(updated,/Có bản cập nhật mới/);assert.doesNotMatch(updated,/Cần cập nhật \(có lớp mới\)/);
 assert.doesNotMatch(render(FacultyCoverageTable,{data:{...data,cacKhoa:[{...row,coBanCapNhatMoi:false}]}}),/Có bản cập nhật mới/);
});
test('six consolidated states use the approved Vietnamese labels and badge tones',()=>{
 assert.deepEqual(statusTones,{NHAP:'neutral',CHO_PHO_PHONG_XAC_NHAN:'warning',BI_TRA_LAI:'danger',CHO_BGH_KY:'warning',CO_HIEU_LUC:'success',DA_THAY_THE:'history'});
 assert.equal(Object.keys(statusLabels).length,6);assert.match(statusLabels.CHO_PHO_PHONG_XAC_NHAN,/Phó phòng/);assert.match(statusLabels.BI_TRA_LAI,/Trả lại|trả lại/);
});
test('submit requires backend permission, complete coverage and current pinned faculty versions',()=>{
 assert.equal(submissionReadiness(ready()).ready,true);
 for(const patch of [{canSubmit:false},{duDieuKienTrinh:false},{soLopDaPhanCong:2},{tongSoLopToanTruong:0},{cacLopThieu:['RL01']},{cacKhoaThieu:['B']},{trangThai:'CHO_BGH_KY'},{nguonKhoa:[{trangThai:'DA_THAY_THE'}]},{nguonKhoa:[{trangThai:'DA_GUI_CHUYEN_VIEN',coBanMoiHon:true}]}])assert.equal(submissionReadiness({...ready(),...patch}).ready,false,JSON.stringify(patch));
});
test('missing classes remain visible in the submission explanation',()=>{
 const result=submissionReadiness({...ready(),duDieuKienTrinh:false,cacLopThieu:['L01','RL01'],cacKhoaThieu:['B']});
 assert.deepEqual(result.missingClasses,['L01','RL01']);assert.deepEqual(result.missingFaculties,['B']);assert.ok(result.reason);
});
test('deputy and BGH read capabilities do not expose specialist writes',()=>{
 assert.deepEqual(detailActions({...ready(),canEdit:false,canDelete:false,canSubmit:false}),{edit:false,remove:false,sync:false,submit:false});
 assert.deepEqual(detailActions({...ready(),trangThai:'BI_TRA_LAI'}),{edit:false,remove:false,sync:false,submit:false});
 assert.equal(detailActions(ready(),{busy:true}).submit,false);assert.equal(detailActions(ready(),{blocked:true}).edit,false);
});
test('one draft blocks create even when the current status filter hides it',()=>{
 const capabilities={canRead:true,canPrepare:true};assert.equal(canCreate(capabilities,null),true);assert.equal(canCreate(capabilities,{id:'9',trangThai:'NHAP'}),false);assert.equal(canCreate({...capabilities,canPrepare:false},null),false);
});
test('faculty metrics distinguish not submitted, partial and fully covered',()=>{
 assert.deepEqual(facultyState({daGui:false,soLopHoatDong:3,soLopDaPhanCong:0}),{label:'Chưa gửi',tone:'danger',group:'missing',needsUpdate:false});
 assert.equal(facultyState({daGui:true,soLopHoatDong:3,soLopDaPhanCong:2}).group,'sent');assert.equal(facultyState({daGui:true,soLopHoatDong:3,soLopDaPhanCong:3}).tone,'success');
});
test('conflicts and uncertain writes require read-back rather than automatic retry',()=>{
 for(const status of [undefined,401,403,404,409,500,503])assert.equal(requiresReadBack({status}),true);
 assert.equal(requiresReadBack({status:400}),false);
});
test('backend-confirmed consolidated access gates both navbar and direct URL',()=>{
 const path='/shcn/phan-cong-tong-hop';
 assert.equal(resolveRoute(path,[],{shcnConsolidatedRead:true}).kind,'page');
 for(const access of [null,{shcnFacultyRead:true},{student:true},{ctsvRoleAdmin:true}]){assert.equal(resolveRoute(path,[{code:'shcn.phanCongTongHop.read',active:true}],access).kind,'denied');assert.equal(visibleNavigation([],access).some(item=>item.path===path),false);}
});

const require=createRequire(import.meta.url),feature=path.resolve(path.dirname(fileURLToPath(import.meta.url)),'../src/features/shcn'),cache=new Map();
// Real TSX/API modules compiled in memory. CSS names are supplied for SSR; no browser or HTTP claim.
function load(relative){
 const filename=path.resolve(feature,relative);if(cache.has(filename))return cache.get(filename).exports;
 const module={exports:{}};cache.set(filename,module);
 // .mjs forces ESM output in TypeScript even with CommonJS selected; use a virtual .ts name for evaluation.
 const compiled=ts.transpileModule(fs.readFileSync(filename,'utf8'),{fileName:filename.replace(/\.mjs$/,'.ts'),compilerOptions:{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX}}).outputText;
 const localRequire=specifier=>{if(specifier.endsWith('.css'))return {__esModule:true,default:new Proxy({},{get:(_,key)=>String(key)})};if(!specifier.startsWith('.'))return require(specifier);const base=path.resolve(path.dirname(filename),specifier);const resolved=[base,base+'.tsx',base+'.ts',base+'.mjs',path.join(base,'index.ts')].find(value=>fs.existsSync(value)&&fs.statSync(value).isFile());assert.ok(resolved,`unresolved ${specifier}`);return load(path.relative(feature,resolved));};
 new Function('require','module','exports',compiled)(localRequire,module,module.exports);return module.exports;
}
const render=(component,props)=>renderToStaticMarkup(React.createElement(component,props));

test('class table keeps code and name in a dedicated identity cell',()=>{
 const {ConsolidatedClassTable}=load('components/consolidated-assignments/ConsolidatedClassBrowser.tsx');
 assert.equal(typeof ConsolidatedClassTable,'function');
 const html=render(ConsolidatedClassTable,{items:[{id:'1',maKhoa:'102',tenKhoa:'K. Công nghệ Thông tin',maLop:'1022301',tenLop:'23T_DT1',hoTenGvcn:'Nguyễn Văn A',ghiChu:null}]});
 assert.match(html,/class="classIdentity"/);assert.match(html,/<strong>1022301<\/strong>/);assert.match(html,/<small[^>]*>23T_DT1<\/small>/);
});
test('long class notes are collapsed without losing content, while short notes remain visible',()=>{
 const {ConsolidatedClassTable}=load('components/consolidated-assignments/ConsolidatedClassBrowser.tsx');
 assert.equal(typeof ConsolidatedClassTable,'function');
 const note='Thông tin đối chiếu '+ 'nguồn dữ liệu '.repeat(20);
 const base={maKhoa:'102',maLop:'1022301',tenLop:'23T_DT1',hoTenGvcn:'Nguyễn Văn A'};
 const html=render(ConsolidatedClassTable,{items:[{...base,id:'1',ghiChu:note},{...base,id:'2',ghiChu:'GVCN mới nhận lớp'}]});
 assert.match(html,/<details[^>]*>/);assert.doesNotMatch(html,/<details[^>]* open/);assert.match(html,/<summary>Xem ghi chú<\/summary>/);assert.ok(html.includes(note));assert.ok(html.includes('GVCN mới nhận lớp'));
});
test('specialist summary shows both faculty and class completion',()=>{
 const {ConsolidatedDetailPanel}=load('components/consolidated-assignments/ConsolidatedDetailPanel.tsx');const props=detailProps();props.coverage=null;
 const html=render(ConsolidatedDetailPanel,props);assert.match(html,/3 \/ 3 lớp đã phân công/);
});
test('create and save payloads contain only approved fields and preserve immutable source provenance',()=>{
 const source={id:'7',namHoc:'2026-2027',trangThai:'BI_TRA_LAI'};
 assert.deepEqual(createBody({year:'2026-2027',source,note:'Rà soát lại'}),{namHoc:'2026-2027',maHocKy:null,maDanhSachTruoc:'7',ghiChu:'Rà soát lại'});
 assert.equal(inheritable({...source,trangThai:'NHAP'},source.namHoc),false);assert.throws(()=>createBody({year:'2027-2028',source}),/cùng năm học/);
 assert.deepEqual(saveBody({version:'AAAAAAAAAAA='},{semester:'261',note:'Ghi chú'}),{expectedVersion:'AAAAAAAAAAA=',maHocKy:'261',ghiChu:'Ghi chú'});
 assert.throws(()=>createBody({year:'2026-2027',note:'😀'.repeat(2001)}),/4000/);
});
test('adapter encodes filters, uses server pagination and token-only sync/preview/submit/delete',async()=>{
 const {consolidatedAssignmentsApi}=load('api/consolidated-assignments.ts');const calls=[];
 const api=consolidatedAssignmentsApi({request:async(url,options={})=>{calls.push({url,options});return {status:options.method==='DELETE'?204:200,json:async()=>{assert.notEqual(options.method,'DELETE','204 must not be decoded as JSON');return {items:[]};}};}});
 const signal=new AbortController().signal;
 await api.years(signal);await api.coverage('2026-2027',signal);await api.list({namHoc:'Y A',trangThai:'BI_TRA_LAI',page:2,size:25},signal);await api.classes('7',{maKhoa:'K A',q:'Nguyễn An',page:1},signal);await api.sync('7','AAAAAAAAAAA=');await api.preview('7','AAAAAAAAAAA=');await api.submit('7','AAAAAAAAAAA=');await api.remove('7','AAAAAAAAAAA=');
 assert.equal(calls[5].url,'/api/shcn/phan-cong-tong-hop/7/xem-truoc-pdf');
 assert.equal(calls[0].url,'/api/shcn/phan-cong-tong-hop/nam-hoc');assert.equal(calls[0].options.signal,signal);assert.match(calls[2].url,/namHoc=Y\+A/);assert.match(calls[2].url,/page=2&size=25/);assert.match(calls[3].url,/chi-tiet-lop\?maKhoa=K\+A/);assert.match(calls[3].url,/page=1&size=25/);
 for(const call of calls.slice(4))assert.deepEqual(JSON.parse(call.options.body),{expectedVersion:'AAAAAAAAAAA='});
 for(const action of ['return','sign'])assert.equal(api[action],undefined);
});
test('adapter rejects oversized JSON before transport and never retries failed writes',async()=>{
 const {consolidatedAssignmentsApi}=load('api/consolidated-assignments.ts');let count=0;
 const failure=Object.assign(new Error('VERSION_CONFLICT'),{status:409,code:'VERSION_CONFLICT'});const api=consolidatedAssignmentsApi({request:async()=>{count++;throw failure;}});
 await assert.rejects(()=>api.create({ghiChu:'ệ'.repeat(400000)}),/1 MiB/);assert.equal(count,0);
 await assert.rejects(()=>api.submit('7','AAAAAAAAAAA='),error=>error===failure);assert.equal(count,1);
});
test('consolidated probe requires successful backend data and current read capability',async()=>{
 const {probeConsolidatedAccess}=load('api/consolidated-assignments.ts');const signal=new AbortController().signal;
 const granted=await probeConsolidatedAccess({request:async(url,options)=>{assert.equal(url,'/api/shcn/phan-cong-tong-hop?page=0&size=1');assert.equal(options.signal,signal);return {json:async()=>({items:[],capabilities:{canRead:true}})};}},signal);assert.deepEqual(granted,{read:true,error:false,sessionEnded:false});
 for(const status of [401,403,503]){const result=await probeConsolidatedAccess({request:async()=>{throw {status};}},signal);assert.equal(result.read,false);assert.equal(result.error,status!==403);assert.equal(result.sessionEnded,status===401);}
 const invalid=await probeConsolidatedAccess({request:async()=>({json:async()=>({items:[],capabilities:{canRead:false}})})},signal);assert.equal(invalid.read,false);assert.equal(invalid.error,true);
});
test('authorized semester lookup remains an existing SHCN API, without invented IDs or backend routes',async()=>{
 const {consolidatedAssignmentsApi}=load('api/consolidated-assignments.ts');const signal=new AbortController().signal;
 const api=consolidatedAssignmentsApi({request:async(url,options)=>{assert.match(url,/^\/api\/shcn\/tra-cuu\/hoc-ky\?q=261&page=1&size=100&sort=id%3Adesc$/);assert.equal(options.signal,signal);return {json:async()=>({items:[{ma:'261',ten:'Học kỳ 1',namHoc:'2026-2027'}]})};}});
 assert.equal((await api.semesters('261',1,signal)).items[0].ma,'261');
});
test('read-back synchronizes detail, filtered parent list, school coverage and the off-filter draft',async()=>{
 const calls=[],signal=new AbortController().signal,detail={id:'7',version:'NEW=',namHoc:'2026-2027',trangThai:'CHO_PHO_PHONG_XAC_NHAN'};
 const api={detail:async(id,s)=>{assert.equal(s,signal);assert.equal(id,'7');return detail;},list:async(filters,s)=>{assert.equal(s,signal);calls.push(filters);return {items:filters.trangThai==='NHAP'?[{id:'8',trangThai:'NHAP'}]:[detail],capabilities:{canRead:true,canPrepare:true}};},coverage:async(year,s)=>{assert.equal(s,signal);assert.equal(year,'2026-2027');return {soLopDaPhanCong:3};}};
 const snapshot=await readConsolidatedSnapshot(api,{id:'7',year:'old',status:'CHO_PHO_PHONG_XAC_NHAN',page:0},signal);
 assert.equal(snapshot.detail.version,'NEW=');assert.equal(snapshot.list.items[0].trangThai,'CHO_PHO_PHONG_XAC_NHAN');assert.equal(snapshot.draft.id,'8');assert.equal(snapshot.coverage.soLopDaPhanCong,3);assert.equal(calls[1].trangThai,'NHAP');assert.equal(calls[1].size,1);
});
test('a partial read-back fails visibly instead of producing a success snapshot',async()=>{
 const api={detail:async()=>({namHoc:'Y'}),list:async()=>({items:[],capabilities:{canRead:true,canPrepare:true}}),coverage:async()=>{throw new Error('coverage unavailable');}};
 await assert.rejects(()=>readConsolidatedSnapshot(api,{id:'7',year:'Y',status:'',page:0}),/coverage unavailable/);
});
test('coverage table renders exact school totals, missing classes and accessible filter metrics',()=>{
 const {FacultyCoverageTable}=load('components/consolidated-assignments/FacultyCoverageTable.tsx');const html=render(FacultyCoverageTable,{data:{namHoc:'2026-2027',tongSoKhoaCoLop:2,soKhoaDaGui:1,tongSoLopToanTruong:3,soLopDaPhanCong:2,cacKhoa:[{maKhoa:'A',tenKhoa:'Khoa A',soLopHoatDong:2,soLopDaPhanCong:2,daGui:true,phienBanHienHanh:1,ngayGuiChuyenVien:null,cacLopThieu:[]},{maKhoa:'B',tenKhoa:'Khoa B',soLopHoatDong:1,soLopDaPhanCong:0,daGui:false,phienBanHienHanh:null,ngayGuiChuyenVien:null,cacLopThieu:['RL01']}]}});
 assert.match(html,/1\/2 khoa đã gửi/);assert.doesNotMatch(html,/Số lớp phủ/);assert.equal((html.match(/scope="col"/g)||[]).length,4);assert.match(html,/aria-pressed="true"/);assert.doesNotMatch(html,/RL01/);assert.match(html,/Tìm Khoa/);assert.match(html,/ds-badge--danger/);assert.match(html,/ds-badge--success/);assert.match(html,/<caption/);
});
function detailProps(patch={}){return {api:{},client:{},detail:{...ready(),id:'7',version:'AAAAAAAAAAA=',namHoc:'2026-2027',phienBan:2,maHocKy:null,ghiChu:null,ngayTao:null,ngayCapNhat:null,ngayCoHieuLuc:null,nguonKhoa:[],tepGoc:null,tepDaKy:null,...patch},coverage:{cacKhoa:[]},busy:false,blocked:false,fields:[],canInherit:false,hasDraft:false,onBack(){},onDirty(){},onSave(){},onSync(){},onSubmit(){},onDelete(){},onInherit(){},onReadLatest(){}};}
test('detail exposes three tabs and specialist actions without allowing teacher edits',()=>{
 const {ConsolidatedDetailPanel}=load('components/consolidated-assignments/ConsolidatedDetailPanel.tsx');const html=render(ConsolidatedDetailPanel,detailProps());
 // The edit action names both fields shown by its dialog.
 for(const label of ['Tổng quan &amp; Nguồn các Khoa','Toàn bộ lớp–GVCN','Tài liệu PDF','Tạo &amp; Xem trước PDF','Đồng bộ nguồn khoa mới nhất','Chỉnh sửa học kỳ, ghi chú'])assert.ok(html.includes(label),label);
 assert.doesNotMatch(html,/>Trình Phó phòng xác nhận<\/span>/);
 assert.doesNotMatch(html,/name="maGiaoVien"|name="maNguoiTongHop"|Xác nhận trình BGH ký|Ký số BGH/);
});
test('a persisted preview keeps submission disabled until the specialist explicitly reviews the PDF',()=>{
 const {ConsolidatedDetailPanel}=load('components/consolidated-assignments/ConsolidatedDetailPanel.tsx');
 const props=detailProps({nguonKhoa:ready().nguonKhoa,tepGoc:{id:'90',ready:true,tenTep:'test.pdf'}});
 props.coverage={cacKhoa:[{maKhoa:'A',soLopHoatDong:2,soLopDaPhanCong:2,daGui:true,cacLopThieu:[]},{maKhoa:'B',soLopHoatDong:1,soLopDaPhanCong:1,daGui:true,cacLopThieu:[]}]};
 const html=render(ConsolidatedDetailPanel,props);
 const buttons=html.match(/<button\b[^>]*>[\s\S]*?<\/button>/g).filter(button=>button.includes('Trình Phó phòng xác nhận'));
 assert.equal(buttons.length,1);for(const button of buttons)assert.match(button,/<button[^>]*disabled=""/);
 assert.match(html,/Tạo lại PDF xem trước/);assert.doesNotMatch(html,/PDF được tạo sau khi trình/);
});
test('readonly deputy and BGH do not receive create/edit/delete/submit controls',()=>{
 const {ConsolidatedDetailPanel}=load('components/consolidated-assignments/ConsolidatedDetailPanel.tsx');const props=detailProps({trangThai:'CHO_PHO_PHONG_XAC_NHAN',canEdit:false,canDelete:false,canSubmit:false});props.role='deputy';const html=render(ConsolidatedDetailPanel,props);
 assert.doesNotMatch(html,/Trình Phó phòng xác nhận|Lưu học kỳ và ghi chú|Xóa bản nháp|<textarea/);assert.doesNotMatch(html,/Toàn bộ lớp–GVCN|role="tablist"/);
});
test('returned history shows reason and a permitted path to create the next version',()=>{
 const {ConsolidatedDetailPanel}=load('components/consolidated-assignments/ConsolidatedDetailPanel.tsx');const props=detailProps({trangThai:'BI_TRA_LAI',lyDoTraLai:'Cần rà soát Khoa Cơ khí',canEdit:false,canDelete:false,canSubmit:false});props.canInherit=true;const html=render(ConsolidatedDetailPanel,props);
 assert.match(html,/Lý do Phó phòng trả lại/);assert.match(html,/Cần rà soát Khoa Cơ khí/);assert.match(html,/Tạo phiên bản mới để trình lại/);assert.doesNotMatch(html,/<textarea/);
});
test('forbidden direct route uses the SHCN StateView and does not invite unauthorized creation',()=>{
 const {ConsolidatedAccessState}=load('pages/ConsolidatedAssignmentsPage.tsx');const html=render(ConsolidatedAccessState,{});assert.match(html,/ds-state--forbidden/);assert.match(html,/403/);assert.doesNotMatch(html,/Tạo bản tổng hợp/);
});

const scopedCoverage=()=>({namHoc:'2026-2027',tongSoKhoaCoLop:3,soKhoaDaGui:2,tongSoLopToanTruong:8,soLopDaPhanCong:3,duDieuKienTrinh:false,cacKhoa:[
 {maKhoa:'',tenKhoa:null,soLopHoatDong:5,daGui:false,soLopDaPhanCong:0,cacLopThieu:['DEV-CV03-L2020','DEV-CV03-L2023','DEV-CV03-L2024','DEV-CV03-L2025','DEV-CV03-RL01']},
 {maKhoa:'A',tenKhoa:'Khoa A',soLopHoatDong:2,daGui:true,soLopDaPhanCong:2,cacLopThieu:[]},
 {maKhoa:'B',tenKhoa:'Khoa B',soLopHoatDong:1,daGui:true,soLopDaPhanCong:1,cacLopThieu:[]},
]});
test('owner-selected view shows only classes with a managing faculty and recomputes visible totals',()=>{
 const raw=scopedCoverage(),before=structuredClone(raw);const view=managedFacultyView(raw);
 assert.equal(view.coverage.tongSoKhoaCoLop,2);assert.equal(view.coverage.tongSoLopToanTruong,3);assert.equal(view.coverage.soLopDaPhanCong,3);assert.equal(view.complete,true);assert.equal(view.hasExcludedClasses,true);assert.deepEqual(raw,before);
 const {FacultyCoverageTable}=load('components/consolidated-assignments/FacultyCoverageTable.tsx');const html=render(FacultyCoverageTable,{data:raw});assert.match(html,/2\/2 khoa đã gửi/);assert.doesNotMatch(html,/Số lớp phủ|Chỉ tính lớp có Khoa quản lý/);assert.doesNotMatch(html,/DEV-CV03|Lớp chưa xác định Khoa quản lý/);
});
test('view filtering preserves backend submit denial and does not hide missing classes of a known faculty',()=>{
 const detail={...ready(),canSubmit:false,duDieuKienTrinh:false,tongSoKhoaCoLop:3,tongSoLopToanTruong:8,cacKhoaThieu:[''],cacLopThieu:scopedCoverage().cacKhoa[0].cacLopThieu};
 const view=managedFacultyView(scopedCoverage(),detail);assert.equal(view.complete,true);assert.equal(view.detail.tongSoLopToanTruong,3);assert.deepEqual(view.detail.cacKhoaThieu,[]);assert.deepEqual(view.detail.cacLopThieu,[]);assert.equal(view.detail.canSubmit,false);assert.equal(view.detail.duDieuKienTrinh,false);assert.equal(submissionReadiness(view.detail).ready,false);
 const partial=managedFacultyView(scopedCoverage(),{...detail,cacLopThieu:['DEV-CV03-RL01','L01'],soLopDaPhanCong:2});assert.deepEqual(partial.detail.cacLopThieu,['L01']);assert.equal(partial.complete,false);
});
test('detail preview hides orphan class codes, names the persisted semester field and keeps writes guarded',()=>{
 const {ConsolidatedDetailPanel}=load('components/consolidated-assignments/ConsolidatedDetailPanel.tsx');const props=detailProps({canSubmit:false,duDieuKienTrinh:false,tongSoKhoaCoLop:3,tongSoLopToanTruong:8,cacKhoaThieu:[''],cacLopThieu:scopedCoverage().cacKhoa[0].cacLopThieu,nguonKhoa:ready().nguonKhoa});props.coverage=scopedCoverage();
 const html=render(ConsolidatedDetailPanel,props);assert.match(html,/Đã tiếp nhận 2 \/ 2 khoa/);assert.match(html,/Đủ các Khoa/);assert.match(html,/Học kỳ ngữ cảnh/);assert.doesNotMatch(html,/Học kỳ \(tùy chọn\)|DEV-CV03/);assert.doesNotMatch(html,/>Trình Phó phòng xác nhận<\/span>/);
});

const waiting=()=>({...ready(),id:'7',version:'AAAAAAAAAAA=',trangThai:'CHO_PHO_PHONG_XAC_NHAN',canEdit:false,canDelete:false,canSubmit:false,canConfirm:true,canReturn:true,tepGoc:{id:'90',ready:true}});
test('deputy controls require the waiting state and each exact backend capability',()=>{
 const {deputyActions}=load('model/consolidated-assignments.mjs');
 assert.deepEqual(deputyActions(waiting()),{visible:true,confirm:true,return:true});
 for(const trangThai of ['NHAP','CHO_BGH_KY','BI_TRA_LAI','CO_HIEU_LUC','DA_THAY_THE'])assert.equal(deputyActions({...waiting(),trangThai}).visible,false);
 assert.equal(deputyActions({...waiting(),canConfirm:false}).confirm,false);
 assert.equal(deputyActions({...waiting(),canReturn:false}).return,false);
 assert.equal(deputyActions({...waiting(),canConfirm:false,canReturn:false}).visible,false);
 for(const options of [{busy:true},{blocked:true}])assert.deepEqual(deputyActions(waiting(),options),{visible:true,confirm:false,return:false});
 assert.equal(deputyActions({...waiting(),tepGoc:null}).confirm,false);assert.equal(deputyActions({...waiting(),tepGoc:null}).return,true);
});
test('deputy confirmation defaults the queue without imposing it on specialist or BGH',()=>{
 const {initialConsolidatedStatus}=load('model/consolidated-assignments.mjs');
 assert.equal(initialConsolidatedStatus({canConfirm:true}),'CHO_PHO_PHONG_XAC_NHAN');
 for(const caps of [null,{}, {canPrepare:true},{canConfirm:false}])assert.equal(initialConsolidatedStatus(caps),'');
 assert.equal(initialConsolidatedStatus({canSign:true}),'CHO_BGH_KY'); // BGH-02 now owns the signing queue default.
});
test('page intersects fresh scope capabilities with detail flags without mutating the server snapshot',()=>{
 const {withConsolidatedCapabilities}=load('model/consolidated-assignments.mjs');const raw={...waiting(),canEdit:true,canDelete:true,canSubmit:true,canSign:true},before=structuredClone(raw);
 const specialist=withConsolidatedCapabilities(raw,{canPrepare:true,canSubmit:true});assert.equal(specialist.canConfirm,false);assert.equal(specialist.canReturn,false);assert.equal(specialist.canSign,false);
 const deputy=withConsolidatedCapabilities(raw,{canConfirm:true});for(const key of ['canEdit','canDelete','canSubmit','canSign'])assert.equal(deputy[key],false);assert.equal(deputy.canConfirm,true);assert.equal(deputy.canReturn,true);
 const bgh=withConsolidatedCapabilities(raw,{canSign:true});assert.equal(bgh.canConfirm,false);assert.equal(bgh.canReturn,false);assert.equal(bgh.canEdit,false);
 assert.equal(withConsolidatedCapabilities({...raw,canConfirm:false},{canConfirm:true}).canConfirm,false);assert.deepEqual(raw,before);
});
test('return requires nonblank reason, preserves user input and enforces the 4000 UTF-16 limit',()=>{
 const {deputyBody}=load('model/consolidated-assignments.mjs');
 for(const reason of ['', '  \t\n', '\u00a0\u2003'])assert.throws(()=>deputyBody(waiting(),'return',reason),/lý do/i);
 assert.deepEqual(deputyBody(waiting(),'return','  Rà soát Khoa A\nThiếu thông tin  '),{expectedVersion:'AAAAAAAAAAA=',lyDoTraLai:'  Rà soát Khoa A\nThiếu thông tin  '});
 assert.equal(deputyBody(waiting(),'return','ệ'.repeat(4000)).lyDoTraLai.length,4000);
 assert.throws(()=>deputyBody(waiting(),'return','😀'.repeat(2001)),/4000/);
});
test('confirmation note stays optional and cannot override business data or use an unavailable action',()=>{
 const {deputyBody}=load('model/consolidated-assignments.mjs');
 assert.deepEqual(deputyBody(waiting(),'confirm',''),{expectedVersion:'AAAAAAAAAAA=',ghiChu:null});
 assert.deepEqual(deputyBody(waiting(),'confirm','Đã kiểm tra PDF'),{expectedVersion:'AAAAAAAAAAA=',ghiChu:'Đã kiểm tra PDF'});
 assert.throws(()=>deputyBody(waiting(),'confirm','x'.repeat(4001)),/4000/);
 for(const detail of [{...waiting(),canConfirm:false},{...waiting(),trangThai:'CHO_BGH_KY'},{...waiting(),tepGoc:null}])assert.throws(()=>deputyBody(detail,'confirm',''),/không còn/i);
});
test('review adapters send exact CAS payloads to approved endpoints and never retry failures',async()=>{
 const {consolidatedAssignmentsApi}=load('api/consolidated-assignments.ts');const calls=[];
 const api=consolidatedAssignmentsApi({request:async(url,options)=>{calls.push({url,body:JSON.parse(options.body)});return {json:async()=>({trangThai:url.endsWith('/xac-nhan')?'CHO_BGH_KY':'BI_TRA_LAI'})};}});
 assert.equal((await api.confirm('7','TOKEN','Đã xem PDF')).trangThai,'CHO_BGH_KY');
 assert.equal((await api.returnToSpecialist('7','NEXT','Kiểm tra lại')).trangThai,'BI_TRA_LAI');
 assert.deepEqual(calls,[{url:'/api/shcn/phan-cong-tong-hop/7/xac-nhan',body:{expectedVersion:'TOKEN',ghiChu:'Đã xem PDF'}},{url:'/api/shcn/phan-cong-tong-hop/7/tra-lai',body:{expectedVersion:'NEXT',lyDoTraLai:'Kiểm tra lại'}}]);
 let attempts=0;const failure={status:503,code:'SIGNING_CONFIGURATION_REQUIRED'};
 const failed=consolidatedAssignmentsApi({request:async()=>{attempts++;throw failure;}});
 await assert.rejects(()=>failed.confirm('7','TOKEN',null),error=>error===failure);assert.equal(attempts,1);
});
const deputyProps=patch=>({detail:{...waiting(),namHoc:'2026-2027',phienBan:2,maNguoiTongHop:'cv-synthetic',...patch},busy:false,blocked:false,error:'',fields:[],onReview:async()=>true,onReadLatest(){},onDialogChange(){}});
test('deputy panel exposes only permitted review actions and is absent for specialist, BGH or completed states',()=>{
 const {DeputyApprovalActions}=load('components/consolidated-assignments/DeputyApprovalActions.tsx');
 const html=render(DeputyApprovalActions,deputyProps());
 for(const value of ['Xác nhận trình BGH ký','Trả lại Chuyên viên','cv-synthetic','3/3'])assert.ok(html.includes(value),value);
 assert.doesNotMatch(html,/Trình Phó phòng xác nhận|Xóa bản nháp|Lưu học kỳ|Ký số BGH/);
 for(const patch of [{canConfirm:false,canReturn:false},{trangThai:'CHO_BGH_KY'},{trangThai:'BI_TRA_LAI'},{trangThai:'NHAP'}])assert.equal(render(DeputyApprovalActions,deputyProps(patch)),'');
 const onlyReturn=render(DeputyApprovalActions,deputyProps({canConfirm:false}));assert.doesNotMatch(onlyReturn,/>Xác nhận trình BGH ký<\/span>/);assert.match(onlyReturn,/Trả lại Chuyên viên/);
});
test('deputy detail defaults to the PDF tab and places the real action panel beside it',()=>{
 const {ConsolidatedDetailPanel}=load('components/consolidated-assignments/ConsolidatedDetailPanel.tsx');const {DeputyApprovalActions}=load('components/consolidated-assignments/DeputyApprovalActions.tsx');
 const props=detailProps(waiting());props.actionPanel=React.createElement(DeputyApprovalActions,deputyProps());
 const html=render(ConsolidatedDetailPanel,props);
 assert.match(html,/role="tab"[^>]*id="[^"]*-tab-pdf"[^>]*aria-selected="true"/);
 assert.match(html,/class="pdfLayout"/);assert.match(html,/<aside>/);assert.match(html,/Xác nhận trình BGH ký/);
 assert.equal(load('model/consolidated-assignments.mjs').initialConsolidatedTab({...waiting(),canConfirm:false,canReturn:false}),'overview');
});
const dialogProps=(kind,content)=>{const detail=deputyProps().detail;return {dialog:{kind,detail},current:detail,content,onContent(){},busy:false,blocked:false,error:'',fields:[],validation:'',onClose(){},onSubmit(){},onReadLatest(){}};};
test('return dialog requires a bounded reason, shows its counter and keeps text on conflict',()=>{
 const {DeputyApprovalDialog}=load('components/consolidated-assignments/DeputyApprovalActions.tsx');
 const props=dialogProps('return','Cần bổ sung thông tin Khoa A');props.blocked=true;props.error='Dữ liệu đã thay đổi ở phiên khác.';
 const html=render(DeputyApprovalDialog,props);
 assert.match(html,/role="dialog"/);assert.match(html,/required=""/);assert.match(html,/maxLength="4000"/i);assert.match(html,/28\/4000 ký tự/);
 assert.match(html,/Cần bổ sung thông tin Khoa A<\/textarea>/);assert.match(html,/Đọc lại dữ liệu mới nhất/);assert.match(html,/ds-banner--warning/);
 assert.doesNotMatch(html,/<button[^>]*type="submit"/);
});
test('blank and overlong return reasons cannot submit and do not become optional confirmation notes',()=>{
 const {DeputyApprovalDialog}=load('components/consolidated-assignments/DeputyApprovalActions.tsx');
 for(const value of ['', '\u00a0\u2003', 'x'.repeat(4001)]){
  const html=render(DeputyApprovalDialog,dialogProps('return',value));const button=html.match(/<button\b[^>]*type="submit"[^>]*>/)?.[0];assert.ok(button);assert.match(button,/disabled=""/);
 }
 const confirm=render(DeputyApprovalDialog,dialogProps('confirm',''));assert.match(confirm,/Ghi chú xác nhận/);assert.doesNotMatch(confirm,/required=""/);
});
test('signing configuration failure stays visible inside the confirmation dialog without clearing its note',()=>{
 const {DeputyApprovalDialog}=load('components/consolidated-assignments/DeputyApprovalActions.tsx');const {consolidatedError}=load('model/consolidated-assignments.mjs');
 const props=dialogProps('confirm','Đã kiểm tra PDF');props.blocked=true;props.errorCode='SIGNING_CONFIGURATION_REQUIRED';props.error=consolidatedError({code:props.errorCode});
 const html=render(DeputyApprovalDialog,props);assert.match(html,/ds-banner--danger/);assert.match(html,/chưa được cấu hình/);assert.match(html,/vẫn chờ Phó phòng/);assert.match(html,/Đã kiểm tra PDF<\/textarea>/);assert.match(html,/Đọc lại dữ liệu mới nhất/);
});
test('a stale confirmation dialog cannot submit the old version or silently adopt a different PDF',()=>{
 const {DeputyApprovalDialog}=load('components/consolidated-assignments/DeputyApprovalActions.tsx');
 for(const patch of [{version:'NEXT'},{tepGoc:{id:'91',ready:true}},{id:'8'}]){
  const props=dialogProps('confirm','Đã xem');props.current={...props.current,...patch};const html=render(DeputyApprovalDialog,props);
  assert.match(html,/Bản tổng hợp đã thay đổi/);assert.doesNotMatch(html,/<button[^>]*type="submit"/);assert.match(html,/Đã xem<\/textarea>/);
 }
});
test('review read-back preserves the new detail, token and reason even when the waiting queue is now empty',async()=>{
 for(const trangThai of ['CHO_BGH_KY','BI_TRA_LAI']){
  const detail={...waiting(),trangThai,namHoc:'2026-2027',version:'NEXT',canConfirm:false,canReturn:false,lyDoTraLai:trangThai==='BI_TRA_LAI'?'Rà soát lại':null};
  const api={detail:async()=>detail,list:async()=>({items:[],capabilities:{canRead:true,canConfirm:true}}),coverage:async()=>({soLopDaPhanCong:3})};
  const snapshot=await readConsolidatedSnapshot(api,{id:'7',year:'2026-2027',status:'CHO_PHO_PHONG_XAC_NHAN',page:0});
  assert.equal(snapshot.detail.trangThai,trangThai);assert.equal(snapshot.detail.version,'NEXT');assert.equal(snapshot.detail.lyDoTraLai,detail.lyDoTraLai);assert.deepEqual(snapshot.list.items,[]);assert.equal(snapshot.coverage,null);
 }
});
