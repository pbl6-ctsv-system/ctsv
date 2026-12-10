// Focused CV-07 desktop review. All APIs intercepted; no DB, seed, CA or real business writes.
import {chromium,expect} from '@playwright/test';
import assert from 'node:assert/strict';import {mkdir,writeFile} from 'node:fs/promises';import {existsSync} from 'node:fs';import path from 'node:path';
const origin=process.env.SHCN_ROUND_UI_ORIGIN??'http://127.0.0.1:5188',out=path.resolve(process.env.SHCN_ROUND_UI_EVIDENCE??'../target/shcn-round-ui-update-20261210/browser');await mkdir(out,{recursive:true});
const browser=await chromium.launch({channel:'chrome',headless:true});const contexts=[];
const report={origin,viewport:'1280x1000',browser:'REAL_CHROME',http:'INTERCEPTED_SYNTHETIC',database:'NONE',ca:'NONE',cases:[]};
const base='/api/shcn/dot-sinh-hoat',now='2026-12-09T00:00:00Z',token=n=>Buffer.from([0,0,0,0,0,0,0,n]).toString('base64');
const field=(maTruong,nhan,type='VAN_BAN',required=false)=>({maTruong,nhan,kieuDuLieu:type,batBuoc:required,nguonDien:'NGUOI_NHAP',maNguonHeThong:null});
const system=[{maMuc:'DIEM_DANH',tieuDe:'Điểm danh',thuTuHienThi:1,loaiMuc:'DIEM_DANH',batBuoc:true,laMucHeThong:true,cauHinhTruong:[field('TONG_SO_SV','Tổng số sinh viên','SO_NGUYEN',true),field('CO_MAT','Có mặt','SO_NGUYEN',true),field('VANG_MAT','Vắng','SO_NGUYEN',true)]},...['SV','GV'].map((s,i)=>({maMuc:'KIEN_NGHI_'+s,tieuDe:s==='SV'?'Kiến nghị của sinh viên':'Kiến nghị của giảng viên',thuTuHienThi:i+4,loaiMuc:'NOI_DUNG',batBuoc:false,laMucHeThong:true,cauHinhTruong:[field('NOI_DUNG','Nội dung')]}))];
const defaults=[system[0],...['Triển khai nội dung sinh hoạt','Kết quả học tập'].map((title,i)=>({maMuc:'MUC_'+i,tieuDe:title,thuTuHienThi:i+2,loaiMuc:'NOI_DUNG',batBuoc:false,laMucHeThong:false,cauHinhTruong:[field('NOI_DUNG','Nội dung')]})),...system.slice(1)];
const dict={kieuDuLieu:['CHUOI','VAN_BAN','SO_NGUYEN','NGAY','BOOLEAN'],nguonHeThong:[{ma:'HINH_THUC',nhan:'Hình thức',kieuDuLieu:'CHUOI'},{ma:'PHONG',nhan:'Phòng',kieuDuLieu:'CHUOI'}],mucHeThong:system};
const semesters=[{ma:'2610',ten:'Học kỳ đủ điều kiện',namHoc:'2026-2027',phanCongHieuLuc:{id:'4',phienBan:2,ngayCoHieuLuc:now},coDotDangMo:false},{ma:'2510',ten:'Học kỳ chưa có phân công',namHoc:'2025-2026',phanCongHieuLuc:null,coDotDangMo:false},{ma:'2620',ten:'Học kỳ đã có đợt',namHoc:'2026-2027',phanCongHieuLuc:{id:'4',phienBan:2,ngayCoHieuLuc:now},coDotDangMo:true}];
function root(){return {id:'7',version:token(1),maHocKy:'2610',tenHocKy:'Học kỳ đủ điều kiện',namHoc:'2026-2027',tenDot:'Sinh hoạt đầu kỳ',tietUuTienDau:11,tietUuTienCuoi:12,doiTuongApDung:[{loaiDoiTuong:'KHOA_HOC',maDoiTuong:'2023',hinhThuc:'OFFLINE',tuNgay:'2026-12-10',denNgay:'2026-12-20'}],maDanhSachPhanCongTongHop:'4',phienBanPhanCongApDung:2,tuNgayTongQuan:'2026-12-10',denNgayTongQuan:'2026-12-20',trangThai:'NHAP',soDoiTuong:1,tongSoLop:2,soLopDaXepLich:0,soLopLoiXepLich:0,trangThaiXepLichTongHop:'CHUA_XEP_LICH',mauBienBanHopLe:true,ngayTao:now,ngayCapNhat:now};}
async function open(role='specialist',existing=false,options={}){
 const context=await browser.newContext({viewport:{width:1280,height:1000},locale:'vi-VN'});contexts.push(context);const page=await context.newPage();page.setDefaultTimeout(12000);
 const state={root:existing?root():null,version:1,template:{tenMau:'Biên bản sinh hoạt chủ nhiệm',muc:structuredClone(defaults)},writes:[],missing:false,errors:[],rows:[],scheduleWrites:[],scheduleReads:[],availabilityCalls:[],running:false,polls:0,finishWithError:true,holdRun:false,startError:null,manualError:null,dropStart:false,dropManual:false,failScheduleRead:0,teacherBusy:false,...options};if(state.root&&options.roundState)state.root.trangThai=options.roundState;if(state.root&&options.longTitle)state.root.tenDot='Sinh hoat chu nhiem '+('chuyen de hoc ky '.repeat(8));page.on('pageerror',e=>state.errors.push(e.message));
 await context.route(url=>url.pathname.startsWith('/api/'),async route=>{
  const req=route.request(),url=new URL(req.url()),p=url.pathname,method=req.method(),prepare=role==='specialist';
  const reply=(json,status=200)=>route.fulfill({status,json,headers:{'X-SHCN-Can-Prepare':String(prepare),'Cache-Control':'private, no-store'}});
  if(p==='/api/xac-thuc/lam-moi-token'||p==='/api/xac-thuc/dang-nhap')return reply({accessToken:'synthetic-cv04',expiresIn:900});
  if(p==='/api/xac-thuc/toi')return reply({accountId:'synthetic-'+role,username:'SYNTHETIC '+role,functions:[{code:'shcn.dot.read',active:true},...(prepare?[{code:'shcn.dot.prepare',active:true}]:[])]});
  if(p==='/api/ctsv/nen-tang/toi/quyen-giao-dien')return reply({student:false,mghpSpecialist:false,ctsvRoleAdmin:false});
  if(role==='denied')return reply({code:'FORBIDDEN'},403);
  if(p===base||p===base+'/7')sync(state);
  if(p.includes('/lich-hop')||p.endsWith('/xep-lich')||p.endsWith('/chay-lai-loi')||p.endsWith('/phong-trong'))return scheduleRoute(route,state,prepare);
  if(p==='/api/shcn/tra-cuu/hoc-ky'&&state.failSemesterRead){state.failSemesterRead--;return reply({code:'DEPENDENCY_UNAVAILABLE'},503);}
  if(p==='/api/shcn/tra-cuu/hoc-ky')return reply({items:semesters.map(s=>({...s,coDotDangMo:s.ma==='2620'||!!state.root&&state.root.maHocKy===s.ma&&['NHAP','BI_TRA_LAI'].includes(state.root.trangThai)})).filter(s=>!url.searchParams.get('q')||(s.ten+' '+s.ma).includes(url.searchParams.get('q'))),page:0,size:25,totalElements:3});
  if(p==='/api/shcn/tra-cuu/nhom-lop')return reply({khoaHoc:[{ma:'2023',ten:'Khóa 2023',soLop:2}],lopTreTienDo:[{ma:'R1',ten:'Lớp bổ sung A',soSinhVien:1},{ma:'R2',ten:'Lớp bổ sung B',soSinhVien:1}],soLopChuaCoKhoa:0,trangThaiLopTreTienDo:'CO_DU_LIEU',trangThaiDuLieuHocVu:'CO_DU_LIEU',trangThaiPhanNhom:'CAN_XAC_MINH',canhBao:[]});
  if(p==='/api/shcn/phan-cong-tong-hop/tinh-hinh-khoa')return reply({cacKhoa:[{maKhoa:'102',tenKhoa:'Khoa Công nghệ thông tin'},{maKhoa:'103',tenKhoa:'Khoa Điện tử viễn thông'}]});
  if(p===base&&method==='GET'&&state.failListRead){state.failListRead--;return reply({code:'DEPENDENCY_UNAVAILABLE'},503);}
  if(p===base&&method==='GET')return reply({items:state.root?[state.root]:[],page:0,size:25,totalElements:state.root?1:0});
  if(p===base&&method==='POST'){
   assert(prepare);const body=req.postDataJSON();state.writes.push({method,body});assert.equal(body.hanChotDangKyLich,undefined);assert.equal(body.khungTietChoPhep,undefined);
   if(state.missing){state.missing=false;return reply({code:'SHCN_PHAN_CONG_THIEU_LOP',missingClasses:['L_THIEU_1']},409);}
   state.root={...root(),...body,soDoiTuong:body.doiTuongApDung.length,tongSoLop:body.doiTuongApDung.reduce((n,g)=>n+(g.loaiDoiTuong==='LOP'?1:2),0)};return reply(state.root,201);
  }
  if(p===base+'/7'&&method==='GET')return state.root?reply(state.root):reply({code:'NOT_FOUND'},404);
  if(p===base+'/7'&&method==='PATCH'){const body=req.postDataJSON();assert.equal(body.expectedVersion,state.root.version);assert.equal(body.maHocKy,undefined);state.root={...state.root,...body,version:token(++state.version)};delete state.root.expectedVersion;state.writes.push({method,body});return reply(state.root);}
  if(p===base+'/7'&&method==='DELETE'){assert.equal(req.headers()['if-match'],'"'+state.root.version+'"');assert.equal(req.postData(),null);state.writes.push({method,version:req.headers()['if-match']});if(state.deleteConflict){state.deleteConflict=false;state.root.version=token(++state.version);state.root.tenDot='Ban moi sau CAS';return reply({code:'VERSION_CONFLICT'},409);}if(state.dropDelete==='before'){state.dropDelete=null;return route.abort('failed');}state.root=null;if(state.dropDelete==='after'){state.dropDelete=null;return route.abort('failed');}return route.fulfill({status:204});}
  if(p===base+'/7/doi-tuong')return reply({dotId:'7',dotVersion:state.root.version,items:state.root.doiTuongApDung,tongHop:{soBoChon:2,tongSoLop:3,soLopThuong:2,soLopTreTienDo:1},lopApDung:{items:['L1','L2','R1'].map((maLop,i)=>({maLop,tenLop:'Lớp '+maLop,loaiLop:i===2?'TRE_TIEN_DO':'THUONG',tenKhoaHoc:'Khóa 2023',maKhoa:'102',tenKhoa:'Khoa Công nghệ thông tin',maChuongTrinh:null,tenChuongTrinh:null,tuNgay:'2026-12-10',denNgay:'2026-12-20',hinhThuc:i===2?'ONLINE':'OFFLINE',boChonNguon:[],soSinhVien:1,soSinhVienCanXacMinh:0})),page:0,size:25,totalElements:3},trangThaiPhanNhom:'CAN_XAC_MINH',canhBao:[]});
  if(p===base+'/7/mau-bien-ban'&&method==='GET')return reply({id:'8',dotId:'7',dotVersion:state.root.version,daCoMau:true,duocSua:prepare,trangThai:'NHAP',...state.template,danhMuc:dict});
  if(p===base+'/7/mau-bien-ban'&&method==='PUT'){const body=req.postDataJSON();assert(prepare);assert.equal(body.expectedVersion,state.root.version);state.template={tenMau:body.tenMau,muc:body.muc.map(m=>({...m,laMucHeThong:system.some(s=>s.maMuc===m.maMuc)}))};state.root.version=token(++state.version);state.writes.push({method,body});return reply({id:'8',dotId:'7',dotVersion:state.root.version,daCoMau:true,duocSua:true,trangThai:'NHAP',...state.template,danhMuc:dict});}
  return reply({code:'FORBIDDEN'},403);
 });
 await page.goto(origin+'/shcn/dot-sinh-hoat'+(options.deep?'?dotId=7':''));return {page,state};
}
async function shot(page,name){
 assert(await scheduleRegion(page).locator('tbody button').evaluateAll(buttons=>buttons.every(button=>button.getBoundingClientRect().height<=44)),'table action labels must stay on one line');
 await writeFile(path.join(out,name+'.layout.json'),JSON.stringify(await scheduleRegion(page).locator('tbody tr').evaluateAll(rows=>rows.map(row=>({height:row.getBoundingClientRect().height,cells:[...row.cells].map(cell=>({width:cell.getBoundingClientRect().width,height:cell.getBoundingClientRect().height,button:cell.querySelector('button')?.getBoundingClientRect().toJSON()}))}))),null,2));
 await page.screenshot({path:path.join(out,name+'.png'),fullPage:true});assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1),'desktop page must not overflow horizontally');
}
async function run(name,fn){if(process.env.SHCN_ROUND_UI_CASE&&!name.includes(process.env.SHCN_ROUND_UI_CASE)||process.env.SHCN_ROUND_UI_SKIP&&name.includes(process.env.SHCN_ROUND_UI_SKIP))return;try{await fn();report.cases.push({name,status:'PASS'});await writeFile(path.join(out,'report.json'),JSON.stringify(report,null,2));console.log('PASS: '+name);}catch(e){report.cases.push({name,status:'FAIL',error:String(e)});await writeFile(path.join(out,'report.json'),JSON.stringify(report,null,2));throw e;}}

