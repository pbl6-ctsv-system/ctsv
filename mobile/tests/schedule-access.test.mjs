import test from 'node:test';
import assert from 'node:assert/strict';
import {scheduleAccess} from '../src/shcn/access.ts';
import {destinations} from '../src/home/model.ts';
const rights={identity:{studentId:'1'},contextualAreas:{},degradedModules:[]};
const api=(vaiTro,xemLich=true,vaiTroDongSanSang=true)=>({get:async path=>{
  assert.equal(path,'/api/shcn/lich-cua-toi/quyen');
  return {xemLich,vaiTro,vaiTroDongSanSang};
}});
test('lịch cá nhân theo quyền động của SV và LT, không mở quyền GVCN',async()=>{
  for(const role of ['SINH_VIEN','LOP_TRUONG']){
    assert.equal(await scheduleAccess(api(role),rights),true);
    assert.equal(destinations(rights,true)[0].id,'shcn');
  }
  assert.equal(await scheduleAccess(api('GVCN'),rights),false);
  assert.equal(await scheduleAccess(api(null,false),rights),false);
  assert.deepEqual(destinations(rights,false),[]);
});
test('không suy quyền từ danh tính, phân biệt lỗi nguồn với từ chối',async()=>{
  for(const state of [{identity:{}},{degradedModules:['SHCN']}]){
    assert.equal(await scheduleAccess({}, {...rights,...state}),false);
  }
  await assert.rejects(scheduleAccess(api(null,false,false),rights));
  assert.equal(await scheduleAccess(api('SINH_VIEN',true,false),rights),true);
  await assert.rejects(scheduleAccess(api('SINH_VIEN','yes'),rights));
});
