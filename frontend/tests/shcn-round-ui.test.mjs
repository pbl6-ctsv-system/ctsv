import test from 'node:test';import assert from 'node:assert/strict';
import fs from 'node:fs';import path from 'node:path';import {fileURLToPath} from 'node:url';import {createRequire} from 'node:module';
import ts from 'typescript';import React from 'react';import {renderToStaticMarkup} from 'react-dom/server';
import {createAuthClient} from '../src/shared/auth/auth-client.mjs';
const require=createRequire(import.meta.url),feature=path.resolve(path.dirname(fileURLToPath(import.meta.url)),'../src/features/shcn'),cache=new Map();
function load(relative){const filename=path.resolve(feature,relative);if(cache.has(filename))return cache.get(filename).exports;const module={exports:{}};cache.set(filename,module);const compiled=ts.transpileModule(fs.readFileSync(filename,'utf8'),{fileName:filename.replace(/\.mjs$/,'.ts'),compilerOptions:{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX}}).outputText;const local=specifier=>{if(specifier.endsWith('.css'))return {__esModule:true,default:new Proxy({},{get:(_,k)=>String(k)})};if(!specifier.startsWith('.'))return require(specifier);const base=path.resolve(path.dirname(filename),specifier),found=[base,base+'.tsx',base+'.ts',base+'.mjs',path.join(base,'index.ts')].find(f=>fs.existsSync(f)&&fs.statSync(f).isFile());assert.ok(found,specifier);return load(path.relative(feature,found));};new Function('require','module','exports',compiled)(local,module,module.exports);return module.exports;}
const base={id:'7',version:'AAAAAAAAAAE=',maHocKy:'2610',tenHocKy:'Học kỳ 1',namHoc:'2026-2027',tenDot:'Sinh hoạt đầu kỳ',trangThai:'NHAP',maDanhSachPhanCongTongHop:'4',phienBanPhanCongApDung:2,tietUuTienDau:11,tietUuTienCuoi:12,doiTuongApDung:[{loaiDoiTuong:'LOP',maDoiTuong:'L1',hinhThuc:'ONLINE',tuNgay:'2026-12-10',denNgay:'2026-12-12'}],tuNgayTongQuan:'2026-12-10',denNgayTongQuan:'2026-12-12',tongSoLop:1,soLopDaXepLich:0,soLopLoiXepLich:0,trangThaiXepLichTongHop:'CHUA_XEP_LICH',ngayCapNhat:'2026-12-09T00:00:00Z'};
const render=(initial,canPrepare,extra={})=>renderToStaticMarkup(React.createElement(load('components/rounds/RoundEditor.tsx').RoundEditor,{api:{},initial,canPrepare,back(){},saved(){},blocked(){},deleted(){},...extra}));

test('saved audience shows one delayed group without exposing receiver codes or inventing a common mode',()=>{
 const first=base.doiTuongApDung[0];
 const second={...first,maDoiTuong:'REN_2',hinhThuc:'OFFLINE'};
 const html=render({...base,tongSoLop:2,doiTuongApDung:[first,second]},true);
 assert.equal((html.match(/Trễ tiến độ/g)??[]).length,1);
 assert.doesNotMatch(html,/REN_2|Lớp trễ tiến độ · L1/);
 assert.match(html,/Nhiều hình thức/);
});
test('one checkbox expands only the receivers of this semester, keeps cohorts and removes the complete group',()=>{
 const {setDelayedGroup,sharedConfig,audienceSummary}=load('model/round-audience.ts');
 const config={tuNgay:'2026-12-01',denNgay:'2026-12-07',hinhThuc:'ONLINE'};
 const cohort={loaiDoiTuong:'KHOA_HOC',maDoiTuong:'K1',...config};
 const receivers=[{ma:'R1'},{ma:'R2'}];
 const rows=setDelayedGroup([cohort],receivers,config);
 assert.deepEqual(rows,[cohort,...receivers.map(({ma})=>({loaiDoiTuong:'LOP',maDoiTuong:ma,...config}))]);
 assert.deepEqual(audienceSummary(rows,null,8).map(g=>g.count),[6,2]);
 assert.deepEqual(setDelayedGroup(rows,receivers,null),[cohort]);
 assert.deepEqual(setDelayedGroup(rows,[],config),[cohort]);
 assert.deepEqual(setDelayedGroup(rows,[{ma:'NEW'}],config).map(g=>g.maDoiTuong),['K1','NEW']);
 rows[1].hinhThuc='OFFLINE';
 assert.deepEqual(sharedConfig(rows.slice(1)),{...config,hinhThuc:''});
 assert.equal(rows[2].hinhThuc,'ONLINE');
});

