import test from 'node:test';
import assert from 'node:assert/strict';
import {rootCertificates} from 'node:tls';
import {deployOrigin, deployGradle, networkPolicy, publicRoot} from '../tools/deploy.mjs';

test('DEP-068 pins the D5 HTTPS origin, rejects overrides and ambiguous URLs',()=>{
  const target='https://ctsv.home.arpa';
  assert.equal(deployOrigin(target,target),target);
  for(const bad of [undefined, '',target+'/',target+'/api',target+'#x',target+'?x',
    'http://ctsv.home.arpa','https://user@ctsv.home.arpa','https://127.0.0.1',
    'https://daotao.home.arpa','https://ctsv.home.arpa.example.org',target+':443']){
    assert.throws(()=>deployOrigin(bad,bad));
    assert.throws(()=>deployOrigin(target,bad));
    assert.throws(()=>deployOrigin(bad,target));
  }
  assert.match(networkPolicy,/<domain includeSubdomains="false">ctsv\.home\.arpa<\/domain>/);
  assert.match(networkPolicy,/<domain-config[^>]*>[\s\S]*@raw\/ctsv_d5[\s\S]*<\/domain-config>/);
  assert.doesNotMatch(networkPolicy,/Permitted="true"|src="user"|debug-overrides|ctsv_dev/);
});

test('DEP-068 exports only the DER bytes of one public CA',()=>{
  const root=rootCertificates[0];
  assert.ok(publicRoot(root).length>200);
  assert.throws(()=>publicRoot(root+root));
  assert.throws(()=>publicRoot(root+'\n-----BEGIN PRIVATE KEY-----'));
  assert.throws(()=>publicRoot('not a certificate'));
});

test('DEP-067 removes template debug signing only from the isolated release',()=>{
  const gradle='    buildTypes {\n        debug {\n            signingConfig signingConfigs.debug\n        }\n        release {\n            signingConfig signingConfigs.debug\n        }\n    }';
  const result=deployGradle(gradle);
  assert.match(result,/applicationIdSuffix "\.deploy"/);
  assert.match(result,/debuggable false/);
  assert.equal(result.match(/signingConfigs\.debug/g).length,1);
  assert.throws(()=>deployGradle(result));
  assert.throws(()=>deployGradle('unexpected template'));
});
