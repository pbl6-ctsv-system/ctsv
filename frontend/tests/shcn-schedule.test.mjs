import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';import path from 'node:path';import {fileURLToPath} from 'node:url';import {createRequire} from 'node:module';
import ts from 'typescript';import React from 'react';import {renderToStaticMarkup} from 'react-dom/server';
import {scheduleProgress,scheduleTone,isSchedulingActive,canSchedule,meetingLocation,validateManualSchedule,retryScheduleInput,startSchedulePolling,scheduleError} from '../src/features/shcn/model/schedule.mjs';

test('manual schedule accepts exactly the three fixed sessions, including single periods', () => {
  const session = period => period <= 5 ? 1 : period <= 10 ? 2 : 3;
  for (let first = 1; first <= 14; first++) {
    for (let last = first; last <= 14; last++) {
      const input = { ngayHop: '2026-12-10', tietDau: first, tietCuoi: last };
      if (session(first) === session(last)) {
        assert.deepEqual(validateManualSchedule(input, 'ONLINE'), { ...input, maPhong: null });
      } else {
        assert.throws(() => validateManualSchedule(input, 'ONLINE'), /cùng một buổi/);
      }
    }
  }
});

const stats={tongSoLop:41,soLopDaXepLich:38,soLopLoiXepLich:3,soLopChuaXepLich:0,soLopDangXepLich:0};
test('round-wide progress is explicit and all four states have approved tones',()=>{
 assert.equal(scheduleProgress(stats),'38/41 lớp đã xếp lịch');
 assert.deepEqual(['CHUA_XEP_LICH','DANG_XEP_LICH','DA_XEP_LICH','LOI_XEP_LICH'].map(scheduleTone),['neutral','warning','success','danger']);
});
test('write guard requires current capability and editable idle round',()=>{
 const page={canSchedule:true,trangThaiDot:'NHAP',trangThaiXepLichTongHop:'CHUA_XEP_LICH',thongKe:stats};
 assert(canSchedule(page));assert(!canSchedule({...page,canSchedule:false}));assert(!canSchedule({...page,trangThaiDot:'DA_PHAT_HANH'}));
 assert(isSchedulingActive({...page,trangThaiXepLichTongHop:'DANG_XEP_LICH'}));assert(!canSchedule({...page,trangThaiXepLichTongHop:'DANG_XEP_LICH'}));
});
test('online location is explicit and never displays a stale physical room',()=>assert.equal(meetingLocation({hinhThuc:'ONLINE',maPhong:'F101',trangThaiXepLich:'DA_XEP_LICH'}),'Trực tuyến / Ms Teams'));
test('network and timeout failures explain readback in Vietnamese',()=>{
 for(const error of [new TypeError('Failed to fetch'),new DOMException('expired','TimeoutError'),new DOMException('cancelled','AbortError')])assert.match(scheduleError(error),/Đọc lại kết quả/);
 assert.match(scheduleError({code:'VERSION_CONFLICT'}),/Tải lại lịch/);
});
const manual={ngayHop:'2026-12-14',tietDau:11,tietCuoi:12,maPhong:'F101'};
test('manual validation rejects Sundays, bad dates and cross-session periods',()=>{
 for(const patch of [{ngayHop:'2026-12-13'},{ngayHop:'2026-02-30'},{tietDau:5,tietCuoi:6},{tietDau:10,tietCuoi:11},{tietCuoi:15},{tietDau:11.5}])assert.throws(()=>validateManualSchedule({...manual,...patch},'OFFLINE'));
 assert.deepEqual(validateManualSchedule(manual,'OFFLINE'),manual);
 assert.equal(validateManualSchedule({...manual,maPhong:null},'ONLINE').maPhong,null);
 assert.throws(()=>validateManualSchedule({...manual,maPhong:''},'OFFLINE'));
});
test('temporary retry window is optional and never mutates original audience dates',()=>{
 assert.deepEqual(retryScheduleInput(false,'',''),{});assert.deepEqual(retryScheduleInput(true,'','2026-12-31'),{denNgayNoiRong:'2026-12-31'});
 assert.throws(()=>retryScheduleInput(true,'',''));assert.throws(()=>retryScheduleInput(true,'2026-12-31','2026-12-01'));
});
test('polling waits for the previous response, stops when settled and aborts on disposal',async()=>{
 const timers=[],controllers=[];let resolve,reads=0;const seen=[];
 const poll=startSchedulePolling(signal=>{reads++;controllers.push(signal);return new Promise(r=>{resolve=r;});},value=>seen.push(value),assert.fail,{setTimer:fn=>{timers.push(fn);return timers.length;},clearTimer(){}});
 assert.equal(reads,1);assert.equal(timers.length,0);
 resolve({trangThaiXepLichTongHop:'DANG_XEP_LICH',thongKe:{soLopDangXepLich:1}});await new Promise(r=>setImmediate(r));
 assert.equal(timers.length,1);timers.shift()();assert.equal(reads,2);
 resolve({trangThaiXepLichTongHop:'DU_DIEU_KIEN_TRINH_KY',thongKe:{soLopDangXepLich:0}});await new Promise(r=>setImmediate(r));assert.equal(timers.length,0);assert.equal(seen.length,2);
 poll.stop();assert(controllers.at(-1).aborted);
});
test('aborted old response cannot overwrite a newer round',async()=>{
 let resolve;const seen=[];const poll=startSchedulePolling(()=>new Promise(r=>{resolve=r;}),value=>seen.push(value),assert.fail);
 poll.stop();resolve({trangThaiXepLichTongHop:'DANG_XEP_LICH'});await new Promise(r=>setImmediate(r));assert.deepEqual(seen,[]);
});
const require=createRequire(import.meta.url),feature=path.resolve(path.dirname(fileURLToPath(import.meta.url)),'../src/features/shcn'),cache=new Map();
function load(relative){const filename=path.resolve(feature,relative);if(cache.has(filename))return cache.get(filename).exports;const module={exports:{}};cache.set(filename,module);const compiled=ts.transpileModule(fs.readFileSync(filename,'utf8'),{fileName:filename.replace(/\.mjs$/,'.ts'),compilerOptions:{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX}}).outputText;const local=specifier=>{if(specifier.endsWith('.css'))return {__esModule:true,default:new Proxy({},{get:(_,key)=>String(key)})};if(!specifier.startsWith('.'))return require(specifier);const base=path.resolve(path.dirname(filename),specifier),found=[base,base+'.tsx',base+'.ts',base+'.mjs',path.join(base,'index.ts')].find(file=>fs.existsSync(file)&&fs.statSync(file).isFile());assert.ok(found,specifier);return load(path.relative(feature,found));};new Function('require','module','exports',compiled)(local,module,module.exports);return module.exports;}
const meeting={id:'42',maLop:'L1',tenLop:'Lớp 1',maKhoa:'102',tenKhoa:'Khoa Công nghệ thông tin',maGiaoVien:'GV1',tenGiaoVien:'Giảng viên A',hinhThuc:'ONLINE',tuNgayDoiTuong:'2026-12-10',denNgayDoiTuong:'2026-12-20',ngayHop:null,tietDau:null,tietCuoi:null,maPhong:null,trangThaiXepLich:'CHUA_XEP_LICH',version:'AAAAAAAAAAE='};
test('adapter whitelists all five operations and preserves paging, signals and CAS',async()=>{
 const calls=[],controller=new AbortController();const api=load('api/schedules.ts').schedulesApi({request:async(url,options={})=>{calls.push({url,options});return {json:async()=>meeting};}});
 await api.list('7',{page:2,size:50,ngoaiTietUuTien:false,q:'Lớp A'},controller.signal);await api.start('7','CHI_LOP_CHUA_XEP');await api.retry('7',{denNgayNoiRong:'2026-12-31',maHocKy:'forbidden'});await api.manual('7','42',{expectedVersion:meeting.version,...manual,extra:'forbidden'});await api.available('7','42',manual,controller.signal);
 const query=new URL(calls[0].url,'http://test').searchParams;assert.equal(query.get('page'),'2');assert.equal(query.get('ngoaiTietUuTien'),'false');assert.equal(query.get('sort'),'maLop,asc');assert.equal(query.get('q'),'Lớp A');
 assert.deepEqual(JSON.parse(calls[1].options.body),{cheDo:'CHI_LOP_CHUA_XEP'});assert.deepEqual(JSON.parse(calls[2].options.body),{denNgayNoiRong:'2026-12-31'});assert.deepEqual(JSON.parse(calls[3].options.body),{expectedVersion:meeting.version,...manual});assert.match(calls[4].url,/phong-trong.*lichHopId=42/);
 controller.abort();assert.equal(calls[0].options.signal.aborted,true);assert.equal(calls[4].options.signal.aborted,true);
});
test('adapter never replays an uncertain scheduling command',async()=>{
 let calls=0;const api=load('api/schedules.ts').schedulesApi({request:async()=>{calls++;throw new Error('response lost');}});
 await assert.rejects(api.start('7','XEP_LAI_TOAN_BO'));assert.equal(calls,1);
});
test('CAS reload searches server pages and matches the exact meeting ID',async()=>{
 let pages=0;const api=load('api/schedules.ts').schedulesApi({request:async url=>({json:async()=>{pages++;return new URL(url,'http://test').searchParams.get('page')==='0'?{items:[{...meeting,id:'1'}],totalElements:101}:{items:[meeting],totalElements:101};}})});
 assert.equal((await api.findMeeting('7',meeting)).id,'42');assert.equal(pages,2);
});
test('manual ONLINE dialog has labeled date and period fields and no physical room selector',()=>{
 const html=renderToStaticMarkup(React.createElement(load('components/schedules/ManualScheduleDialog.tsx').ManualScheduleDialog,{api:{},roundId:'7',meeting,priorityFirst:11,priorityLast:12,enabled:true,blocked:false,reconciled:false,reconcile:async()=>{},acknowledge(){},submit:async()=>{},close(){}}));
 for(const label of ['Ngày họp','Tiết bắt đầu','Tiết kết thúc','Trực tuyến / Ms Teams','Khung ngày đối tượng'])assert.ok(html.includes(label),label);assert.doesNotMatch(html,/Phòng trống \*/);assert.match(html,/Lưu lịch họp/);
});
test('real round editor adds the schedule tab and waits for server capability before showing run controls',()=>{
 const round={id:'7',tacVu:{xemLich:true,xepLich:true},maHocKy:'2610',tenHocKy:'Học kỳ 1',namHoc:'2026-2027',tenDot:'Sinh hoạt đầu kỳ',trangThai:'NHAP',version:'AAAAAAAAAAE=',tietUuTienDau:11,tietUuTienCuoi:12,doiTuongApDung:[],tongSoLop:1,soLopDaXepLich:0,soLopLoiXepLich:0,trangThaiXepLichTongHop:'CHUA_XEP_LICH',phienBanPhanCongApDung:2};
 const html=renderToStaticMarkup(React.createElement(load('components/rounds/RoundEditor.tsx').RoundEditor,{api:{},scheduleApi:{},initial:round,canPrepare:true,back(){},saved(){},blocked(){},deleted(){}}));
 assert.match(html,/Xếp lịch &amp; Xếp phòng/);assert.doesNotMatch(html,/Chạy tự động xếp lịch hàng loạt/);assert.doesNotMatch(html,/Xuất Excel|Sinh PDF phụ lục|Trình Phó phòng/);
});

test('canonical scheduling denials explain loss or disablement of permissions',()=>{
 for(const code of ['PERMISSION_DENIED','PERMISSION_REVOKED_OR_CHANGED','FEATURE_DISABLED_BY_KILLSWITCH']){
  assert.doesNotMatch(load('model/schedule.mjs').scheduleError({status:403,code}),/Chưa thể hoàn tất yêu cầu/);
 }
});
