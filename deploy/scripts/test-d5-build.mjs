import assert from 'node:assert/strict';
import {readFileSync, readdirSync, existsSync} from 'node:fs';
import {fileURLToPath} from 'node:url';
import {join} from 'node:path';
const root=fileURLToPath(new URL('../../frontend/',import.meta.url));
const read=path=>readFileSync(join(root,path));
const lock=JSON.parse(read('package-lock.json'));
const version=lock.packages['node_modules/pdfjs-dist'].version;
assert.equal(JSON.parse(read('node_modules/pdfjs-dist/package.json')).version,version);
let count=0;
for(const dir of ['cmaps','standard_fonts','iccs','wasm']){
  for(const file of readdirSync(join(root,'node_modules/pdfjs-dist',dir),{withFileTypes:true})){
    if(!file.isFile()) continue;
    const name=dir+'/'+file.name;
    assert.deepEqual(read('dist/pdfjs/'+version+'/'+name),read('node_modules/pdfjs-dist/'+name),name);
    count++;
  }
}
const files=readdirSync(join(root,'dist/assets'));
const workers=files.filter(f=>/^pdf\.worker\.min-.*\.mjs$/.test(f));
assert.equal(workers.length,1);
assert.deepEqual(read('dist/assets/'+workers[0]),read('node_modules/pdfjs-dist/build/pdf.worker.min.mjs'));
assert(!files.some(f=>f.endsWith('.map')));
for(const match of read('dist/index.html').toString().matchAll(/(?:src|href)="(\/assets\/[^"]+)"/g)){
  assert(existsSync(join(root,'dist',match[1])));
}
console.log('PDF.js',version,count,'assets and worker verified');
const docker=read('Dockerfile').toString();
assert.match(docker,/FROM node:.*@sha256:[a-f0-9]{64} AS build/);
assert.match(docker,/FROM caddy:.*@sha256:[a-f0-9]{64}/);
assert.match(docker,/COPY --from=build .*dist/);
assert.doesNotMatch(docker,/COPY \. |COPY node_modules|COPY dist/);
console.log('D5 image inputs OK');
