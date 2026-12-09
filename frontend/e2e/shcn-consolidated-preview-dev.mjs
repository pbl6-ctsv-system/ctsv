// Read-only UI/API verification of the owner's synthetic DEV coverage preview. No business writes.
import {chromium,expect} from '@playwright/test';
import assert from 'node:assert/strict';
import {mkdir,writeFile} from 'node:fs/promises';
import path from 'node:path';
const password=process.env.SHCN_DEV_PASSWORD;delete process.env.SHCN_DEV_PASSWORD;
const origin=process.env.SHCN_DEV_ORIGIN,output=process.env.SHCN_UI_EVIDENCE;
const aggregateId=process.env.SHCN_CONSOLIDATED_ID||'1';
if(!/^[1-9][0-9]*$/.test(aggregateId))throw new Error('Numeric consolidated ID required');
if(!password||!origin||!output)throw new Error('Protected DEV launch configuration required');
await mkdir(output,{recursive:true});
const report={origin,database:'localhost\\DEV2022 / ctsv_dev',synthetic:true,businessWrites:false,checks:[],screenshots:[]};
const browser=await chromium.launch({channel:'chrome',headless:true});
const context=await browser.newContext({ignoreHTTPSErrors:false,viewport:{width:1440,height:1000}});
const page=await context.newPage();page.setDefaultTimeout(15000);
const safe=value=>String(value).replaceAll(password,'[REDACTED]').replace(/eyJ[A-Za-z0-9_.-]+/g,'[REDACTED_JWT]');
try{
 await page.goto(origin);
 await page.getByLabel('Tên đăng nhập',{exact:true}).fill('dev.chuyenvien');
 await page.getByLabel('Mật khẩu',{exact:true}).fill(password);
 const login=page.waitForResponse(response=>new URL(response.url()).pathname==='/api/xac-thuc/dang-nhap'&&response.request().method()==='POST');
 await page.getByRole('button',{name:'Đăng nhập',exact:true}).click();
 const reply=await login;assert.equal(reply.status(),200,'Real DEV login');
 const token=(await reply.json()).accessToken;
 await expect(page.getByRole('button',{name:'Đăng xuất',exact:true})).toBeVisible();
 const data=await page.evaluate(async ({token,aggregateId})=>{
  const call=async route=>{const response=await fetch(route,{headers:{Authorization:'Bearer '+token}});if(!response.ok)throw new Error('DEV inspection HTTP '+response.status);return response.json();};
  const [detail,coverage]=await Promise.all([call('/api/shcn/phan-cong-tong-hop/'+aggregateId),call('/api/shcn/phan-cong-tong-hop/tinh-hinh-khoa?namHoc=2026-2027')]);
  return {semester:detail.maHocKy,year:detail.namHoc,state:detail.trangThai,faculties:coverage.tongSoKhoaCoLop,submitted:coverage.soKhoaDaGui,classes:coverage.tongSoLopToanTruong,covered:coverage.soLopDaPhanCong,canSubmit:detail.canSubmit,ready:detail.duDieuKienTrinh,facultyCoverage:coverage.cacKhoa.map(row=>({maKhoa:row.maKhoa,tenKhoa:row.tenKhoa,classes:row.soLopHoatDong,covered:row.soLopDaPhanCong,missing:row.cacLopThieu}))};
 },{token,aggregateId});
 report.data=data;
 // Owner removed the five orphan DEV-CV03 classes on 2026-12-03.
 assert.equal(data.semester,'2610');assert.equal(data.year,'2026-2027');assert.equal(data.faculties,2);assert.equal(data.submitted,2);assert.equal(data.classes,3);assert.equal(data.covered,3);assert.equal(data.canSubmit,true);assert.equal(data.ready,true);assert.equal(data.state,'NHAP');
 report.data=data;report.checks.push('Real backend confirms 2/2 faculties and 3/3 classes after owner-requested orphan deletion; draft is eligible to prepare submission');
 await page.getByRole('button',{name:'Sinh hoạt chủ nhiệm',exact:true}).click();
 await page.getByRole('link',{name:'Tổng hợp phân công GVCN',exact:true}).click();
 await expect(page.getByRole('heading',{name:'Tổng hợp phân công GVCN',exact:true})).toBeVisible();
 await page.getByLabel('Năm học',{exact:true}).selectOption('2026-2027');
 await expect(page.getByRole('table',{name:'Tiến độ gửi phân công GVCN của các Khoa'})).toBeVisible();
 await expect(page.getByText('2/2 khoa đã gửi · 3/3 lớp đã phân công',{exact:false})).toBeVisible();
 await expect(page.getByRole('table',{name:'Tiến độ gửi phân công GVCN của các Khoa'}).locator('tbody tr')).toHaveCount(2);
 await page.screenshot({path:path.join(output,'all-faculties-overview.png'),fullPage:true});report.screenshots.push('all-faculties-overview.png');
 report.checks.push('Verified specialist navigation and real overview show both submitted faculties');
 await page.getByRole('button',{name:'Mở',exact:true}).click();
 await expect(page.getByRole('heading',{name:'Phiên bản 1',exact:true})).toBeVisible();
 await expect(page.getByLabel('Học kỳ (tùy chọn)',{exact:true})).toHaveValue('2610');
 assert.equal(await page.getByText('Học kỳ ngữ cảnh',{exact:false}).count(),0);
 await expect(page.getByRole('button',{name:'Trình Phó phòng xác nhận',exact:true})).toBeVisible();
 await expect(page.getByText('Chưa đủ điều kiện trình Phó phòng',{exact:true})).toHaveCount(0);
 await expect(page.getByText('2/2 khoa · 3/3 lớp có Khoa quản lý',{exact:true})).toBeVisible();
 assert.equal(await page.getByText('DEV-CV03-',{exact:false}).count(),0);
 await page.screenshot({path:path.join(output,'all-faculties-detail.png'),fullPage:true});report.screenshots.push('all-faculties-detail.png');
 report.checks.push('Detail shows the renamed semester control, full coverage and submission action; missing-data warning is absent. No submission performed');
 await page.getByRole('tab',{name:'Toàn bộ lớp–GVCN',exact:true}).click();
 const classes=page.getByRole('table',{name:'Lớp–GVCN của bản tổng hợp'});
 await expect(classes.locator('tbody tr')).toHaveCount(3);
 await page.screenshot({path:path.join(output,'all-faculties-classes.png'),fullPage:true});report.screenshots.push('all-faculties-classes.png');
 await page.getByRole('button',{name:'Các phiên bản tổng hợp',exact:true}).click();
 await page.setViewportSize({width:390,height:844});
 await expect(page.getByRole('table',{name:'Tiến độ gửi phân công GVCN của các Khoa'})).toBeVisible();
 assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth),true,'No page-wide mobile overflow');
 await page.screenshot({path:path.join(output,'all-faculties-mobile.png'),fullPage:true});report.screenshots.push('all-faculties-mobile.png');
 report.checks.push('All three real-source assignments are readable; mobile layout has no page-wide overflow');
 report.status='PASS';
}catch(error){report.status='FAIL';report.error=safe(error.message);process.exitCode=1;await page.screenshot({path:path.join(output,'preview-failure.png'),fullPage:true}).catch(()=>{});}
finally{await writeFile(path.join(output,'report.json'),JSON.stringify(report,null,2));await context.close();await browser.close();console.log(JSON.stringify(report));}
