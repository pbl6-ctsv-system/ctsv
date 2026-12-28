import {X509Certificate} from 'node:crypto';
import {mkdirSync,readFileSync,writeFileSync} from 'node:fs';
import {manifest} from './demo.mjs';

const host = 'ctsv.home.arpa';

export function deployOrigin(api,origin){
  if(api !== 'https://'+host || origin !== api) throw Error('Expected the D5 HTTPS origin');
  return api;
}

export function publicRoot(pem){
  if(!/^-----BEGIN CERTIFICATE-----\r?\n[A-Za-z0-9+/=\r\n]+-----END CERTIFICATE-----\s*$/.test(pem))
    throw Error('Expected one public certificate');
  const root=new X509Certificate(pem);
  if(!root.ca || root.issuer!==root.subject || !root.verify(root.publicKey))
    throw Error('Expected a self-signed root CA');
  return root.raw;
}

export const networkPolicy=[
  '<network-security-config>',
  '  <base-config cleartextTrafficPermitted="false"/>',
  '  <domain-config cleartextTrafficPermitted="false">',
  '    <domain includeSubdomains="false">'+host+'</domain>',
  '    <trust-anchors><certificates src="@raw/ctsv_d5"/></trust-anchors>',
  '  </domain-config>',
  '</network-security-config>'
].join('\n');

export function deployGradle(source){
  // Expo's release template signs with the public debug key. Sign separately after bundling.
  const anchor=/        release \{\r?\n(?: +\/\/[^\n]*\n)* +signingConfig signingConfigs\.debug\r?\n/;
  if(!anchor.test(source)) throw Error('Review generated Android release signing');
  return source.replace(anchor,'        release {\n            applicationIdSuffix ".deploy"\n            debuggable false\n');
}

if(import.meta.main){
  const aws=process.argv[2]==='aws';
  if(aws){
    if(process.env.EXPO_PUBLIC_CTSV_API!=='https://ctsvdut.duckdns.org' ||
       process.env.EXPO_PUBLIC_CTSV_ORIGIN!==process.env.EXPO_PUBLIC_CTSV_API) throw Error('Wrong AWS origin');
  }else deployOrigin(process.env.EXPO_PUBLIC_CTSV_API,process.env.EXPO_PUBLIC_CTSV_ORIGIN);
  const build='android/app/build.gradle';
  const release='android/app/src/release/';
  const gradle=deployGradle(readFileSync(build,'utf8'));
  for(const folder of ['raw','xml','values']) mkdirSync(release+'res/'+folder,{recursive:true});
  writeFileSync(release+'AndroidManifest.xml',manifest);
  if(!aws) writeFileSync(release+'res/raw/ctsv_d5.cer',publicRoot(readFileSync(process.argv[2],'utf8')));
  writeFileSync(release+'res/xml/ctsv_network.xml',aws?
    '<network-security-config><base-config cleartextTrafficPermitted="false"/></network-security-config>':networkPolicy);
  writeFileSync(release+'res/values/strings.xml','<resources><string name="app_name">CTSV DUT · Deploy</string></resources>');
  writeFileSync(build,gradle);
}
