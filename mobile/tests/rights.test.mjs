import test from 'node:test';
import assert from 'node:assert/strict';
import {access, parseRights} from '../src/auth/rights.ts';

const area = (permission,roleCode='sinh_vien',mode='ACTIVE') => ({
  mode,roleAccess:[{roleCode,mode}],navPermissions:[permission],
});
const raw = () => ({
  authzRevision:'c9-u1',identity:{userId:'71',studentId:'15',staffId:null},
  platformPermissions:['ctsv.profile.read'],
  contextualAreas:{
    DRL:{CA_NHAN:area('drl.self.read'),LOP:area('drl.class.read','lop_truong')},
    SHCN:{CA_NHAN:area('shcn.lichHop.readOwn')},
    MGHP:{CA_NHAN:area('mghp.self.read','sinh_vien','HISTORY_ONLY')},
    HOC_BONG:{CA_NHAN:area('hocbong.kkht.result.read')},
  },
});

test('quyền lớp tổng hợp của GVCN không biến LT lịch sử thành LT đang hoạt động',()=>{
  const source=raw();
  const team=source.contextualAreas.DRL.LOP;
  team.roleAccess=[{roleCode:'gvcn',mode:'ACTIVE'},{roleCode:'lop_truong',mode:'HISTORY_ONLY'}];
  const read=()=>access(parseRights(source),'DRL','LOP','drl.class.read');
  assert.equal(read(),'HISTORY_ONLY');
  team.roleAccess.pop();
  assert.equal(read(),'DENIED');
  team.roleAccess=[];
  assert.equal(read(),'DENIED');
});

test('không cho vào khu vực cá nhân hoặc lớp nếu thiếu liên kết SV, thiếu đúng vai trò hoặc trùng vai trò',()=>{
  const source=raw();
  source.identity.studentId=null;
  assert.equal(access(parseRights(source),'DRL','CA_NHAN','drl.self.read'),'DENIED');
  assert.equal(access(parseRights(source),'DRL','LOP','drl.class.read'),'DENIED');
  source.identity.studentId='15';
  source.contextualAreas.DRL.CA_NHAN.roleAccess=[{roleCode:'gvcn',mode:'ACTIVE'}];
  assert.equal(access(parseRights(source),'DRL','CA_NHAN','drl.self.read'),'DENIED');
  source.contextualAreas.DRL.LOP.roleAccess.push({roleCode:'lop_truong',mode:'HISTORY_ONLY'});
  assert.equal(access(parseRights(source),'DRL','LOP','drl.class.read'),'DENIED');
});

test('phân hệ lỗi không được cấp quyền từ dữ liệu cũ và không ảnh hưởng phân hệ khác',()=>{
  const source=raw();
  source.degradedModules=['DRL'];
  const rights=parseRights(source);
  assert.equal(access(rights,'DRL','CA_NHAN','drl.self.read'),'DEGRADED');
  assert.equal(access(rights,'SHCN','CA_NHAN','shcn.lichHop.readOwn'),'ACTIVE');
});

test('không dùng dữ liệu sai định dạng để mặc định mở quyền',()=>{
  for (const change of [
    source=>source.authzRevision=' ',
    source=>source.identity.userId=null,
    source=>source.identity.studentId=15,
    source=>source.contextualAreas.DRL.LOP.mode='unknown',
    source=>source.contextualAreas.DRL.LOP.roleAccess[0].mode=null,
    source=>source.contextualAreas.DRL.LOP.navPermissions='drl.class.read',
    source=>source.degradedModules='DRL',
  ]) {
    const source=raw();
    change(source);
    assert.throws(()=>parseRights(source),/INVALID_RIGHTS/);
  }
});

test('không đọc lẫn quyền quản lý, khoa, mô-đun lạ hoặc quyền từ phản hồi đã thay đổi',()=>{
  const source=raw();
  source.contextualAreas.DRL.DON_VI=area('drl.class.read','khoa');
  source.contextualAreas.OTHER=source.contextualAreas.DRL;
  const rights=parseRights(source);
  source.contextualAreas.DRL.LOP.navPermissions.push('drl.class.update');
  assert.equal(access(rights,'DRL','LOP','drl.class.update'),'DENIED');
  assert.equal(rights.contextualAreas.DRL.DON_VI,undefined);
  assert.equal(rights.contextualAreas.OTHER,undefined);
  const none=parseRights({...raw(),contextualAreas:{},platformPermissions:[]});
  assert.equal(access(none,'DRL','LOP','drl.class.read'),'DENIED');
});

test('quyền theo đúng khu vực, không suy từ việc có phân hệ hoặc quyền quản lý',()=>{
  const source=raw();
  source.managementPermissions={HOC_BONG:['hocbong.taitro.self.read']};
  const rights=parseRights(source);
  assert.deepEqual(rights.degradedModules,[]);
  assert.equal(rights.authzRevision,'c9-u1');
  assert.deepEqual(rights.identity,source.identity);
  assert.deepEqual(rights.platformPermissions,source.platformPermissions);
  assert.equal(access(rights,'DRL','CA_NHAN','drl.self.read'),'ACTIVE');
  assert.equal(access(rights,'DRL','LOP','drl.class.read'),'ACTIVE');
  assert.equal(access(rights,'SHCN','CA_NHAN','shcn.lichHop.readOwn'),'ACTIVE');
  assert.equal(access(rights,'MGHP','CA_NHAN','mghp.self.read'),'HISTORY_ONLY');
  assert.equal(access(rights,'HOC_BONG','CA_NHAN','hocbong.kkht.result.read'),'ACTIVE');
  assert.equal(access(rights,'HOC_BONG','CA_NHAN','hocbong.taitro.self.read'),'DENIED');
});
