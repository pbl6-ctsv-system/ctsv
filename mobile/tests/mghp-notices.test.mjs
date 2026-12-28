import test from 'node:test';
import assert from 'node:assert/strict';
import {feed,roundDetail} from '../src/mghp/notices-data.ts';

const now='2026-01-10T07:04:22.7821000Z';
const round={id:'8',code:'MG-01',name:'Đợt một',status:'open',opensAt:now,submissionDeadline:now,reviewDeadline:null};
const message={id:'11',title:'Bổ sung',content:'Nộp giấy tờ',important:true,deadline:now,publishedAt:null,
  createdAt:now,readAt:null,actionUrl:'https://example.invalid/secret'};
const page=(items,extra={})=>({page:0,size:10,totalElements:items.length,items,...extra});
const api=value=>({get:async()=>value});
test('đợt tiếp nhận chỉ đọc đúng trang cá nhân và đúng chi tiết',async()=>{
  const paths=[];
  const session={get:async path=>{
    paths.push(path);
    return paths.length===1?page([round],{page:1,totalElements:11,hasMore:false}):{...round,description:'Mô tả',policyVersions:[{}]};
  }};
  const result=await feed(session,false,1);
  assert.equal(result.items[0].name,round.name);
  assert.equal(result.hasMore,false);
  assert.equal((await roundDetail(session,'8')).description,'Mô tả');
  assert.deepEqual(paths,['/api/ctsv/mghp/ca-nhan/dot-xet?page=1&size=10','/api/ctsv/mghp/ca-nhan/dot-xet/8']);
});
test('hộp thư chỉ đọc, bỏ đường dẫn thao tác, giữ nguyên trạng thái chưa đọc',async()=>{
  const calls=[];
  const result=await feed({get:async path=>{calls.push(path);return page([message]);}},true,0);
  assert.deepEqual(calls,['/api/ctsv/mghp/ca-nhan/toi/thong-bao?page=0&size=10']);
  assert.equal(result.items[0].readAt,null);
  assert.equal(result.items[0].important,true);
  assert.equal('actionUrl' in result.items[0],false);
  assert.deepEqual((await feed(api(page([])),true,0)).items,[]);
});
test('không hiện đợt nháp, sai đối tượng, thông tin quản lý hoặc sai trang',async()=>{
  for(const data of [page([{...round,status:'draft'}]),page([round,round]),page([round],{page:2}),
    page([round],{totalElements:2}),page([{...round,submissionDeadline:'bad'}])]){
    await assert.rejects(feed(api({...data,hasMore:false}),false,0));
  }
  for(const detail of [{...round,id:'9'},{...round,configLockedAt:now},{...round,status:'draft'}]){
    await assert.rejects(roundDetail(api({...detail,description:null,policyVersions:[]}),'8'));
  }
  await assert.rejects(roundDetail({},'8/../4'),/INVALID/);
  await assert.rejects(feed({},false,10001),/INVALID/);
});
test('không báo rỗng khi mất kết nối hoặc dữ liệu thông báo lỗi',async()=>{
  await assert.rejects(feed({get:async()=>{throw Error('OFFLINE')}},true,0),/OFFLINE/);
  for(const data of [{...message,readAt:false},{...message,title:{}},{...message,important:'true'}]){
    await assert.rejects(feed(api(page([data])),true,0));
  }
});
