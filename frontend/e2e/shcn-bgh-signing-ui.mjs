// Real React/PDF.js/browser, fully intercepted synthetic HTTP. No SQL, real CA, seed or credentials.
import {chromium,expect} from '@playwright/test';
import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
import {mkdir,writeFile} from 'node:fs/promises';
import path from 'node:path';

const origin=process.env.SHCN_BGH_UI_ORIGIN??'http://127.0.0.1:5187';
const output=process.env.SHCN_BGH_UI_EVIDENCE??path.resolve('../target/shcn-bgh02-browser');
await mkdir(output,{recursive:true});
const browser=await chromium.launch({channel:'chrome',headless:true});
const report={origin,http:'INTERCEPTED_SYNTHETIC',browser:'REAL_CHROME',pdf:'SYNTHETIC_2_PAGE',database:'NONE',ca:'NONE',businessWritesReal:false,cases:[],screenshots:[]};
const contexts=[];
const hash=bytes=>createHash('sha256').update(bytes).digest('hex');
const now='2026-12-03T02:00:00Z',year='2026-2027',base='/api/shcn/phan-cong-tong-hop';
function token(n){const bytes=Buffer.alloc(8);bytes.writeBigUInt64BE(BigInt(n));return bytes.toString('base64');}
function pdf(label,signed=false){
 const stream=n=>`BT /F1 18 Tf 45 735 Td (${label} - PAGE ${n}) Tj ET\nBT /F1 12 Tf 45 690 Td (SYNTHETIC SHCN GVCN - 2026-2027) Tj ET\n45 650 510 1 re f\nBT /F1 12 Tf 45 625 Td (Faculty A - Class A - Synthetic teacher) Tj ET\nBT /F1 12 Tf 45 595 Td (Faculty B - Class B - Synthetic teacher) Tj ET\n${n===2?'BT /F1 13 Tf 350 200 Td (PHO HIEU TRUONG) Tj ET\n':''}${signed&&n===2?'0 0.3 0.7 RG 340 75 220 85 re S\n0 0.3 0.7 rg BT /F1 10 Tf 350 130 Td (SYNTHETIC SIGNATURE) Tj 0 -20 Td (UI FIXTURE - NOT A CA RECEIPT) Tj ET\n':''}`;
 const objects=['<< /Type /Catalog /Pages 2 0 R >>','<< /Type /Pages /Kids [3 0 R 5 0 R] /Count 2 >>'];
 for(let n=1;n<=2;n++){const content=stream(n);objects.push(`<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /Font << /F1 7 0 R >> >> /Contents ${n===1?4:6} 0 R >>`,`<< /Length ${Buffer.byteLength(content)} >>\nstream\n${content}endstream`);}
 objects.push('<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>');
 let data='%PDF-1.4\n';const offsets=[0];objects.forEach((object,i)=>{offsets.push(Buffer.byteLength(data));data+=`${i+1} 0 obj\n${object}\nendobj\n`;});
 const xref=Buffer.byteLength(data);data+=`xref\n0 ${objects.length+1}\n0000000000 65535 f \n`+offsets.slice(1).map(n=>String(n).padStart(10,'0')+' 00000 n \n').join('')+`trailer\n<< /Size ${objects.length+1} /Root 1 0 R >>\nstartxref\n${xref}\n%%EOF\n`;return Buffer.from(data);
}
const originals=pdf('ORIGINAL APPROVED PDF'),signed=pdf('SIGNED PDF',true),replacement=pdf('LATEST ORIGINAL PDF');
const bytesById={'201':originals,'202':signed,'203':replacement};
const file=id=>({id,tenTep:id==='202'?'phan-cong-da-ky.pdf':'phan-cong-goc.pdf',kichThuoc:bytesById[id].length,sha256:hash(bytesById[id]),ready:true});
const caps=role=>({canRead:role!=='unrelated',canPrepare:role==='specialist',canSubmit:role==='specialist',canConfirm:role==='deputy',canSign:role==='bgh'});
const faculties=[{maKhoa:'A',tenKhoa:'Khoa Công nghệ thông tin',soLopHoatDong:1,soLopDaPhanCong:1},{maKhoa:'B',tenKhoa:'Khoa Điện',soLopHoatDong:1,soLopDaPhanCong:1}].map((r,i)=>({...r,daGui:true,coBanCapNhatMoi:i===0,maDanhSachKhoaHienHanh:String(i+10),phienBanHienHanh:1,ngayGuiChuyenVien:now,cacLopThieu:[]}));
async function open(options={}){
 const role=options.role??'bgh',context=await browser.newContext({viewport:options.mobile?{width:390,height:844}:{width:1280,height:1000}});contexts.push(context);
 const page=await context.newPage();page.setDefaultTimeout(15000);
 const errors=[];page.on('pageerror',e=>errors.push(e.message));
 const state={role,phase:options.phase??'prepared',version:1,root:options.root??'CHO_BGH_KY',preview:options.root!=='NHAP',original:'201',polls:0,autoComplete:false,gets:0,signs:[],reconciles:[],files:[],failPoll:!!options.failPoll,postFailure:options.postFailure??null,allowSign:true,geometry:null};
 const capabilities=()=>({...caps(role),canSign:role==='bgh'&&state.allowSign});
 const detail=()=>({id:'7',version:token(state.version),namHoc:year,maHocKy:'2610',phienBan:2,trangThai:state.root,ngayCoHieuLuc:state.root==='CO_HIEU_LUC'?now:null,lyDoTraLai:state.root==='BI_TRA_LAI'?'Rà soát phân công synthetic':null,ngayTao:now,ngayCapNhat:now,maDanhSachTruoc:null,maNguoiTongHop:'synthetic-specialist',maNguoiXacNhan:'synthetic-deputy',ngayXacNhan:now,maHoSoTaiLieu:'synthetic-document',ghiChu:null,soKhoaDaGom:2,tongSoKhoaCoLop:2,soLopDaPhanCong:2,tongSoLopToanTruong:2,duDieuKienTrinh:true,cacKhoaThieu:[],cacLopThieu:[],nguonKhoa:faculties.map((r,i)=>({maDanhSachKhoa:String(i+10),maKhoa:r.maKhoa,tenKhoa:r.tenKhoa,phienBan:1,trangThai:'DA_GUI_CHUYEN_VIEN',ngayGuiChuyenVien:now,coBanMoiHon:false})),tepGoc:state.preview?file(state.original):null,tepDaKy:null,canEdit:role==='specialist'&&state.root==='NHAP',canDelete:role==='specialist'&&state.root==='NHAP',canSubmit:role==='specialist'&&state.root==='NHAP',canConfirm:role==='deputy'&&state.root==='CHO_PHO_PHONG_XAC_NHAN',canReturn:role==='deputy'&&state.root==='CHO_PHO_PHONG_XAC_NHAN',canSign:capabilities().canSign&&state.root==='CHO_BGH_KY'});
 const dossier=()=>({id:'7',version:token(state.version),namHoc:year,trangThai:state.root,tepGoc:file(state.original),tepDaKy:state.phase==='completed'?file('202'):null,
  yeuCauKy:{id:'30',status:state.phase,mode:'TEST',errorCode:state.phase==='failed'?'STORAGE_UNAVAILABLE':state.phase==='unknown'?'SIGNING_RESULT_UNKNOWN':null,canSign:capabilities().canSign&&state.phase==='prepared',canReconcile:capabilities().canSign&&state.phase==='failed',step:{status:state.phase==='prepared'?'waiting':state.phase,signerName:state.phase==='completed'?'Lãnh đạo synthetic':null,signerEmail:state.phase==='prepared'?null:'synthetic@example.test',signedAt:state.phase==='completed'?now:null,certificateSerial:state.phase==='completed'?'SYNTH-101':null,...(state.geometry??{page:null,x:null,y:null,width:null,height:null})}},
  lichSu:[{id:'1',hanhDong:'SHCN_TONG_HOP_DEPUTY_CONFIRM',lyDo:'Đã kiểm tra phạm vi phân công synthetic.',thoiDiem:now},...(state.phase==='completed'?[{id:'2',hanhDong:'SHCN_TONG_HOP_BGH_SIGN_COMPLETED',lyDo:null,thoiDiem:now}]:[])]});
 await context.route(url=>url.pathname.startsWith('/api/'),async route=>{
  const request=route.request(),url=new URL(request.url()),p=url.pathname,method=request.method();
  const reply=(value,status=200,headers={})=>route.fulfill({status,json:value,headers:{'Cache-Control':'private, no-store',...headers}});
  if(p==='/api/xac-thuc/lam-moi-token'||p==='/api/xac-thuc/dang-nhap')return reply({accessToken:'synthetic-bgh-ui-token',expiresIn:900});
  if(p==='/api/xac-thuc/toi')return reply({accountId:'synthetic-'+role,username:'SYNTHETIC '+role,functions:[]});
  if(p==='/api/xac-thuc/dang-xuat')return route.fulfill({status:204});
  if(p==='/api/ctsv/nen-tang/toi/quyen-giao-dien')return reply({student:false,mghpSpecialist:false,ctsvRoleAdmin:false});
  if(p===base&&method==='GET'){
   if(!capabilities().canRead)return reply({code:'FORBIDDEN'},403);
   const filter=url.searchParams.get('trangThai'),items=!filter||filter.split(',').includes(state.root)?[detail()]:[];return reply({items,page:0,size:Number(url.searchParams.get('size')??25),totalElements:items.length,capabilities:capabilities()});
  }
  if(p===base+'/nam-hoc')return reply({items:[year,'2025-2026']});
  if(p===base+'/tinh-hinh-khoa')return reply({namHoc:year,tongSoKhoaCoLop:2,soKhoaDaGui:2,tongSoLopToanTruong:2,soLopDaPhanCong:2,duDieuKienTrinh:true,cacKhoa:faculties,banDangXuLy:['NHAP','CHO_PHO_PHONG_XAC_NHAN','CHO_BGH_KY'].includes(state.root)?{id:'7',phienBan:2,trangThai:state.root}:null,coThayDoiSoVoiBanHieuLuc:true,duDieuKienTaoMoi:false,lyDoChanTaoMoi:'SHCN_DA_CO_BAN_DANG_XU_LY'});
  if(p===base+'/7'&&method==='GET')return reply(detail());
  if(p==='/api/shcn/tra-cuu/hoc-ky')return reply({items:[{id:'2610',ma:'2610',ten:'Học kỳ 1',namHoc:year}],page:0,size:100,totalElements:1});
  if(p===base+'/7/chi-tiet-lop')return reply({items:faculties.map((row,i)=>({id:String(i+1),maKhoa:row.maKhoa,tenKhoa:row.tenKhoa,maLop:'L'+i,tenLop:'Lớp '+i,maGiaoVien:'GV'+i,hoTenGvcn:'Giảng viên synthetic '+i,ghiChu:null})),page:0,size:25,totalElements:2});
  if(p===base+'/7'&&method==='PUT'){const body=request.postDataJSON();assert.equal(body.expectedVersion,token(state.version));state.version++;return reply(detail());}
  if(p===base+'/7/xem-truoc-pdf'&&method==='POST'){assert.equal(request.postDataJSON().expectedVersion,token(state.version));state.preview=true;state.version++;return reply(detail());}
  if(p===base+'/7/trinh-pho-phong'&&method==='POST'){assert.equal(request.postDataJSON().expectedVersion,token(state.version));assert.equal(state.preview,true);state.root='CHO_PHO_PHONG_XAC_NHAN';state.version++;return reply(detail());}
  if(p===base+'/7/xac-nhan'&&method==='POST'){assert.equal(role,'deputy');assert.equal(request.postDataJSON().expectedVersion,token(state.version));state.root='CHO_BGH_KY';state.version++;return reply(detail());}
  if(p===base+'/7/tra-lai'&&method==='POST'){assert.equal(role,'deputy');assert.ok(request.postDataJSON().lyDoTraLai.trim());state.root='BI_TRA_LAI';state.version++;return reply(detail());}
  if(p===base+'/7/ho-so-ky'){
   state.gets++;
   if(state.autoComplete&&['queued','signing'].includes(state.phase)){
    if(state.failPoll){state.failPoll=false;return reply({code:'DEPENDENCY_UNAVAILABLE'},503);}
    if(++state.polls>=2){state.phase='completed';state.root='CO_HIEU_LUC';state.version++;}else state.phase='signing';
   }
   return reply(dossier(),200,{ETag:'"'+token(state.version)+'"'});
  }
  if(p===base+'/7/ky-so'&&method==='POST'){
   const body=request.postDataJSON();state.signs.push(body);assert.equal(role,'bgh');assert.equal(body.expectedVersion,token(state.version));assert.deepEqual(Object.keys(body).sort(),['expectedVersion','geometry']);
   assert.equal(body.geometry.page,2);assert.ok(body.geometry.x>=0&&body.geometry.y>=0&&body.geometry.x+body.geometry.width<=612&&body.geometry.y+body.geometry.height<=792,'points stay within CropBox');
   state.geometry=body.geometry;
   if(state.postFailure==='conflict'){state.version++;state.original='203';return reply({code:'VERSION_CONFLICT'},409);}
   state.phase='queued';state.autoComplete=true;state.version++;
   if(state.postFailure==='lost')return route.abort('failed');
   return reply(dossier(),202,{ETag:'"'+token(state.version)+'"'});
  }
  if(p===base+'/7/ky-so/doi-soat'&&method==='POST'){
   const body=request.postDataJSON();state.reconciles.push(body);assert.equal(role,'bgh');assert.equal(body.expectedVersion,token(state.version));assert.ok(body.reason.trim());state.phase='queued';state.autoComplete=true;state.version++;return reply(dossier(),202);
  }
  const match=p.match(/^\/api\/ctsv\/tep\/(201|202|203)\/noi-dung$/);
  if(match){state.files.push(match[1]);return route.fulfill({status:200,contentType:'application/pdf',body:bytesById[match[1]],headers:{'Content-Disposition':'attachment; filename="synthetic.pdf"','Cache-Control':'private, no-store'}});}
  return reply({code:'FORBIDDEN'},403); // Never forward an unknown API to the real backend.
 });
 const fixture={page,context,state,errors};
 try{
  await page.goto(origin+'/shcn/phan-cong-tong-hop'+(options.list||options.stayList?'':'?tongHopId=7'));
  if(role==='unrelated')return fixture;
  if(options.stayList)return fixture;
  if(options.list){if(role==='bgh')await expect(page.getByRole('button',{name:'Chờ BGH ký',exact:true})).toHaveAttribute('aria-pressed','true');await page.getByRole('button',{name:'Mở',exact:true}).click();}
  await expect(page.getByRole('heading',{name:'Phiên bản 2',exact:true})).toBeVisible();
  if(state.preview)await expect(page.locator(`canvas[data-rendered-file="${state.phase==='completed'?'202':'201'}"][data-rendered-page="1"]`)).toBeVisible();
  return fixture;
 }catch(error){error.fixture=fixture;throw error;}
}
async function selectBox(page){
 await page.getByRole('spinbutton',{name:'Trang PDF',exact:true}).fill('2');await page.getByRole('spinbutton',{name:'Trang PDF',exact:true}).press('Tab');
 await expect(page.locator('canvas[data-rendered-page="2"][data-rendered-file="201"]')).toBeVisible();
 const canvas=page.locator('canvas[data-rendered-page="2"]');assert.ok(await canvas.evaluate(el=>{const {data}=el.getContext('2d').getImageData(0,0,el.width,el.height);let ink=0;for(let i=0;i<data.length;i+=16)if(data[i+3]>0&&Math.min(data[i],data[i+1],data[i+2])<180)ink++;return ink>12;}),'PDF has rendered ink');
 await page.getByRole('button',{name:'Chọn vị trí ký',exact:true}).click();
 const overlay=page.getByRole('img',{name:'Vùng chọn vị trí ký',exact:true});await overlay.scrollIntoViewIfNeeded();const box=await overlay.boundingBox();assert.ok(box);
 await page.mouse.move(box.x+box.width*.56,box.y+box.height*.80);await page.mouse.down();await page.mouse.move(box.x+box.width*.88,box.y+box.height*.89,{steps:8});await page.mouse.up();
 await expect(page.getByRole('button',{name:'Ký số BGH',exact:true})).toBeEnabled();
}
async function openFaculty(){
 const context=await browser.newContext({viewport:{width:1280,height:1000}});contexts.push(context);
 const page=await context.newPage();page.setDefaultTimeout(15000);const errors=[];page.on('pageerror',error=>errors.push(error.message));
 const state={version:1,rows:[],saves:0,classRequests:[]};
 const faculty={id:'1',maKhoa:'A',tenKhoa:'Khoa Công nghệ thông tin',duocDoc:true,duocLapNhap:true,duocGuiChuyenVien:true,soLopHoatDong:50,coTheChon:true,lyDoKhongTheChon:null};
 const classes=Array.from({length:50},(_,index)=>({id:String(index+1),maLop:'L'+String(index+1).padStart(2,'0'),tenLop:'Lớp synthetic '+(index+1),maKhoa:'A',chuongTrinh:null,coTheChon:true,lyDoKhongTheChon:null}));
 const lecturer={idCanBo:'1',maGiaoVien:'GV1',hoTen:'Giảng viên synthetic',maKhoaCongTac:'A',coTheChon:true,lyDoKhongTheChon:null};
 const detail=()=>({id:'50',maKhoa:'A',namHoc:year,phienBan:1,trangThai:'NHAP',hieuLucTu:now,hieuLucDen:null,soLop:state.rows.length,ngayTao:now,ngayCapNhat:now,ngayGuiChuyenVien:null,maDanhSachTruoc:null,maNguoiLap:'synthetic-head',lyDoDieuChinh:null,version:token(state.version),cacPhanCong:state.rows.map(row=>({...row,lopHienTai:classes.find(item=>item.maLop===row.maLop),giangVienHienTai:lecturer})),lopChuaPhanCong:classes.filter(item=>!state.rows.some(row=>row.maLop===item.maLop))});
 await context.route(url=>url.pathname.startsWith('/api/'),async route=>{
  const request=route.request(),url=new URL(request.url()),p=url.pathname;const reply=(json,status=200)=>route.fulfill({status,json});
  if(p==='/api/xac-thuc/lam-moi-token')return reply({accessToken:'synthetic-faculty-token',expiresIn:900});
  if(p==='/api/xac-thuc/toi')return reply({accountId:'synthetic-head',username:'SYNTHETIC head',functions:[{code:'shcn.phanCongKhoa.read',active:true},{code:'shcn.phanCongKhoa.prepare',active:true},{code:'shcn.phanCongKhoa.submit',active:true}]});
  if(p==='/api/ctsv/nen-tang/toi/quyen-giao-dien')return reply({student:false,mghpSpecialist:false,ctsvRoleAdmin:false});
  if(p==='/api/shcn/khoa/pham-vi')return reply({khoa:[faculty]});
  if(p==='/api/shcn/khoa/nam-hoc')return reply({items:[year,'2025-2026']});
  if(p==='/api/shcn/khoa/phan-cong')return reply({items:[detail()],page:0,size:25,totalElements:1,coBanNhap:true,phienBanLonNhat:1});
  if(p==='/api/shcn/khoa/phan-cong/50'){
   if(request.method()==='PUT'){const body=request.postDataJSON();assert.equal(body.expectedVersion,token(state.version));state.rows=body.cacPhanCong;state.version++;state.saves++;}
   return reply(detail());
  }
  if(p==='/api/shcn/khoa/lop'){
   state.classRequests.push(url.search);const q=url.searchParams.get('q')??'',size=Number(url.searchParams.get('size')??25),pageNo=Number(url.searchParams.get('page')??0);
   const filtered=classes.filter(item=>(item.maLop+' '+item.tenLop).toLowerCase().includes(q.toLowerCase()));return reply({items:filtered.slice(pageNo*size,(pageNo+1)*size),page:pageNo,size,totalElements:filtered.length});
  }
  if(p==='/api/shcn/khoa/giang-vien')return reply({items:[lecturer],page:0,size:25,totalElements:1});
  if(p==='/api/shcn/khoa/chuong-trinh')return reply({items:[],page:0,size:25,totalElements:0});
  return reply({code:'FORBIDDEN'},403);
 });
 const fixture={page,context,state,errors};
 try{await page.goto(origin+'/shcn/phan-cong-gvcn');await expect(page.getByRole('heading',{name:'Phân công GVCN',exact:true})).toBeVisible();return fixture;}catch(error){error.fixture=fixture;throw error;}
}
async function openConfirm(page){await selectBox(page);await page.getByRole('button',{name:'Ký số BGH',exact:true}).click();const dialog=page.getByRole('dialog',{name:'Xác nhận ký số Ban Giám hiệu',exact:true});await expect(dialog).toBeVisible();await expect(dialog.getByText('Trang 2',{exact:true})).toBeVisible();return dialog;}
async function downloadHash(page){const wait=page.waitForEvent('download');await page.getByRole('button',{name:'Tải PDF đang xem',exact:true}).click();const download=await wait;const chunks=[];for await(const part of await download.createReadStream())chunks.push(part);return hash(Buffer.concat(chunks));}
async function screenshot(page,name){await page.screenshot({path:path.join(output,name),fullPage:true});report.screenshots.push(name);}
async function run(name,options,body){
 if(options.mobile&&process.env.SHCN_BGH_UI_DESKTOP_ONLY==='1')return;
 if(process.env.SHCN_BGH_UI_CASE&&!name.includes(process.env.SHCN_BGH_UI_CASE))return;
 let f;
 try{f=await (options.role==='faculty'?openFaculty():open(options));await body(f);assert.deepEqual(f.errors,[],'No uncaught browser exceptions');report.cases.push({name,status:'PASS'});console.log('PASS '+name);await f.context.close();}
 catch(error){f??=error.fixture;report.cases.push({name,status:'FAIL',error:error.message});process.exitCode=1;if(f){await screenshot(f.page,'failure-'+name.replaceAll(/[^a-z0-9]+/gi,'-')+'.png');await writeFile(path.join(output,'failure-dom.txt'),await f.page.locator('body').innerText());}await writeFile(path.join(output,'report.json'),JSON.stringify(report,null,2));console.log('FAIL '+name+': '+error.message);
  if(process.env.SHCN_BGH_UI_HOLD_ON_FAILURE==='1'){console.log('Browser context retained. Send a line on stdin after investigation.');process.stdin.resume();await new Promise(resolve=>process.stdin.once('data',resolve));process.stdin.pause();}
  throw error;
 }
}
try{
 await run('December faculty handles 50 classes, compact inputs and dirty footer',{role:'faculty'},async({page,state})=>{
  await expect(page.getByLabel('Năm học',{exact:true})).toHaveValue(year);assert.equal(await page.getByLabel('Khoa',{exact:true}).count(),0);assert.equal(await page.getByLabel('Phiên bản (tùy chọn)',{exact:true}).count(),0);
  await page.getByRole('button',{name:'Mở bản nháp',exact:true}).click();
  const rows=page.getByRole('table',{name:'Phân công GVCN theo lớp',exact:true}).locator('tbody tr');
  await expect(rows).toHaveCount(25);
  const first=await rows.allInnerTexts();
  await page.getByRole('button',{name:'Sau',exact:true}).click();
  await expect(rows).toHaveCount(25);
  assert.equal(new Set([...first,...await rows.allInnerTexts()]).size,50);
  await page.getByRole('button',{name:'Trước',exact:true}).click();
  assert.deepEqual(await rows.allInnerTexts(),first);
  assert.equal(await page.getByLabel('Lý do điều chỉnh',{exact:true}).count(),0);await expect(page.getByRole('button',{name:'Chỉ xem lớp chưa phân công (50)',exact:true})).toBeVisible();
  await page.getByRole('combobox',{name:'GVCN lớp L01',exact:true}).click();await page.getByRole('option',{name:'Giảng viên synthetic · GV1',exact:true}).click();
  const note=page.getByLabel('Ghi chú lớp L01',{exact:true});assert.equal(await note.evaluate(el=>el.tagName),'INPUT');await note.fill('Theo dõi lớp synthetic');
  const save=page.getByRole('button',{name:'Lưu nháp',exact:true});await expect(save).toBeEnabled();assert.equal(await save.locator('xpath=ancestor::footer').evaluate(el=>getComputedStyle(el).position),'sticky');
  await screenshot(page,'desktop-faculty-dirty-1280.png');await save.click();await expect(page.getByText('Đã lưu bản nháp và đồng bộ tiến độ.',{exact:true})).toBeVisible();assert.equal(state.saves,1);assert.equal(state.rows.length,1);assert.equal(state.rows[0].ghiChu,'Theo dõi lớp synthetic');
  assert.equal(await save.locator('xpath=ancestor::footer').evaluate(el=>getComputedStyle(el).position),'static');await expect(page.getByRole('button',{name:'Chỉ xem lớp chưa phân công (49)',exact:true})).toBeVisible();
  assert.deepEqual(state.classRequests,[], 'Use the draft snapshot without fetching the live class list');assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1),true);
 });
 await run('December specialist uses latest year, separate intake and preview before submission',{role:'specialist',root:'NHAP',stayList:true},async({page,state})=>{
  await expect(page.getByRole('heading',{name:'Tổng hợp phân công GVCN',exact:true})).toBeVisible();
  await expect(page.getByLabel('Năm học',{exact:true})).toHaveValue(year);await expect(page.getByRole('button',{name:'Tạo bản tổng hợp mới',exact:true})).toBeDisabled();
  assert.equal(await page.getByRole('button',{name:'Mở bản đang xử lý',exact:true}).count(),0);await expect(page.getByRole('button',{name:'Tạo bản tổng hợp mới',exact:true})).toHaveAttribute('title',/đang/);
  const table=page.getByRole('region',{name:'Các phiên bản phân công GVCN tổng hợp',exact:true});assert.equal(await table.evaluate(el=>el.scrollWidth<=el.clientWidth+1),true,'All action columns fit desktop');
  await screenshot(page,'desktop-specialist-versions-1280.png');
  await page.getByRole('tab',{name:/Tiến độ tiếp nhận từ các Khoa/}).click();await expect(page.getByLabel('Tìm Khoa',{exact:true})).toBeVisible();
  await expect(page.getByRole('table',{name:'Tiến độ gửi phân công GVCN của các Khoa'}).getByRole('columnheader')).toHaveCount(4);await expect(page.getByText('Có bản cập nhật mới',{exact:true})).toHaveCount(1);await screenshot(page,'desktop-specialist-intake-1280.png');
  await page.getByRole('tab',{name:'Các phiên bản phân công tổng hợp',exact:true}).click();await page.getByRole('button',{name:'Mở',exact:true}).click();
  await expect(page.getByRole('button',{name:'Chỉnh sửa học kỳ, ghi chú',exact:true})).toBeVisible();assert.equal(await page.getByRole('button',{name:'Lưu học kỳ và ghi chú',exact:true}).count(),0);
  await page.getByRole('button',{name:'Chỉnh sửa học kỳ, ghi chú',exact:true}).click();const edit=page.getByRole('dialog',{name:'Chỉnh sửa học kỳ và ghi chú',exact:true});await expect(edit.getByLabel('Ghi chú',{exact:true})).toBeVisible();await edit.getByRole('button',{name:'Hủy',exact:true}).click();
  await page.getByRole('button',{name:'Tạo & Xem trước PDF',exact:true}).click();await expect(page.locator('canvas[data-rendered-file="201"][data-rendered-page="1"]')).toBeVisible();
  await expect(page.getByRole('button',{name:'Trình Phó phòng xác nhận',exact:true})).toBeDisabled();
  await page.getByRole('checkbox',{name:'Tôi đã xem PDF và kiểm tra nội dung phân công.',exact:true}).check();
  await screenshot(page,'desktop-specialist-preview-1280.png');await page.getByRole('button',{name:'Trình Phó phòng xác nhận',exact:true}).first().click();
  const dialog=page.getByRole('dialog',{name:'Trình Phó phòng xác nhận',exact:true});await dialog.getByRole('button',{name:'Trình Phó phòng xác nhận',exact:true}).click();
  await expect(dialog).not.toBeVisible();assert.equal(state.root,'CHO_PHO_PHONG_XAC_NHAN');assert.equal(state.signs.length,0);
 });
 for(const action of ['confirm','return'])await run('December deputy direct PDF '+action,{role:'deputy',root:'CHO_PHO_PHONG_XAC_NHAN'},async({page,state})=>{
  assert.equal(await page.getByRole('tablist').count(),0);assert.equal(await page.getByText('Đã tiếp nhận',{exact:false}).count(),0);
  await expect(page.getByRole('button',{name:'Xác nhận trình BGH ký',exact:true})).toBeVisible();await screenshot(page,'desktop-deputy-pdf-'+action+'-1280.png');
  const label=action==='confirm'?'Xác nhận trình BGH ký':'Trả lại Chuyên viên';await page.getByRole('button',{name:label,exact:true}).click();const dialog=page.getByRole('dialog',{name:label,exact:true});
  if(action==='return'){await expect(dialog.getByRole('button',{name:label,exact:true})).toBeDisabled();await dialog.getByLabel('Lý do trả lại Chuyên viên',{exact:true}).fill('Rà soát phân công synthetic');}
  await dialog.getByRole('button',{name:label,exact:true}).click();await expect(dialog).not.toBeVisible();assert.equal(state.root,action==='confirm'?'CHO_BGH_KY':'BI_TRA_LAI');assert.equal(state.signs.length,0);
 });
 await run('BGH queue to signed PDF, synchronized metadata and original comparison',{list:true},async({page,state})=>{
  assert.equal(await page.getByRole('tablist').count(),0);
  assert.equal(await page.getByText('Ký thử nghiệm trên CA DUT thật',{exact:true}).count(),0);assert.equal(await page.getByText('Email chứng thư',{exact:true}).count(),0);
  assert.equal(await page.getByRole('button',{name:'Tạo bản tổng hợp mới',exact:true}).count(),0);assert.equal(await page.getByRole('button',{name:'Xác nhận trình BGH ký',exact:true}).count(),0);
  const dialog=await openConfirm(page);assert.equal(await dialog.getByText('Email chứng thư',{exact:true}).count(),0);await expect(dialog.getByText('PHÓ HIỆU TRƯỞNG',{exact:true})).toBeVisible();
  const originalReads=state.files.filter(id=>id==='201').length;
  await screenshot(page,'desktop-confirm-1280.png');await dialog.getByRole('button',{name:'Xác nhận ký số',exact:true}).click();
  await expect(page.getByRole('progressbar',{name:'Tiến trình ký số BGH'})).toBeVisible();assert.equal(state.signs.length,1);assert.equal(state.files.filter(id=>id==='201').length,originalReads,'Metadata-only refresh must not add a PDF GET after the initial StrictMode mount');
  await expect(page.getByText('Đã ký số và có hiệu lực',{exact:true})).toBeVisible();await expect(page.locator('canvas[data-rendered-file="202"][data-rendered-page="2"]')).toBeVisible();
  await expect(page.getByText('Hiệu lực từ',{exact:false})).toBeVisible();const signedReads=state.files.filter(id=>id==='202').length;assert.equal(await downloadHash(page),hash(signed));assert.equal(state.files.filter(id=>id==='202').length,signedReads,'Download uses the displayed bytes without a GET');report.fileReads={originalAtReady:originalReads,originalAfterMetadata:state.files.filter(id=>id==='201').length,signedAtReady:signedReads};
  await screenshot(page,'desktop-signed-1280.png');
  await page.getByRole('button',{name:'Xem đối chiếu PDF gốc trước ký',exact:true}).click();await expect(page.locator('canvas[data-rendered-file="201"][data-rendered-page="2"]')).toBeVisible();assert.equal(await downloadHash(page),hash(originals));
  await page.getByRole('button',{name:'Các phiên bản tổng hợp',exact:true}).click();await page.getByRole('button',{name:'Có hiệu lực / Đã thay thế',exact:true}).click();
  await expect(page.getByRole('table',{name:'Các phiên bản phân công GVCN tổng hợp'}).getByText('Có hiệu lực',{exact:true})).toBeVisible();assert.equal(state.signs.length,1);
 });
 for(const role of ['specialist','deputy'])for(const completed of [false,true])await run('Readonly '+role+' full-width '+(completed?'signed PDF':'pending PDF'),{role,phase:completed?'completed':role==='specialist'?'queued':'unknown',root:completed?'CO_HIEU_LUC':'CHO_BGH_KY'},async({page,state})=>{
  const panel=page.getByRole('region',{name:'Ký số phân công tổng hợp',exact:true});
  assert.equal(await page.getByRole('heading',{name:'Hồ sơ ký Ban Giám hiệu',exact:true}).count(),0);
  assert.equal(await panel.locator('aside').count(),0);assert.equal(await page.getByText('Ký thử nghiệm trên CA DUT thật',{exact:true}).count(),0);
  const width=await panel.evaluate(el=>({panel:el.getBoundingClientRect().width,card:el.firstElementChild.getBoundingClientRect().width}));assert.ok(Math.abs(width.panel-width.card)<2,'PDF card fills its entire container');
  assert.equal(await page.getByRole('button',{name:'Ký số BGH',exact:true}).count(),0);assert.equal(await page.getByRole('button',{name:'Chọn vị trí ký',exact:true}).count(),0);assert.equal(await page.getByLabel('Lý do đối soát',{exact:true}).count(),0);assert.equal(state.signs.length,0);
  if(completed){await expect(page.getByRole('button',{name:'Bản PDF đã ký số (Hiện hành)',exact:true})).toHaveAttribute('aria-pressed','true');await page.getByRole('button',{name:'Xem đối chiếu PDF gốc trước ký',exact:true}).click();await expect(page.locator('canvas[data-rendered-file="201"][data-rendered-page="1"]')).toBeVisible();}
  await screenshot(page,'desktop-readonly-'+role+'-'+(completed?'signed':'pending')+'-1280.png');
 });
 await run('Unknown outcome cannot replay sign or unauthorized reconciliation',{phase:'unknown'},async({page,state})=>{
  await expect(page.getByText('Chưa xác định kết quả ký số',{exact:true})).toBeVisible();assert.equal(await page.getByRole('button',{name:'Ký số BGH',exact:true}).count(),0);assert.equal(await page.getByLabel('Lý do đối soát',{exact:true}).count(),0);assert.equal(state.signs.length,0);assert.equal(state.reconciles.length,0);
 });
 await run('Failed storage reconciles existing operation without sign',{phase:'failed'},async({page,state})=>{
  await page.getByLabel('Lý do đối soát',{exact:true}).fill('Khôi phục PDF đã ký synthetic');await page.getByRole('button',{name:'Đối soát',exact:true}).click();await expect(page.getByText('Đã ký số và có hiệu lực',{exact:true})).toBeVisible();assert.equal(state.reconciles.length,1);assert.equal(state.signs.length,0);
 });
 await run('Lost sign response requires manual read and never replays command',{postFailure:'lost'},async({page,state})=>{
  const dialog=await openConfirm(page);await dialog.getByRole('button',{name:'Xác nhận ký số',exact:true}).click();await expect(dialog.getByText('Kết nối gián đoạn',{exact:false})).toBeVisible();assert.equal(state.signs.length,1);assert.equal(await dialog.getByRole('button',{name:'Xác nhận ký số',exact:true}).count(),0);
  await dialog.getByRole('button',{name:'Đọc lại trạng thái',exact:true}).click();await expect(page.getByText('Đã ký số và có hiệu lực',{exact:true})).toBeVisible();assert.equal(state.signs.length,1);
 });
 await run('409 clears the selected box and requires latest PDF read',{postFailure:'conflict'},async({page,state})=>{
  const dialog=await openConfirm(page);await dialog.getByRole('button',{name:'Xác nhận ký số',exact:true}).click();await expect(dialog.getByRole('button',{name:'Đọc lại dữ liệu mới nhất',exact:true})).toBeVisible();await dialog.getByRole('button',{name:'Đọc lại dữ liệu mới nhất',exact:true}).click();
  await expect(page.locator('canvas[data-rendered-file="203"][data-rendered-page="2"]')).toBeVisible();await expect(page.getByRole('button',{name:'Ký số BGH',exact:true})).toBeDisabled();assert.equal(state.signs.length,1);assert.equal(await page.locator('svg[aria-label="Vùng chọn vị trí ký"] rect[data-mode="move"]').count(),0);
 });
 await run('Polling error stops until explicit read',{failPoll:true},async({page,state})=>{
  const dialog=await openConfirm(page);await dialog.getByRole('button',{name:'Xác nhận ký số',exact:true}).click();await expect(page.getByText('Dịch vụ tạm thời chưa sẵn sàng.',{exact:false})).toBeVisible();const reads=state.gets;await new Promise(resolve=>setTimeout(resolve,2500));assert.equal(state.gets,reads,'Failed poll never reschedules itself');
  await page.getByRole('button',{name:'Đọc lại trạng thái',exact:true}).click();await expect(page.getByText('Đã ký số và có hiệu lực',{exact:true})).toBeVisible();assert.equal(state.signs.length,1);
 });
 await run('Mobile selection and responsive layout without page overflow',{mobile:true},async({page})=>{
  await selectBox(page);assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1),true);await screenshot(page,'mobile-selection-390.png');
  const dialog=await openConfirmAfterSelection(page);await expect(dialog).toBeVisible();assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1),true);await screenshot(page,'mobile-confirm-390.png');await dialog.getByRole('button',{name:'Hủy',exact:true}).click();
 });
 await run('Leaving a running dossier cancels its polling',{phase:'queued'},async({page,state})=>{
  await expect(page.getByRole('progressbar',{name:'Tiến trình ký số BGH'})).toBeVisible();await page.getByRole('button',{name:'Các phiên bản tổng hợp',exact:true}).click();await expect(page.getByRole('heading',{name:'Ký số phân công GVCN',exact:true})).toBeVisible();const reads=state.gets;await new Promise(resolve=>setTimeout(resolve,2500));assert.equal(state.gets,reads,'Unmount stops dossier polling');
 });
 await run('Direct URL denies unrelated account before PDF read',{role:'unrelated'},async({page,state})=>{await expect(page.getByText('Bạn chưa có quyền xem phân công tổng hợp',{exact:true})).toBeVisible();assert.equal(state.files.length,0);assert.equal(state.gets,0);});
}catch(error){report.error=error.message;process.exitCode=1;}
finally{report.status=process.exitCode?'FAIL':'PASS';await writeFile(path.join(output,'report.json'),JSON.stringify(report,null,2));for(const context of contexts)await context.close().catch(()=>{});await browser.close();console.log(JSON.stringify(report));}
async function openConfirmAfterSelection(page){await page.getByRole('button',{name:'Ký số BGH',exact:true}).click();return page.getByRole('dialog',{name:'Xác nhận ký số Ban Giám hiệu',exact:true});}
