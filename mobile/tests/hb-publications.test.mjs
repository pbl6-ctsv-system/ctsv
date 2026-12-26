import test from 'node:test';
import assert from 'node:assert/strict';
import {publications} from '../src/hb/publications-data.ts';

const item={id:'12',reviewId:'31',roundName:'Kỳ 1',publishedAt:'2026-11-15T10:00:00Z',
  file:{id:'9',fileName:'Danh sách đã ký.pdf',sha256:'1'.repeat(64)}};
const page={items:[item],page:0,size:20,totalElements:1};
const api=value=>({read:async()=>({value})});

test('đọc công bố theo khu vực cá nhân và Accept của KKHT, giữ ID công bố khác ID tệp',async()=>{
  const data=await publications({read:async(path,accept)=>{
    assert.equal(path,'/api/ctsv/hoc-bong/ca-nhan/kkht/ket-qua-cong-bo?page=1&size=20');
    assert.equal(accept,'application/vnd.ctsv.hocbong.awards-signing-1+json');
    return {value:{...page,page:1,totalElements:21}};
  }},1);
  assert.deepEqual(data.items,[item]);
  assert.equal(data.pages,2);
});
test('phân biệt chưa có công bố, trang co lại, mất quyền và lỗi kết nối',async()=>{
  const empty={...page,items:[],totalElements:0};
  assert.equal((await publications(api(empty),0)).pages,0);
  assert.equal((await publications(api({...empty,page:1,totalElements:20}),1)).pages,1);
  for(const status of [403,0])await assert.rejects(publications({read:async()=>{throw {status}}},0),{status});
});
test('không hiện trang sai, bị thiếu hàng, trùng công bố hay vượt giới hạn',async()=>{
  for(const bad of [{page:1},{size:10},{totalElements:2},{totalElements:'1'},{items:[item,item],totalElements:2}]){
    await assert.rejects(publications(api({...page,...bad}),0),/INVALID_PUBLICATIONS/);
  }
  for(const p of [-1,1.5,5001])await assert.rejects(publications({},p),/INVALID_PUBLICATIONS/);
});
test('từ chối ID sai, hash giả, tệp thiếu và thời gian công bố không hợp lệ',async()=>{
  for(const bad of [{id:'../1'},{reviewId:0},{roundName:' '},{publishedAt:'yesterday'},{file:null},
    {file:{...item.file,id:'0'}},{file:{...item.file,fileName:''}},{file:{...item.file,sha256:'no'}}]){
    await assert.rejects(publications(api({...page,items:[{...item,...bad}]}),0),/INVALID_PUBLICATIONS/);
  }
});
