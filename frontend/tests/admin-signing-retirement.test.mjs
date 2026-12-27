import test from 'node:test';
import assert from 'node:assert/strict';
import {buildNavigationGroups,flattenNavItems,resolveAppRoute} from '../src/app/navigation/area-model.ts';
import {isAdminPermissionVisible,toggleVisibleTemplateCodes} from '../src/features/foundation/authz/permissionVisibility.mjs';

const state={status:'ready',snapshot:{authzRevision:'c1-u1',identity:{userId:'1',studentId:null,staffId:null},authFunctions:['ctsv.access'],platformPermissions:['ctsv.signing.support','ctsv.roles.manage'],managementPermissions:{},contextualAreas:{},degradedModules:[]}};
test('Admin navigation and direct UI links no longer open signing support or certificates',()=>{
 const items=flattenNavItems(buildNavigationGroups([],state,null));
 assert.equal(items.some(item=>item.path.startsWith('/quan-tri/ky-so')),false);
 assert.ok(items.some(item=>item.path==='/quan-tri/phan-quyen'));
 for(const path of ['/quan-tri/ky-so','/quan-tri/ky-so/su-co','/quan-tri/ky-so/chung-thu'])assert.equal(resolveAppRoute(path,[],state,null).kind,'missing');
});
test('hidden technical permission is absent from presentation, but other permissions remain',()=>{
 assert.equal(isAdminPermissionVisible('ctsv.signing.support'),false);
 for(const code of ['ctsv.roles.manage','ctsv.users.manage','mghp.signing.sign'])assert.equal(isAdminPermissionVisible(code),true);
});
test('toggle all visible permissions preserves both granted and ungranted hidden permissions',()=>{
 const permissions=[{permissionCode:'ctsv.roles.manage',locked:true},{permissionCode:'ctsv.users.manage',locked:false},{permissionCode:'ctsv.signing.support',locked:false}];
 const granted=new Set(['ctsv.roles.manage','ctsv.users.manage','ctsv.signing.support']);
 assert.deepEqual(new Set(toggleVisibleTemplateCodes(permissions,granted)),new Set(['ctsv.roles.manage','ctsv.signing.support']));
 assert.deepEqual(new Set(toggleVisibleTemplateCodes(permissions,new Set(['ctsv.roles.manage']))),new Set(['ctsv.roles.manage','ctsv.users.manage']));
 assert.deepEqual(new Set(toggleVisibleTemplateCodes(permissions,new Set(['ctsv.roles.manage','ctsv.signing.support']))),granted);
 assert.deepEqual(granted,new Set(['ctsv.roles.manage','ctsv.users.manage','ctsv.signing.support']));
});
