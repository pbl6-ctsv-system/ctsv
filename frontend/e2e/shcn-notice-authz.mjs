// Local build and intercepted synthetic APIs. No SQL, live storage or CA calls.
import {chromium,expect} from '@playwright/test';
import assert from 'node:assert/strict';
import {resolve} from 'node:path';
import {fileURLToPath} from 'node:url';
import {createHash} from 'node:crypto';
import {createFixture,syntheticPdf} from './fixtures/shcn-phase2-milestone2.mjs';
const dist=fileURLToPath(new URL('../dist/',import.meta.url));
const origin='https://127.0.0.1:5189',base='/api/shcn/dot-sinh-hoat',fixture=createFixture();
const bytes=syntheticPdf('AUTHZ NOTICE'),hash=createHash('sha256').update(bytes).digest('hex');
const browser=await chromium.launch({channel:'chrome',headless:true}),unexpected=[],errors=[];
try{
 for(const role of ['notice','reviewer','returner','oldOnly']){
  const context=await browser.newContext({viewport:{width:1440,height:1000}}),page=await context.newPage();
  const state={revoked:false,uploaded:role!=='notice',status:role==='notice'?'NHAP':'CHO_PHO_PHONG_DUYET_KY',signing:'prepared',uploads:0,submits:0,signs:0,returns:0};
  const manager=role==='notice',approver=['reviewer','returner'].includes(role);
  page.setDefaultTimeout(15000);page.on('pageerror',e=>errors.push(e.message));
  await context.route('**/*',async route=>{
   const request=route.request(),url=new URL(request.url()),path=url.pathname,method=request.method();
   const active=role!=='oldOnly'&&!state.revoked;
   const ok=json=>route.fulfill({status:200,json,headers:{'X-SHCN-Can-Prepare':'false'}});
   const deny=()=>route.fulfill({status:403,json:{code:'PERMISSION_REVOKED_OR_CHANGED',authzAction:'RELOAD_CAPABILITIES'}});
   const file={id:'90',name:'notice.pdf',size:bytes.length,sha256:hash,ready:true};
   const notice={id:'9',version:'AAAAAAAAAAE=',phienBan:1,phienBanVanBan:1,trangThai:state.status,tepPdfId:'90',soTrangThongBao:1,tongSoTrang:1,duLieuLichDaThayDoi:false,lyDoTraLai:state.returns?'Sửa nội dung thông báo':null};
   const round={id:'7',version:'AAAAAAAAAAE=',maHocKy:'2610',tenHocKy:'HK 1',namHoc:'2026',tenDot:'Synthetic notice 7',trangThai:state.status,tongSoLop:1,soLopDaXepLich:1,trangThaiXepLichTongHop:'DU_DIEU_KIEN_TRINH_KY',...(manager?{mauBienBanHopLe:true}:{}),tacVu:{xemLich:false,xepLich:false,thongBao:true,phatHanh:false}};
   if(path==='/api/xac-thuc/toi')return ok({accountId:'synthetic-'+role,username:role,displayName:role,functions:role==='oldOnly'?[{code:'shcn.thongBaoDot.prepare',active:true}]:[]});
   if(path==='/api/ctsv/nen-tang/toi/quyen-han')return ok({authzRevision:'fixture-notice-authz',identity:{userId:'7',studentId:null,staffId:'13'},authFunctions:[],platformPermissions:[],managementPermissions:active?{SHCN:[manager?'shcn.thongBaoDot.manage':'shcn.thongBaoDot.approveSign']}:{},contextualAreas:{},degradedModules:[]});
   if(path==='/api/shcn/lich-cua-toi/quyen')return ok({dotSinhHoat:active});
   if(path===base||path===base+'/7')return active?ok(path===base?{items:[round],page:0,size:25,totalElements:1}:round):deny();
   if(path.startsWith('/api/ctsv/tep/90'))return active?route.fulfill({status:200,contentType:'application/pdf',body:bytes}):deny();
   const item=base+'/7/thong-bao';
   if(path===item&&method==='GET')return active?ok({hienHanh:state.uploaded?notice:null,items:state.uploaded?[notice]:[],canPrepare:manager,canSubmit:manager,canApproveSign:approver}):deny();
   if(path===item&&method==='POST'){
    assert.ok(active&&manager);state.uploads++;state.uploaded=true;return ok(notice);
   }
   if(path===item+'/9/ho-so-ky')return active?ok({dotId:'7',id:'9',version:notice.version,trangThai:state.status,soTrangThongBao:1,choPhepKy:approver&&state.signing==='prepared',choPhepTraLai:approver&&state.signing==='prepared',choPhepDoiSoat:false,tepGoc:file,tepDaKy:state.signing==='completed'?file:null,yeuCauKy:state.status==='NHAP'?null:{id:'30',status:state.signing,mode:'TEST',step:null},lichSu:[]}):deny();
   if(path===item+'/9/trinh-pho-phong'){
    assert.ok(active&&manager);assert.equal(request.postDataJSON().daXemTruocPdf,true);state.submits++;state.status='CHO_PHO_PHONG_DUYET_KY';return ok(notice);
   }
   if(path===item+'/9/duyet-ky'){
    assert.ok(active&&approver);assert.equal(request.postDataJSON().soTrang,1);state.signs++;state.signing='completed';state.status='DA_DUYET_KY';return ok({});
   }
   if(path===item+'/9/tra-lai'){
    assert.ok(active&&approver);assert.equal(request.postDataJSON().lyDo,'Sửa nội dung thông báo');state.returns++;state.status='BI_TRA_LAI';state.signing='cancelled';return ok({});
   }
   if(path.startsWith('/api/'))return fixture.handle(route,'readonly',state,unexpected);
   if(url.origin!==origin)return route.abort();
   return route.fulfill({path:resolve(dist,path.startsWith('/assets/')||path.startsWith('/pdfjs/')?path.slice(1):'index.html')});
  });
  try{
   await page.goto(origin+'/');
   if(await page.locator('input[type=password]').count()){
    await page.locator('input:not([type=password])').first().fill('synthetic.'+role);
    await page.locator('input[type=password]').fill('fixture-password');await page.locator('button[type=submit]').first().click();
   }
   const nav=page.getByRole('navigation').first();await nav.waitFor();
   if(role!=='oldOnly'){
    const group=nav.getByRole('button',{name:/Sinh hoạt chủ nhiệm/i}).first();
    if(await group.getAttribute('aria-expanded')!=='true')await group.click();
    await nav.locator('a[href*="dot-sinh-hoat"]').click();await page.getByRole('button',{name:'Mở đợt',exact:true}).click();
    await expect(page.getByRole('heading',{name:'Synthetic notice 7'})).toBeVisible();
    await expect(page.getByRole('tab',{name:'Mẫu biên bản'})).toHaveCount(0);
    const panel=page.getByRole('region',{name:'Thông báo & Trình ký',exact:true});
    if(manager){
     const upload=page.getByLabel('Chọn PDF Thông báo',{exact:true});await expect(upload).toBeEnabled();
     await upload.setInputFiles({name:'notice.pdf',mimeType:'application/pdf',buffer:bytes});
     await page.getByRole('button',{name:'Tải PDF & ghép Phụ lục',exact:true}).click();
     const consent=page.getByRole('checkbox',{name:/Tôi đã xem trước bản PDF hợp nhất/});await expect(consent).toBeEnabled();await consent.check();
     await page.getByRole('button',{name:'Trình Phó phòng duyệt & ký',exact:true}).click();
     await page.getByRole('dialog').getByRole('button',{name:'Xác nhận trình ký',exact:true}).click();
     await expect(page.getByRole('dialog')).toHaveCount(0);assert.equal(state.uploads,1);assert.equal(state.submits,1);
     await expect(page.getByRole('button',{name:'Duyệt & ký số',exact:true})).toHaveCount(0);
    }else{
     await expect(page.getByLabel('Chọn PDF Thông báo',{exact:true})).toHaveCount(0);
     await expect(page.getByRole('button',{name:'Xuất Excel lịch họp',exact:true})).toHaveCount(0);
     if(role==='returner'){
      await page.getByRole('button',{name:'Trả lại kèm lý do',exact:true}).click();
      await page.getByRole('dialog').getByLabel('Lý do trả lại',{exact:true}).fill('Sửa nội dung thông báo');
      await page.getByRole('dialog').getByRole('button',{name:'Xác nhận trả lại',exact:true}).click();
      await expect(page.getByRole('dialog')).toHaveCount(0);assert.equal(state.returns,1);
     }else{
      await page.getByRole('button',{name:'Chọn vị trí ký',exact:true}).click();
      const overlay=page.getByRole('img',{name:'Vùng chọn vị trí ký',exact:true});await overlay.scrollIntoViewIfNeeded();
      const bounds=await overlay.boundingBox();assert.ok(bounds);
      await page.mouse.move(bounds.x+30,bounds.y+60);await page.mouse.down();await page.mouse.move(bounds.x+200,bounds.y+120,{steps:5});await page.mouse.up();
      await page.getByRole('button',{name:'Duyệt & ký số',exact:true}).click();
      await page.getByRole('dialog').getByRole('button',{name:'Xác nhận ký số',exact:true}).click();
      await expect(page.getByRole('dialog')).toHaveCount(0);assert.equal(state.signs,1);
     }
    }
    console.log(role,'notice workflow passed');state.revoked=true;
   }
   await page.goto(origin+'/shcn/dot-sinh-hoat?dotId=7');
   await expect(page.getByText(/không có quyền truy cập trang này/i).first()).toBeVisible();
   console.log(role,'direct URL denied after missing or revoked permissions');
  }catch(error){console.log((await page.locator('body').innerText()).slice(-1800),unexpected,errors);throw error;}
  await context.close();
 }
 assert.deepEqual(unexpected,[]);assert.deepEqual(errors,[]);
}finally{await browser.close();}
