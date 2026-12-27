import test from 'node:test';import assert from 'node:assert/strict';
import {buildNavigationGroups,flattenNavItems,resolveAppRoute} from '../src/app/navigation/area-model.ts';
function state(platformPermissions){return {status:'ready',snapshot:{authzRevision:'c1-u1',identity:{userId:'1',studentId:null,staffId:null},authFunctions:['ctsv.access'],platformPermissions,managementPermissions:{},contextualAreas:{},degradedModules:[]},errorCode:null,refreshErrorCode:null};}
test('Support permission is retained but no longer opens an Admin UI screen',()=>{
 const s=state(['ctsv.signing.support']);const items=flattenNavItems(buildNavigationGroups([],s,null));
 assert.deepEqual(items.filter(i=>i.id.startsWith('platform-signing')),[]);
 assert.equal(resolveAppRoute('/quan-tri/ky-so/su-co',[],s,null).kind,'missing');
 assert.equal(resolveAppRoute('/quan-tri/ky-so/chung-thu',[],s,null).kind,'missing');
});
test('Auth admin or CTSV role admin alone does not imply signing support',()=>{
 for(const s of [state([]),state(['ctsv.roles.manage'])]){
  assert.equal(resolveAppRoute('/quan-tri/ky-so/su-co',[],s,{functions:[{code:'auth.accounts.manage',active:true}]}).kind,'missing');
  assert.equal(flattenNavItems(buildNavigationGroups([],s,null)).some(i=>i.id.startsWith('platform-signing')),false);
 }
});
