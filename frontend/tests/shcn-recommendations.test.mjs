import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import {createRequire} from 'node:module';
import {fileURLToPath} from 'node:url';
import ts from 'typescript';
import React from 'react';
import {renderToStaticMarkup} from 'react-dom/server';
import {unitGroups,canAssign,canMerge,exportQuery,recommendationError,selectionRows} from '../src/features/shcn/model/recommendations.mjs';
import * as recommendationModel from '../src/features/shcn/model/recommendations.mjs';
import {resolveRoute,visibleNavigation} from '../src/app/navigation/modules.mjs';
import {loadShcnNavigation} from '../src/features/shcn/model/navigation.mjs';

const units=[{ma:'105',ten:'K. Điện',nhom:'KHOA'},{ma:'115',ten:'P. Đào tạo và BĐCL',nhom:'PHONG_BAN'},{ma:'119',ten:'Trung tâm Học liệu',nhom:'PHONG_BAN'}];
const access={read:true,canManage:true,canExport:true};
const unitActions={units,activeAssignmentId:null,onOpenAssignment(){},onCloseAssignment(){},onAssign:async()=>{},onReadAssignment:async()=>null};
const original=(id='1',patch={})=>({id,dotId:'7',loaiBanGhi:'GOC',noiDung:'Mở thêm phòng tự học',trangThaiPhanLoai:'CHUA_PHAN_LOAI',maKienNghiTongHop:null,dsMaDonVi:[],dsDonViLienQuan:[],nguon:[{kienNghiId:id,maKhoa:'CNTT',tenKhoa:'Công nghệ thông tin',maLop:'26T1',tenLop:'26T1',loaiNguoiDeXuat:'SINH_VIEN',noiDung:'Nguyên văn lớp '+id}],...patch});
const summary=()=>original('9',{loaiBanGhi:'TONG_HOP',nguon:[...original().nguon,...original('2').nguon]});
test('KN02-01 accent-insensitive unit search keeps exact catalog codes and DUT groups',()=>{
 assert.deepEqual(unitGroups(units,'dao tao').flatMap(g=>g.items.map(u=>u.ma)),['115']);
 assert.deepEqual(unitGroups(units,'điện').flatMap(g=>g.items.map(u=>u.ma)),['105']);
 assert.deepEqual(unitGroups(units).map(g=>g.id),['PHONG_BAN','KHOA']);assert.equal(unitGroups(units,'khong co').every(g=>!g.items.length),true);
});
test('KN02-02 assignment and merge require manage and correct original selection',()=>{
 const rows=[original(),original('2')];assert.equal(canAssign(rows,access),true);assert.equal(canMerge(rows,access),true);
 for(const selection of [[],[rows[0]],[rows[0],summary()],[rows[0],original('2',{trangThaiPhanLoai:'DA_GOP'})]])assert.equal(canMerge(selection,access),false);
 assert.equal(canMerge(rows,{...access,canManage:false}),false);assert.equal(canAssign([original('1',{trangThaiPhanLoai:'DA_GOP'})],access),false);
 assert.deepEqual(selectionRows(rows,['1','99']),[rows[0]]);
});
test('KN02-03 Excel only sends exact processing unit, never other screen filters',()=>{
 assert.equal(exportQuery({maDonVi:'105',maKhoa:'CNTT',q:'nội dung',trangThaiPhanLoai:'DA_GOP'}),'?maDonVi=105');assert.equal(exportQuery({maDonVi:''}),'');
 assert.match(recommendationError({status:409}),/thay đổi|gộp/i);assert.doesNotMatch(recommendationError({status:500,message:'SELECT SECRET'}),/SECRET/);
});
test('KN02-04 navigation and direct route depend on confirmed recommendation read access',async()=>{
 assert.equal(resolveRoute('/shcn/kien-nghi',[],{shcnRecommendationsRead:true}).entry.view,'recommendations');
 assert.equal(visibleNavigation([],{},null).some(n=>n.id==='shcn-recommendations'),false);
 assert.equal(visibleNavigation([],{shcnRecommendationsRead:true},null).some(n=>n.id==='shcn-recommendations'),true);
 for(const read of [true,false]){
  const result=await loadShcnNavigation([{code:'shcn.kienNghi.read',active:true}],{recommendations:async()=>({read,error:false})},new AbortController().signal);
  assert.equal(result.items.some(n=>n.path==='/shcn/kien-nghi'),read);
 }
});
const require=createRequire(import.meta.url),root=path.resolve(path.dirname(fileURLToPath(import.meta.url)),'../src/features/shcn'),cache=new Map();
function load(relative){const filename=path.resolve(root,relative);if(cache.has(filename))return cache.get(filename).exports;const module={exports:{}};cache.set(filename,module);const result=ts.transpileModule(fs.readFileSync(filename,'utf8'),{fileName:filename.replace(/\.mjs$/,'.ts'),compilerOptions:{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX}});
 const local=specifier=>{if(specifier.endsWith('.css'))return {__esModule:true,default:new Proxy({},{get:(_,key)=>String(key)})};if(specifier.includes('shared/ui/pdf'))return {PdfViewer:()=>React.createElement('div',{'data-pdf-viewer':true})};if(!specifier.startsWith('.'))return require(specifier);const base=path.resolve(path.dirname(filename),specifier),target=[base,base+'.tsx',base+'.ts',base+'.mjs',path.join(base,'index.ts')].find(v=>fs.existsSync(v)&&fs.statSync(v).isFile());assert.ok(target,specifier);return load(path.relative(root,target));};new Function('require','module','exports',result.outputText)(local,module,module.exports);return module.exports;}
