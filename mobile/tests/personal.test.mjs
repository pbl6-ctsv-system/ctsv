import test from 'node:test';
import assert from 'node:assert/strict';
import {getPersonal,listPersonal,writePersonal} from '../src/drl/personal.ts';

const base='/api/ctsv/drl/ca-nhan/phieu';
const stamp='2026-12-01T01:02:03Z';
const item={
  ballotId:'1',roundId:'2',semesterId:'3',roundCode:'D1',roundName:'Đợt 1',semesterName:null,
  semesterCode:null,roundStatus:'OPEN',extendedDeadline:true,selfConfirmed:false,selfConfirmedAt:null,
  classLockedAt:null,draftState:'SAVED',selfStartAt:stamp,effectiveSelfDeadline:'2026-12-10T00:00:00Z',
  selfTotal:null,classTotal:null,officeTotal:null,finalScore:null,lockedClassTotal:null,
  lockedClassScoreSource:null,classRating:null,finalRating:null,published:false,adjustmentReason:null,
  adjustedAt:null,allowedActions:['update','submit']
};
const collection={items:[item],page:{number:0,size:20,totalElements:1,totalPages:1},
  meta:{moduleCode:'DRL',scope:'CA_NHAN'},allowedActions:[]};
const criteria=[
  {criterionId:'6',criterionCode:'A',kind:'SCORING',displayOrder:1,content:'Nội dung',
    outlineLabel:null,maxScore:'5.00',parentCriterionId:null},
  {criterionId:'7',criterionCode:'B',kind:'GUIDANCE',displayOrder:2,content:'Hướng dẫn',
    outlineLabel:null,maxScore:null,parentCriterionId:'6'}
];
const detail={...item,form:{formVersionId:'4',formCode:'F',formVersion:1,title:'Mẫu',maxScore:'5.00',
  generalInstructions:null,groups:[{groupId:'5',name:'Nhóm',displayOrder:1,maxScore:'5.00',criteria}],
  ratingThresholds:[{minScore:'0.00',label:'Xếp loại'}]},
  studentName:null,studentCode:'0001',className:null,serverTime:stamp,draftTotal:'0.0',
  scores:[{criterionId:'6',selfScore:null}]};
const read=value=>({get:async()=>value});

test('list checks scope, lifecycle, pagination and never treats malformed data as empty',async()=>{
  const published={...item,roundStatus:'PUBLISHED',published:true,allowedActions:[]};
  const history={...collection,items:[published]};
  assert.deepEqual(await listPersonal({async get(path){
    assert.equal(path,base+'?roundLifecycle=HISTORY&page=0&size=20');
    return history;
  }},'HISTORY'),history);
  const empty={...collection,items:[],page:{number:0,size:20,totalElements:0,totalPages:0}};
  assert.deepEqual(await listPersonal(read(empty),'ACTIVE'),empty);
  for(const broken of [history,{...collection,meta:{moduleCode:'DRL',scope:'LOP'}},
    {...collection,items:[]},{...collection,items:[{...item,selfTotal:0}]},
    {...collection,page:{...collection.page,totalPages:2}}]){
    await assert.rejects(listPersonal(read(broken),'ACTIVE'));
  }
});

test('invalid IDs and pagination fail before dispatch',async()=>{
  let calls=0;
  const client={get:async()=>{calls++},write:async()=>{calls++}};
  for(const id of ['01','../1','0','9223372036854775808',1]){
    await assert.rejects(getPersonal(client,id));
    await assert.rejects(writePersonal(client,id,false,{scores:detail.scores}));
  }
  for(const args of [['DRAFT'],['ACTIVE',-1],['ACTIVE',2147483648],['ACTIVE',1,101]]){
    await assert.rejects(listPersonal(client,...args));
  }
  assert.equal(calls,0);
});

test('detail permits null labels and saved blank drafts, rejects cross-ballot data and inconsistent forms',async()=>{
  assert.deepEqual(await getPersonal({get:async path=>{
    assert.equal(path,base+'/1');
    return detail;
  }},'1'),detail);
  const damaged=[
    value=>value.ballotId='2',value=>value.scores=[],value=>value.scores.push(value.scores[0]),
    value=>value.scores[0].criterionId='7',value=>value.scores[0].selfScore='1.25',
    value=>value.form.groups[0].criteria[1].parentCriterionId='8',
    value=>value.form.groups[0].criteria[1].criterionId='6',
    value=>value.form.groups[0].criteria[0].maxScore='-1',
    value=>value.form.ratingThresholds[0].minScore='invalid',
    value=>value.serverTime=null,value=>value.draftState='HIDDEN'
  ];
  for(const mutate of damaged){
    const data=structuredClone(detail);
    mutate(data);
    await assert.rejects(getPersonal(read(data),'1'));
  }
});

test('draft and confirmation send only scoring fields, decimal strings unchanged and no concurrency header',async()=>{
  const calls=[];
  const client={async write(...args){calls.push(args);return {status:204,value:null,etag:null}}};
  const body={scores:[{criterionId:'6',selfScore:'2.35'},{criterionId:'8',selfScore:null}]};
  await writePersonal(client,'1',false,{studentId:'99',scores:body.scores.map(row=>({...row,classScore:'1.0'}))});
  await writePersonal(client,'1',true,body);
  assert.deepEqual(calls,[[base+'/1/nhap','PUT',body],[base+'/1/xac-nhan','POST',body]]);
  for(const scores of [[{criterionId:'6',selfScore:1}],[{criterionId:'6',selfScore:'2,35'}],
    [body.scores[0],body.scores[0]],[{criterionId:'6',selfScore:'2.351'}]]){
    await assert.rejects(writePersonal(client,'1',false,{scores}));
  }
  assert.equal(calls.length,2);
});

test('rescheduled hidden form preserves confirmation but must never expose draft fields',async()=>{
  const hidden={...detail,draftState:'HIDDEN',allowedActions:[],draftTotal:null,selfConfirmed:true,
    selfConfirmedAt:stamp,selfStartAt:'2026-12-05T00:00:00Z'};
  assert.deepEqual(await getPersonal(read(hidden),'1'),hidden);
  await assert.rejects(getPersonal(read({...hidden,draftTotal:'0.0'}),'1'));
  await assert.rejects(getPersonal(read({...hidden,scores:[{criterionId:'6',selfScore:'1.0'}]}),'1'));
});

test('unexpected success statuses and lost responses never trigger another write',async()=>{
  let calls=0;
  for(const status of [200,202,0]){
    await assert.rejects(writePersonal({async write(){
      calls++;
      if(!status)throw Error('offline');
      return {status,value:null};
    }},'1',true,{scores:detail.scores}));
  }
  assert.equal(calls,3);
});
