import test from 'node:test';
import assert from 'node:assert/strict';
import * as model from '../src/features/sync/syncAdminModel.ts';
import { fixture } from '../e2e/sync-admin-stub.mjs';

test('filter finds names without accents, preserves current errors even with a readable checkpoint', () => {
  const { resources } = fixture();
  const staff = resources.find(r=>r.resource==='staff');
  staff.status = 'TRANSIENT_ERROR';
  staff.lastError = {errorCode:'EXPORT_EXPIRED'};
  assert.deepEqual(model.filterResources(resources,'CAN BO','attention'),[staff]);
  assert.equal(model.filterResources(resources,'','READY').length,24);
  assert.equal(model.filterResources(resources,'','attention').length,3);
});
test('switching tabs preserves explicit group. Unknown tabs and malformed identifiers never become paths',()=>{
  assert.deepEqual(model.locationOf('/quan-tri/dong-bo?tab=bad&groupId=../x'),{tab:'resources',groupId:''});
  const id='1c3767fc-a353-4975-af98-1df78e7d79d1';
  const url=model.syncUrl('history',id);
  assert.deepEqual(model.locationOf(url),{tab:'history',groupId:id});
});

test('commands use DAG order and validate trimmed reasons including NUL, limits and empty selection',()=>{
  const { resources }=fixture();
  assert.deepEqual(resources.find(r=>r.resource==='programs').parents,['units','plans','national-majors']);
  assert.deepEqual(resources.find(r=>r.resource==='course-sections').parents,['plans','staff','courses']);
  assert.equal(model.nameOf('course-sections'),'Lớp học phần');
  assert.deepEqual([...new Set(resources.map(r=>r.domain))].map(d=>resources.filter(r=>r.domain===d).length),[8,7,8,4]);
  const make=(reason,selected=['staff','units'])=>model.command(resources,{scope:'CUSTOM',selected},reason);
  assert.deepEqual(make(' 12345 '),{path:'/goi',body:{scope:'CUSTOM',resources:['units','staff'],reason:'12345'}});
  for(const v of [' 1234 ','bad\0reason','x'.repeat(501)]) assert.throws(()=>make(v));
  assert.equal(make('x'.repeat(500)).body.reason.length,500);
  for(const invalid of [[],['staff','staff'],['bad']]) assert.throws(()=>make('hello',invalid));
  assert.deepEqual(model.command(resources,{scope:'ALL'},'abcde').body,{scope:'ALL',reason:'abcde'});
  assert.equal(make('abcde',resources.map(r=>r.resource)).body.resources.length,27);
  assert.throws(()=>make('abcde',['internal-majors']));
  const extra=[...resources,{...resources[0],resource:'extra'}];
  assert.throws(()=>model.command(extra,{scope:'CUSTOM',selected:extra.map(r=>r.resource)},'abcde'),/27/);
});
test('retry sends only the reason and retains failed parent, not successful items in preview',()=>{
  const { resources }=fixture();
  const parent={groupId:'bd000000-0000-4000-8000-000000000000',status:'PARTIAL',retryable:true,
    items:[{resource:'classes',status:'SUCCESS'},{resource:'class-advisors',status:'FAILED'}]};
  const intent={scope:'RETRY',parent};
  assert.deepEqual(model.preview(resources,intent).map(r=>r.resource),['class-advisors']);
  assert.deepEqual(model.command(resources,intent,'Again'),{path:'/goi/'+parent.groupId+'/chay-lai',body:{reason:'Again'}});
  assert.equal(model.canRetry({...parent,retryable:false}),false);
  assert.equal(model.canRetry({...parent,status:'RUNNING'}),false);
  assert.equal(model.canRetry({...parent,status:'INTERRUPTED'}),true);
  assert.equal(model.canRetry({...parent,status:'SUCCESS'}),false);
});
test('overlap blocks only participating resources and disjoint running groups stay selectable',()=>{
  const { resources }=fixture();
  resources[0].activeGroupId='active';
  assert.equal(model.overlap(resources),true);
  assert.equal(model.overlap(resources.slice(1)),false);
  assert.deepEqual(model.unreadyParents(resources,[resources.find(r=>r.resource==='staff')]),['units']);
});

