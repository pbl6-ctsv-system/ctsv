import test from 'node:test';
import assert from 'node:assert/strict';
import {buildNavigationGroups,flattenNavItems,resolveAppRoute} from '../src/app/navigation/area-model.ts';
const group={id:'kkht',label:'Khuyến khích học tập'};
const mod={code:'HOC_BONG',slug:'hoc-bong',label:'Học bổng',description:'HB',showManagementRoot:false,managementSubMenus:[
 {id:'rounds',slug:'dot-xet',label:'Đợt xét KKHT',description:'KKHT',requiredPermissions:['hocbong.kkht.round.read'],navigationGroup:group},
 {id:'forms',slug:'bieu-mau',label:'Cấu hình biểu mẫu',description:'TT/DH',requiredPermissions:['hocbong.taitro.notice.manage','hocbong.duhoc.notice.manage']},
]};
function state(permissions){return {status:'ready',snapshot:{authzRevision:'test',identity:{userId:'1',studentId:null,staffId:'2'},authFunctions:['ctsv.access'],platformPermissions:[],managementPermissions:{HOC_BONG:permissions},contextualAreas:{},degradedModules:[]}};}
test('visual grouping retains flat search/home links and existing KKHT routes',()=>{
 const s=state(['hocbong.kkht.round.read','hocbong.taitro.notice.manage']);
 const nav=buildNavigationGroups([mod],s,null),items=flattenNavItems(nav).filter(i=>i.subsystem==='HOC_BONG');
 assert.deepEqual(items.map(i=>i.path),['/quan-ly/hoc-bong/dot-xet','/quan-ly/hoc-bong/bieu-mau']);
 assert.deepEqual(items[0].navigationGroup,group);assert.equal(items[1].navigationGroup,undefined);
 assert.equal(resolveAppRoute('/quan-ly/hoc-bong/dot-xet',[mod],s,null).kind,'area');
});
test('TT/DH form permission alone never exposes KKHT group or routes',()=>{
 for(const permission of ['hocbong.taitro.notice.manage','hocbong.duhoc.notice.manage']){
  const s=state([permission]),items=flattenNavItems(buildNavigationGroups([mod],s,null)).filter(i=>i.subsystem==='HOC_BONG');
  assert.deepEqual(items.map(i=>i.label),['Cấu hình biểu mẫu']);
  assert.equal(resolveAppRoute('/quan-ly/hoc-bong/dot-xet',[mod],s,null).kind,'denied');
 }
});
test('descriptors without grouping metadata keep the same flat menu model',()=>{
 const legacy={...mod,managementSubMenus:mod.managementSubMenus.map(({navigationGroup,...rest})=>rest)};
 const items=flattenNavItems(buildNavigationGroups([legacy],state(['hocbong.kkht.round.read']),null));
 assert.equal(items.find(i=>i.id==='rounds').navigationGroup,undefined);
});
