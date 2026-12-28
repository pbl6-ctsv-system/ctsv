import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {devOrigins, publicCertificate} from '../tools/dev-config.mjs';

test('DEV origins must come from the current launcher checkout and valid ports', () => {
  const config = {Root:'D:/ctsv',BackendPort:8443,FrontendPort:5173};
  assert.deepEqual(devOrigins(config,'D:/ctsv'),{api:'https://127.0.0.1:8443',origin:'https://127.0.0.1:5173'});
  assert.throws(()=>devOrigins(config,'D:/other'));
  for (const BackendPort of [0,65536,'8443/path',null]) {
    assert.throws(()=>devOrigins({...config,BackendPort},config.Root));
  }
});

test('reject keys, wrong fingerprint and invalid PEM before generating debug resources', () => {
  for (const data of ['-----BEGIN PRIVATE KEY-----','dummy','-----BEGIN CERTIFICATE-----\\nAA==\\n-----END CERTIFICATE-----']) {
    assert.throws(()=>publicCertificate(data,'invalid'));
  }
});

test('Android TLS trust is debug-only, without a system-wide cleartext exception', () => {
  const xml=readFileSync(new URL('../tools/network-security.xml',import.meta.url),'utf8');
  assert.match(xml,/<debug-overrides>[\s\S]*@raw\/ctsv_dev[\s\S]*<\/debug-overrides>/);
  const metro = '<domain-config cleartextTrafficPermitted="true"><domain includeSubdomains="false">localhost</domain><domain includeSubdomains="false">127.0.0.1</domain></domain-config>';
  const compact = xml.replace(/>\s+</g,'><');
  assert.ok(compact.includes(metro));
  assert.doesNotMatch(compact.replace(metro,''),/cleartextTrafficPermitted="true"|src="user"/);
});
