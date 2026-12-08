import test from 'node:test';
import assert from 'node:assert/strict';
import {navigationSections,visibleNavigation} from '../src/app/navigation/modules.mjs';
import {flattenNavigation,searchNavigation,workspacePresentation,breadcrumbFor} from '../src/app/navigation/role-ui.mjs';
test('sidebar and search preserve exactly the granted navigation entries for every role',()=>{
 for(const access of [{student:true},{mghpSpecialist:true,mghpSigning:true},{ctsvRoleAdmin:true,mghpSigningAdmin:true},{mghpSigning:true,mghpLeadershipReports:true}]){
  const sections=navigationSections([],access),actual=flattenNavigation(sections);
  assert.deepEqual(actual.map(x=>x.id).sort(),visibleNavigation([],access).map(x=>x.id).sort());
  assert.equal(new Set(actual.map(x=>x.path)).size,actual.length);
 }
});
test('accentless search uses only permitted routes and does not invent a module',()=>{
 const allowed=flattenNavigation(navigationSections([],{student:true}));
 assert(searchNavigation(allowed,'bo sung').some(x=>x.path==='/mghp/minh-chung'));
 assert.equal(searchNavigation(allowed,'quản trị tài khoản').length,0);
 assert.equal(searchNavigation(allowed,'nonexistent').length,0);
 assert(!allowed.some(x=>x.path.startsWith('/drl/')));
});
test('workspace display is presentation only and multi-role users retain every entry',()=>{
 const admin=flattenNavigation(navigationSections([{code:'auth.accounts.manage',active:true}],{ctsvRoleAdmin:true,mghpSigningAdmin:true}));
 assert.equal(workspacePresentation(admin).kind,'admin');
 const mixed=flattenNavigation(navigationSections([],{student:true,mghpSpecialist:true}));
 assert.equal(workspacePresentation(mixed).kind,'staff');assert(mixed.some(x=>x.id==='mghp-applications'));
 const leader=flattenNavigation(navigationSections([],{mghpSigning:true,mghpLeadershipReports:true}));assert.equal(workspacePresentation(leader).kind,'leader');
});
test('breadcrumb points to visible current route and home remains available',()=>{
 const entries=flattenNavigation(navigationSections([],{mghpSpecialist:true}));
 assert.equal(breadcrumbFor(entries,'/mghp/tiep-nhan-ho-so').at(-1),'Tiếp nhận & bổ sung hồ sơ');
 assert.deepEqual(breadcrumbFor(entries,'/'),['Tổng quan']);
 assert.deepEqual(breadcrumbFor(entries,'/quan-tri/tai-khoan'),['Nội dung']);
});
