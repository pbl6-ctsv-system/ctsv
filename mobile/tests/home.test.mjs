import test from 'node:test';
import assert from 'node:assert/strict';
import {destinations, tasks} from '../src/home/model.ts';

const row = (id,changes={})=>({
  ballotId:String(id),roundName:'Đợt học kỳ 1',roundStatus:'OPEN',selfConfirmed:false,classLockedAt:null,
  selfStartAt:'2026-01-01T00:00:00Z',effectiveSelfDeadline:'2026-01-10T00:00:00Z',
  allowedActions:['update','submit'],...changes,
});
const page = (items,number=0,totalElements=items.length)=>({
  items,page:{number,size:20,totalElements,totalPages:Math.ceil(totalElements/20)},
  meta:{moduleCode:'DRL',scope:'CA_NHAN'},allowedActions:[],
});

test('đọc đủ trang ACTIVE, chỉ lấy việc được phép trong hạn và xếp hạn gần trước',async t=>{
  t.mock.timers.enable({apis:['Date'],now:Date.parse('2026-01-01T00:00:00Z')});
  const first=[row(1),row(2,{selfConfirmed:true}),row(3,{classLockedAt:'2025-12-31T23:00:00Z'}),
    row(4,{selfStartAt:'2026-01-02T00:00:00Z',allowedActions:[]}),row(5,{effectiveSelfDeadline:'2026-01-01T00:00:00Z',allowedActions:[]}),
    ...Array.from({length:15},(_,i)=>row(i+6,{allowedActions:[]}))];
  const paths=[];
  const client={get:async path=>{
    paths.push(path);
    return paths.length===1?page(first,0,21):page([row(21,{effectiveSelfDeadline:'2026-01-02T00:00:00Z'})],1,21);
  }};
  const result=await tasks(client,rights());
  assert.deepEqual(paths,[0,1].map(n=>'/api/ctsv/drl/ca-nhan/phieu?roundLifecycle=ACTIVE&page='+n+'&size=20'));
  assert.deepEqual(result.map(x=>x.id),['21','1']);
  assert.deepEqual(result[0],{id:'21',title:'Tự đánh giá · Đợt học kỳ 1',due:'2026-01-02T00:00:00Z',destination:'personal'});
});

test('đồng hồ điện thoại lệch không ẩn phiếu được phép theo giờ SQL',async t=>{
  t.mock.timers.enable({apis:['Date'],now:Date.parse('2032-01-01T00:00:00Z')});
  const items=await tasks({get:async()=>page([row(1)])},rights());
  assert.equal(items.length,1);
});

const area = (permission, roleCode='sinh_vien', mode='ACTIVE') => ({
  mode:'ACTIVE',roleAccess:[{roleCode,mode}],navPermissions:[permission],
});
const rights = () => ({
  identity:{studentId:'1'},degradedModules:[],contextualAreas:{
    DRL:{CA_NHAN:area('drl.self.read'),LOP:area('drl.class.read','gvcn')},
    SHCN:{CA_NHAN:area('shcn.lichHop.readOwn')},
    MGHP:{CA_NHAN:area('mghp.self.read','sinh_vien','HISTORY_ONLY')},
    HOC_BONG:{CA_NHAN:area('hocbong.taitro.self.read')},
  },
});

test('không đọc phiếu nếu bị từ chối hoặc chỉ xem lịch sử, không báo rỗng khi phân hệ lỗi',async()=>{
  const r=rights();
  const client={get:async()=>assert.fail('Không được gọi ACTIVE')};
  r.contextualAreas.DRL.CA_NHAN.mode='HISTORY_ONLY';
  assert.deepEqual(await tasks(client,r),[]);
  delete r.contextualAreas.DRL;
  assert.deepEqual(await tasks(client,r),[]);
  r.degradedModules=['DRL'];
  await assert.rejects(tasks(client,r),/DRL_UNAVAILABLE/);
});

test('phân biệt không có việc với phản hồi sai phạm vi, thiếu trang, trùng phiếu hoặc lỗi mạng',async()=>{
  const run=data=>tasks({get:async()=>data},rights());
  assert.deepEqual(await run(page([])),[]);
  for (const data of [
    {...page([]),meta:{moduleCode:'DRL',scope:'LOP'}},page([],1),page([],0,1),
    page([row(1),row(1)]),page([row(1,{roundStatus:'PUBLISHED'})]),
    page([row(1,{effectiveSelfDeadline:'invalid'})]),page([row(1,{selfConfirmed:null})]),
  ]) await assert.rejects(run(data),/INVALID_PERSONAL_PAGE/);
  await assert.rejects(tasks({get:async()=>{throw Error('OFFLINE')}},rights()),/OFFLINE/);
});

test('chỉ thêm lối vào lớp cho LT, giữ lịch sử và ẩn riêng phân hệ lỗi',()=>{
  const r=rights();
  assert.deepEqual(destinations(r).map(x=>x.id),['personal','shcn','mghp','scholarship']);
  assert.equal(destinations(r).find(x=>x.id==='mghp').history,true);
  r.contextualAreas.DRL.LOP=area('drl.class.read','lop_truong');
  r.contextualAreas.HOC_BONG.CA_NHAN=area('hocbong.kkht.result.read');
  r.degradedModules=['SHCN'];
  assert.deepEqual(destinations(r).map(x=>x.id),['personal','class','mghp','scholarship']);
  r.identity.studentId=null;
  assert.deepEqual(destinations(r),[]);
});
