import test from 'node:test';
import assert from 'node:assert/strict';
import {rotationMarker} from '../src/auth/marker.ts';
test('khởi động lại sau gián đoạn vẫn chặn cho đến khi máy chủ cấp phiên mới',async()=>{
  const file={exists:false,create(){this.exists=true},delete(){this.exists=false}};
  await rotationMarker(file).write(true);
  assert.equal(await rotationMarker(file).read(),true);
  await rotationMarker(file).write(false);
  assert.equal(await rotationMarker(file).read(),false);
});
test('chặn gửi khi không tạo được cờ',async()=>{
  const marker=rotationMarker({exists:false,create(){},delete(){}});
  await assert.rejects(marker.write(true));
});
