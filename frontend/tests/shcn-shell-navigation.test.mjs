import test from 'node:test';
import assert from 'node:assert/strict';
import {loadShcnNavigation,hasShcnNavigation,shouldLoadShcnNavigation} from '../src/features/shcn/model/navigation.mjs';
import {visibleNavigation} from '../src/app/navigation/modules.mjs';

const signal=()=>new AbortController().signal;
const functions=(...codes)=>codes.map(code=>({code,active:true}));
const noProbe=()=>assert.fail('Unrelated users must not issue SHCN requests');
const probes=overrides=>({rounds:noProbe,faculty:noProbe,consolidated:noProbe,...overrides});

test('SHCN-SHELL-10 MGHP-only and inactive SHCN accounts do not start the compatibility loader',()=>{
 for(const permissions of [[],functions('ctsv.access','mghp.round.read'),[{code:'shcn.dot.read',active:false}]]){
  assert.equal(shouldLoadShcnNavigation(permissions,null),false);
 }
});

test('SHCN-SHELL-11 verified students and active SHCN profiles retain backend capability discovery',()=>{
 assert.equal(shouldLoadShcnNavigation([], '20021'),true);
 assert.equal(shouldLoadShcnNavigation(functions('shcn.dot.read'),null),true);
 assert.equal(shouldLoadShcnNavigation(functions('shcn.lichHop.readOwn'),null),true);
});

test('SHCN-SHELL-12 a revoked schedule permission or cleared student identity stops discovery',()=>{
 assert.equal(shouldLoadShcnNavigation([{code:'shcn.lichHop.readOwn',active:false}],null),false);
 assert.equal(shouldLoadShcnNavigation([],null),false);
});

test('SHCN-SHELL-01 deputy with an empty new AUTHZ snapshot retains server-confirmed round menu',async()=>{
 let calls=0;const result=await loadShcnNavigation(functions('shcn.dot.read'),probes({rounds:async()=>{calls++;return {read:true,error:false,sessionEnded:false};}}),signal());
 assert.deepEqual(result.items.map(i=>i.path),['/shcn/dot-sinh-hoat']);assert.equal(calls,1);assert.equal(result.error,false);
});
test('SHCN-SHELL-02 IAM permission alone does not expose a denied or removed business scope',async()=>{
 const result=await loadShcnNavigation(functions('shcn.dot.read'),probes({rounds:async()=>({read:false,error:false,sessionEnded:false})}),signal());assert.deepEqual(result.items,[]);assert.equal(result.error,false);
});
test('SHCN-SHELL-03 all existing SHCN pages require their own successful backend read',async()=>{
 const result=await loadShcnNavigation(functions('shcn.dot.prepare','shcn.phanCongKhoa.read','shcn.phanCongTongHop.confirm'),probes({rounds:async()=>({read:true}),faculty:async()=>({khoa:[{duocDoc:true,duocLapNhap:false}]}),consolidated:async()=>({read:true})}),signal());
 assert.deepEqual(result.items.map(i=>i.path),visibleNavigation([],{shcnRoundRead:true,shcnFacultyRead:true,shcnConsolidatedRead:true}).filter(i=>i.feature==='shcn').map(i=>i.path));
});
test('SHCN-SHELL-04 unrelated and inactive profiles make zero legacy requests',async()=>{
 for(const f of [[],functions('auth.accounts.manage','ctsv.access'),functions('drl.round.read'),functions('shcn.lichHop.readOwn'),[{code:'shcn.dot.read',active:false}]]){
  assert.equal(hasShcnNavigation(f),false);assert.deepEqual((await loadShcnNavigation(f,probes({}),signal())).items,[]);
 }
 assert.equal(hasShcnNavigation(functions('shcn.dot.read')),true);
});
test('SHCN-SHELL-05 unrelated failed lookup cannot remove a confirmed round menu',async()=>{
 const result=await loadShcnNavigation(functions('shcn.dot.read','shcn.phanCongKhoa.read'),probes({rounds:async()=>({read:true}),faculty:async()=>{throw Object.assign(new Error('unavailable'),{status:503});}}),signal());
 assert.deepEqual(result.items.map(i=>i.path),['/shcn/dot-sinh-hoat']);assert.equal(result.error,true);
});
test('SHCN-SHELL-06 a normal 403 is a denied scope, not a transport failure',async()=>{
 const result=await loadShcnNavigation(functions('shcn.phanCongKhoa.read'),probes({faculty:async()=>{throw Object.assign(new Error('denied'),{status:403});}}),signal());assert.deepEqual(result.items,[]);assert.equal(result.error,false);
});
test('SHCN-SHELL-07 a session failure clears all module menu entries',async()=>{
 const result=await loadShcnNavigation(functions('shcn.dot.read','shcn.phanCongTongHop.read'),probes({rounds:async()=>({read:true}),consolidated:async()=>({read:false,error:true,sessionEnded:true})}),signal());assert.equal(result.sessionEnded,true);assert.deepEqual(result.items,[]);
});
test('SHCN-SHELL-08 abandoned account requests do not produce a navigation result',async()=>{
 const controller=new AbortController();controller.abort();await assert.rejects(()=>loadShcnNavigation(functions('shcn.dot.read'),probes({}),controller.signal),e=>e.name==='AbortError');
});
test('SHCN-SHELL-09 faculty menu accepts draft ownership but not an empty or malformed scope',async()=>{
 for(const scope of [{khoa:[]},{},{khoa:[{duocDoc:false,duocLapNhap:false}]}])assert.deepEqual((await loadShcnNavigation(functions('shcn.phanCongKhoa.prepare'),probes({faculty:async()=>scope}),signal())).items,[]);
 const result=await loadShcnNavigation(functions('shcn.phanCongKhoa.prepare'),probes({faculty:async()=>({khoa:[{duocDoc:false,duocLapNhap:true}]})}),signal());assert.deepEqual(result.items.map(i=>i.path),['/shcn/phan-cong-gvcn']);
});
test('BCK4 pure head legacy class-read code cannot expose the class minutes sidebar entry',async()=>{
 const result=await loadShcnNavigation(functions('shcn.bienBanLop.read','shcn.baoCaoKhoa.read','shcn.phanCongKhoa.read'),probes({classMinutes:async()=>({read:false}),facultyReports:async()=>({read:true}),faculty:async()=>({khoa:[{duocDoc:true}]})}),signal());
 assert.deepEqual(result.items.map(i=>i.path),['/shcn/bao-cao-khoa','/shcn/phan-cong-gvcn']);assert.equal(result.error,false);
});

