import test from 'node:test';
import assert from 'node:assert/strict';
import {applications, application, review} from '../src/hb/applications-data.ts';
const date='2026-02-01T06:30:00Z',etag='"hbttapp_abcdef12345"';
const row={id:'1',noticeId:'2',status:'DA_NOP',title:'Học bổng A',submittedAt:date,withdrawnAt:null,etag};
const page={items:[row],page:0,size:20,totalElements:1};
const detail={application:{...row,studentId:'3',profile:{studentId:'3'},reason:null,files:[]},
  requests:[{id:'8',baseSubmissionId:'7',requestedAt:date,deadline:'2026-02-07T06:30:00Z',content:'Bổ sung giấy',status:'CHO_BO_SUNG',canRespond:true,respondedAt:null}],
  submissions:[{id:'7',number:1,requestId:null,submittedAt:date}],canRequest:false};
const api=(value,suffix,kind,tag=etag)=>({read:async(path,accept)=>{
  assert.equal(path,'/api/ctsv/hoc-bong/ca-nhan/tai-tro/'+suffix);
  assert.equal(accept,'application/vnd.ctsv.hocbong.sponsored-'+kind+'-1+json');
  return {value,etag:tag};
}});
test('hồ sơ cá nhân dùng media ứng tuyển và trang hiện tại, không lẫn hàng quản lý',async()=>{
  const list=data=>applications(api(data,'ho-so?page=0&size=20','applications'),0);
  assert.equal((await list(page)).items[0].title,row.title);
  assert.deepEqual((await list({...page,items:[],totalElements:0})).items,[]);
  for(const change of [{page:1},{totalElements:2},{items:[{application:row}]},{items:[{...row,status:'DA_RUT'}]}])
    await assert.rejects(list({...page,...change}),/INVALID/);
  await assert.rejects(applications({},5001),/INVALID/);
});
test('hồ sơ và bổ sung cùng phiên bản, đúng chủ sở hữu và liên kết lần nộp',async()=>{
  const read=(data,tag)=>application(api(data,'ho-so/1/bo-sung','supplements',tag),'1','3');
  assert.equal((await read(detail)).requests[0].content,'Bổ sung giấy');
  await assert.rejects(read(detail,'stale'),/INVALID/);
  for(const change of [{canRequest:true},{application:{...detail.application,studentId:'4'}},{submissions:[]},
    {requests:[{...detail.requests[0],baseSubmissionId:'4'}]},{requests:[{...detail.requests[0],status:'DA_BO_SUNG'}]}])
    await assert.rejects(read({...detail,...change}),/INVALID/);
  await assert.rejects(application({},'../1','3'),/INVALID/);
});
const appointment={id:'4',submissionNumber:1,scheduledAt:date,location:'A1',completed:false};
const view={applicationId:'1',submissionNumber:1,stage:'DA_HEN',appointments:[appointment]};
test('lịch hẹn được đánh dấu lịch sử sau khi rút hoặc thay thế',async()=>{
  const read=v=>review(api(v,'so-duyet/1','review'),'1',1,v.stage==='DA_RUT');
  const rows=(await read({...view,appointments:[appointment,{...appointment,id:'3'}]})).appointments;
  assert.deepEqual(rows.map(x=>x.current),[true,false]);
  assert.equal((await read({...view,stage:'DA_RUT'})).appointments[0].current,false);
  await assert.rejects(review(api(view,'so-duyet/1','review'),'1',1,true),/INVALID/);
  for(const change of [{applicationId:'7'},{submissionNumber:2},{candidates:[]},{appointments:[{...appointment,note:'Nội bộ'}]}])
    await assert.rejects(read({...view,...change}),/INVALID/);
});
