// Desktop UI + HTTP STUB only; no DEV DB, real account, storage state or credentials.
import {chromium,expect} from '@playwright/test';
import assert from 'node:assert/strict';
import {semester as fixtureSemester,group as fixtureGroup} from '../tests/fixtures/hocbong-grouped.mjs';
const origin=process.env.CTSV_FRONTEND_ORIGIN??'http://127.0.0.1:5187';
const entry='/quan-ly/hoc-bong/dot-xet',api='/api/ctsv/hoc-bong/quan-ly';
const semester={...fixtureSemester,name:'Học kỳ chọn thủ công',startDate:null,endDate:null};
const browser=await chromium.launch({channel:'chrome',headless:true});
let passed=0;
async function check(name,fn,denied=false){
 const context=await browser.newContext({viewport:{width:1440,height:1000}}),page=await context.newPage();
 page.setDefaultTimeout(10000);
 const calls=[],errors=[],unknown=[];
 page.on('pageerror',e=>errors.push(e.message));
 await page.route(u=>u.pathname.startsWith('/api/'),async route=>{
  const r=route.request(),u=new URL(r.url()),p=u.pathname;calls.push({path:p,query:Object.fromEntries(u.searchParams)});
  const send=(json,status=200)=>route.fulfill({status,json,headers:{'X-Authz-Revision':'syn-manual-1'}});
  if(p.includes('/xac-thuc/')){
   if(p.endsWith('/toi'))return send({accountId:'81',username:'SYN manual',functions:['ctsv.access']});
   if(p.endsWith('/dang-xuat'))return route.fulfill({status:204});
   return send({accessToken:'SYN-MANUAL-UI',expiresIn:900,accountId:'81'});
  }
  if(p==='/api/ctsv/nen-tang/toi/quyen-han')return send({authzRevision:'syn-manual-1',identity:{userId:'81',studentId:null,staffId:'91'},authFunctions:['ctsv.access'],platformPermissions:[],managementPermissions:denied?{}:{HOC_BONG:['hocbong.kkht.round.read','hocbong.kkht.round.manage']},contextualAreas:{},degradedModules:[]});
  if(p.endsWith('/quyen-giao-dien'))return send({student:denied,mghpSpecialist:false,ctsvRoleAdmin:false});
  if(p.endsWith('/toi/nhom-chuc-nang'))return send({student:denied,specialist:!denied});
  if(p==='/api/shcn/lich-cua-toi/quyen')return send({xemLich:false,bienBanLop:false,baoCaoKhoa:false,kienNghi:false,vaiTro:null});
  if(denied)return send({errorCode:'FORBIDDEN'},403);
  if(p===api+'/hoc-ky/mac-dinh'){unknown.push('Unexpected default request');return send({semester:null,reason:'MANUAL_SELECTION_REQUIRED'});}
  if(p===api+'/hoc-ky')return send({items:[semester],page:0,size:20,totalElements:1});
  if(p===api+'/hoc-ky/'+semester.id)return send(semester);
  if(p===api+'/kkht/dot-xet')return send({items:[],page:0,size:20,totalElements:0,allowedActions:['round.create']});
  if(p===api+'/kkht/nhom-ctdt/nguon')return send({catalogRevision:'A'.repeat(43),cohorts:[{id:fixtureGroup.cohortId,code:fixtureGroup.cohortCode,year:'2097'}],faculties:[{id:fixtureGroup.facultyId,code:'F',name:fixtureGroup.facultyName}],majors:[],programmes:[]});
  if(p===api+'/kkht/pham-vi-nguon')return send({catalogRevision:'A'.repeat(43),items:[{group:{...fixtureGroup,nationalMajorId:null,nationalMajorCode:null,nationalMajorName:null},selectable:true,unavailableReason:null}],page:0,size:100,totalElements:1});
  if(p===api+'/kkht/phien-quy-tac')return send({items:[],page:0,size:100,totalElements:0});
  unknown.push(p);return send({errorCode:'SYNTHETIC_UNHANDLED_PATH'},500);
 });
 try{
  await fn({page,calls});assert.deepEqual(errors,[]);assert.deepEqual(unknown,[]);
  passed++;console.log('MANUAL SEMESTER STUB PASS '+name);
 }catch(e){console.error('MANUAL SEMESTER STUB FAIL '+name+' '+e.message);console.error(JSON.stringify({url:page.url(),body:(await page.locator('body').innerText()).slice(0,3500),calls}));throw e;}
 finally{await context.close();}
}
try{
 await check('NCTDT08 round selects whole configured group directly after cohort and faculty',async({page,calls})=>{
  await page.goto(origin+entry+'?hocKyId='+semester.id);await page.getByRole('button',{name:'Tạo đợt xét',exact:true}).click();
  await expect(page.getByRole('combobox',{name:'Ngành',exact:true})).toHaveCount(0);
  await page.getByRole('combobox',{name:'Khóa',exact:true}).selectOption(fixtureGroup.cohortId);await page.getByRole('combobox',{name:'Khoa',exact:true}).selectOption(fixtureGroup.facultyId);
  await page.getByRole('combobox',{name:'Nhóm CTĐT',exact:true}).selectOption(fixtureGroup.groupId);await page.getByRole('button',{name:'Thêm nhóm',exact:true}).click();
  await expect(page.getByText('Đã chọn 1 nhóm.',{exact:true})).toBeVisible();await expect(page.getByRole('button',{name:'Gỡ nhóm',exact:true})).toBeVisible();
  assert(calls.every(c=>!Object.hasOwn(c.query,'nationalMajorId')));
 });
 await check('fresh entry has no chosen semester or default/list request',async({page,calls})=>{
  await page.goto(origin+entry);
  await expect(page.getByRole('heading',{name:'Danh sách đợt xét',exact:true})).toBeVisible();
  await expect(page.getByRole('combobox',{name:'Tìm học kỳ',exact:true})).toHaveValue('');
  await expect(page.getByText('Chưa chọn học kỳ.',{exact:true})).toBeVisible();
  await expect(page.getByText('Chọn học kỳ để xem hoặc tạo đợt xét.',{exact:true})).toBeVisible();
  assert.equal(calls.filter(c=>c.path===api+'/kkht/dot-xet'||c.path.includes('/hoc-ky')).length,0);
 });
 await check('NULL-date semester can be chosen and remembered explicitly',async({page,calls})=>{
  await page.goto(origin+entry);
  await page.getByRole('combobox',{name:'Tìm học kỳ',exact:true}).click();
  await page.getByRole('option').filter({hasText:semester.name}).click();
  await expect(page.getByText('0 đợt xét',{exact:true})).toBeVisible();
  await expect(page.getByRole('button',{name:'Tạo đợt xét',exact:true})).toBeEnabled();
  await expect(page).toHaveURL(new RegExp('hocKyId='+semester.id));
  assert(calls.some(c=>c.path===api+'/kkht/dot-xet'&&c.query.semesterId===semester.id));
  await page.reload();await expect(page.getByText('0 đợt xét',{exact:true})).toBeVisible();
  await expect(page.getByRole('combobox',{name:'Tìm học kỳ',exact:true})).toHaveValue(semester.name);
  assert(!calls.some(c=>c.path.endsWith('/mac-dinh')));
 });
 await check('explicit semester deep link keeps its context without guessing',async({page,calls})=>{
  await page.goto(origin+entry+'?hocKyId='+semester.id);
  await expect(page.getByText('0 đợt xét',{exact:true})).toBeVisible();
  await expect(page.getByRole('combobox',{name:'Tìm học kỳ',exact:true})).toHaveValue(semester.name);
  assert(calls.some(c=>c.path===api+'/hoc-ky/'+semester.id));
  assert(!calls.some(c=>c.path.endsWith('/mac-dinh')));
 });
 await check('missing capability cannot read semester/round APIs',async({page,calls})=>{
  await page.goto(origin+entry);
  await expect(page.getByRole('heading',{name:'Không có quyền truy cập',exact:true})).toBeVisible();
  assert(!calls.some(c=>c.path.startsWith(api+'/hoc-ky')||c.path===api+'/kkht/dot-xet'));
 },true);
 console.log('MANUAL SEMESTER TOTAL '+passed+' passed; desktop; all API STUB; SQL NOT RUN.');
}finally{await browser.close();}