function ensureRows(state){
 if(!state.root||state.rows.length)return;
 const count=state.rowCount??state.root.tongSoLop;
 state.rows=Array.from({length:count},(_,i)=>({id:String(101+i),maLop:count>3?'L'+String(i+1).padStart(3,'0'):['L01','L02','R1'][i],tenLop:'Lớp sinh hoạt '+(i+1),maKhoa:i%2?'103':'102',tenKhoa:i%2?'Khoa Điện tử viễn thông':'Khoa Công nghệ thông tin',maGiaoVien:'GV'+(i+1),tenGiaoVien:'Giảng viên Nguyễn Thị Minh '+(i+1),hinhThuc:i%3===2||count===2&&i===1?'ONLINE':'OFFLINE',tuNgayDoiTuong:'2026-12-10',denNgayDoiTuong:'2026-12-20',ngayHop:null,tietDau:null,tietCuoi:null,maPhong:null,hienThiDiaDiem:null,trangThaiXepLich:'CHUA_XEP_LICH',ngoaiTietUuTien:false,ngoaiKhungNgayDoiTuong:false,loiXepLich:null,version:token(++state.version)}));
}
function stats(state){return {tongSoLop:state.rows.length,soLopDaXepLich:state.rows.filter(r=>r.trangThaiXepLich==='DA_XEP_LICH').length,soLopLoiXepLich:state.rows.filter(r=>r.trangThaiXepLich==='LOI_XEP_LICH').length,soLopChuaXepLich:state.rows.filter(r=>r.trangThaiXepLich==='CHUA_XEP_LICH').length,soLopDangXepLich:state.rows.filter(r=>r.trangThaiXepLich==='DANG_XEP_LICH').length,soLopNgoaiTietUuTien:state.rows.filter(r=>r.ngoaiTietUuTien).length,soLopOffline:state.rows.filter(r=>r.hinhThuc==='OFFLINE').length,soLopOnline:state.rows.filter(r=>r.hinhThuc==='ONLINE').length};}
function progress(s){return s.soLopDangXepLich?'DANG_XEP_LICH':s.tongSoLop>0&&s.soLopDaXepLich===s.tongSoLop?'DU_DIEU_KIEN_TRINH_KY':s.soLopLoiXepLich||s.soLopDaXepLich?'CO_LOI_XEP_LICH':'CHUA_XEP_LICH';}
function sync(state){ensureRows(state);if(!state.root)return;const s=stats(state);Object.assign(state.root,{tongSoLop:s.tongSoLop,soLopDaXepLich:s.soLopDaXepLich,soLopLoiXepLich:s.soLopLoiXepLich,trangThaiXepLichTongHop:progress(s)});}
function finish(state){
 const pending=state.rows.filter(r=>r.trangThaiXepLich==='DANG_XEP_LICH');pending.forEach((r,i)=>{
  const failure=state.finishWithError&&i===pending.length-1;r.trangThaiXepLich=failure?'LOI_XEP_LICH':'DA_XEP_LICH';r.loiXepLich=failure?'GVCN bận trong toàn bộ khung ngày khả dụng.':null;
  r.ngayHop=failure?null:'2026-12-14';r.tietDau=failure?null:i===1?13:11;r.tietCuoi=failure?null:i===1?14:12;r.maPhong=failure||r.hinhThuc==='ONLINE'?null:'F101';r.hienThiDiaDiem=failure?null:r.hinhThuc==='ONLINE'?'Trực tuyến / Ms Teams':r.maPhong;r.ngoaiTietUuTien=!failure&&i===1;r.version=token(++state.version);
 });state.running=false;sync(state);
}
async function scheduleRoute(route,state,prepare){
 const req=route.request(),url=new URL(req.url()),p=url.pathname,method=req.method();ensureRows(state);
 const reply=(json,status=200)=>route.fulfill({json,status,headers:{'Cache-Control':'private, no-store'}});
 if(p===base+'/7/lich-hop'&&method==='GET'){
  state.scheduleReads.push({at:Date.now(),query:Object.fromEntries(url.searchParams)});
  if(state.failScheduleRead>0){state.failScheduleRead--;return reply({code:'DEPENDENCY_UNAVAILABLE'},503);}
  if(state.running&&!state.holdRun&&++state.polls>=2)finish(state);sync(state);
  const s=stats(state),q=url.searchParams;let items=state.rows.filter(r=>(!q.get('maKhoa')||r.maKhoa===q.get('maKhoa'))&&(!q.get('hinhThuc')||r.hinhThuc===q.get('hinhThuc'))&&(!q.get('trangThai')||r.trangThaiXepLich===q.get('trangThai'))&&(q.get('ngoaiTietUuTien')!=='true'||r.ngoaiTietUuTien)&&(!q.get('q')||(r.maLop+' '+r.maGiaoVien+' '+r.tenGiaoVien+' '+r.tenLop).toLowerCase().includes(q.get('q').toLowerCase())));
  const total=items.length,page=Number(q.get('page')??0),size=Number(q.get('size')??50);items=items.slice(page*size,(page+1)*size);
  return reply({dotId:'7',trangThaiDot:state.root.trangThai,tietUuTienDau:11,tietUuTienCuoi:12,trangThaiXepLichTongHop:progress(s),canSchedule:prepare&&!state.running,thongKe:s,items,page,size,totalElements:total});
 }
 if((p.endsWith('/xep-lich')||p.endsWith('/chay-lai-loi'))&&method==='POST'){
  assert(prepare,'readonly actor cannot send scheduling commands');const body=req.postDataJSON();state.scheduleWrites.push({method,path:p,body});
  if(state.startError){const code=state.startError;state.startError=null;return reply({code},409);}
  if(state.running)return reply({code:'SHCN_DANG_XEP_LICH'},409);
  const retry=p.endsWith('/chay-lai-loi');const selected=state.rows.filter(r=>retry?['CHUA_XEP_LICH','LOI_XEP_LICH'].includes(r.trangThaiXepLich):body.cheDo==='CHI_LOP_CHUA_XEP'?r.trangThaiXepLich==='CHUA_XEP_LICH':true);
  selected.forEach(r=>Object.assign(r,{trangThaiXepLich:'DANG_XEP_LICH',ngayHop:null,tietDau:null,tietCuoi:null,maPhong:null,loiXepLich:null,version:token(++state.version)}));state.running=true;state.polls=0;sync(state);
  if(state.dropStart){state.dropStart=false;return route.abort('failed');}
  return reply({maYeuCauXepLich:'01234567-0000-0000-0000-000000000001',trangThaiXepLichTongHop:'DANG_XEP_LICH',soLopDuaVaoXep:selected.length},202);
 }
 if(p.endsWith('/phong-trong')&&method==='GET'){
  const day=url.searchParams.get('ngayHop');state.availabilityCalls.push({day,at:Date.now()});
  if(state.slowAvailability&&day==='2026-12-18')await new Promise(resolve=>setTimeout(resolve,700));
  const rooms=day==='2026-12-21'?[{maPhong:'H_ONLY',maGiangDuong:'H',nhomUuTien:2}]:[{maPhong:'F101',maGiangDuong:'F',nhomUuTien:1},{maPhong:'H201',maGiangDuong:'H',nhomUuTien:2},{maPhong:'E301',maGiangDuong:'E',nhomUuTien:3},{maPhong:'B401',maGiangDuong:'B',nhomUuTien:4}];
  return reply({gvcnRanh:!state.teacherBusy,lyDoGvcnBan:state.teacherBusy?'GVCN bận tiết 11–12 với một lớp SHCN khác.':null,phongTrong:rooms});
 }
 if(p.startsWith(base+'/7/lich-hop/')&&method==='PUT'){
  assert(prepare);const body=req.postDataJSON(),row=state.rows.find(r=>r.id===p.split('/').at(-1));state.scheduleWrites.push({method,path:p,body});
  if(state.manualError){const code=state.manualError;state.manualError=null;if(code==='VERSION_CONFLICT'){Object.assign(row,{ngayHop:'2026-12-15',tietDau:11,tietCuoi:12,version:token(++state.version)});}if(code==='SHCN_TRUNG_LICH_GVCN')state.teacherBusy=true;return reply({code},409);}
  assert.equal(body.expectedVersion,row.version);assert.equal(body.maPhong===null,row.hinhThuc==='ONLINE');assert.deepEqual(Object.keys(body).sort(),['expectedVersion','ngayHop','tietDau','tietCuoi','maPhong'].sort());
  Object.assign(row,{ngayHop:body.ngayHop,tietDau:body.tietDau,tietCuoi:body.tietCuoi,maPhong:body.maPhong,trangThaiXepLich:'DA_XEP_LICH',loiXepLich:null,ngoaiTietUuTien:body.tietDau!==11||body.tietCuoi!==12,ngoaiKhungNgayDoiTuong:body.ngayHop<row.tuNgayDoiTuong||body.ngayHop>row.denNgayDoiTuong,version:token(++state.version)});sync(state);
  if(state.dropManual){state.dropManual=false;return route.abort('failed');}return reply(row);
 }
 return reply({code:'FORBIDDEN'},403);
}
const scheduleTab=page=>page.getByRole('tab',{name:'Xếp lịch & Xếp phòng',exact:true});
const scheduleRegion=page=>page.getByRole('region',{name:'Xếp lịch và xếp phòng',exact:true});
async function openSchedule(role='specialist',options={}){const result=await open(role,true,options);if(!options.deep)await result.page.getByRole('button',{name:'Mở đợt',exact:true}).click();await scheduleTab(result.page).click();await expect(scheduleRegion(result.page).getByText(/lớp đã xếp lịch/).first()).toBeVisible();return result;}
async function openManual(page,code){const row=page.getByRole('row').filter({has:page.getByRole('cell',{name:code,exact:false})}).filter({has:page.getByRole('button',{name:'Sửa thủ công',exact:true})});await expect(row).toHaveCount(1);await row.getByRole('button',{name:'Sửa thủ công',exact:true}).click();return page.getByRole('dialog');}
async function chooseSlot(dialog,day='2026-12-14'){await dialog.getByLabel('Ngày họp *',{exact:true}).fill(day);await expect(dialog.getByText('GVCN rảnh trong khoảng tiết đã chọn',{exact:true})).toBeVisible();}

