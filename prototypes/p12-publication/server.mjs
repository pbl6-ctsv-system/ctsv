import http from 'node:http';import fs from 'node:fs/promises';import path from 'node:path';import {fileURLToPath} from 'node:url';
const root=path.dirname(fileURLToPath(import.meta.url)),repo=path.resolve(root,'../..');
const vendor=path.join(repo,'frontend/node_modules/pdfjs-dist');
const mime={'.html':'text/html; charset=utf-8','.mjs':'text/javascript; charset=utf-8','.css':'text/css; charset=utf-8','.png':'image/png','.pdf':'application/pdf','.json':'application/json','.wasm':'application/wasm','.bcmap':'application/octet-stream'};
http.createServer(async(req,res)=>{try{
 if(!['GET','HEAD'].includes(req.method)){res.writeHead(405);res.end('Prototype static server');return;}
 const name=decodeURIComponent(new URL(req.url,'http://127.0.0.1').pathname);let file;
 if(name==='/tokens.css')file=path.join(repo,'frontend/src/shared/styles/tokens.css');
 else if(name==='/fixtures/bb.pdf'||name==='/fixtures/qd.pdf')file=path.join(repo,'prototypes/p11-signing/assets',path.basename(name));
 else {const base=name.startsWith('/vendor/pdfjs/')?vendor:root,relative=name.startsWith('/vendor/pdfjs/')?name.slice('/vendor/pdfjs'.length):name==='/'?'/index.html':name;file=path.resolve(base,'.'+relative);if(!file.startsWith(base+path.sep)){res.writeHead(403);res.end();return;}}
 const bytes=await fs.readFile(file);res.writeHead(200,{'Content-Type':mime[path.extname(file)]??'application/octet-stream','Cache-Control':'no-store','X-Content-Type-Options':'nosniff','Content-Security-Policy':"default-src 'self'; connect-src 'self'; worker-src 'self' blob:; img-src 'self' data: blob:; script-src 'self' 'wasm-unsafe-eval'; style-src 'self'; object-src 'none'; base-uri 'none'; form-action 'none'"});res.end(req.method==='HEAD'?undefined:bytes);
 }catch{res.writeHead(404);res.end('Not found');}}).listen(5184,'127.0.0.1',()=>console.log('P12 PROTOTYPE ONLY: http://127.0.0.1:5184/ | /review.html'));
