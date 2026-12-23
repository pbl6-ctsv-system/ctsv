// Desktop Chrome on the built frontend. All APIs are intercepted synthetic fixtures.
import {chromium,expect} from '@playwright/test';
import {createFixture} from './fixtures/shcn-phase2-milestone2.mjs';
import {fileURLToPath} from 'node:url';
import {resolve} from 'node:path';
import assert from 'node:assert/strict';
const dist=fileURLToPath(new URL('../dist/',import.meta.url)),origin='https://127.0.0.1:5191';
const browser=await chromium.launch({channel:'chrome',headless:true});
try{
 for(const role of ['student','president','historyTeacher','head','oldOnly']){
  const fixture=createFixture(),session={revoked:false},unexpected=[],errors=[],requests=[];
  const alias=role==='historyTeacher'?'lecturer':role==='student'||role==='oldOnly'?'readonly':role;
  if(role==='historyTeacher')Object.assign(fixture.state.minutes,{id:'90',version:'MDAwMDAwMDE=',trangThai:'HOAN_TAT',tongSoSv:40,soSvCoMat:38,soSvVangMat:2});
  const context=await browser.newContext({viewport:{width:1440,height:900}}),page=await context.newPage();
  page.setDefaultTimeout(7000);page.on('pageerror',e=>errors.push(e.message));
  const rights=()=>session.revoked||role==='oldOnly'?{}:{
   xemLich:['student','president','historyTeacher'].includes(role),bienBanLop:['president','historyTeacher'].includes(role),
   baoCaoKhoa:role==='head',phanCongKhoa:role==='head',kyBaoCaoKhoa:role==='head',
   vaiTro:role==='historyTeacher'?'GVCN':role==='president'?'LOP_TRUONG':role==='student'?'SINH_VIEN':null,
  };
  await context.route('**/*',async route=>{
   const {pathname:p,origin:host,searchParams}=new URL(route.request().url());
   if(!p.startsWith('/api/'))return host===origin?route.fulfill({path:resolve(dist,p.startsWith('/assets/')||p.startsWith('/pdfjs/')?p.slice(1):'index.html')}):route.abort();
   requests.push(p);const ok=json=>route.fulfill({status:200,json});const denied=()=>route.fulfill({status:403,json:{code:'PERMISSION_DENIED'}});
   if(p==='/api/xac-thuc/toi')return ok({accountId:'synthetic-'+role,username:role,displayName:role,functions:role==='oldOnly'?[{code:'shcn.bienBanLop.read',active:true}]:[]});
   if(p==='/api/ctsv/nen-tang/toi/quyen-han'){
    const areas={},area=(scope,code,permissions,mode='ACTIVE')=>{areas[scope]={mode,roleAccess:[{roleCode:code,mode}],navPermissions:permissions};};
    if(!session.revoked){
     if(['student','president'].includes(role))area('CA_NHAN','sinh_vien',['shcn.lichHop.readOwn']);
     if(role==='president')area('LOP','lop_truong',['shcn.bienBanLop.manage']);
     if(role==='historyTeacher')area('LOP','gvcn',['shcn.lop.read'],'HISTORY_ONLY');
     if(role==='head')area('DON_VI','khoa',['shcn.phanCongKhoa.manage','shcn.baoCaoKhoa.signTruongKhoa']);
    }
    return ok({authzRevision:'fixture-participant-authz',identity:{userId:'7',studentId:['student','president'].includes(role)?'11':null,staffId:['student','president'].includes(role)?null:'13'},authFunctions:[],platformPermissions:[],managementPermissions:{},contextualAreas:Object.keys(areas).length?{SHCN:areas}:{},degradedModules:[]});
   }
   if(p==='/api/shcn/lich-cua-toi/quyen')return ok(rights());
   if(p.startsWith('/api/shcn/')){
    if(session.revoked)return denied();
    if(p==='/api/shcn/dot-sinh-hoat')return denied();
    if(p==='/api/shcn/khoa/pham-vi')return role==='head'?ok({khoa:[{id:'9',maKhoa:'CNTT',tenKhoa:'Công nghệ thông tin',duocDoc:true,duocLapNhap:true,duocGuiChuyenVien:true,coTheChon:true,lyDoKhongTheChon:null,soLopHoatDong:1}]}):denied();
    if(p==='/api/shcn/khoa/nam-hoc')return ok({items:['2026-2027']});
    if(p==='/api/shcn/khoa/phan-cong'){
     assert.equal(role,'head');assert.equal(searchParams.get('maKhoa'),'CNTT');
     return ok({items:[],size:25,page:0,totalElements:0,phienBanLonNhat:0,coBanNhap:false});
    }
    if(p==='/api/shcn/bao-cao-khoa/ngu-canh'&&role==='head')return ok({items:[]});
    if(p.startsWith('/api/shcn/bien-ban-lop')&&!rights().bienBanLop)return denied();
    if(role==='historyTeacher'&&p==='/api/shcn/bien-ban-lop')return ok({items:[{id:'90',lichHopId:'17',dotId:'7',version:'MDAwMDAwMDE=',trangThai:'HOAN_TAT',tenDot:'Synthetic history',maLop:'26T1',tenLop:'26T1',maKhoa:'CNTT',tenKhoa:'CNTT',maGiaoVien:'GVA',tenGiaoVien:'Thầy An',ngayHop:'2026-12-16',duocSua:false,loaiHienThiGvcn:'LICH_SU_DA_PHU_TRACH',cheDoBanGiao:false}],page:0,size:25,totalElements:1});
    if(role==='historyTeacher'&&p==='/api/shcn/bien-ban-lop/90/ho-so-ky')return ok({id:'90',version:'MDAwMDAwMDE=',trangThai:'HOAN_TAT',tepGoc:null,tepSauBuoc1:null,tepHoanTat:null,choPhepKyLopTruong:false,choPhepKyGvcn:false,choPhepDoiSoat:false,buocKy:[]});
   }
   return fixture.handle(route,alias,session,unexpected);
  });
  try{
   await page.goto(origin+'/');
   if(await page.locator('input[type=password]').count()){
    await page.locator('input:not([type=password])').first().fill('synthetic.'+role);
    await page.locator('input[type=password]').fill('fixture-password');await page.locator('button[type=submit]').click();
   }
   const nav=page.getByRole('navigation').first();await nav.waitFor();
   if(role==='oldOnly'){
    await page.goto(origin+'/shcn/bien-ban-lop');
    await expect(page.getByText(/không có quyền truy cập trang này/i).first()).toBeVisible();
    await expect(page.getByRole('table')).toHaveCount(0);
   }else{
    const group=nav.getByRole('button',{name:/Sinh hoạt chủ nhiệm/i}).first();await expect(group).toBeVisible();
    if(await group.getAttribute('aria-expanded')!=='true')await group.click();
    const expected=role==='head'?['/shcn/phan-cong-gvcn','/shcn/bao-cao-khoa']:role==='student'?['/shcn/lich-hop']:['/shcn/lich-hop','/shcn/bien-ban-lop'];
    for(const path of ['/shcn/phan-cong-gvcn','/shcn/bao-cao-khoa','/shcn/lich-hop','/shcn/bien-ban-lop'])await expect(nav.locator('a[href="'+path+'"]')).toHaveCount(expected.includes(path)?1:0);
    if(role==='head'){
     await nav.locator('a[href="/shcn/phan-cong-gvcn"]').click();
     await expect(page.getByRole('heading',{name:'Phân công GVCN',exact:true})).toBeVisible();
     await expect(page.getByRole('button',{name:'Tạo phân công GVCN',exact:true})).toBeEnabled();
     await nav.locator('a[href="/shcn/bao-cao-khoa"]').click();
     await expect(page.getByRole('button',{name:/khởi tạo báo cáo|tạo báo cáo/i})).toHaveCount(0);
    }else if(role==='student'){
     await nav.locator('a[href="/shcn/lich-hop"]').click();
     await expect(page.getByRole('heading',{name:'Lịch sinh hoạt của tôi',exact:true})).toBeVisible();
     await page.goto(origin+'/shcn/bien-ban-lop');await expect(page.getByText(/không có quyền truy cập trang này/i).first()).toBeVisible();
    }else{
     await nav.locator('a[href="/shcn/bien-ban-lop"]').click();
     await page.getByRole('button',{name:role==='president'?'Soạn biên bản':'Xem biên bản',exact:true}).click();
     await page.getByRole('tab',{name:'Nội dung biên bản',exact:true}).click();
     if(role==='president'){
      await page.getByLabel('Tổng số SV *',{exact:true}).fill('40');await page.getByLabel('Có mặt *',{exact:true}).fill('38');await page.getByLabel('Vắng mặt *',{exact:true}).fill('2');
      await page.getByLabel('Nội dung sinh hoạt *',{exact:true}).fill('Synthetic permission check');await page.getByRole('button',{name:'Lưu nháp',exact:true}).click();
      await expect.poll(()=>fixture.state.writes.includes('minutes-save')).toBe(true);
      await expect(page.getByText('Đã lưu nháp biên bản.',{exact:true})).toBeVisible();
     }else{
      await expect(page.getByRole('button',{name:'Lưu nháp',exact:true})).toHaveCount(0);
      await page.getByRole('tab',{name:'Xem PDF & Ký số',exact:true}).click();
      await expect(page.getByRole('button',{name:/xác nhận ký|chọn vùng ký/i})).toHaveCount(0);
      assert.deepEqual(fixture.state.writes,[]);
     }
    }
    session.revoked=true;
    await page.goto(origin+(role==='head'?'/shcn/phan-cong-gvcn':role==='student'?'/shcn/lich-hop':'/shcn/bien-ban-lop'));
    await expect(page.getByText(/không có quyền truy cập trang này/i).first()).toBeVisible();
    await expect(page.getByRole('table')).toHaveCount(0);
   }
   assert.deepEqual(unexpected,[]);assert.deepEqual(errors,[]);
   console.log(role+' empty IAM, own menu, direct URL and revoked access passed');
  }catch(error){console.log({role,requests:requests.slice(-12),unexpected,errors,body:(await page.locator('body').innerText()).slice(-2200)});throw error;}
  await context.close();
 }
}finally{await browser.close();}
