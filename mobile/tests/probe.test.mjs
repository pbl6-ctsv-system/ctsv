import test from 'node:test';
import assert from 'node:assert/strict';
import {probe} from '../src/auth/probe.ts';

test('không báo 0 lớp khi backend chưa trả đúng vai trò từng lớp', async () => {
  for(const readRoles of [undefined,[], 'lop_truong', ['unexpected']]){
    const api={accountId:'a',async get(path){
      if(path.endsWith('/toi')) return {accountId:'a',active:true};
      if(path.endsWith('/quyen-han')) return {identity:{studentId:'2'},contextualAreas:{DRL:{
        LOP:{mode:'ACTIVE',navPermissions:['drl.class.read'],roleAccess:[{roleCode:'lop_truong'}]}
      }}};
      return {items:[{readRoles}]};
    }};
    assert.equal((await probe(api)).leader,'Chưa xác minh được vai trò trên lớp');
  }
});

test('không đọc lớp nếu chỉ có vai trò GVCN, không đọc phiếu khi quyền lỗi', async () => {
  const calls=[];
  const api={accountId:'a',async get(path){
    calls.push(path);
    if(path.endsWith('/toi')) return {accountId:'a',active:true};
    return {identity:{studentId:'2'},degradedModules:['DRL'],contextualAreas:{DRL:{
      CA_NHAN:{navPermissions:['drl.self.read']},
      LOP:{navPermissions:['drl.class.read'],roleAccess:[{roleCode:'gvcn'}]}
    }}};
  }};
  assert.equal((await probe(api)).drl,'Chưa tải được quyền');
  assert.equal(calls.length,2);
});

test('chỉ đếm lớp có vai trò LT và chỉ tải lịch sử nếu bắt buộc', async () => {
  const api={accountId:'a',async get(path){
    if(path.endsWith('/toi'))return {accountId:'a',active:true};
    if(path.endsWith('/quyen-han'))return {identity:{studentId:'2'},contextualAreas:{DRL:{
      CA_NHAN:{mode:'HISTORY_ONLY',navPermissions:['drl.self.read']},
      LOP:{mode:'ACTIVE',navPermissions:['drl.class.read'],roleAccess:[{roleCode:'lop_truong'}]}
    }}};
    if(path.includes('/lop-dot'))return {items:[{readRoles:['gvcn']},{readRoles:['lop_truong']}]};
    assert.match(path,/roundLifecycle=HISTORY/);
    return {items:[]};
  }};
  assert.deepEqual(await probe(api),{student:true,drl:'Lịch sử · 0 phiếu',leader:'1 lớp được giao'});
});
