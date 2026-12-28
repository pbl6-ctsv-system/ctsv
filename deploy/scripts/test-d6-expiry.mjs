import {setTimeout as wait} from 'node:timers/promises'
import assert from 'node:assert/strict'
import {auth,csrf,session,sessions,send,check,json,logoutAll} from './demo-https.mjs'

try {
  const immediate=process.argv[2]==='rotate'
  const actor=await session(immediate?'D4CB02':'D4SV02')
  const claims=JSON.parse(Buffer.from(actor.authorization.split('.')[1],'base64url'))
  assert.equal(claims.exp-claims.iat,900)
  const until=(claims.exp+33)*1000
  if(!immediate){
    console.log('Waiting for real JWT expiry until',new Date(until).toISOString())
    await wait(until-Date.now())
    const expired=check(await send(auth+'toi','GET',actor),401)
    assert(expired.body.includes('TOKEN_EXPIRED'))
  }
  const r=await send(auth+'lam-moi-token','POST',{...csrf,cookie:sessions[0]})
  const data=json(r)
  const next=r.headers['set-cookie'][0].split(';')[0]
  assert(next!==sessions[0])
  sessions[0]=next
  const renewed={authorization:'Bearer '+data.accessToken}
  assert(json(await send(auth+'toi','GET',renewed)).accountId===claims.sub)
  await logoutAll()
  sessions.length=0
  check(await send(auth+'toi','GET',renewed),401)
  check(await send(auth+'lam-moi-token','POST',{...csrf,cookie:next}),401)
  console.log(immediate?'Immediate':'Expired 401', 'rotation 200, logout 204, access and refresh revoked 401')
} finally {await logoutAll()}