test('external parents include ancestors and mismatched epochs',()=>{
  const {resources}=fixture();
  const advisor=resources.find(r=>r.resource==='class-advisors');
  resources[0].dirty=true;
  assert.deepEqual(model.unreadyParents(resources,[advisor]),['units']);
  resources[0].dirty=false;
  resources[0].checkpoint.sourceEpoch='different';
  assert.ok(model.unreadyParents(resources,[advisor]).includes('staff'));
});
test('labels show Vietnamese time and month regardless of browser timezone',()=>{
  assert.equal(model.time('2026-12-12T22:05:44Z',true),'05:05:44 · 13/12');
  assert.equal(model.clockTime('2026-12-12T22:05:44Z'),'05:05');
  assert.equal(model.clockTime(null),'—');
});

test('tuition inputs must be selected together and preserve raw source resource identities',()=>{
 const {resources}=fixture();
 assert.deepEqual(model.singleResources('tuition-due-lines'),['tuition-paid-lines','tuition-due-lines']);
 assert.deepEqual(model.singleResources('units'),['units']);
 assert.throws(()=>model.command(resources,{scope:'CUSTOM',selected:['tuition-paid-lines']},'Sync tuition'),/Chọn cả/);
 assert.deepEqual(model.command(resources,{scope:'CUSTOM',selected:['tuition-due-lines','tuition-paid-lines']},'Sync tuition').body.resources,['tuition-paid-lines','tuition-due-lines']);
});

test('explanation covers all public item error codes and toggleSelection pairs tuition inputs cleanly', async()=>{
  const fallback='Kiểm tra trạng thái nguồn và lịch sử trước khi thử lại.';
  for (const code of [
    'PARENT_MISSING','PARENT_FAILED','EXPORT_CAPACITY_EXCEEDED','SOURCE_EPOCH_CHANGED',
    'SOURCE_LINEAGE_INVALID','NORMALIZATION_FAILED','INTERRUPTED','EXPORT_LIMIT_EXCEEDED',
    'SYNC_NOT_READY','STALE_WORKER','SYNC_BUSY','INVALID_SERVICE_KEY','SERVICE_FORBIDDEN',
    'BASELINE_CONFIRMATION_SCOPE_CHANGED','INVALID_REQUEST',
  ]) {
    const msg=model.explanation(code);
    assert.ok(msg.length>10,code);
    assert.notEqual(msg,fallback,code+' should not fall back to generic explanation');
  }
  assert.deepEqual(model.toggleSelection(['units'],'tuition-paid-lines',true),['units','tuition-paid-lines','tuition-due-lines']);
  assert.deepEqual(model.toggleSelection(['units','tuition-paid-lines'],'tuition-due-lines',true),['units','tuition-paid-lines','tuition-due-lines']);
  assert.deepEqual(model.toggleSelection(['units','tuition-paid-lines','tuition-due-lines'],'tuition-paid-lines',false),['units']);
  assert.deepEqual(model.toggleSelection(['units'],'staff',true),['units','staff']);
  assert.deepEqual(model.toggleSelection(['units','staff'],'units',false),['staff']);

  const base={activeGroups:[{groupId:'g1'}],latestGroup:{groupId:'g1'},readiness:{runningCount:1},
    resources:[{resource:'staff',status:'RUNNING',activeGroupId:'g1'}]};
  assert.equal(model.pollOverview(base,'g1'),0);
  assert.equal(model.pollOverview(base,''),0);
  assert.equal(model.pollOverview(base,'g1',true),10000);
  assert.equal(model.pollOverview({...base,resources:[...base.resources,{resource:'units',status:'RUNNING',activeGroupId:null}]},'g1'),10000);
  assert.equal(model.pollOverview({...base,activeGroups:[{groupId:'g1'},{groupId:'g2'}]},'g1'),10000);
  assert.equal(model.pollOverview({activeGroups:[],latestGroup:null,readiness:{runningCount:1}},''),10000);
});
