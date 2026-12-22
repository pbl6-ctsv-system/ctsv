import test from 'node:test';import assert from 'node:assert/strict';
import {buildNavigationGroups,flattenNavItems,resolveAppRoute} from '../src/app/navigation/area-model.ts';
function state(platformPermissions){return {status:'ready',snapshot:{authzRevision:'c1-u1',identity:{userId:'1',studentId:null,staffId:null},authFunctions:['ctsv.access'],platformPermissions,managementPermissions:{},contextualAreas:{},degradedModules:[]},errorCode:null,refreshErrorCode:null};}
test('Support permission shows two technical screens without any MGHP management area',()=>{
 const s=state(['ctsv.signing.support']);const items=flattenNavItems(buildNavigationGroups([],s,null));
 assert.deepEqual(items.filter(i=>i.id.startsWith('platform-signing')).map(i=>i.path),['/quan-tri/ky-so/chung-thu','/quan-tri/ky-so/su-co']);
 assert.equal(resolveAppRoute('/quan-tri/ky-so/su-co',[],s,null).page,'signing-support');
 assert.equal(resolveAppRoute('/quan-tri/ky-so/chung-thu',[],s,null).page,'signing-certificates');
});
test('Auth admin or CTSV role admin alone does not imply signing support',()=>{
 for(const s of [state([]),state(['ctsv.roles.manage'])]){
  assert.equal(resolveAppRoute('/quan-tri/ky-so/su-co',[],s,{functions:[{code:'auth.accounts.manage',active:true}]}).kind,'denied');
  assert.equal(flattenNavItems(buildNavigationGroups([],s,null)).some(i=>i.id.startsWith('platform-signing')),false);
 }
});
