import test from 'node:test';import assert from 'node:assert/strict';
import {mghpManagementMenus,mghpLegacyTarget} from '../src/features/mghp/api/navigation.mjs';
test('CV, PP/PHT and Admin menus follow effective permissions',()=>{
 const labels=permissions=>mghpManagementMenus.filter(m=>!m.hideFromNavigation&&m.requiredPermissions.some(p=>permissions.includes(p))).map(m=>m.view);
 // The approved round workspace is now the entry for permitted tabs, including signing-only users.
 assert.deepEqual(labels(['mghp.signing.read','mghp.report.summary','mghp.notification.read']),['rounds','statistics','inbox']);
 assert.deepEqual(labels(['ctsv.signing.support']),[]);
 assert.ok(labels(['mghp.record.read']).includes('evidence'));assert.ok(labels(['mghp.record.read']).includes('rounds'));
 assert.ok(mghpManagementMenus.find(m=>m.view==='evaluations').requiredPermissions.includes('mghp.record.read'));
});
test('Legacy deep links retain dossier/round query without mounting an old permission probe',()=>{
 const snapshot={managementPermissions:{MGHP:['mghp.record.read','mghp.round.read']}};
 assert.equal(mghpLegacyTarget('/mghp/tiep-nhan-ho-so?ho-so=30051',snapshot),'/quan-ly/mghp/tiep-nhan-ho-so?ho-so=30051');
 assert.equal(mghpLegacyTarget('/mghp/dot-xet?dot-xet=2',snapshot),'/quan-ly/mghp/dot-xet?dot-xet=2');
 assert.equal(mghpLegacyTarget('/mghp/dot-xet?dot-xet=2',{}),'/ca-nhan/mghp/dot-xet?dot-xet=2');
});
test('Personal dossier URLs never silently become all-student management URLs',()=>{
 assert.equal(mghpLegacyTarget('/mghp/ho-so?ho-so=5',{managementPermissions:{MGHP:['mghp.record.read']}}),'/ca-nhan/mghp/ho-so?ho-so=5');
 assert.equal(mghpLegacyTarget('/mghp/ket-qua-cua-toi',{}),'/ca-nhan/mghp/ket-qua');
});
test('Unrelated modules keep the team routing and old grant editor leads to canonical Admin',()=>{
 assert.equal(mghpLegacyTarget('/shcn/dot-sinh-hoat',{}),null);
 assert.equal(mghpLegacyTarget('/quan-tri/phan-quyen-mghp',{}),'/quan-tri/phan-quyen');
});
