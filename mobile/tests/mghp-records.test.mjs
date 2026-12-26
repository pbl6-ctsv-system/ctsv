import test from 'node:test';
import assert from 'node:assert/strict';
import {records,recordDetail,supplement} from '../src/mghp/records-data.ts';

const api=(path,value)=>({get:async url=>{
  assert.equal(url,'/api/ctsv/mghp/ca-nhan/'+path);
  return value;
}});
const row={id:'6',code:'HS-6',status:'supplementing',studentId:'2',submittedAt:'2026-01-10T05:00:00Z'};
const request={id:'3',roundNumber:1,reason:'Cần nộp giấy xác nhận',deadline:null,status:'open',evidenceContextId:null};
const detail={...row,policyName:'Chính sách A',roundName:'Đợt I',semesterName:'Học kỳ 1',
  supplementRequests:[request],submittedVersions:[{id:'8',revision:1,submittedAt:row.submittedAt,documents:[]}],documentRequirements:[]};
const fetchList=x=>records(api('ho-so?page=1&size=20',{page:1,size:20,totalElements:21,items:[row],...x}),'2',1);
const fetchDetail=x=>recordDetail(api('ho-so/6',{...detail,...x}),'2','6');
const fetchRequest=x=>supplement(api('yeu-cau-bo-sung/3',{...request,applicationId:'6',
  items:[{id:'9',type:'general',reason:'Bổ sung thông tin'}],...x}),'6',request);

test('đọc đúng trang hồ sơ cá nhân và cho phép hồ sơ cũ không có studentId',async()=>{
  assert.equal((await fetchList({})).items[0].code,'HS-6');
  assert.equal((await fetchList({items:[{...row,studentId:undefined}]})).items.length,1);
  assert.equal((await fetchList({items:[],totalElements:0})).items.length,0);
});
test('loại trang sai, người khác, trùng hồ sơ hoặc dữ liệu quản lý',async()=>{
  for(const value of [{page:0},{totalElements:23},{items:[row,row],totalElements:22},
    ...[{studentId:'8'},{intakeSealed:true},{fullName:'Test'},{status:'draft'},{id:'../2'}].map(change=>({items:[{...row,...change}]}))])
    await assert.rejects(fetchList(value),/INVALID/);
});
test('chi tiết phải đúng chủ, đúng hồ sơ và không lẫn tệp hoặc yêu cầu không hợp lệ',async()=>{
  assert.equal((await fetchDetail({})).supplementRequests[0].reason,request.reason);
  for(const data of [{id:'5'},{studentId:'3'},{supplementRequests:[{...request,id:'../'}]},{submittedVersions:null}])
    await assert.rejects(fetchDetail(data),/INVALID/);
  await assert.rejects(recordDetail({},'2','../12'),/INVALID/);
});
test('đọc mục bổ sung theo yêu cầu thuộc hồ sơ, tách riêng cập nhật sau công bố',async()=>{
  assert.equal((await fetchRequest({})).items[0].reason,'Bổ sung thông tin');
  for(const data of [{id:'4'},{applicationId:'99'},{items:[{id:'7',reason:null}]}])
    await assert.rejects(fetchRequest(data),/INVALID/);
  await assert.rejects(supplement({},'6',{...request,evidenceContextId:'12'}),/INVALID/);
});
