import test from 'node:test';
import assert from 'node:assert/strict';
import {AccessStore} from '../src/auth/access-store.ts';

const self = '/api/xac-thuc/toi';
const rights = '/api/ctsv/nen-tang/toi/quyen-han';

test('discard a probe after degradation even if the catalog revision stays the same',async()=>{
  const {store,client,advance}=setup();
  await store.load();
  const previous=store.getState().rights;
  assert.equal(store.isCurrent(previous),true);
  client.next=()=>({...snapshot(),degradedModules:['DRL']});
  await store.load('focus');
  assert.equal(store.isCurrent(previous),false);
  const updated=store.getState().rights;
  advance(30001);
  client.next=()=>{client.accountId=null;client.onInvalidated();throw {status:401}};
  await store.load('focus');
  assert.equal(store.isCurrent(updated),false);
  assert.equal(store.getState().status,'signedOut');
});
const snapshot = (revision='r1',studentId='12') => ({
  authzRevision:revision,identity:{userId:'7',studentId,staffId:null},
  authFunctions:['ctsv.access'],platformPermissions:[],contextualAreas:{},degradedModules:[]
});
function setup(){
  let time=0;
  const calls=[];
  const client={
    accountId:'account-a',
    async get(path){
      calls.push(path);
      if(path===self)return {accountId:client.accountId,username:'test',active:true};
      assert.equal(path,rights);
      return client.next();
    },
    next:()=>snapshot()
  };
  const store=new AccessStore(client,()=>time);
  const notify=(revision,action='NONE',path='/api/ctsv/drl/ca-nhan/phieu')=>
    client.onResponse({revision,action,path,status:action==='NONE'?200:403});
  return {store,client,calls,notify,advance:ms=>time+=ms};
}

test('bootstraps identity and rights once, without treating Foundation userId as Auth accountId',async()=>{
  const {store,calls,notify}=setup();
  await Promise.all([store.load(),store.load()]);
  assert.deepEqual(calls,[self,rights]);
  assert.equal(store.getState().status,'ready');
  assert.equal(store.getState().profile.accountId,'account-a');
  notify('r1');
  notify('r2','RELOAD_CAPABILITIES',rights);
  assert.equal(calls.length,2);
});

test('foreground, revision mismatch and mandatory reload coalesce, throttle independently',async()=>{
  const {store,calls,notify,advance,client}=setup();
  await store.load();
  const next=Promise.withResolvers();
  client.next=()=>next.promise;
  notify('r2');
  notify('r2');
  const pending=store.load('focus');
  next.resolve(snapshot('r2'));
  await pending;
  assert.equal(store.getState().rights.authzRevision,'r2');
  assert.equal(calls.filter(p=>p===rights).length,2);
  await store.load('focus');
  const baseline=calls.length;
  await store.load('focus');
  assert.equal(calls.length,baseline);
  await store.load('required');
  await store.load('required');
  assert.equal(calls.length,baseline+1);
  advance(5000);
  await store.load('required');
  assert.equal(calls.length,baseline+2);
  advance(25000);
  await store.load('focus');
  assert.equal(calls.length,baseline+3);
});

test('a stale bootstrap cannot replace the next account or hide its pending state',async()=>{
  const {store,client}=setup();
  const old=Promise.withResolvers();
  client.next=()=>old.promise;
  const pending=store.load();
  await new Promise(resolve=>setImmediate(resolve));
  client.onInvalidated();
  assert.equal(store.getState().status,'signedOut');
  client.accountId='account-b';
  client.next=()=>snapshot('new');
  await store.load();
  old.resolve(snapshot('old'));
  await pending;
  assert.equal(store.getState().profile.accountId,'account-b');
  assert.equal(store.getState().rights.authzRevision,'new');
});

test('loss of access clears private data, errors are retryable and unsupported identities are denied',async()=>{
  const {client,store}=setup();
  await store.load();
  for(const [status,expected] of [[403,'denied'],[0,'error'],[503,'error']]){
    client.next=()=>{throw {status,code:status===403?'CTSV_ACCESS_DENIED':'NETWORK_ERROR'}};
    await store.load();
    assert.deepEqual(store.getState(),{status:expected});
    client.next=()=>snapshot();
    await store.load();
    assert.equal(store.getState().status,'ready');
  }
  client.next=()=>snapshot('r2',null);
  await store.load();
  assert.deepEqual(store.getState(),{status:'denied'});
});

test('does not expose a different profile, or call bootstrap without a session',async()=>{
  const {client,store,calls}=setup();
  client.accountId=null;
  await store.load();
  assert.equal(calls.length,0);
  client.accountId='a';
  client.get=async()=>({accountId:'b',active:true,username:'test'});
  await store.load();
  assert.deepEqual(store.getState(),{status:'error'});
});
