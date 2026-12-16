// Desktop regression for upload controls. Every /api request is intercepted; no DEV business writes.
import {chromium,expect} from '@playwright/test';
import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
import {readFile,mkdir,writeFile} from 'node:fs/promises';
import {existsSync} from 'node:fs';
const origin='https://127.0.0.1:5173',out=new URL('../../target/shcn-cvpp09-fix-20261212/synthetic/',import.meta.url);
await mkdir(out,{recursive:true});
const bytes=await readFile(new URL('../../target/shcn-cvpp09/file-21.pdf',import.meta.url)),hash=createHash('sha256').update(bytes).digest('hex');
const browser=await chromium.launch({channel:'chrome',headless:true}),context=await browser.newContext({viewport:{width:1280,height:1000},locale:'vi-VN'}),page=await context.newPage();page.setDefaultTimeout(15000);
const base='/api/shcn/dot-sinh-hoat',root={id:'900',version:'AAAAAAAAAAE=',tenDot:'SYNTHETIC — Kiểm tra tải và ghép Phụ lục',maHocKy:'2610',tenHocKy:'Học kỳ 1',namHoc:'2026-2027',trangThai:'NHAP',phienBanPhanCongApDung:2,tietUuTienDau:11,tietUuTienCuoi:12,doiTuongApDung:[],tongSoLop:3,soLopDaXepLich:3,soLopLoiXepLich:0,trangThaiXepLichTongHop:'DA_XEP_LICH',mauBienBanHopLe:true};
const file={id:'901',name:'synthetic-merged.pdf',size:bytes.length,sha256:hash,ready:true};
let notice=null,uploadCount=0,oversize=false;
const report={mode:'CHROME_WITH_ALL_API_INTERCEPTED',database:'NONE',ca:'NONE',viewport:'1280x1000',checks:[],uploads:0,result:'RUNNING'};
async function save(){report.uploads=uploadCount;await writeFile(new URL('report.json',out),JSON.stringify(report,null,2));}
await context.route(url=>url.pathname.startsWith('/api/'),async route=>{
 const request=route.request(),path=new URL(request.url()).pathname;
 const reply=(json,status=200)=>route.fulfill({status,json,headers:{'X-SHCN-Can-Prepare':'true','Cache-Control':'private, no-store'}});
 if(path==='/api/xac-thuc/lam-moi-token'||path==='/api/xac-thuc/dang-nhap')return reply({accessToken:'synthetic-notice-test',expiresIn:900});
 if(path==='/api/xac-thuc/toi')return reply({accountId:'synthetic-notice',username:'SYNTHETIC specialist',functions:['shcn.dot.read','shcn.dot.prepare','shcn.reference.read','shcn.thongBaoDot.read','shcn.thongBaoDot.prepare','shcn.thongBaoDot.submit'].map(code=>({code,active:true}))});
 if(path==='/api/ctsv/nen-tang/toi/quyen-giao-dien')return reply({student:false,mghpSpecialist:false,ctsvRoleAdmin:false});
 if(path===base)return reply({items:[root],page:0,size:25,totalElements:1});
 if(path===base+'/900')return reply(root);
 if(path==='/api/shcn/tra-cuu/nhom-lop')return reply({khoaHoc:[],lopTreTienDo:[]});
 if(path===base+'/900/mau-bien-ban')return reply({dotId:'900',dotVersion:root.version,daCoMau:true,duocSua:true,tenMau:'Mẫu synthetic',trangThai:'NHAP',muc:[],danhMuc:{mucHeThong:[],kieuDuLieu:[],nguonHeThong:[]}});
 if(path===base+'/900/thong-bao'&&request.method()==='POST'){
  uploadCount++;assert.match(request.headers()['content-type'],/^multipart\/form-data;/);assert.match(request.postDataBuffer().toString('latin1'),/name="file"; filename="notice.pdf"/);
  if(oversize)return reply({code:'SHCN_PDF_VUOT_DUNG_LUONG'},413);
  root.version='AAAAAAAAAAI=';notice={id:'900',version:'AAAAAAAAAAI=',phienBan:1,phienBanVanBan:1,trangThai:'NHAP',tepPdfId:'901',soTrangThongBao:2,tongSoTrang:3,duLieuLichDaThayDoi:false,lyDoTraLai:null};return reply(notice,201);
 }
 if(path===base+'/900/thong-bao')return reply({hienHanh:notice,items:notice?[notice]:[],canPrepare:true,canSubmit:true,canApproveSign:false});
 if(path===base+'/900/thong-bao/900/ho-so-ky')return reply({dotId:'900',id:'900',version:notice.version,trangThai:'NHAP',soTrangThongBao:2,choPhepKy:false,choPhepTraLai:false,choPhepDoiSoat:false,tepGoc:file,tepDaKy:null,yeuCauKy:null,lichSu:[]});
 if(path==='/api/ctsv/tep/901/noi-dung')return route.fulfill({status:200,contentType:'application/pdf',body:bytes});
 return reply({code:'FORBIDDEN'},403);
});
try{
 await page.goto(origin+'/shcn/dot-sinh-hoat?dotId=900');await expect(page.getByRole('heading',{name:root.tenDot,exact:true})).toBeVisible();await page.getByRole('tab',{name:'Thông báo & Trình ký',exact:true}).click();
 const input=page.getByLabel('Chọn PDF Thông báo',{exact:true}),upload=page.getByRole('button',{name:'Tải PDF & ghép Phụ lục',exact:true});
 await expect(input).toBeVisible();await expect(upload).toBeDisabled();await input.setInputFiles({name:'invalid.txt',mimeType:'text/plain',buffer:Buffer.from('invalid')});await expect(page.getByText('Hãy chọn tệp PDF hợp lệ.',{exact:true})).toBeVisible();assert.equal(uploadCount,0);report.checks.push('Invalid file is rejected before any upload');
 await input.setInputFiles({name:'notice.pdf',mimeType:'application/pdf',buffer:bytes});await expect(upload).toBeEnabled();assert.equal(uploadCount,0);await page.screenshot({path:new URL('01-select-pdf.png',out).pathname.replace(/^\/([A-Za-z]:)/,'$1'),fullPage:true});
 await upload.click();await expect(page.locator('canvas[data-rendered-file="901"]')).toBeVisible();assert.equal(uploadCount,1);await expect(page.getByText('Phần Thông báo: 2 trang · Tổng: 3 trang · Phiên bản 1',{exact:true})).toBeVisible();const preview=page.getByRole('checkbox',{name:'Tôi đã xem trước bản PDF hợp nhất (Thông báo + Phụ lục lịch)',exact:true});await expect(preview).toBeEnabled();await preview.check();await expect(page.getByRole('button',{name:'Trình Phó phòng duyệt & ký',exact:true})).toBeEnabled();report.checks.push('Explicit upload sends one multipart file and displays the merged preview with consent');
 await page.screenshot({path:new URL('02-merged-preview.png',out).pathname.replace(/^\/([A-Za-z]:)/,'$1'),fullPage:true});
 oversize=true;await input.setInputFiles({name:'notice.pdf',mimeType:'application/pdf',buffer:bytes});await upload.click();await expect(page.getByText('PDF vượt giới hạn 10 MB (10.000.000 byte). Bản cũ vẫn được giữ.',{exact:true})).toBeVisible();await expect(page.locator('canvas[data-rendered-file="901"]')).toBeVisible();assert.equal(uploadCount,2);report.checks.push('Server 413 keeps the previous preview and shows a clear size error');
 assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>innerWidth+1),false);report.result='PASS';await save();console.log(JSON.stringify({result:report.result,checks:report.checks.length,apiInterception:true}));
}catch(error){report.result='FAIL';report.error=error.message;await page.screenshot({path:new URL('failure.png',out).pathname.replace(/^\/([A-Za-z]:)/,'$1'),fullPage:true});await save();console.log('FAIL '+report.error);while(!existsSync(new URL('finish.flag',out)))await new Promise(resolve=>setTimeout(resolve,500));process.exitCode=1;}
finally{await context.close();await browser.close();}
