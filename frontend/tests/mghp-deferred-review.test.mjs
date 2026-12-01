import test from 'node:test';import assert from 'node:assert/strict';
import {applicationStatusLabel} from '../src/features/mghp/presentation.mjs';
import {continuationPath,normalizeDeferred} from '../src/features/mghp/continuation/model.mjs';
test('DR-T02: deferred is visible only in published server projection',()=>{assert.equal(applicationStatusLabel({status:'approved',councilResult:'deferred'},'student'),'Chờ xét đợt sau');assert.notEqual(applicationStatusLabel({status:'approved',councilResult:null},'student'),'Chờ xét đợt sau');});
test('DR-T05: continuation is processing with a contextual label',()=>{assert.equal(applicationStatusLabel({status:'processing',continuation:true,targetRoundName:'Đợt 2'},'student'),'Đang xét tiếp tại Đợt 2');assert.equal(continuationPath('32'),'/mghp/minh-chung?ngu-canh=32');});
test('DR-T01: deferrals are a complete unambiguous evaluation list',()=>{assert.deepEqual(normalizeDeferred([{evaluationId:'8',reason:'  Chờ thêm  '}]),[{evaluationId:'8',reason:'Chờ thêm'}]);assert.throws(()=>normalizeDeferred([{evaluationId:'8',reason:' '}]),/lý do/i);assert.throws(()=>normalizeDeferred([{evaluationId:'8',reason:'Wait'},{evaluationId:'8',reason:'Wait'}]));});

import {ApiError} from '../src/shared/auth/auth-client.mjs';
import {decisionErrorMessage} from '../src/features/mghp/decisions/model.mjs';
test('DR wrong-semester guard tells staff the next valid action',()=>{assert.match(decisionErrorMessage(new ApiError(409,'CONTINUATION_SEMESTER_CONFLICT',[])),/đúng học kỳ/);});
