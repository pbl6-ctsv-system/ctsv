import test from 'node:test';
import assert from 'node:assert/strict';
import {offers,offerDetail} from '../src/hb/offers-data.ts';

const row={id:'3',title:'Học bổng A',sponsorName:'Đơn vị A',academicYear:'2026-2027',
  content:'Nội dung',conditions:'Điều kiện',awardAmount:'1200000',accepting:false,formId:'5',form:null,
  opensAt:'2026-01-01T00:00:00Z',closesAt:'2026-03-01T00:00:00Z'};
const page={items:[row],page:0,size:20,totalElements:1};
const session=(data,suffix='?page=0&size=20')=>({read:async(path,media)=>{
  assert.equal(path,'/api/ctsv/hoc-bong/ca-nhan/tai-tro/thong-bao'+suffix);
  assert.equal(media,'application/vnd.ctsv.hocbong.sponsored-notices-1+json');
  return {value:data};
}});
test('thông báo tài trợ lấy trạng thái do backend xác định, đúng trang và Accept',async()=>{
  const result=await offers(session(page),0);
  assert.equal(result.items[0].accepting,false);
  assert.equal(result.items[0].awardAmount,'1200000');
  assert.equal((await offers(session({...page,items:[],totalElements:0}),0)).items.length,0);
});
test('không trình bày trang lỗi, lẫn dữ liệu quản lý, sai tiền hay trùng ID',async()=>{
  for(const data of [{...page,page:1},{...page,items:[]},{...page,items:[row,row],totalElements:2},
      ...[{awardAmount:'1e7'},{status:'NHAP'},{accepting:'true'},{closesAt:row.opensAt}].map(changes=>({...page,items:[{...row,...changes}]}))])
    await assert.rejects(offers(session(data),0),/INVALID_OFFER/);
  await assert.rejects(offers({},5001),/INVALID_OFFER/);
});
const form={id:'5',kind:'TAI_TRO_HO_SO',name:'Đơn',version:1,
  definitionJson:JSON.stringify({schemaVersion:1,fields:[{code:'a',label:'Giấy tờ',required:true}]})};
test('đối chiếu thông báo và phiên bản mẫu, chỉ hiển thị mô tả trường',async()=>{
  const detail=await offerDetail(session({...row,form},'/3'),'3');
  assert.deepEqual(detail.fields,[{label:'Giấy tờ',required:true}]);
  assert.equal('definitionJson' in detail,false);
  for(const changes of [{id:'4'},{formId:'6'},{form:null},{form:{...form,kind:'OTHER'}},{form:{...form,definitionJson:'['}}])
    await assert.rejects(offerDetail(session({...row,form,...changes},'/3'),'3'),/INVALID_OFFER/);
  await assert.rejects(offerDetail({},'../3'),/INVALID_OFFER/);
});
