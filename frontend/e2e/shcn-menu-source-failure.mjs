// Built frontend and desktop Chrome. HTTP/Auth/SQL/SIS are synthetic intercepted fixtures only.
import {chromium,expect} from '@playwright/test';
import {createFixture} from './fixtures/shcn-phase2-milestone2.mjs';
import {fileURLToPath} from 'node:url';
import {resolve} from 'node:path';
import assert from 'node:assert/strict';
const dist=fileURLToPath(new URL('../dist/',import.meta.url)),origin='https://127.0.0.1:5192';
const browser=await chromium.launch({channel:'chrome',headless:true});
try{
 for(const role of ['manager','student','legacyOnly']){
  const fixture=createFixture(),session={sourceDown:true,revoked:false},unexpected=[],errors=[],requests=[];
  const context=await browser.newContext({viewport:{width:1440,height:900}}),page=await context.newPage();
  page.setDefaultTimeout(7000);page.on('pageerror',e=>errors.push(e.message));
  const hasManagement=()=>role==='manager'&&!session.revoked;
  const rights=()=>({xemLich:!session.sourceDown&&role!=='legacyOnly',bienBanLop:!session.sourceDown&&role==='manager',baoCaoKhoa:false,kienNghi:false,dotSinhHoat:hasManagement(),phanCongKhoa:false,phanCongTongHop:false,kyBaoCaoKhoa:false,vaiTro:session.sourceDown?null:role==='student'?'SINH_VIEN':role==='manager'?'GVCN':null,vaiTroDongSanSang:!session.sourceDown});
  await context.route('**/*',async route=>{
   const {pathname:p,origin:host}=new URL(route.request().url());
   if(!p.startsWith('/api/'))return host===origin?route.fulfill({path:resolve(dist,p.startsWith('/assets/')||p.startsWith('/pdfjs/')?p.slice(1):'index.html')}):route.abort();
   requests.push(p);const ok=json=>route.fulfill({status:200,json});const denied=()=>route.fulfill({status:403,json:{code:'PERMISSION_DENIED'}});
   if(p==='/api/xac-thuc/toi')return ok({accountId:'synthetic-'+role,username:role,displayName:role,functions:role==='legacyOnly'?[{code:'shcn.dot.prepare',active:true}]:[]});
   // A bootstrap is a discovery hint. Menu and direct API checks still use the latest permissions.
   if(p==='/api/ctsv/nen-tang/toi/quyen-han')return ok({authzRevision:'fixture-menu-source-1',identity:{userId:'7',studentId:role==='student'?'11':null,staffId:role==='student'?null:'13'},authFunctions:[],platformPermissions:[],managementPermissions:role==='manager'?{SHCN:['shcn.dot.manage']}:{},contextualAreas:{},degradedModules:session.sourceDown?['SHCN']:[]});
   if(p==='/api/shcn/lich-cua-toi/quyen')return ok(rights());
   if(p==='/api/shcn/dot-sinh-hoat')return hasManagement()?route.fulfill({status:200,headers:{'X-SHCN-Can-Prepare':'true'},json:{items:[{id:'7',tenDot:'Synthetic source outage',maHocKy:'2610',tenHocKy:'HK1',namHoc:'2026-2027',trangThai:'NHAP',version:'AAAAAAAAAAE=',tongSoLop:0,soLopDaXepLich:0,trangThaiXepLichTongHop:'CHUA_XEP_LICH',tacVu:{xemLich:false,xepLich:false,thongBao:false,phatHanh:false}}],page:0,size:25,totalElements:1}}):denied();
   if(p==='/api/shcn/tra-cuu/hoc-ky')return hasManagement()?ok({items:[],page:0,size:25,totalElements:0}):denied();
   if(p==='/api/shcn/phan-cong-tong-hop/tinh-hinh-khoa')return denied();
   if(p==='/api/shcn/lich-cua-toi')return session.sourceDown?route.fulfill({status:503,json:{code:'DEPENDENCY_UNAVAILABLE'}}):ok({items:[],page:0,size:25,totalElements:0,thongBao:null});
   return fixture.handle(route,'readonly',session,unexpected);
  });
  try{
   await page.goto(origin+'/');
   if(await page.locator('input[type=password]').count()){
    await page.locator('input:not([type=password])').first().fill('synthetic.'+role);await page.locator('input[type=password]').fill('fixture-password');await page.locator('button[type=submit]').click();
   }
   const nav=page.getByRole('navigation').first();await nav.waitFor();
   const warning=page.getByText(/Chưa xác minh được đầy đủ quyền Sinh hoạt chủ nhiệm/);
   await expect(warning).toBeVisible();
   if(role==='manager'){
    const group=nav.getByRole('button',{name:/Sinh hoạt chủ nhiệm/i}).first();await expect(group).toBeVisible();
    if(await group.getAttribute('aria-expanded')!=='true')await group.click();
    await nav.locator('a[href="/shcn/dot-sinh-hoat"]').click();
    await expect(page.getByRole('heading',{name:'Quản lý đợt SHCN',exact:true})).toBeVisible();
    await expect(page.getByRole('table',{name:'Danh sách đợt SHCN'})).toContainText('Synthetic source outage');
    await expect(nav.locator('a[href="/shcn/bien-ban-lop"]')).toHaveCount(0);
    await expect(nav.locator('a[href="/shcn/phan-cong-gvcn"]')).toHaveCount(0);
    assert.equal(requests.includes('/api/shcn/khoa/pham-vi'),false);
    session.sourceDown=false;await page.getByRole('button',{name:'Thử tải lại SHCN',exact:true}).click();
    await expect(warning).toHaveCount(0);await expect(nav.locator('a[href="/shcn/lich-hop"]')).toHaveCount(1);await expect(nav.locator('a[href="/shcn/bien-ban-lop"]')).toHaveCount(1);
    session.sourceDown=true;session.revoked=true;
    await page.goto(origin+'/shcn/dot-sinh-hoat');await expect(page.getByText('Bạn không có quyền truy cập trang này.',{exact:true})).toBeVisible();
    await expect(page.getByRole('table')).toHaveCount(0);await expect(page.getByRole('navigation').first().locator('a[href="/shcn/dot-sinh-hoat"]')).toHaveCount(0);
   }else if(role==='student'){
    await page.goto(origin+'/shcn/lich-hop');await expect(page.getByRole('heading',{name:'Chưa tải được nội dung',exact:true})).toBeVisible();
    await expect(page.getByText('Bạn không có quyền truy cập trang này.',{exact:true})).toHaveCount(0);
    session.sourceDown=false;await page.getByRole('button',{name:'Thử tải lại quyền',exact:true}).click();
    await expect(page.getByRole('heading',{name:'Lịch sinh hoạt của tôi',exact:true})).toBeVisible();
    await page.getByRole('button',{name:'Thử tải lại SHCN',exact:true}).click();await expect(warning).toHaveCount(0);
   }else{
    await expect(nav.locator('a[href^="/shcn/"]')).toHaveCount(0);
    await page.goto(origin+'/shcn/dot-sinh-hoat');await expect(page.getByText('Bạn không có quyền truy cập trang này.',{exact:true})).toBeVisible();await expect(page.getByRole('table')).toHaveCount(0);
   }
   assert.deepEqual(unexpected,[]);assert.deepEqual(errors,[]);console.log(role+' partial source menu, fresh authorization and retry passed');
  }catch(error){console.log({role,requests:requests.slice(-15),unexpected,errors,body:(await page.locator('body').innerText()).slice(-2400)});throw error;}
  await context.close();
 }
}finally{await browser.close();}
