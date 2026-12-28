import {createServer} from 'node:http';
import {randomBytes,timingSafeEqual} from 'node:crypto';
import {readFileSync} from 'node:fs';
import {pathToFileURL} from 'node:url';

const ttl=8*3600*1000;
const page=message=>`<!doctype html><html lang="vi"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Truy cập CTSV</title>
<style>*{box-sizing:border-box}body{margin:0;background:#eef3fa;color:#12315b;font:16px system-ui;display:grid;place-items:center;min-height:100dvh}main{width:min(92%,420px);background:white;border-top:5px solid #1256ad;border-radius:14px;padding:32px;box-shadow:0 14px 46px #14356815}strong{font-size:14px;letter-spacing:.1em}h1{font-size:25px}input,button{font:inherit;width:100%;border:1px solid #97a8be;border-radius:7px;padding:12px;margin-top:10px}button{background:#1155a8;color:white;cursor:pointer}p{color:#9d2235}</style>
<main><strong>CTSV · DUT</strong><h1>Truy cập bản demo</h1><form method="post" action="/_access">
<label>Mật khẩu chung<input type="password" name="password" required autocomplete="off" maxlength="128"></label>
<p role="alert">${message}</p><button>Tiếp tục</button></form></main></html>`;

export function createGate(password,origin,clock=Date.now){
  const tickets=new Map(),failures=new Map();
  const expected=Buffer.from(password);
  function put(map,key,value){
    if(map.size>=4096)map.delete(map.keys().next().value);
    map.set(key,value);
  }
  return createServer({requestTimeout:10000},async(req,res)=>{
    res.setHeader('Cache-Control','no-store');
    const h=req.headers;
    const android=h['x-access-client']==='android';
    function deny(status,message=''){
      if(android||/^\/api(?:[/?]|$)/.test(h['x-forwarded-uri']||'')){
        res.writeHead(status,{'Content-Type':'application/json'});
        return res.end('{"code":"DEMO_ACCESS_REQUIRED"}');
      }
      res.writeHead(status,{'Content-Type':'text/html; charset=utf-8',
        'Content-Security-Policy':"default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'"});
      res.end(page(message));
    }
    if(req.method==='GET'&&req.url.split('?',1)[0]==='/check'){
      const key=h['x-ctsv-access']||h.cookie?.match(/(?:^|;\s*)__Host-ctsv-access=([^;]+)/)?.[1];
      if(!(tickets.get(key)>clock()))return deny(403);
      res.writeHead(204);return res.end();
    }
    if(req.method!=='POST'||req.url!=='/_access'||h.origin!==origin||
      h['content-type']?.split(';')[0]!=='application/x-www-form-urlencoded')return deny(403);
    const ip=h['x-real-ip']||req.socket.remoteAddress;
    const now=clock();
    const attempt=failures.get(ip);
    if(attempt?.until>now&&attempt.count>=10)return deny(429,'Vui lòng thử lại sau một phút.');
    let body='';
    try{
      for await(const chunk of req){
        body+=chunk;
        if(body.length>1024)return deny(413);
      }
    }catch{return res.destroy()}
    const value=Buffer.from(new URLSearchParams(body).get('password')||'');
    if(value.length!==expected.length||!timingSafeEqual(value,expected)){
      put(failures,ip,attempt?.until>now?{...attempt,count:attempt.count+1}:{count:1,until:now+60000});
      return deny(403,'Mật khẩu chung chưa đúng.');
    }
    failures.delete(ip);
    const ticket=randomBytes(32).toString('base64url');
    put(tickets,ticket,now+ttl);
    if(android){
      res.writeHead(200,{'Content-Type':'application/json'});
      return res.end(JSON.stringify({ticket}));
    }
    res.writeHead(303,{Location:'/', 'Set-Cookie':'__Host-ctsv-access='+ticket+'; Path=/; Max-Age='+ttl/1000+'; Secure; HttpOnly; SameSite=Strict'});
    res.end();
  });
}
if(process.argv[1]&&import.meta.url===pathToFileURL(process.argv[1]).href){
  const password=readFileSync('/run/access-password','utf8').trim();
  if(!/^[A-Za-z0-9_-]{20,128}$/.test(password))throw Error('Invalid password configuration');
  const origin=new URL(process.env.PUBLIC_ORIGIN);
  if(origin.protocol!=='https:')throw Error('HTTPS required');
  createGate(password,origin.origin).listen(9090);
}
