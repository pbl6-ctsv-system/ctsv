import test from 'node:test';
import assert from 'node:assert/strict';
import {demoGradle,security,manifest} from '../tools/demo.mjs';
test('isolated demo variant bundles JS and keeps release intact',()=>{
  const base='android {\n    buildTypes {\n        release { }\n    }\n    packagingOptions {\n    }\n}';
  const result=demoGradle(base);
  assert.match(result,/release \{ \}/);
  assert.match(result,/initWith release/);
  assert.match(result,/applicationIdSuffix ".demo"/);
  assert.match(result,/debuggable false/);
  assert.throws(()=>demoGradle('other'));
  assert.throws(()=>demoGradle(result));
});
test('only demo TLS loopback trusts the DEV certificate, no HTTP or backup',()=>{
  assert.match(security,/<domain includeSubdomains="false">127\.0\.0\.1<\/domain>/);
  assert.match(security,/<domain-config[^>]*>[\s\S]*@raw\/ctsv_dev[\s\S]*<\/domain-config>/);
  assert.doesNotMatch(security,/Permitted="true"|debug-overrides|src="user"/);
  assert.match(manifest,/android:allowBackup="false"/);
  assert.match(manifest,/android:networkSecurityConfig="@xml\/ctsv_network"/);
});