const render=(Component,props)=>renderToStaticMarkup(React.createElement(Component,props));
test('Published round picker only needs the recommendations endpoints and preserves bigint IDs',async()=>{
 const {recommendationsApi}=load('api/recommendations.ts');
 const rounds=[{id:'9007199254740993',tenDot:'Đợt 2'}];
 const calls=[];
 const api=recommendationsApi({request:async url=>{
  calls.push(url);
  if(url==='/api/shcn/tra-cuu/dot-da-phat-hanh')return {json:async()=>({items:rounds})};
  if(url==='/api/shcn/tra-cuu/don-vi-xu-ly')return {json:async()=>({items:units})};
  assert.fail('Unexpected dependency '+url);
 }});
 assert.deepEqual(await api.rounds(),rounds);
 assert.deepEqual(await api.access(),{read:true,canManage:true,canExport:true,units});
 assert.equal(calls.length,2);
});
test('A specialist with no legacy IAM functions can discover recommendations through the server probe',async()=>{
 for(const allowed of [true,false]){
  const result=await loadShcnNavigation([],{
   mySchedules:async()=>({xemLich:false,kienNghi:allowed,baoCaoKhoa:allowed}),
  },new AbortController().signal);
  assert.equal(result.items.some(item=>item.path==='/shcn/kien-nghi'),allowed);
  assert.equal(result.items.some(item=>item.path==='/shcn/bao-cao-khoa'),allowed);
 }
});
test('ten active units remain removable while the eleventh cannot be selected or submitted', () => {
  const catalog = Array.from({ length: 11 }, (_, index) => ({
    ma: String(index + 1), ten: 'Khoa ' + (index + 1), nhom: 'KHOA',
  }));
  const selected = catalog.slice(0, 10).map(unit => unit.ma);
  const { UnitMultiSelect } = load('components/recommendations/UnitMultiSelect.tsx');
  const html = render(UnitMultiSelect, { units: catalog, value: selected, onChange() {} });
  const boxes = html.match(/<input[^>]*type="checkbox"[^>]*>/g);
  assert.equal(boxes.length, 11);
  assert.equal((html.match(/×<\/button>/g) ?? []).length, 10);
  assert.ok(boxes.slice(0, 10).every(box => box.includes('checked') && !box.includes('disabled')));
  assert.match(boxes[10], /disabled/);
  assert.deepEqual(recommendationModel.inlineAssignmentBody(original(), selected, catalog, access).dsMaDonVi, selected);
  assert.throws(() => recommendationModel.inlineAssignmentBody(original(), [...selected, '11'], catalog, access),
    error => error.status === 400);
});

