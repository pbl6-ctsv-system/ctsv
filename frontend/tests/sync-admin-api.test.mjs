import test from 'node:test';
import assert from 'node:assert/strict';
import * as pending from '../src/features/sync/syncPendingCommand.ts';

test('pending dispatch binds account, parent, intent and expiration without persisting content', async()=>{
  const request={path:'/goi',body:{scope:'CUSTOM',resources:['units'],reason:'sensitive reason'}};
  const ticket=await pending.issue('alice',request);
  assert.match(ticket.key,/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
  assert.doesNotMatch(JSON.stringify(ticket),/sensitive|alice|units|goi/);
  assert.equal(await pending.matches(ticket,'alice',request),true);
  assert.equal(await pending.matches(ticket,'bob',request),false);
  assert.equal(await pending.matches(ticket,'alice',{...request,path:'/goi/other/chay-lai'}),false);
  assert.equal(await pending.matches(ticket,'alice',{...request,body:{reason:'other'}}),false);
  assert.equal(await pending.matches({...ticket,expires:Date.now()-1},'alice',request),false);
  assert.ok(ticket.expires<=Date.now()+1800000);
  assert.notEqual((await pending.issue('alice',request)).key,ticket.key);
});
