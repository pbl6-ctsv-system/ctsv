import test from 'node:test';
import assert from 'node:assert/strict';
import {sections} from '../src/hb/menu.ts';
test('quyền tài trợ và quyền KKHT độc lập, không cho mở lại màn cũ sau khi mất quyền',()=>{
  const area={roleAccess:[{roleCode:'sinh_vien',mode:'ACTIVE'}],mode:'ACTIVE',navPermissions:['hocbong.taitro.self.read']};
  const rights={identity:{studentId:'1'},contextualAreas:{HOC_BONG:{CA_NHAN:area}},degradedModules:[]};
  assert.deepEqual(sections(rights),['offers','applications']);
  area.navPermissions=['hocbong.kkht.result.read'];
  assert.deepEqual(sections(rights),['publications']);
  rights.degradedModules=['HOC_BONG'];
  assert.deepEqual(sections(rights),[]);
});
