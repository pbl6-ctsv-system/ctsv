import test from 'node:test';
import assert from 'node:assert/strict';
import {evidence, papers} from '../src/mghp/evidence-data.ts';
const row={id:'3',applicationId:'2',applicationCode:'HS-2',semesterName:'HK 1',status:'open',reason:'Thiếu giấy',deadline:'2026-01-10T00:00:00Z'};
const page={items:[row],page:0,size:20,totalElements:'1'};
test('chỉ lấy yêu cầu cá nhân, không coi trang thiếu là rỗng',async()=>{
  const result=await evidence({get:async path=>{assert.equal(path,'/api/ctsv/mghp/ca-nhan/toi/minh-chung?page=0&size=20');return page}},0);
  assert.equal(result.items[0].label,'Chờ sinh viên');
  for(const invalid of [{...page,items:[]},{...page,page:1},{...page,items:[{...row,id:'../1'}]}])
    await assert.rejects(evidence({get:async()=>invalid},0));
});
test('đối chiếu cả yêu cầu và hồ sơ trước khi hiện giấy tờ',async()=>{
  const detail={id:'3',application:{id:'2'},items:[{duty:{typeName:'Xác nhận',reason:'Thiếu'}}],reason:'Mới',deadline:row.deadline,status:'open'};
  const api={get:async path=>{assert.equal(path,'/api/ctsv/mghp/ca-nhan/minh-chung/yeu-cau/3');return detail}};
  assert.equal((await papers(api,row)).items[0].typeName,'Xác nhận');
  await assert.rejects(papers(api,{...row,applicationId:'9'}));
  await assert.rejects(papers(api,{...row,id:'../3'}));
});
