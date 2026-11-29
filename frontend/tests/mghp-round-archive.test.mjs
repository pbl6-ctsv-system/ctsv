import test from 'node:test';import assert from 'node:assert/strict';
import {archiveLocation,archiveHref,archiveEnabled,ARCHIVE_TABS,archiveError} from '../src/features/mghp/configuration/archive/model.mjs';
test('only completed specialist rounds expose four archive functions',()=>{
 assert.equal(archiveEnabled({status:'completed'},true),true);
 for(const status of ['draft','open','closed'])assert.equal(archiveEnabled({status},true),false);
 assert.equal(archiveEnabled({status:'completed'},false),false);assert.equal(ARCHIVE_TABS.length,4);
});
test('round and tab survive URL refresh; malformed and cross round params cannot leak filters',()=>{
 const href=archiveHref('20051',{tab:'applications',status:'selected',q:'Nguyễn & A',page:2});
 assert.deepEqual(archiveLocation('20051',href),{tab:'applications',status:'selected',q:'Nguyễn & A',page:2,applicationId:''});
 assert.deepEqual(archiveLocation('20052',href),{tab:'overview',status:'all',q:'',page:0,applicationId:''});
 assert.equal(archiveLocation('20051','?archiveRound=20051&archiveTab=invalid&archivePage=-1').tab,'overview');
});
test('updates preserve unrelated navigation params and use bounded page',()=>{
 const href=archiveHref('1',{tab:'history',status:'all',q:'',page:3},'?route=mghp-rounds');assert.match(href,/route=mghp-rounds/);
 assert.equal(archiveLocation('1','?archiveRound=1&archivePage=999999999999999999').page,0);
});
test('state and authorization failures explain next valid action without exposing internal data',()=>{
 assert.match(archiveError({code:'ROUND_STATE_CONFLICT'}),/hoàn tất/);
 assert.match(archiveError({code:'FORBIDDEN'}),/quyền/);
 assert.doesNotMatch(archiveError(new Error('SQL password=secret')),/secret|SQL/);
});
test('policy filter survives refresh and a drilldown can explicitly clear it',()=>{
 const href=archiveHref('1',{tab:'applications',status:'selected',q:'',page:2,policyCode:'M2'});
 assert.equal(new URLSearchParams(href).get('archivePolicy'),'M2');
 assert.equal(new URLSearchParams(archiveHref('1',{tab:'applications',status:'selected',q:'',page:0,policyCode:''},href)).has('archivePolicy'),false);
});