test('PPUI-FE01 approver sees notice without configuration, template or audience',()=>{
 const {doiTuongApDung,...summary}=base;
 const html=render({...summary,trangThai:'CHO_PHO_PHONG_DUYET_KY',tacVu:{xemLich:true,xepLich:false,thongBao:true}},false,{client:{},scheduleApi:{}});
 assert.match(html,/Thông báo &amp; Trình ký/);assert.doesNotMatch(html,/Cấu hình &amp; Đối tượng|Mẫu biên bản|Sửa thông tin/);
 assert.match(html,/Xếp lịch &amp; Xếp phòng/);
 assert.doesNotMatch(html,/Chạy tự động xếp lịch hàng loạt|>Sửa lịch</);
});
test('PPUI-FE02 scheduler has its own tab and cannot see the template',()=>{
 const html=render({...base,tacVu:{xemLich:true,xepLich:true}},false,{client:{},scheduleApi:{}});
 assert.match(html,/Xếp lịch &amp; Xếp phòng/);assert.doesNotMatch(html,/Thông báo &amp; Trình ký|Mẫu biên bản|Sửa thông tin/);
});
test('PPUI-FE03 only combined capabilities show all four tabs',()=>{
 const html=render({...base,tacVu:{xemLich:true,xepLich:true,thongBao:true},soLopLoiXepLich:4},true,{client:{},scheduleApi:{}});assert.equal((html.match(/role="tab"/g)??[]).length,4);assert.match(html,/Xếp lịch &amp; Xếp phòng/);assert.match(html,/4 lỗi/);assert.match(html,/Sửa thông tin/);
 const manage=render({...base,tacVu:{}},true,{client:{},scheduleApi:{}});
 assert.match(manage,/Mẫu biên bản/);assert.doesNotMatch(manage,/Thông báo &amp; Trình ký|Xếp lịch &amp; Xếp phòng/);
});
test('publish button requires independent permission and approved state',()=>{
 const signed={...base,trangThai:'DA_DUYET_KY'};
 assert.match(render({...signed,tacVu:{phatHanh:true}},false,{client:{}}),/>Phát hành đợt</);
 assert.doesNotMatch(render(signed,true,{client:{}}),/>Phát hành đợt</);
 assert.doesNotMatch(render({...base,tacVu:{phatHanh:true}},true,{client:{}}),/>Phát hành đợt</);
});
test('canonical account can probe even without legacy IAM functions',async()=>{
 const {probeRoundAccess}=load('api/rounds.ts');
 const client={request:async()=>({headers:new Headers({'X-SHCN-Can-Prepare':'true'})})};
 assert.equal((await probeRoundAccess(client,[],new AbortController().signal)).prepare,true);
});
test('PPUI-FE04 unified template sidebar matches selected form without redundant header metadata or disabled inputs',()=>{
 const {TemplateStructure}=load('components/minutes-templates/MinutesTemplatePanel.tsx');
 const data={daCoMau:true,tenMau:'Biên bản sinh hoạt chủ nhiệm',trangThai:'NHAP',muc:[{maMuc:'DIEM_DANH',tieuDe:'Điểm danh',laMucHeThong:true,batBuoc:true},{maMuc:'CUSTOM',tieuDe:'Mục tùy chỉnh',laMucHeThong:false,batBuoc:false}],cauHinhHanhChinh:{lanSinhHoat:'2',canCuThongBao:'148/TB-ĐHBK',tieuDe:'TIÊU ĐỀ LỚP ĐÃ LƯU',kinhGui:'Ban Chủ nhiệm khoa'}};
 const classHtml=renderToStaticMarkup(React.createElement(TemplateStructure,{data,formCode:'BM_CNL_01'}));
 for(const value of ['Biên bản sinh hoạt chủ nhiệm','2 mục · Lớp trưởng &amp; GVCN','<ol','Điểm danh','Cố định','Mục tùy chỉnh','Tùy chọn'])assert.ok(classHtml.includes(value),value);
 assert.doesNotMatch(classHtml,/<form|<input|<textarea|<select|disabled=|148\/TB-ĐHBK|TIÊU ĐỀ LỚP ĐÃ LƯU|Căn cứ thông báo/);
 const facultyHtml=renderToStaticMarkup(React.createElement(TemplateStructure,{data,formCode:'BM_CNL_02'}));
 for(const value of ['Báo cáo tổng hợp Khoa','Cố định theo BM_CNL_02','Bảng tổng hợp lớp (8 cột)','Tự động','Tình hình thực hiện theo thông báo','Bắt buộc','Ý kiến sinh viên đối với Khoa','Tùy chọn','Kết luận chung'])assert.ok(facultyHtml.includes(value),value);
 assert.doesNotMatch(facultyHtml,/Mục tùy chỉnh|Lớp trưởng &amp; GVCN/);
});

