import {createHash} from 'node:crypto';
import {mkdirSync, readFileSync, writeFileSync, copyFileSync} from 'node:fs';
import {resolve, join} from 'node:path';
import {devOrigins, publicCertificate} from './dev-config.mjs';
import {prepareDemo} from './demo.mjs';

const root = resolve(import.meta.dirname,'../..');
const id = createHash('sha256').update(root.toLowerCase()).digest('hex').slice(0,12).toUpperCase();
const home = join(process.env.LOCALAPPDATA,'CTSV','dev',id);
const config = JSON.parse(readFileSync(join(home,'config.json'),'utf8').replace(/^\uFEFF/,''));
const {api,origin} = devOrigins(config,root);
const der = publicCertificate(readFileSync(join(home,'https-cert.pem'),'utf8'),config.Thumbprint);
const debug = join(process.cwd(),'android','app','src','debug');
const manifest = join(debug,'AndroidManifest.xml');
let xml = readFileSync(manifest,'utf8');
if (!xml.includes('android:networkSecurityConfig="@xml/ctsv_network"')) {
  if (!xml.includes('<application') || xml.includes('android:networkSecurityConfig')) throw new Error('Kiểm tra manifest debug');
  xml = xml.replace('<application','<application android:networkSecurityConfig="@xml/ctsv_network"');
}
for (const dir of ['raw','xml']) mkdirSync(join(debug,'res',dir),{recursive:true});
writeFileSync(join(debug,'res/raw/ctsv_dev.cer'),der);
copyFileSync(join(import.meta.dirname,'network-security.xml'),join(debug,'res/xml/ctsv_network.xml'));
writeFileSync(manifest,xml);
const demo=process.argv[2]==='demo';
if(demo)prepareDemo();
const envFile=demo?join(process.cwd(),'.env.production.local'):join(root,'mobile','.env.development.local');
writeFileSync(envFile,'EXPO_PUBLIC_CTSV_API='+api+'\nEXPO_PUBLIC_CTSV_ORIGIN='+origin+'\n');
console.log('Đã cấu hình HTTPS Android',demo?'demo':'debug',api);
