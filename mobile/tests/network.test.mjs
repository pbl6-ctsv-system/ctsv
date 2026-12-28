import test from 'node:test';
import assert from 'node:assert/strict';
import {configureNetwork,disableInspector} from '../tools/with-network.cjs';

test('không thu nội dung đăng nhập trong Expo Network Inspector',()=>{
  const keep={type:'property',key:'unrelated',value:'true'};
  const expected=[keep,{type:'property',key:'EX_DEV_CLIENT_NETWORK_INSPECTOR',value:'false'}];
  for (const original of [[keep],[keep,{...expected[1],value:'true'}],expected]){
    assert.deepEqual(disableInspector(original),expected);
  }
});

test('cấu hình OkHttp trước React Native và không chèn trùng khi chạy lại prebuild',()=>{
  const source='override fun onCreate() {\n    super.onCreate()\n    loadReactNative(this)\n}';
  const output=configureNetwork(source);
  assert.equal(configureNetwork(output),output);
  assert.match(output,/setOkHttpClientFactory/);
  assert.match(output,/retryOnConnectionFailure\(false\)/);
  assert.ok(output.indexOf('setOkHttpClientFactory')<output.indexOf('loadReactNative'));
  assert.throws(()=>configureNetwork('other template'));
});
