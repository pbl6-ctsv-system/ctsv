import test from 'node:test';
import assert from 'node:assert/strict';
import {accountDisplayName} from '../src/app/layouts/account-display-name.mjs';
test('canonical CTSV full name takes precedence over a numeric login or Auth alias',()=>{
 assert.equal(accountDisplayName('11333','11333','Phạm Công Thắng'),'Phạm Công Thắng');
 assert.equal(accountDisplayName('123230108',null,' Trần Dương Hùng '),'Trần Dương Hùng');
 assert.equal(accountDisplayName('dev.admin','Quản trị viên',null),'Quản trị viên');
});
test('missing full names never display usernames, staff codes or student codes',()=>{
 for(const username of ['11333','123230108','dev.admin']){
  assert.equal(accountDisplayName(username,username,null),'Tài khoản');
  assert.equal(accountDisplayName(username,undefined,undefined),'Tài khoản');
 }
});