test('KN02-05 grouped multi-select shows multiple removable catalog tags and no free text assignment',()=>{
 const {UnitMultiSelect}=load('components/recommendations/UnitMultiSelect.tsx'),html=render(UnitMultiSelect,{units,value:['115','105'],onChange(){}});
 assert.match(html,/Phòng \/ Ban \/ Trung tâm ĐHBK/);assert.match(html,/Khoa ĐHBK/);assert.match(html,/Bỏ P\. Đào tạo/);assert.match(html,/Bỏ K\. Điện/);assert.match(html,/type="checkbox"/);
});
test('KN02-06 inbox exposes only completed report PDFs, concrete progress and read-only missing faculties',()=>{
 const {FacultyReportInboxTab}=load('components/recommendations/FacultyReportInboxTab.tsx');
 const html=render(FacultyReportInboxTab,{progress:{dotId:'7',tongSoKhoa:2,soKhoaDaGui:1,nhanTienDo:'1/2 khoa đã gửi báo cáo',items:[{maKhoa:'CNTT',tenKhoa:'Công nghệ thông tin',trangThai:'HOAN_TAT_DA_GUI_CTSV',ngayGuiCtsv:'2026-12-16T00:00:00Z',soKienNghiGuiCtsv:2,tepPdfDaKyId:'42'},{maKhoa:'DIEN',tenKhoa:'Điện',trangThai:'CHUA_GUI',ngayGuiCtsv:null,soKienNghiGuiCtsv:0,tepPdfDaKyId:null}]},onView(){}});
 assert.match(html,/1\/2 khoa đã gửi báo cáo/);assert.match(html,/Xem \/ Tải PDF/);assert.equal((html.match(/Xem \/ Tải PDF/g)??[]).length,1);assert.match(html,/Chưa gửi/);
});
test('KN02-07 table keeps source text read-only and summary provenance expandable',()=>{
 const {RecommendationsTable}=load('components/recommendations/RecommendationsTable.tsx');const html=render(RecommendationsTable,{rows:[original(),summary()],selected:[],access,onSelect(){},onEdit(){},onUnmerge(){},busy:false,...unitActions});
 assert.match(html,/Đã gộp từ 2 kiến nghị/);assert.match(html,/Nguyên văn lớp 1/);assert.match(html,/<details/);assert.match(html,/Tách gộp/);assert.doesNotMatch(html,/<textarea/);
 const read=render(RecommendationsTable,{rows:[summary()],selected:[],access:{read:true,canManage:false,canExport:false},onSelect(){},onEdit(){},onUnmerge(){},busy:false,...unitActions});assert.doesNotMatch(read,/Tách gộp|Sửa tổng hợp|type="checkbox"/);
});
test('KN02-08 API uses backend contract, CSRF, exact payload and Blob Excel',async()=>{
 const {recommendationsApi}=load('api/recommendations.ts'),calls=[];
 const client={request:async(url,options={})=>{calls.push({url,options});return new Response(url.includes('xuat-excel')?new Uint8Array([80,75,3,4]):JSON.stringify({items:[]}),{headers:{'Content-Type':url.includes('xuat-excel')?'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet':'application/json'}});}};
 const api=recommendationsApi(client);await api.assign('7',['1','2'],['115','105']);await api.merge('7',['1','2'],'Tổng hợp',[]);await api.edit('7','9','Nội dung sửa');await api.unmerge('7','9');await api.export('7',{maDonVi:'105',maKhoa:'CNTT'});
 assert.equal(calls[0].options.method,'PUT');assert.deepEqual(JSON.parse(calls[0].options.body),{kienNghiIds:['1','2'],dsMaDonVi:['115','105']});assert.equal(calls[0].options.headers['X-CSRF-Protection'],'1');assert.equal(calls[4].url,'/api/shcn/dot-sinh-hoat/7/kien-nghi/xuat-excel?maDonVi=105');
 assert.deepEqual(JSON.parse(calls[3].options.body),{});
});

