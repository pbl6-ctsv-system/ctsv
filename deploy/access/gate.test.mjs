import {test} from 'node:test';
import assert from 'node:assert/strict';
import {createGate} from './gate.mjs';

test('protect pages, API and mobile independently of CTSV authorization', async t => {
  let now=1;
  const server=createGate('secret','https://example.org',()=>now);
  await new Promise(r=>server.listen(0,'127.0.0.1',r));
  t.after(()=>server.close());
  const call=(path,opts)=>fetch('http://127.0.0.1:'+server.address().port+path,{redirect:'manual',...opts});
  const check=headers=>call('/check',{headers});
  const login=(password,origin='https://example.org',mode='web')=>call('/_access',{
    method:'POST',headers:{origin,'X-Access-Client':mode},body:new URLSearchParams({password})});
  assert.equal((await check({})).status,403);
  assert.equal((await check({'X-Forwarded-Uri':'/api','Authorization':'Bearer fake'})).status,403);
  assert.equal((await login('secret','https://bad.example')).status,403);
  assert.equal((await login('wrong')).status,403);
  const web=await login('secret');
  assert.equal(web.status,303);
  assert.match(web.headers.get('set-cookie'),/Secure; HttpOnly; SameSite=Strict/);
  const cookie=web.headers.get('set-cookie').split(';')[0];
  assert.equal((await check({cookie})).status,204);
  assert.equal((await call('/check?view=1',{headers:{cookie}})).status,204);
  assert.equal((await check({cookie:cookie+'x'})).status,403);
  const mobile=await login('secret',undefined,'android');
  const ticket=(await mobile.json()).ticket;
  assert.equal((await check({'X-CTSV-Access':ticket,Authorization:'Bearer abc'})).status,204);
  now+=86400000;
  assert.equal((await check({cookie})).status,403);
  assert.equal((await check({'X-CTSV-Access':ticket})).status,403);
  for(let i=0;i<10;i++)await login('bad');
  assert.equal((await login('secret')).status,429);
});
