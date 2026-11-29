const fs=require('node:fs'),cp=require('node:child_process'),crypto=require('node:crypto');
const map=require('./migration-map.json');for(const m of map)if(crypto.createHash('sha256').update(fs.readFileSync('src/main/resources/db/migration/'+m.newScript)).digest('hex')!==m.sha256)throw Error('Changed owned SQL');
for(const file of ['src/main/resources/db/migration/V33__shcn_faculty_assignment_signing.sql','src/main/resources/db/migration/V34__hoc_bong_rule_versions.sql']){
 const a=cp.execFileSync('git',['show','HEAD:'+file]).toString().replace(/\r\n/g,'\n'),b=fs.readFileSync(file,'utf8').replace(/\r\n/g,'\n');if(a!==b)throw Error('Incoming SQL content changed');
}
console.log('PASS: six owned SQL SHA unchanged; incoming V33/V34 equal main after Git EOL normalization.');
