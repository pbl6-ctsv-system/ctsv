import test from 'node:test';
import assert from 'node:assert/strict';
import {benefitPage,benefitDetail,publicResults,percent} from '../src/mghp/benefits-data.ts';

const base='/api/ctsv/mghp/ca-nhan';
const session=(data,path)=>({get:async url=>{if(path)assert.equal(url,base+path);return data}});
const benefit={id:'7',code:'Q7',status:'active',policyCode:'A',policyName:'Miễn giảm',rate:'0.50000',
  recognizedFrom:'2026-10-10',recognizedUntil:null,revokedOn:null};
const list={page:1,size:20,totalElements:'21',items:[benefit]};
test('đọc đúng trang cá nhân, nhận totalElements dạng Long đã chuyển sang chuỗi',async()=>{
  const page=await benefitPage(session(list,'/toi/quyen-huong?page=1&size=20'),1);
  assert.equal(page.total,21);
  assert.equal(page.items[0].id,'7');
  assert.equal(percent(page.items[0].rate),'50%');
  assert.equal(percent(null),'Chưa xác minh tỷ lệ');
  assert.equal(percent('0'),'0%');
  for(const data of [{...list,page:0},{...list,totalElements:'22'},{...list,items:[{...benefit,rate:'50'}]}]){
    await assert.rejects(benefitPage(session(data),1),/INVALID/);
  }
});
test('chỉ đọc quyền hưởng đã chọn, kiểm cả lịch sử',async()=>{
  const detail={...benefit,nextReviewOn:null,events:[{id:'8',revision:1,type:'review_observation',effectiveOn:null}]};
  assert.equal((await benefitDetail(session(detail,'/quyen-huong/7'),'7')).events.length,1);
  await assert.rejects(benefitDetail(session(detail),'9'),/INVALID/);
  await assert.rejects(benefitDetail(session({...detail,events:[null]}),'7'),/INVALID/);
  await assert.rejects(benefitDetail({},'../9'),/INVALID/);
});
const result={benefitCode:'Q7',semesterCode:'A',semesterName:'Kỳ một',year:null,roundName:'Đợt 1',
  policyCode:'A',policyName:'Miễn giảm',revision:1,current:false,rate:'0.5',operation:'granted',
  decisionCode:'D',decisionNumber:null,decisionDate:'2026-10-10',publishedAt:'2026-10-10T10:00:00Z',
  publicNote:null,periods:[{from:'2026-10-10',to:'2026-12-01',rate:'0.5'}]};
test('kết quả công bố giữ bản cũ và thu hồi, không suy tỷ lệ từ null',async()=>{
  const rows=[{...result,revision:2,current:true,operation:'revoked',rate:null,periods:[]},result];
  assert.deepEqual(await publicResults(session(rows,'/cong-sinh-vien/ket-qua-mghp')),rows);
  assert.deepEqual(await publicResults(session([])),[]);
  const old={...result,decisionCode:null,policyName:null,policyCode:null,rate:'0E-9'};
  assert.deepEqual(await publicResults(session([old])),[old]);
});
test('không coi lỗi dữ liệu hay mất kết nối là rỗng',async()=>{
  for(const data of [{items:[]},[result,result],[{...result,current:'false'}],[{...result,periods:[{from:'2026-02-30'}]}]]){
    await assert.rejects(publicResults(session(data)),/INVALID/);
  }
  await assert.rejects(publicResults({get:async()=>{throw Error('OFFLINE')}}),/OFFLINE/);
});