test('KN-UI-01 single-row assignment preserves exact codes and empty removal, rejects stale/forbidden/invalid choices',()=>{
 const {inlineAssignmentBody}=recommendationModel;
 const row=original(),snapshot=JSON.stringify([[row.id,row.noiDung,row.trangThaiPhanLoai,row.dsMaDonVi,row.maKienNghiTongHop]]);
 assert.deepEqual(inlineAssignmentBody(row,['115','105'],units,access,snapshot),{kienNghiIds:['1'],dsMaDonVi:['115','105']});
 assert.deepEqual(inlineAssignmentBody(row,[],units,access,snapshot),{kienNghiIds:['1'],dsMaDonVi:[]});
 for(const codes of [['free-text'],['115','115'],Array.from({length:11},(_,i)=>String(i))])assert.throws(()=>inlineAssignmentBody(row,codes,units,access,snapshot),e=>e.status===400);
 assert.throws(()=>inlineAssignmentBody(row,[],units,{...access,canManage:false},snapshot),e=>e.status===403);
 assert.throws(()=>inlineAssignmentBody({...row,trangThaiPhanLoai:'DA_GOP'},[],units,access,snapshot),e=>e.status===403);
 assert.throws(()=>inlineAssignmentBody({...row,dsMaDonVi:['115']},['105'],units,access,snapshot),e=>e.status===409);
 assert.equal(inlineAssignmentBody(summary(),['115'],units,access).kienNghiIds[0],'9');
});

test('KN-UI-02 processing unit cell is editable without selecting a checkbox and frozen originals stay readonly',()=>{
 const {RecommendationsTable}=load('components/recommendations/RecommendationsTable.tsx');
 const props={rows:[original(),summary(),original('3',{trangThaiPhanLoai:'DA_GOP',maKienNghiTongHop:'9'})],selected:[],access,busy:false,onSelect(){},onEdit(){},onUnmerge(){},onOpenAssignment(){},onCloseAssignment(){},onAssign:async()=>{},onReadAssignment:async()=>null,units,activeAssignmentId:null};
 const html=render(RecommendationsTable,props);assert.match(html,/>Đơn vị xử lý</);assert.equal((html.match(/aria-label="Chọn đơn vị cho kiến nghị/g)??[]).length,2);assert.match(html,/Chọn đơn vị…/);
 const read=render(RecommendationsTable,{...props,access:{...access,canManage:false}});assert.doesNotMatch(read,/Chọn đơn vị cho kiến nghị|aria-haspopup="dialog"/);
});

test('KN-UI-03 inline editor exposes draft multi-select, explicit apply/cancel and local recoverable error',()=>{
 const {UnitAssignmentEditor}=load('components/recommendations/RecommendationUnitCell.tsx');
 const html=render(UnitAssignmentEditor,{units,codes:['115','105'],onChange(){},onApply(){},onCancel(){},onRead(){},busy:false,changed:true,stale:false,error:'Chưa lưu được; giữ nguyên lựa chọn.',blocked:true});
 assert.match(html,/Bỏ P\. Đào tạo/);assert.match(html,/Bỏ K\. Điện/);assert.match(html,/Áp dụng/);assert.match(html,/>Hủy</);assert.match(html,/Chưa lưu được; giữ nguyên lựa chọn/);assert.match(html,/Tải lại để đối chiếu/);
 assert.doesNotMatch(html,/type="submit"/);
});

test('KN-UI-04 unit filter has one searchable selection trigger, separate from the multi-assignment picker',()=>{
 const {ProcessingUnitFilter}=load('components/recommendations/ProcessingUnitFilter.tsx');
 const html=render(ProcessingUnitFilter,{units,value:'115',onChange(){}});assert.match(html,/Đơn vị xử lý/);assert.match(html,/P\. Đào tạo và BĐCL/);assert.match(html,/aria-haspopup="dialog"/);assert.doesNotMatch(html,/<select|Tìm đơn vị để lọc/);
});

test('KN-UI-05 failed readback keeps cancel/reconcile enabled while preventing another write',()=>{
 const {UnitAssignmentEditor}=load('components/recommendations/RecommendationUnitCell.tsx');
 const html=render(UnitAssignmentEditor,{units,codes:['115'],onChange(){},onApply(){},onCancel(){},onRead(){},busy:false,changed:true,stale:false,error:'Yêu cầu đã được tiếp nhận nhưng chưa đọc lại được kết quả.',blocked:true});
 const buttons=[...html.matchAll(/<button([^>]*)>([\s\S]*?)<\/button>/g)].map(([,attrs,body])=>({attrs,text:body.replace(/<[^>]+>/g,'')}));
 for(const text of ['Hủy','Tải lại để đối chiếu'])assert.doesNotMatch(buttons.find(button=>button.text===text).attrs,/disabled/);
 assert.match(buttons.find(button=>button.text==='Áp dụng').attrs,/disabled/);assert.match(html,/Bỏ P\. Đào tạo/);
});