test('round menu follows live scope even without IAM and disappears on revocation',async()=>{
 for(const allowed of [true,false]){
  const result=await loadShcnNavigation(allowed?[]:functions('shcn.dot.prepare'),{mySchedules:async()=>({dotSinhHoat:allowed}),rounds:async()=>{throw new Error('duplicate probe');}},signal());
  assert.equal(result.error,false);
  assert.deepEqual(result.items.map(i=>i.path),allowed?['/shcn/dot-sinh-hoat']:[]);
 }
});

test('canonical dynamic roles open their pages with an empty IAM profile and disappear on revocation',async()=>{
 const cases=[
  [{xemLich:true},['/shcn/lich-hop']],
  [{xemLich:true,bienBanLop:true},['/shcn/bien-ban-lop','/shcn/lich-hop']],
  [{phanCongKhoa:true,baoCaoKhoa:true},['/shcn/phan-cong-gvcn','/shcn/bao-cao-khoa']],
  [{phanCongTongHop:true},['/shcn/phan-cong-tong-hop']],
 ];
 for(const [rights,paths] of cases){
  const result=await loadShcnNavigation([],{mySchedules:async()=>rights},signal());
  assert.equal(result.error,false);assert.deepEqual(result.items.map(i=>i.path),paths);
 }
 const revoked=await loadShcnNavigation(functions('shcn.bienBanLop.read','shcn.phanCongKhoa.prepare'),{mySchedules:async()=>({})},signal());
 assert.deepEqual(revoked.items,[]);assert.equal(revoked.error,false);
});

test('partial source discovery keeps verified management menus and reports a recoverable warning',async()=>{
 const result=await loadShcnNavigation([],{mySchedules:async()=>({vaiTroDongSanSang:false,dotSinhHoat:true,phanCongTongHop:true,baoCaoKhoa:true,kienNghi:true,xemLich:false,bienBanLop:false,phanCongKhoa:false})},signal());
 assert.equal(result.error,true);assert.equal(result.sessionEnded,false);
 assert.deepEqual(result.items.map(i=>i.path),['/shcn/phan-cong-tong-hop','/shcn/dot-sinh-hoat','/shcn/bao-cao-khoa','/shcn/kien-nghi']);
});
test('canonical SHCN bootstrap rights permit menu discovery with an empty IAM profile',()=>{
 assert.equal(shouldLoadShcnNavigation([],null,true),true);
 assert.equal(shouldLoadShcnNavigation([],null,false),false);
});

test('retry replaces partial menus with verified contextual rights and clears the warning',async()=>{
 let recovered=false;
 const read=async()=>({vaiTroDongSanSang:recovered,dotSinhHoat:!recovered,xemLich:recovered,bienBanLop:recovered});
 const partial=await loadShcnNavigation([],{mySchedules:read},signal());assert.equal(partial.error,true);assert.deepEqual(partial.items.map(i=>i.path),['/shcn/dot-sinh-hoat']);
 recovered=true;
 const fresh=await loadShcnNavigation([],{mySchedules:read},signal());assert.equal(fresh.error,false);assert.deepEqual(fresh.items.map(i=>i.path),['/shcn/bien-ban-lop','/shcn/lich-hop']);
});
test('source degradation cannot recover revoked management rights from old IAM codes',async()=>{
 const result=await loadShcnNavigation(functions('shcn.dot.prepare','shcn.phanCongTongHop.read'),{mySchedules:async()=>({vaiTroDongSanSang:false})},signal());assert.equal(result.error,true);assert.deepEqual(result.items,[]);
});


test('SK07 secretary manage discovers only backend-approved minutes and reports',async()=>{
 const permissions=functions('shcn.baoCaoKhoa.manage');
 assert.equal(shouldLoadShcnNavigation(permissions,null),true);
 for(const allowed of [true,false]){
  const result=await loadShcnNavigation(permissions,{
   mySchedules:async()=>({bienBanLop:allowed,baoCaoKhoa:allowed,xemLich:false,phanCongKhoa:false,dotSinhHoat:false,phanCongTongHop:false,kienNghi:false,vaiTroDongSanSang:true}),
  },signal());
  assert.deepEqual(result.items.map(i=>i.path),allowed?['/shcn/bien-ban-lop','/shcn/bao-cao-khoa']:[]);
 }
});
