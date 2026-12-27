import test from 'node:test';
import assert from 'node:assert/strict';
import * as model from '../src/features/mghp/signing/model.mjs';

test('uploaded PDF opens its document version before a signing request exists',()=>{
 assert.deepEqual(model.signingRowTarget({id:'20008',documentVersionId:'20008',signingRequestId:null,status:'not_prepared'}),
  {kind:'document',id:'20008'});
});

test('existing signing requests retain their request deep-link, including older list responses',()=>{
 assert.deepEqual(model.signingRowTarget({id:'81',documentVersionId:'20008',signingRequestId:'81',status:'prepared'}),
  {kind:'request',id:'81'});
 assert.deepEqual(model.signingRowTarget({id:'81',documentVersionId:'20008',status:'prepared'}),
  {kind:'request',id:'81'});
});

test('uploaded PDFs are clearly awaiting preparation and cannot be signed from that state',()=>{
 assert.equal(model.signingLabel({status:'not_prepared'}),'Chưa chuẩn bị ký');
 assert.equal(model.canSign({status:'not_prepared',allowedActions:['sign']}),false);
});
