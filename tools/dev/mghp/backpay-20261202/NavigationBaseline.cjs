// Read-only HEAD comparison. Original tests/expectations are copied without edits to assertions.
const fs=require('node:fs'),path=require('node:path'),{execFileSync,spawnSync}=require('node:child_process'),{pathToFileURL}=require('node:url');
const root=path.resolve(__dirname,'../../../..'),out=path.join(root,'docs/mghp/backpay-20261202');
const original=execFileSync('git',['show','HEAD:frontend/src/app/navigation/modules.mjs'],{cwd:root,encoding:'utf8'});
const modulePath=path.join(out,'main-navigation.mjs');fs.writeFileSync(modulePath,original);
let spec=execFileSync('git',['show','HEAD:frontend/tests/module-navigation.test.mjs'],{cwd:root,encoding:'utf8'});
for(const [a,b]of [['../src/app/navigation/modules.mjs',modulePath],['../src/shared/auth/auth-client.mjs',path.join(root,'frontend/src/shared/auth/auth-client.mjs')],['../src/shared/auth-client.mjs',path.join(root,'frontend/src/shared/auth-client.mjs')]])spec=spec.replace(a,pathToFileURL(b).href);
const testPath=path.join(out,'main-navigation.test.mjs');fs.writeFileSync(testPath,spec);
const result=spawnSync(process.execPath,['--test',testPath],{cwd:root,encoding:'utf8'});const log=result.stdout+'\n'+result.stderr;fs.writeFileSync(path.join(out,'navigation-main-baseline.log'),log);console.log(log.split('\n').filter(l=>/^✖|^ℹ (tests|pass|fail)/.test(l)).join('\n'));process.exitCode=result.status;
