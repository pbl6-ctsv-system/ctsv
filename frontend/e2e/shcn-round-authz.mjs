// Run after the frontend build. Chrome uses the local build and intercepted synthetic APIs only.
import {chromium,expect} from '@playwright/test';
import {createFixture} from './fixtures/shcn-phase2-milestone2.mjs';
import {fileURLToPath} from 'node:url';
import {resolve} from 'node:path';
const dist=fileURLToPath(new URL('../dist/',import.meta.url));
import assert from 'node:assert/strict';
const browser=await chromium.launch({channel:'chrome',headless:true});
const fixture=createFixture(),unexpected=[],errors=[],origin='https://127.0.0.1:5189';
try {
 for(const role of ['managerOnly','publisher','reviewer','scheduler','oldOnly']){
 const ctx=await browser.newContext({viewport:{width:1280,height:800}});
 const p=await ctx.newPage(),session={revoked:false,scheduleRuns:0,manualWrites:0},paths=[];
 p.setDefaultTimeout(6500);
 p.on('pageerror',e=>errors.push(e.message));
 await ctx.route('**/*',async route=>{
 const {pathname,origin:host}=new URL(route.request().url());
 if(pathname.startsWith('/api/')){
   paths.push(pathname);
   const canPrepare=role==='managerOnly',active=role!=='oldOnly'&&!session.revoked;
   const ok=(json)=>route.fulfill({status:200,json,headers:{'X-SHCN-Can-Prepare':String(canPrepare)}});
   if(pathname==='/api/ctsv/nen-tang/toi/quyen-han'){
    const codes={managerOnly:['shcn.dot.manage'],publisher:['shcn.dot.publish'],reviewer:['shcn.thongBaoDot.approveSign'],scheduler:['shcn.lichHop.manage'],oldOnly:[]}[role];
    return ok({authzRevision:'fixture-round-authz',identity:{userId:'7',studentId:null,staffId:'13'},authFunctions:[],platformPermissions:[],managementPermissions:active&&codes.length?{SHCN:codes}:{},contextualAreas:{},degradedModules:[]});
   }
   if(pathname==='/api/shcn/lich-cua-toi/quyen')return ok({dotSinhHoat:active});
   const base='/api/shcn/dot-sinh-hoat';
   const round={id:'7',maHocKy:'2610',tenHocKy:'HK 1',namHoc:'2026',version:'AAAAAAAAAAE=',tenDot:'Synthetic 7',tongSoLop:1,soLopDaXepLich:session.scheduleRuns?1:0,trangThaiXepLichTongHop:session.scheduleRuns?'DU_DIEU_KIEN_TRINH_KY':'CHUA_XEP_LICH',trangThai:role==='publisher'?'DA_DUYET_KY':role==='reviewer'?'CHO_PHO_PHONG_DUYET_KY':'NHAP',tacVu:{xemLich:['scheduler','reviewer'].includes(role),xepLich:role==='scheduler',thongBao:role==='reviewer',phatHanh:role==='publisher'},...(canPrepare?{doiTuongApDung:[],phienBanPhanCongApDung:1,tietUuTienDau:11,tietUuTienCuoi:12}:{})};
   if(pathname===base||pathname===base+'/7')return active?ok(pathname===base?{items:[round],size:25,totalElements:1,page:0}:round):route.fulfill({status:403,json:{code:'PERMISSION_DENIED'}});
   if(canPrepare&&pathname.endsWith('hoc-ky'))return ok({items:[],size:25,page:0,totalElements:0});
   if(pathname==='/api/xac-thuc/toi')return ok({accountId:'synthetic-'+role,username:role,displayName:role,functions:role==='oldOnly'?[{active:true,code:'shcn.dot.prepare'}]:[]});
   if(canPrepare&&pathname===base+'/7/mau-bien-ban')return ok({daCoMau:false,duocSua:true,dotVersion:round.version});
   if(canPrepare&&pathname.endsWith('nhom-lop'))return ok({khoaHoc:[],lopTreTienDo:[]});
   if(role==='reviewer'&&pathname.includes('/thong-bao'))return ok({items:[],hienHanh:null,canPrepare:false,canSubmit:false,canApproveSign:true});
   if(pathname===base+'/7/lich-hop'&&['scheduler','reviewer'].includes(role)){
    const done=session.scheduleRuns>0;
    const meeting={id:'42',version:'AAAAAAAAAAE=',maLop:'22T1',tenLop:'22T1',maKhoa:'CNTT',tenKhoa:'CNTT',maGiaoVien:'GV1',tenGiaoVien:'Synthetic Teacher',hinhThuc:'ONLINE',tuNgayDoiTuong:'2026-12-14',denNgayDoiTuong:'2026-12-19',ngayHop:done?(session.manualWrites?'2026-12-15':'2026-12-14'):null,tietDau:done?11:null,tietCuoi:done?12:null,maPhong:null,hienThiDiaDiem:done?'Trực tuyến / Ms Teams':null,trangThaiXepLich:done?'DA_XEP_LICH':'CHUA_XEP_LICH',ngoaiTietUuTien:false,ngoaiKhungNgayDoiTuong:false,loiXepLich:null};
    return active?ok({dotId:'7',trangThaiDot:round.trangThai,tietUuTienDau:11,tietUuTienCuoi:12,trangThaiXepLichTongHop:round.trangThaiXepLichTongHop,canSchedule:role==='scheduler',thongKe:{tongSoLop:1,soLopDaXepLich:done?1:0,soLopChuaXepLich:done?0:1,soLopLoiXepLich:0,soLopDangXepLich:0,soLopNgoaiTietUuTien:0,soLopOffline:0,soLopOnline:1},items:[meeting],page:0,size:50,totalElements:1}):route.fulfill({status:403,json:{code:'PERMISSION_REVOKED_OR_CHANGED'}});
   }
   if(pathname===base+'/7/xep-lich'&&role==='scheduler'){
    assert.equal(route.request().method(),'POST');
    session.scheduleRuns++;
    return ok({maYeuCauXepLich:'00000000-0000-0000-0000-000000000001',trangThaiXepLichTongHop:'DANG_XEP_LICH',soLopDuaVaoXep:1});
   }
   if(pathname===base+'/7/phong-trong'&&role==='scheduler')return ok({gvcnRanh:true,lyDoGvcnBan:null,phongTrong:[]});
   if(pathname===base+'/7/lich-hop/42'&&role==='scheduler'){
    assert.equal(route.request().method(),'PUT');
    assert.equal(route.request().postDataJSON().ngayHop,'2026-12-15');
    session.manualWrites++;
    return ok({});
   }
   if(pathname.includes('tinh-hinh-khoa')&&['scheduler','reviewer'].includes(role))return route.fulfill({status:403,json:{code:'PERMISSION_DENIED'}});

   return fixture.handle(route,'readonly',session,unexpected);
 }
 if(host!==origin)return route.abort();
 const asset=pathname.startsWith('/assets/')||pathname.startsWith('/pdfjs/');
 return route.fulfill({path:resolve(dist,asset?pathname.slice(1):'index.html')});
 });
 try {
 await p.goto(origin+'/');
 if(await p.locator('input[type="password"]').count()){
  await p.locator('input:not([type=password])').first().fill('synthetic.'+role);
  await p.locator('input[type=password]').first().fill('fixture-password');
  await p.locator('button[type=submit]').first().click();
 }
 await p.getByRole('navigation').first().waitFor();
 if(role!=='oldOnly'){
 const nav=p.getByRole('navigation').first();
 const group=nav.getByRole('button',{name:/Sinh hoạt chủ nhiệm/i}).first();
 if(await group.getAttribute('aria-expanded')!=='true')await group.click();
 await nav.locator('a[href*="dot-sinh-hoat"]').click();
 await p.getByRole('button',{name:'Mở đợt'}).first().click();
 await expect(p.getByRole('heading',{name:'Synthetic 7'})).toBeVisible();
 const tab=pattern=>p.getByRole('tab',{name:pattern});
 await expect(tab('Mẫu biên bản')).toHaveCount(role==='managerOnly'?1:0);
 await expect(tab('Thông báo & Trình ký')).toHaveCount(role==='reviewer'?1:0);
 await expect(tab('Xếp lịch & Xếp phòng')).toHaveCount(['scheduler','reviewer'].includes(role)?1:0);
 if(['scheduler','reviewer'].includes(role)){
  await tab('Xếp lịch & Xếp phòng').click();
  await expect(p.getByRole('table',{name:'Lịch họp SHCN theo lớp'})).toBeVisible();
  const start=p.getByRole('button',{name:'Chạy tự động xếp lịch hàng loạt',exact:true});
  if(role==='reviewer'){
   await expect(start).toHaveCount(0);
   await expect(p.getByRole('button',{name:'Sửa',exact:true})).toHaveCount(0);
  }else{
   await expect(start).toBeEnabled();
   await start.click();
   await p.getByRole('dialog').getByRole('button',{name:'Bắt đầu xếp lịch',exact:true}).click();
   await expect(p.getByRole('dialog')).toHaveCount(0);
   assert.equal(session.scheduleRuns,1);
   await p.getByRole('button',{name:'Sửa',exact:true}).click();
   await p.getByRole('dialog').getByLabel('Ngày họp *',{exact:true}).fill('2026-12-15');
   await p.getByRole('dialog').getByRole('button',{name:'Lưu lịch họp',exact:true}).click();
   await expect(p.getByRole('dialog')).toHaveCount(0);
   assert.equal(session.manualWrites,1);
  }
 }

 await expect(p.getByRole('button',{name:'Phát hành đợt'})).toHaveCount(role==='publisher'?1:0);
 if(role==='managerOnly'){
  await tab('Mẫu biên bản').click();
  await expect(p.getByRole('button',{name:'Chỉnh sửa mẫu biên bản'})).toBeVisible();
 }
 if(role!=='managerOnly')assert.equal(paths.some(p=>p.includes('/tra-cuu/')||p.includes('/mau-bien-ban')),false);
 console.log(role,'menu and task access passed');
 session.revoked=true;
 }
 await p.goto(origin+'/shcn/dot-sinh-hoat?dotId=7');
 await expect(p.getByText(/không có quyền truy cập trang này/i).first()).toBeVisible();
 assert.equal(await p.getByRole('table').count(),0);
 console.log(role+' denied via direct URL passed');
 }catch(e){console.log(paths.slice(-15), (await p.locator('body').innerText()).slice(0,580),unexpected,errors);throw e}
 await ctx.close();
 }
 assert.deepEqual(errors,[]);assert.deepEqual(unexpected,[]);
}finally{await browser.close()}
