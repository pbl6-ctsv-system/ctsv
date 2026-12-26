import test from 'node:test';
import assert from 'node:assert/strict';
import {visibleRoute,backTarget,authMessage} from '../src/home/navigation.ts';

test('không mở trực tiếp khu vực bị thu hồi, kể cả sau khi chuyển vai trò',()=>{
  for(const id of ['personal','class','shcn','mghp','scholarship']){
    assert.equal(visibleRoute(id,[{id}]),id);
    assert.equal(visibleRoute(id,[]),'home');
    assert.equal(backTarget(id),'home');
  }
  assert.equal(visibleRoute('profile',[]),'profile');
  assert.equal(backTarget('profile'),'home');
  assert.equal(backTarget('home'),null);
});

test('không lộ lỗi gốc, phân biệt mất kết nối, phiên hết hạn và chưa xác minh đăng xuất',()=>{
  assert.match(authMessage({status:0},'login'),/kết nối/);
  assert.match(authMessage({status:401},'login'),/mật khẩu/);
  assert.match(authMessage({status:401},'restore'),/hết hạn/);
  assert.match(authMessage({status:0,code:'SESSION_STORAGE_ERROR'},'logout'),/mở lại/);
  assert.match(authMessage({status:0},'logout'),/máy chủ/);
  assert.doesNotMatch(authMessage(new Error('private'),'login'),/private/);
});
test('giữ màn lịch trong lúc kiểm lại quyền, đóng khi có kết quả từ chối',()=>{
  assert.equal(visibleRoute('shcn',[],true),'shcn');
  assert.equal(visibleRoute('shcn',[],false),'home');
  assert.equal(visibleRoute('class',[],true),'home');
});
