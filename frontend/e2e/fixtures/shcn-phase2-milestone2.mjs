// Stateful API fixture for browser smoke only. No DB, external Auth, CA or storage integration.
import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
export function syntheticPdf(label){
 const content=`BT /F1 18 Tf 50 760 Td (SYNTHETIC SHCN - ${label}) Tj 0 -35 Td (Original recommendations preserved) Tj ET`;
 const objects=['<< /Type /Catalog /Pages 2 0 R >>','<< /Type /Pages /Count 1 /Kids [4 0 R] >>','<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>','<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 3 0 R >> >> /Contents 5 0 R >>',`<< /Length ${Buffer.byteLength(content)} >>\nstream\n${content}\nendstream`];
 let result='%PDF-1.4\n',offsets=[0];objects.forEach((obj,i)=>{offsets.push(Buffer.byteLength(result));result+=`${i+1} 0 obj\n${obj}\nendobj\n`;});const start=Buffer.byteLength(result);result+=`xref\n0 ${objects.length+1}\n0000000000 65535 f \n${offsets.slice(1).map(offset=>String(offset).padStart(10,'0')+' 00000 n \n').join('')}trailer\n<< /Size ${objects.length+1} /Root 1 0 R >>\nstartxref\n${start}\n%%EOF\n`;return Buffer.from(result);
}
const xml=value=>String(value).replace(/[<>&"']/g,c=>({'<':'&lt;','>':'&gt;','&':'&amp;','"':'&quot;',"'":'&apos;'}[c]));
function crc32(buffer){let crc=0xffffffff;for(const byte of buffer){crc^=byte;for(let n=0;n<8;n++)crc=(crc>>>1)^((crc&1)?0xedb88320:0);}return (crc^0xffffffff)>>>0;}
// Small valid OOXML workbook, using ZIP STORE and inline string cells; generated from fixture state.
export function workbook(rows){
 const sheet=lines=>'<?xml version="1.0" encoding="UTF-8"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>'+lines.map((line,i)=>`<row r="${i+1}">`+line.map((v,j)=>`<c r="${String.fromCharCode(65+j)}${i+1}" t="inlineStr"><is><t xml:space="preserve">${xml(v)}</t></is></c>`).join('')+'</row>').join('')+'</sheetData></worksheet>';
 const main=[['TT','Khoa đề xuất','CNL / Lớp','Loại đề xuất','Nội dung đề xuất, kiến nghị','Đơn vị liên quan giải đáp','Ghi chú gộp']],trace=[['ID tổng hợp','Khoa nguồn','Lớp nguồn','Nội dung gốc nguyên văn']];
 rows.forEach((r,i)=>{main.push([i+1,[...new Set(r.nguon.map(s=>s.tenKhoa))].join(', '),r.nguon.map(s=>s.maLop).join(', '),'SV/GVCN',r.noiDung,r.dsDonViLienQuan.map(u=>u.ten).join(', '),r.loaiBanGhi==='TONG_HOP'?'Gộp '+r.nguon.length:'']);if(r.loaiBanGhi==='TONG_HOP')r.nguon.forEach(s=>trace.push([r.id,s.tenKhoa,s.maLop,s.noiDung]));});
 const files={
  '[Content_Types].xml':'<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/worksheets/sheet2.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>',
  '_rels/.rels':'<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>',
  'xl/workbook.xml':'<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Tong hop kien nghi" sheetId="1" r:id="rId1"/><sheet name="Chi tiet kien nghi goc" sheetId="2" r:id="rId2"/></sheets></workbook>',
  'xl/_rels/workbook.xml.rels':'<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/></Relationships>',
  'xl/worksheets/sheet1.xml':sheet(main),'xl/worksheets/sheet2.xml':sheet(trace),
 };
 const local=[],central=[];let offset=0;
 for(const [file,body] of Object.entries(files)){const name=Buffer.from(file),data=Buffer.from(body),crc=crc32(data),h=Buffer.alloc(30),c=Buffer.alloc(46);h.writeUInt32LE(0x04034b50);h.writeUInt16LE(20,4);h.writeUInt32LE(crc,14);h.writeUInt32LE(data.length,18);h.writeUInt32LE(data.length,22);h.writeUInt16LE(name.length,26);local.push(h,name,data);c.writeUInt32LE(0x02014b50);c.writeUInt16LE(20,4);c.writeUInt16LE(20,6);c.writeUInt32LE(crc,16);c.writeUInt32LE(data.length,20);c.writeUInt32LE(data.length,24);c.writeUInt16LE(name.length,28);c.writeUInt32LE(offset,42);central.push(c,name);offset+=h.length+name.length+data.length;}
 const directory=Buffer.concat(central),end=Buffer.alloc(22);end.writeUInt32LE(0x06054b50);end.writeUInt16LE(Object.keys(files).length,8);end.writeUInt16LE(Object.keys(files).length,10);end.writeUInt32LE(directory.length,12);end.writeUInt32LE(offset,16);return Buffer.concat([...local,directory,end]);
}
export const units=[{ma:'115',ten:'P. Đào tạo và BĐCL',nhom:'PHONG_BAN'},{ma:'119',ten:'Trung tâm Học liệu',nhom:'PHONG_BAN'},{ma:'105',ten:'K. Điện',nhom:'KHOA'}];
const now='2026-12-16T02:00:00Z',version=n=>Buffer.from(String(n).padStart(8,'0')).toString('base64');
export function functions(role){return ({president:['shcn.bienBanLop.read','shcn.bienBanLop.prepare','shcn.bienBanLop.signLopTruong'],lecturer:['shcn.bienBanLop.read','shcn.bienBanLop.signGvcn'],secretary:['shcn.baoCaoKhoa.read','shcn.baoCaoKhoa.prepare','shcn.baoCaoKhoa.signThuKy'],head:['shcn.baoCaoKhoa.read','shcn.baoCaoKhoa.signTruongKhoa'],specialist:['shcn.dot.read','shcn.kienNghi.read','shcn.kienNghi.manage','shcn.kienNghi.export'],readonly:['shcn.dot.read','shcn.kienNghi.read'],manager:['shcn.dot.read','shcn.kienNghi.read','shcn.kienNghi.manage'],denied:[]}[role]??[]).map(code=>({code,active:true}));}
export function createFixture(){
 const pdfs=new Map(['11','12','13','21','22','23','24'].map(id=>[id,syntheticPdf('FILE '+id)]));
 const state={minutes:{id:null,version:null,trangThai:'CHUA_LAP',tongSoSv:null,soSvCoMat:null,soSvVangMat:null,noiDung:{NOI_DUNG:{ketQua:''}},kienNghiSinhVien:[],kienNghiGvcn:[]},report:null,recs:[],revision:0,minutesPdf:false,reportPdf:false,writes:[],exports:[],race:false,failList:false,slow:false};
 const file=id=>({id,tenTep:`shcn-${id}.pdf`,sha256:createHash('sha256').update(pdfs.get(id)).digest('hex'),ready:true});
 const rights=role=>({xemLich:['president','lecturer'].includes(role),bienBanLop:['president','lecturer'].includes(role),baoCaoKhoa:['secretary','head','specialist'].includes(role),kienNghi:['specialist','readonly','manager'].includes(role),vaiTro:role==='lecturer'?'GVCN':role==='president'?'LOP_TRUONG':null});
 const minutesDetail=role=>({...state.minutes,lichHopId:'17',dotId:'7',maKhoa:'CNTT',duocSua:role==='president'&&['CHUA_LAP','DANG_SOAN'].includes(state.minutes.trangThai),loaiHienThiGvcn:role==='lecturer'?'DANG_PHU_TRACH':null,cheDoBanGiao:false,
  thongTinChot:{tenDot:'SYNTHETIC · Sinh hoạt đầu kỳ',maLop:'26T1',tenLop:'26T1',khoaHoc:'2026',tenKhoa:'Công nghệ thông tin',tenNganh:'Công nghệ thông tin',tenGiaoVien:'Thầy An',tenLopTruong:'Sinh viên Bình',tenHocKy:'Học kỳ 1',namHoc:'2026-2027',ngayHop:'2026-12-16',tietDau:11,tietCuoi:12,hinhThuc:'ONLINE',phongHienThi:null,maPhong:null},
  mauBienBan:{id:'8',tenMau:'BM_CNL_01',muc:[{maMuc:'NOI_DUNG',tieuDe:'Kết quả sinh hoạt',loaiMuc:'TUY_CHINH',thuTuHienThi:1,cauHinhTruong:[{maTruong:'ketQua',nhan:'Nội dung sinh hoạt',kieuDuLieu:'VAN_BAN',batBuoc:true,nguonDien:'NHAP_TAY'}]}]}});
 function minutesDossier(role){const m=state.minutes;return {id:'90',version:m.version,trangThai:m.trangThai,sha256TapDuLieu:'synthetic',tepGoc:state.minutesPdf?file('11'):null,tepSauBuoc1:['CHO_GVCN_KY','HOAN_TAT'].includes(m.trangThai)?file('12'):null,tepHoanTat:m.trangThai==='HOAN_TAT'?file('13'):null,yeuCauKyId:state.minutesPdf?'30':null,trangThaiKy:m.trangThai==='HOAN_TAT'?'completed':'prepared',maLoi:null,choPhepKyLopTruong:role==='president'&&state.minutesPdf&&m.trangThai==='DANG_SOAN',choPhepKyGvcn:role==='lecturer'&&m.trangThai==='CHO_GVCN_KY',choPhepDoiSoat:false,buocKy:[]};}
 const source=row=>({kienNghiId:row.id,maKhoa:row.maKhoa,tenKhoa:row.maKhoa==='CNTT'?'Công nghệ thông tin':'Điện',maLop:row.maKhoa==='CNTT'?'26T1':'26D1',tenLop:row.maKhoa==='CNTT'?'26T1':'26D1',loaiNguoiDeXuat:row.proposer,noiDung:row.noiDung});
 const received=()=>state.recs.filter(r=>r.maKhoa==='105'||state.report?.trangThai==='HOAN_TAT_DA_GUI_CTSV'||r.loaiBanGhi==='TONG_HOP');
 const item=row=>({...row,dotId:'7',dsDonViLienQuan:row.dsMaDonVi.map(code=>({ma:code,ten:units.find(u=>u.ma===code).ten})),nguon:row.loaiBanGhi==='TONG_HOP'?state.recs.filter(c=>c.maKienNghiTongHop===row.id).map(source):[source(row)]});
 function reportDetail(role){return {...state.report,duocSua:role==='secretary'&&state.report.trangThai==='DANG_SOAN'};}
 function reportDossier(role){const r=state.report;return {id:'91',version:r.version,trangThai:r.trangThai,sha256TapDuLieu:'synthetic',tepGoc:state.reportPdf?file('21'):null,tepSauBuoc1:['CHO_TRUONG_KHOA_KY','HOAN_TAT_DA_GUI_CTSV'].includes(r.trangThai)?file('22'):null,tepHoanTat:r.trangThai==='HOAN_TAT_DA_GUI_CTSV'?file('23'):null,yeuCauKyId:state.reportPdf?'31':null,trangThaiKy:r.trangThai==='HOAN_TAT_DA_GUI_CTSV'?'completed':'prepared',maLoi:null,choPhepKyThuKy:role==='secretary'&&state.reportPdf&&r.trangThai==='DANG_SOAN',choPhepKyTruongKhoa:role==='head'&&r.trangThai==='CHO_TRUONG_KHOA_KY',choPhepDoiSoat:false,buocKy:[]};}
 const touch=row=>{row.version=version(++state.revision);};
 const addOriginal=(id,text,faculty='CNTT',proposer='SINH_VIEN')=>({id,noiDung:text,maKhoa:faculty,proposer,loaiBanGhi:'GOC',trangThaiPhanLoai:'CHUA_PHAN_LOAI',maKienNghiTongHop:null,dsMaDonVi:[]});
 state.recs.push(addOriginal('503','Bổ sung phòng tự học cho Khoa Điện','105'));
 async function handle(route,role,session,unexpected){
  const req=route.request(),url=new URL(req.url()),p=url.pathname,method=req.method(),kn='/api/shcn/dot-sinh-hoat/7/kien-nghi';
  const reply=(json,status=200)=>route.fulfill({status,json,headers:{'Cache-Control':'private, no-store'}});
  if(p==='/api/xac-thuc/lam-moi-token'||p==='/api/xac-thuc/dang-nhap')return reply({accessToken:'synthetic-'+role,expiresIn:900});
  if(p==='/api/xac-thuc/toi')return reply({accountId:'synthetic-'+role,username:'SYNTHETIC '+role,displayName:'SYNTHETIC '+role,functions:functions(role)});
  if(p==='/api/ctsv/nen-tang/toi/quyen-han')return reply({authzRevision:'synthetic-2',identity:{userId:'1',studentId:role==='president'?'2':null,staffId:role==='president'?null:'3'},authFunctions:functions(role).map(f=>f.code),platformPermissions:[],managementPermissions:{},contextualAreas:{},degradedModules:[]});
  if(p==='/api/ctsv/nen-tang/toi/quyen-giao-dien')return reply({student:role==='president',mghpSpecialist:false,ctsvRoleAdmin:false});
  if(p==='/api/shcn/lich-cua-toi/quyen')return reply(rights(role));
  if(p==='/api/shcn/lich-cua-toi')return reply({items:[],page:0,size:25,totalElements:0,thongBao:null});
  if(p==='/api/shcn/tra-cuu/don-vi-xu-ly')return rights(role).kienNghi&&!session.revoked?reply({items:units}):reply({code:'FORBIDDEN'},403);
  if(p==='/api/shcn/dot-sinh-hoat')return ['specialist','readonly','manager'].includes(role)?reply({items:[{id:'7',tenDot:'SYNTHETIC · Sinh hoạt đầu kỳ',trangThai:'DA_PHAT_HANH'}],page:0,size:100,totalElements:1}):reply({code:'FORBIDDEN'},403);
  if(p.startsWith('/api/ctsv/tep/')){const id=p.split('/')[4];assert.ok(pdfs.has(id));return route.fulfill({status:200,contentType:'application/pdf',body:pdfs.get(id)});}
  if(p==='/api/shcn/bien-ban-lop'){
   if(!rights(role).bienBanLop)return reply({code:'FORBIDDEN'},403);
   return reply({items:[{id:state.minutes.id,lichHopId:'17',dotId:'7',version:state.minutes.version,trangThai:state.minutes.trangThai,tenDot:'SYNTHETIC · Sinh hoạt đầu kỳ',maLop:'26T1',tenLop:'26T1',maKhoa:'CNTT',tenKhoa:'Công nghệ thông tin',maGiaoVien:'GVA',tenGiaoVien:'Thầy An',ngayHop:'2026-12-16',duocSua:role==='president',loaiHienThiGvcn:role==='lecturer'?'DANG_PHU_TRACH':null,cheDoBanGiao:false}],page:0,size:Number(url.searchParams.get('size')??25),totalElements:1});
  }
  if(p==='/api/shcn/bien-ban-lop/theo-lich/17'){
   if(method==='PUT'){assert.equal(role,'president');const body=req.postDataJSON();assert.equal(body.tongSoSv,body.soSvCoMat+body.soSvVangMat);Object.assign(state.minutes,body,{id:'90',trangThai:'DANG_SOAN'});touch(state.minutes);state.recs=state.recs.filter(r=>r.maKhoa!=='CNTT');for(const [kind,rows] of [['SINH_VIEN',state.minutes.kienNghiSinhVien],['GVCN',state.minutes.kienNghiGvcn]])rows.forEach((r,i)=>{r.id=kind==='SINH_VIEN'?'501':'502';state.recs.push(addOriginal(r.id,r.noiDung,'CNTT',kind));});state.writes.push('minutes-save');}
   return reply(minutesDetail(role));
  }
  if(p.startsWith('/api/shcn/bien-ban-lop/90/')){
   if(p.endsWith('/xem-truoc-pdf')){assert.equal(role,'president');state.minutesPdf=true;touch(state.minutes);state.writes.push('minutes-preview');}
   if(p.endsWith('/lop-truong-ky')||p.endsWith('/gvcn-ky')){assert.equal(req.headers()['x-csrf-protection'],'1');const first=p.endsWith('/lop-truong-ky');assert.equal(role,first?'president':'lecturer');assert.equal(req.postDataJSON().soTrang,1);state.minutes.trangThai=first?'CHO_GVCN_KY':'HOAN_TAT';touch(state.minutes);state.writes.push(first?'minutes-sign-1':'minutes-sign-2');}
   return reply(minutesDossier(role));
  }
  if(p==='/api/shcn/bao-cao-khoa/ngu-canh')return rights(role).baoCaoKhoa?reply({items:[{dotId:'7',tenDot:'SYNTHETIC · Sinh hoạt đầu kỳ',maKhoa:'CNTT',tenKhoa:'Công nghệ thông tin'}]}):reply({code:'FORBIDDEN'},403);
  const reportBase='/api/shcn/dot-sinh-hoat/7/bao-cao-khoa';
  if(p===reportBase+'/tien-do'){const done=state.minutes.trangThai==='HOAN_TAT';return reply({dotId:'7',maKhoa:'CNTT',tongSoLop:1,soLopHoanTat:done?1:0,tyLeHoanTat:done?'100.00':'0.00',nhanTienDo:(done?'1':'0')+'/1 lớp đã có biên bản',duDieuKienLapBaoCao:done,danhSachLop:[{lichHopId:'17',bienBanId:state.minutes.id,maLop:'26T1',tenLop:'26T1',trangThaiBienBan:state.minutes.trangThai}]});}
  if(p===reportBase){
   if(method==='POST'){assert.equal(role,'secretary');assert.equal(state.minutes.trangThai,'HOAN_TAT');assert.equal(state.report,null);state.report={id:'91',dotId:'7',maKhoa:'CNTT',tenKhoa:'Công nghệ thông tin',tenDot:'SYNTHETIC · Sinh hoạt đầu kỳ',maHocKy:'2610',tenHocKy:'Học kỳ 1',namHoc:'2026-2027',maThuKyKhoa:'CB1',maTruongKhoa:null,trangThai:'DANG_SOAN',mucITongHop:{lanSinhHoat:'1',canCuThongBao:'Thông báo synthetic',tongSoLop:1,danhSachLop:[{tt:1,bienBanId:'90',maLop:'26T1',tenLop:'26T1',tenGiaoVien:'Thầy An',thoiGianSinhHoat:{ngayHop:'2026-12-16',tietDau:11,tietCuoi:12},tongSoSv:40,soSvCoMat:38,soSvVangMat:2,ghiChu:'Trực tuyến / Ms Teams'}]},mucIiNoiDung:{tinhHinhThucHien:'',yKienSvVoiKhoa:'',yKienSvVoiTruong:'',kienNghiGvcn:'',kienNghiKhoaVoiTruong:'',ketLuanChung:''},maHoSoTaiLieu:null,ngayGuiCtsv:null};touch(state.report);state.writes.push('report-create');return reply(reportDetail(role),201);}
   return state.report?reply(reportDetail(role)):reply({code:'NOT_FOUND'},404);
  }
  if(p==='/api/shcn/bao-cao-khoa/91'&&method==='PUT'){assert.equal(role,'secretary');Object.assign(state.report,{mucIiNoiDung:req.postDataJSON().mucIiNoiDung});touch(state.report);state.writes.push('report-save');return reply(reportDetail(role));}
  if(p.startsWith('/api/shcn/bao-cao-khoa/91/')){
   if(p.endsWith('/kien-nghi-goc'))return reply({baoCaoKhoaId:'91',version:state.report.version,items:state.recs.filter(r=>r.maKhoa==='CNTT').map(r=>({kienNghiId:r.id,bienBanId:'90',maLop:'26T1',tenLop:'26T1',loaiNguoiDeXuat:r.proposer,noiDung:r.noiDung,duocChonGuiCtsv:true}))});
   if(p.endsWith('/xem-truoc-pdf')){assert.equal(role,'secretary');state.reportPdf=true;state.report.maHoSoTaiLieu='HS91';touch(state.report);state.writes.push('report-preview');}
   if(p.endsWith('/thu-ky-ky')||p.endsWith('/truong-khoa-ky')){const first=p.endsWith('/thu-ky-ky');assert.equal(role,first?'secretary':'head');state.report.trangThai=first?'CHO_TRUONG_KHOA_KY':'HOAN_TAT_DA_GUI_CTSV';if(!first){state.report.ngayGuiCtsv=now;state.report.maTruongKhoa='CB2';}touch(state.report);state.writes.push(first?'report-sign-1':'report-sign-2');}
   return reply(reportDossier(role));
  }
  if(p==='/api/shcn/dot-sinh-hoat/7/tiep-nhan-bao-cao-khoa'){const done=state.report?.trangThai==='HOAN_TAT_DA_GUI_CTSV';return reply({dotId:'7',tongSoKhoa:2,soKhoaDaGui:done?2:1,nhanTienDo:(done?'2':'1')+'/2 khoa đã gửi báo cáo',items:[{maKhoa:'CNTT',tenKhoa:'Công nghệ thông tin',trangThai:done?'HOAN_TAT_DA_GUI_CTSV':'CHUA_GUI',ngayGuiCtsv:done?now:null,soKienNghiGuiCtsv:done?2:0,tepPdfDaKyId:done?'23':null},{maKhoa:'105',tenKhoa:'Điện',trangThai:'HOAN_TAT_DA_GUI_CTSV',ngayGuiCtsv:now,soKienNghiGuiCtsv:1,tepPdfDaKyId:'24'}]});}
  if(p.startsWith(kn)){
   if(!rights(role).kienNghi||session.revoked)return reply({code:'FORBIDDEN'},403);
   const effective=()=>received().filter(r=>r.trangThaiPhanLoai!=='DA_GOP');
   if(p===kn&&method==='GET'){
    if(state.failList)return reply({code:'DEPENDENCY_UNAVAILABLE'},503);
    let rows=received().map(item);for(const key of ['trangThaiPhanLoai','loaiBanGhi'])if(url.searchParams.get(key))rows=rows.filter(r=>r[key]===url.searchParams.get(key));
    if(url.searchParams.get('maDonVi'))rows=rows.filter(r=>r.dsMaDonVi.includes(url.searchParams.get('maDonVi')));if(url.searchParams.get('maKhoa'))rows=rows.filter(r=>r.nguon.some(s=>s.maKhoa===url.searchParams.get('maKhoa')));if(url.searchParams.get('q'))rows=rows.filter(r=>r.noiDung.toLowerCase().includes(url.searchParams.get('q').toLowerCase()));
    if(state.slow){state.slow=false;await new Promise(resolve=>setTimeout(resolve,600));}const page=Number(url.searchParams.get('page')??0);return reply({items:rows.slice(page*25,(page+1)*25),page,size:25,totalElements:String(rows.length),totalPages:Math.ceil(rows.length/25)});
   }
   if(p.endsWith('/xuat-excel')){assert.ok(functions(role).some(f=>f.code==='shcn.kienNghi.export'));assert.deepEqual([...url.searchParams.keys()].filter(k=>k!=='maDonVi'),[]);const rows=effective().filter(r=>!url.searchParams.get('maDonVi')||r.dsMaDonVi.includes(url.searchParams.get('maDonVi'))).map(item),bytes=workbook(rows);state.exports.push({unit:url.searchParams.get('maDonVi'),rows:rows.map(r=>r.id),sha256:createHash('sha256').update(bytes).digest('hex')});return route.fulfill({status:200,contentType:'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',body:bytes});}
   assert.ok(['specialist','manager'].includes(role));assert.equal(req.headers()['x-csrf-protection'],'1');const body=req.postDataJSON();
   if(p.endsWith('/gan-don-vi')){for(const id of body.kienNghiIds){const row=state.recs.find(r=>r.id===id);row.dsMaDonVi=body.dsMaDonVi;row.trangThaiPhanLoai=body.dsMaDonVi.length?'DA_GAN_DON_VI':'CHUA_PHAN_LOAI';}state.writes.push('assign');return reply({items:body.kienNghiIds.map(id=>item(state.recs.find(r=>r.id===id)))});}
   if(p.endsWith('/gop')){
    if(state.race){state.race=false;state.writes.push('merge-conflict');return reply({code:'SHCN_KHONG_THE_GOP_KIEN_NGHI'},409);}
    const sources=body.kienNghiGocIds.map(id=>state.recs.find(r=>r.id===id));assert.ok(sources.length>=2&&sources.every(r=>r.loaiBanGhi==='GOC'&&r.trangThaiPhanLoai!=='DA_GOP'));const row={id:String(900+state.revision++),loaiBanGhi:'TONG_HOP',noiDung:body.noiDungTongHop,dsMaDonVi:body.dsMaDonVi,trangThaiPhanLoai:body.dsMaDonVi.length?'DA_GAN_DON_VI':'CHUA_PHAN_LOAI',maKienNghiTongHop:null};sources.forEach(r=>{r.maKienNghiTongHop=row.id;r.trangThaiPhanLoai='DA_GOP';r.dsMaDonVi=[];});state.recs.push(row);state.writes.push('merge');return reply(item(row),201);
   }
   const id=p.slice(kn.length+1).split('/')[0],row=state.recs.find(r=>r.id===id);assert.equal(row.loaiBanGhi,'TONG_HOP');
   if(p.endsWith('/tach-gop')){const children=state.recs.filter(r=>r.maKienNghiTongHop===id);children.forEach(r=>{r.maKienNghiTongHop=null;r.trangThaiPhanLoai='CHUA_PHAN_LOAI';r.dsMaDonVi=[];});state.recs=state.recs.filter(r=>r.id!==id);state.writes.push('unmerge');return reply({items:children.map(item)});}
   if(method==='PATCH'){row.noiDung=body.noiDungTongHop;state.writes.push('edit');return reply(item(row));}
  }
  unexpected.push(method+' '+p);return reply({code:'UNEXPECTED_FIXTURE_REQUEST'},501);
 }
 return {state,pdfs,handle};
}
