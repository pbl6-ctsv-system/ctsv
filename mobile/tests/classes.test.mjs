import test from 'node:test';
import assert from 'node:assert/strict';
import * as classes from '../src/drl/classes.ts';

const at='2026-12-01T12:00:00Z';
const root='/api/ctsv/drl/lop/lop-dot';
const item=(id='1',changes={})=>({
  classRoundId:id,roundId:'2',readRoles:['lop_truong'],classCode:'A',className:null,roundCode:'R',
  roundName:'Đợt 1',semesterCode:null,semesterName:null,roundStatus:'OPEN',selfStartAt:at,commonSelfDeadline:at,
  classStartAt:at,classDeadline:at,classLockedAt:null,publishedAt:null,handover:null,studentCount:24,
  selfConfirmedCount:11,classScoredCount:null,expiredUnconfirmedCount:null,completedCount:null,blockerCount:null,
  scoreVisible:false,serverTime:at,...changes,
});
const page=(items,number=0,totalElements=items.length)=>({
  items,page:{number,size:20,totalElements,totalPages:Math.ceil(totalElements/20)},
  meta:{moduleCode:'DRL',scope:'LOP'},allowedActions:[],
});
const api=data=>({get:async()=>data});

test('duyệt đủ trang, không lẫn lớp chỉ có quyền GVCN',async()=>{
  const first=Array.from({length:20},(_,i)=>item(String(i+1),{readRoles:['gvcn']}));
  const calls=[];
  const rows=await classes.listClasses({get:async path=>{
    calls.push(path);
    return calls.length===1?page(first,0,21):page([item('21',{readRoles:['gvcn','lop_truong']})],1,21);
  }},'ACTIVE');
  assert.deepEqual(calls,[0,1].map(n=>root+'?roundLifecycle=ACTIVE&page='+n+'&size=20'));
  assert.deepEqual(rows.map(c=>c.classRoundId),['21']);
});

const handover={dossierCreatedAt:at,submittedAt:null,facultySignedAt:null,advisorMinutes:null,advisorSummary:null,
  leaderMinutes:'SIGNED',leaderSummary:'PENDING_SAVE'};
const visible=item('1',{scoreVisible:true,classScoredCount:7,expiredUnconfirmedCount:3,completedCount:0,blockerCount:3,handover});
test('đổi phân công chỉ còn GVCN sẽ chặn roster kể cả khi revision không đổi',async()=>{
  const calls=[];
  await assert.rejects(classes.currentRoster({get:async path=>{
    calls.push(path);return {...visible,readRoles:['gvcn']};
  }},visible,'ALL','',0),{status:403});
  assert.deepEqual(calls,[root+'/1']);
});
test('kiểm quyền LT trên từng lần đọc, không nhận lớp sai, dữ liệu không hợp lệ hoặc hồ sơ trước mốc',async()=>{
  const detail=await classes.getClass(api({...visible,scores:['private']}),'1');
  assert.deepEqual(detail,visible);
  for(const data of [item('2'),item('1',{readRoles:['gvcn']}),item('1',{readRoles:undefined}),item('1',{handover}),
    item('1',{classScoredCount:0}),{...visible,handover:{...handover,dossierCreatedAt:null,submittedAt:at}},
    {...visible,handover:{...handover,leaderSummary:'NOT_SIGNED'}},item('1',{selfConfirmedCount:25})]){
    await assert.rejects(classes.getClass(api(data),'1'));
  }
  for(const data of [page([item('1',{readRoles:[]})]),page([item('1',{readRoles:['other']})]),page([item('1',{handover})]),
    page([item(),item()]),page([item('1',{roundStatus:'PUBLISHED'})]),page([],0,1),{...page([]),meta:{moduleCode:'DRL',scope:'CA_NHAN'}}]){
    await assert.rejects(classes.listClasses(api(data),'ACTIVE'));
  }
  const published=item('2',{roundStatus:'PUBLISHED',publishedAt:at});
  assert.deepEqual(await classes.listClasses(api(page([published])),'HISTORY'),[published]);
});

const student={ballotId:'71',classRoundId:'1',studentName:null,studentCode:'001',selfConfirmed:false,
  selfConfirmedAt:null,effectiveSelfDeadline:at,extendedDeadline:false,classScored:null,classScoredAt:null,blockingReasons:[]};
test('lọc roster trong lớp được giao, ẩn điểm và nháp, chặn filter trước khung lớp',async()=>{
  const calls=[];
  const client={get:async path=>{calls.push(path);return page([{...student,selfScore:'1.0',draftState:'SAVED',scores:[],classTotal:null}])}};
  assert.deepEqual(await classes.roster(client,item(),'WAITING_SELF','  001 & 02 ',0),pageResult(student));
  assert.equal(calls[0],root+'/1/phieu?page=0&size=20&status=WAITING_SELF&keyword=001%20%26%2002');
  for(const args of [[item(),'BLOCKING','',0],[item(),'CLASS_SAVED','',0],[item(),'WAITING_CLASS','',0],
    [item(),'ALL','a'.repeat(201),0],[item(),'ALL','',-1],[item('../1'),'ALL','',0],[visible,'OTHER','',0],
    [{...visible,readRoles:['gvcn']},'ALL','',0]])await assert.rejects(classes.roster(client,...args));
  assert.equal(calls.length,1);
});
function pageResult(row){return {items:[row],page:page([row]).page}}

test('không trộn lớp, không đưa trạng thái chấm sớm, giữ tiến độ và blocker sau mốc',async()=>{
  for(const row of [{...student,classRoundId:'2'},{...student,classScored:false},{...student,blockingReasons:['CLASS_SCORE_MISSING']}]){
    await assert.rejects(classes.roster(api(page([row])),item(),'ALL','',0));
  }
  const scored={...student,classScored:false,selfConfirmed:true,selfConfirmedAt:at,blockingReasons:['CLASS_SCORE_MISSING']};
  const result=await classes.roster(api(page([{...scored,selfTotal:'5.0',draftTotal:'9.0',classTotal:'2.0'}])),visible,'BLOCKING','',0);
  assert.deepEqual(result,pageResult(scored));
  await assert.rejects(classes.roster(api(page([scored,scored])),visible,'ALL','',0));
});