test('CVUI14-FE03 specialist template overview defaults to class structure and hides duplicate draft status',()=>{
 const {TemplateStructure}=load('components/minutes-templates/MinutesTemplatePanel.tsx');const data={tenMau:'Mẫu đang áp dụng',trangThai:'NHAP',muc:[{maMuc:'DIEM_DANH',tieuDe:'Điểm danh',laMucHeThong:true,batBuoc:true},{maMuc:'CUSTOM',tieuDe:'Mục tùy chỉnh',laMucHeThong:false,batBuoc:false}]};const html=renderToStaticMarkup(React.createElement(TemplateStructure,{data}));for(const value of ['Mẫu đang áp dụng','<ol','Điểm danh','Cố định','Mục tùy chỉnh','Tùy chọn'])assert.ok(html.includes(value),value);assert.doesNotMatch(html,/>Nháp</);
});
test('CVUI14-FE04 template editor groups optional header fields in the same save form',()=>{
 const {MinutesTemplateEditor}=load('components/minutes-templates/MinutesTemplateEditor.tsx');const initial={dotId:'7',dotVersion:'V',daCoMau:true,duocSua:true,tenMau:'Mẫu',muc:[],danhMuc:{mucHeThong:[]},cauHinhHanhChinh:{maBieuMau:'BM_CNL_01',lanSinhHoat:'2',tieuDe:'Tiêu đề',kinhGui:'Khoa',canCuThongBao:'Giữ nguyên'}};
 const html=renderToStaticMarkup(React.createElement(MinutesTemplateEditor,{api:{},initial,roundName:'Đợt',stored(){},reconciled(){},close(){}}));for(const value of ['<details','Thông tin đầu trang biểu mẫu (tùy chọn)','Lần sinh hoạt','Tiêu đề mẫu lớp (BM_CNL_01)','Kính gửi mẫu lớp (BM_CNL_01)'])assert.ok(html.includes(value),value);assert.equal((html.match(/<form/g)??[]).length,1);assert.doesNotMatch(html,/Căn cứ thông báo|<details[^>]*open/);
});
test('desktop detail keeps grouped summary and removes secondary context, flat preview and detail deletion',()=>{const html=render(base,true);for(const text of ['shcn-dut','Cấu hình &amp; Đối tượng','Mẫu biên bản','Lớp đã đồng bộ','Số lớp','Trực tuyến / Ms Teams'])assert.ok(html.includes(text),text);assert.match(html,/role="tab"/);assert.doesNotMatch(html,/gắn cố định|Xóa nháp đợt|Đối tượng áp dụng đã lưu|Xem SV|hạn chót|chốt lịch cho GVCN|Cả hai|LINK_HOP/i);});
test('list delete dialog names the irreversible consequences and has explicit confirmation',()=>{const html=renderToStaticMarkup(React.createElement(load('components/rounds/DeleteRoundDialog.tsx').DeleteRoundDialog,{api:{},target:base,completed:async()=>{},close(){},forbidden(){}}));for(const text of ['Xóa đợt nháp','Sinh hoạt đầu kỳ','đối tượng áp dụng','mẫu biên bản','lịch họp nháp','không thể hoàn tác','Giữ đợt'])assert.ok(html.includes(text),text);});
test('one saved group uses the saved total instead of current catalog counts',()=>{const html=render({...base,tongSoLop:400,doiTuongApDung:[{...base.doiTuongApDung[0],loaiDoiTuong:'KHOA_HOC',maDoiTuong:'2024'}]},true);assert.match(html,/class="ds-numeric">400</);});
test('read-only deputy cannot edit or delete and sees status guidance',()=>{const html=render(base,false);assert.match(html,/Chế độ chỉ đọc/);assert.doesNotMatch(html,/Xóa nháp đợt|>Sửa thông tin</);});
test('closed specialist detail has no write controls',()=>{const html=render({...base,trangThai:'DA_PHAT_HANH'},true);assert.match(html,/Chế độ chỉ đọc/);assert.doesNotMatch(html,/Xóa nháp đợt|>Sửa thông tin</);});
test('published specialist detail keeps header badge and four tabs without publication banners or progress',()=>{const html=render({...base,tacVu:{xemLich:true,xepLich:true,thongBao:true,phatHanh:true},trangThai:'DA_PHAT_HANH'},true,{client:{},scheduleApi:{}});assert.match(html,/ds-badge--success[\s\S]*?Đã phát hành/);assert.equal((html.match(/role="tab"/g)??[]).length,4);assert.doesNotMatch(html,/Đợt đã phát hành và khóa chỉnh sửa|Tiến độ phát hành thông báo|Chế độ chỉ đọc|>Sửa thông tin</);});
test('create form has one default priority range and no old deadline controls',()=>{const html=render(null,true);assert.match(html,/Tiết ưu tiên bắt đầu/);assert.match(html,/value="11"/);assert.match(html,/value="12"/);assert.match(html,/max="16"/);assert.doesNotMatch(html,/datetime-local|Thêm khoảng tiết|Hạn chốt/);});
test('adapter sends real faculty filter, partial PATCH, strong If-Match and never decodes 204',async()=>{const calls=[];const {roundsApi}=load('api/rounds.ts');const api=roundsApi({request:async(url,options={})=>{calls.push({url,options});return {headers:new Headers({'X-SHCN-Can-Prepare':'true'}),json:async()=>{assert.notEqual(options.method,'DELETE');return base;}};}});await api.list({maKhoa:'K A',maHocKy:'2610'},1);await api.update('7',{expectedVersion:base.version,tenDot:'Đổi tên'});await api.deleteDraftRound('7',base.version);assert.match(calls[0].url,/maKhoa=K\+A/);assert.match(calls[0].url,/page=1/);assert.deepEqual(JSON.parse(calls[1].options.body),{expectedVersion:base.version,tenDot:'Đổi tên'});assert.equal(calls[2].options.headers['If-Match'],'"AAAAAAAAAAE="');assert.equal(calls[2].options.method,'DELETE');assert.equal(calls[2].options.body,undefined);});
test('shared transport preserves only missing-class codes for SHCN, without replaying write',async()=>{let calls=0;const state=new Map();const client=createAuthClient({locks:{request:(_,f)=>f()},storage:{getItem:k=>state.get(k),setItem:(k,v)=>state.set(k,v),removeItem:k=>state.delete(k)},channel:{postMessage(){}},fetcher:async url=>{calls++;return url.endsWith('dang-nhap')?Response.json({accessToken:'synthetic',expiresIn:900}):Response.json({code:'SHCN_PHAN_CONG_THIEU_LOP',missingClasses:['L1','L2',123],sql:'secret'},{status:409});}});await client.login('synthetic','synthetic');await assert.rejects(client.request('/api/shcn/dot-sinh-hoat',{method:'POST'}),e=>{assert.deepEqual(e.missingClasses,['L1','L2']);assert.equal(e.sql,undefined);return true;});assert.equal(calls,2);});

test('optional faculty list tolerates missing assignment access but propagates session errors',async()=>{
 const {roundsApi}=load('api/rounds.ts');
 const denied=status=>roundsApi({request:async()=>{throw {status};}}).faculties('2026');
 assert.deepEqual(await denied(403),[]);
 await assert.rejects(denied(401),e=>e.status===401);
});