async function list(role='specialist',options={}){const result=await open(role,true,options);await expect(result.page.getByRole('button',{name:'Mở đợt',exact:true})).toBeVisible();return result;}
async function chooseAll(page){await page.getByRole('combobox',{name:'Học kỳ',exact:true}).click();await page.getByRole('option',{name:'Tất cả học kỳ',exact:true}).click();}
async function deleteConfirm(page){await page.getByRole('button',{name:'Xóa',exact:true}).click();return page.getByRole('dialog',{name:'Xóa đợt nháp',exact:true});}
try{
 await run('latest semester aligned filters draft guard delete refresh and create picker',async()=>{
  const {page,state}=await list();const create=page.getByRole('button',{name:'Tạo đợt SHCN',exact:true});await expect(page.getByRole('combobox',{name:'Học kỳ',exact:true})).toHaveValue(/đủ điều kiện/);await expect(create).toBeDisabled();await expect(create).toHaveAttribute('title',/Đang có đợt Nháp/);
  const controls=[page.getByLabel('Tìm theo tên',{exact:true}),page.getByRole('combobox',{name:'Học kỳ',exact:true}),page.getByLabel('Khoa',{exact:true}),page.getByLabel('Trạng thái',{exact:true}),page.getByRole('button',{name:'Lọc đợt',exact:true})];const boxes=await Promise.all(controls.map(el=>el.boundingBox()));assert(boxes.every(box=>Math.abs(box.y+box.height-(boxes[0].y+boxes[0].height))<=1),'all filter controls share one baseline');assert(boxes.every(box=>Math.abs(box.height-boxes[0].height)<=1),'all controls share one height');await shot(page,'01-list');
  const dialog=await deleteConfirm(page);await expect(dialog.getByText(/không thể hoàn tác/)).toBeVisible();await dialog.getByRole('button',{name:'Xóa đợt nháp',exact:true}).click();await expect(dialog).toHaveCount(0);await expect(create).toBeEnabled();await expect(page.getByText('Đã xóa đợt nháp cùng đối tượng, mẫu biên bản và lịch họp.',{exact:true})).toBeVisible();assert.equal(state.writes.length,1);assert.equal(state.writes[0].method,'DELETE');
  await create.click();await page.getByRole('combobox',{name:'Học kỳ *',exact:true}).click();await expect(page.getByRole('option',{name:/Học kỳ đã có đợt/})).toHaveAttribute('aria-disabled','true');await page.getByRole('option',{name:/Học kỳ đủ điều kiện/}).click();await expect(page.getByRole('combobox',{name:'Học kỳ *',exact:true})).toHaveValue(/đủ điều kiện/);assert.deepEqual(state.errors,[]);
 });
 await run('returned and all-semester guards preserve readonly roles',async()=>{
  const {page}=await list('specialist',{roundState:'BI_TRA_LAI'});await expect(page.getByRole('button',{name:'Tạo đợt SHCN',exact:true})).toBeDisabled();await expect(page.getByRole('button',{name:'Xóa',exact:true})).toHaveCount(0);await chooseAll(page);await expect(page.getByRole('button',{name:'Tạo đợt SHCN',exact:true})).toBeDisabled();await expect(page.getByLabel('Khoa',{exact:true}).getByRole('option',{name:'Chọn học kỳ trước',exact:true})).toHaveCount(1);
  const closed=await list('specialist',{roundState:'DA_PHAT_HANH'});await expect(closed.page.getByRole('button',{name:'Tạo đợt SHCN',exact:true})).toBeEnabled();await expect(closed.page.getByRole('button',{name:'Xóa',exact:true})).toHaveCount(0);
  const deputy=await list('deputy');await expect(deputy.page.getByRole('button',{name:'Tạo đợt SHCN',exact:true})).toHaveCount(0);await expect(deputy.page.getByRole('button',{name:'Xóa',exact:true})).toHaveCount(0);await deputy.page.getByRole('button',{name:'Mở đợt',exact:true}).click();await scheduleTab(deputy.page).click();await expect(deputy.page.getByRole('button',{name:'Sửa',exact:true})).toHaveCount(0);await shot(deputy.page,'02-deputy');assert.equal(deputy.state.writes.length,0);
 });
 await run('DELETE CAS readback requires another explicit confirmation with fresh version',async()=>{
  const {page,state}=await list();state.deleteConflict=true;const dialog=await deleteConfirm(page);await dialog.getByRole('button',{name:'Xóa đợt nháp',exact:true}).click();await expect(dialog.getByText('Cần đối chiếu kết quả',{exact:true})).toBeVisible();assert.equal(state.writes.length,1);await dialog.getByRole('button',{name:'Đọc lại kết quả xóa',exact:true}).click();await expect(dialog.getByText(/Ban moi sau CAS/)).toBeVisible();assert.equal(state.writes.length,1);await dialog.getByRole('button',{name:'Xóa đợt nháp',exact:true}).click();await expect(dialog).toHaveCount(0);assert.equal(state.writes.length,2);assert.notEqual(state.writes[0].version,state.writes[1].version);await expect(page.getByRole('button',{name:'Tạo đợt SHCN',exact:true})).toBeEnabled();assert.deepEqual(state.errors,[]);
 });
 for(const mode of ['lost response','failed readback','failed semester readback'])await run('DELETE '+mode+' never replays command and unlocks only after complete readback',async()=>{
  const {page,state}=await list();const dialog=await deleteConfirm(page);if(mode==='lost response')state.dropDelete='after';else if(mode==='failed readback')state.failListRead=1;else state.failSemesterRead=1;await dialog.getByRole('button',{name:'Xóa đợt nháp',exact:true}).click();await expect(dialog.getByText('Cần đối chiếu kết quả',{exact:true})).toBeVisible();assert.equal(state.writes.length,1);await expect(dialog.getByRole('button',{name:'Đóng hộp thoại',exact:true})).toBeDisabled();await dialog.getByRole('button',{name:'Đọc lại kết quả xóa',exact:true}).click();await expect(dialog).toHaveCount(0);await expect(page.getByRole('button',{name:'Tạo đợt SHCN',exact:true})).toBeEnabled();assert.equal(state.writes.length,1);assert.deepEqual(state.errors,[]);
 });
 await run('400-class detail summary and all eight schedule columns fit desktop 1280',async()=>{
  const {page,state}=await list('specialist',{rowCount:400,longTitle:true});await page.getByRole('button',{name:'Mở đợt',exact:true}).click();await expect(page.getByRole('table',{name:'Đối tượng áp dụng',exact:true})).toBeVisible();await expect(page.getByRole('button',{name:'Xem SV',exact:true})).toHaveCount(0);await expect(page.getByText('Đối tượng áp dụng đã lưu',{exact:true})).toHaveCount(0);await expect(page.getByRole('button',{name:'Xóa nháp đợt',exact:true})).toHaveCount(0);await expect(page.getByText(/gắn cố định/)).toHaveCount(0);const badge=page.getByRole('heading',{level:1}).locator('../..').getByText('Nháp',{exact:true});const rect=await badge.boundingBox();assert(rect.x+rect.width<1280);await shot(page,'03-detail');
  await scheduleTab(page).click();await expect(page.getByText('0/400 lớp đã xếp lịch',{exact:true})).toBeVisible();const region=scheduleRegion(page),table=region.getByRole('table',{name:'Lịch họp SHCN theo lớp',exact:true});await expect(table.getByRole('columnheader')).toHaveCount(8);await expect(region.getByRole('button',{name:'Đọc lại lịch',exact:true})).toHaveCount(0);await expect(region.getByRole('checkbox',{name:'Chỉ xem xếp ngoài tiết ưu tiên',exact:true})).toHaveCount(0);
  assert(await table.evaluate(table=>{const scroll=table.parentElement;return table.getBoundingClientRect().right<=scroll.getBoundingClientRect().right+1&&scroll.scrollWidth<=scroll.clientWidth+1;}),'all eight columns fit without horizontal scroll at 1280');const edit=region.getByRole('button',{name:'Sửa',exact:true}).first();assert((await edit.boundingBox()).x+(await edit.boundingBox()).width<1250);await shot(page,'04-schedule-400');assert.deepEqual(state.errors,[]);
 });
 await run('schedule ready view is compact while polling manual and error recovery still work',async()=>{
  const {page,state}=await openSchedule();await page.getByRole('button',{name:'Chạy tự động xếp lịch hàng loạt',exact:true}).click();await page.getByRole('dialog').getByRole('button',{name:'Bắt đầu xếp lịch',exact:true}).click();await expect(page.getByText('1/2 lớp đã xếp lịch',{exact:true})).toBeVisible();const row=page.getByRole('row').filter({has:page.getByRole('cell',{name:'L02',exact:false})});await row.getByRole('button',{name:'Sửa',exact:true}).click();const dialog=page.getByRole('dialog');await chooseSlot(dialog);await dialog.getByRole('button',{name:'Lưu lịch họp',exact:true}).click();await expect(page.getByText('2/2 lớp đã xếp lịch',{exact:true})).toBeVisible();await expect(page.getByText('Đủ điều kiện trình ký',{exact:true})).toHaveCount(0);
  state.failScheduleRead=1;await page.getByRole('button',{name:/^Ngoài tiết ưu tiên/}).click();await expect(page.getByText('Chưa thể hoàn tất xếp lịch',{exact:true})).toBeVisible();await scheduleRegion(page).getByRole('button',{name:'Thử lại',exact:true}).click();await expect(page.getByText('Chưa thể hoàn tất xếp lịch',{exact:true})).toHaveCount(0);await shot(page,'05-ready');assert.equal(state.scheduleWrites.length,2);assert.deepEqual(state.errors,[]);
 });
 await writeFile(path.join(out,'report.json'),JSON.stringify(report,null,2));
}catch(error){
 for(let i=0;i<contexts.length;i++)for(const page of contexts[i].pages()){await page.screenshot({path:path.join(out,'failure-'+i+'.png'),fullPage:true}).catch(()=>{});await writeFile(path.join(out,'failure-'+i+'.html'),await page.content());}
 console.log('Failure evidence saved; create review-complete.flag after review.');while(!existsSync(path.join(out,'review-complete.flag')))await new Promise(resolve=>setTimeout(resolve,500));throw error;
}finally{await browser.close();}
