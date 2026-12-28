// D2 synthetic data only. Each local restore has its own Caddy root.
import {request} from 'node:https'
import {readFileSync} from 'node:fs'
import {parseEnv} from 'node:util'
import {createHash} from 'node:crypto'
import assert from 'node:assert/strict'

const target=process.env.D7_TARGET ?? 'integration'
assert(['integration','d7pair','d7solo'].includes(target))
const dir = (process.env.D7_ROOT ?? 'D:/PBL6-Deployment/d2')+'/integration/'
const ca = readFileSync(target==='integration' ? dir+'caddy-d5-root.crt' : dir+'../'+target+'-root.crt')
const host = 'ctsv.home.arpa', origin = 'https://' + host
const csrf = {origin, 'x-csrf-protection':'1'}
const auth = '/api/xac-thuc/'
const login = auth + 'dang-nhap'
const permissions = '/api/ctsv/nen-tang/toi/quyen-han'
const digest = data => createHash('sha256').update(data).digest('hex')
const env = file => parseEnv(readFileSync(dir + file + '.env','utf8'))
const admin = env('admin')
const sessions = []

function send(path, method='GET', headers={}, body) {
  assert(path.startsWith('/') && !path.startsWith('//'))
  return new Promise((resolve,reject)=>{
    const req = request({host:'127.0.0.1',servername:host,method,path,ca,
      headers:{...headers,host,'accept-encoding':'identity'}}, res=>{
      const chunks=[]
      res.on('data',chunk=>chunks.push(chunk))
      res.on('error',reject)
      res.on('end',()=>resolve({status:res.statusCode, headers:res.headers, body:Buffer.concat(chunks)}))
    })
    req.on('error',reject)
    req.setTimeout(30000,()=>req.destroy(new Error('timeout')))
    req.end(body)
  })
}
function check(r,status){
  if(r.status!==status){
    const code = r.body.toString().match(/"code"\s*:\s*"([A-Z_]+)"/)?.[1]
    throw Error('HTTP '+r.status+' expected '+status+' '+(code??''))
  }
  return r
}
const json = r => JSON.parse(check(r,200).body)
async function session(user){
  const username = user ?? admin.CTSV_AUTH_BOOTSTRAP_USERNAME
  const password = user ? env('accounts')['D4_PASSWORD_'+user] : admin.CTSV_AUTH_BOOTSTRAP_PASSWORD
  assert(username && password)
  const r=await send(login,'POST',{...csrf,'content-type':'application/json'},JSON.stringify({username,password}))
  const data=json(r), cookie=r.headers['set-cookie'][0]
  sessions.push(cookie.split(';')[0])
  for(const field of ['Secure','HttpOnly','SameSite=Strict','Path=/api/xac-thuc']) assert(cookie.split(/; */).includes(field))
  const jwt=JSON.parse(Buffer.from(data.accessToken.split('.')[1],'base64url'))
  assert(jwt.iss==='https://issuer.ctsv.home.arpa' && jwt.aud==='ctsv' && jwt.sub===data.accountId)
  if(!user) assert(digest(jwt.iss+'|'+jwt.sub)==='bde930a544cad04425838e95616dcdab98136f041e6a1b787773c7ab0040a30e')
  const bearer={authorization:'Bearer '+data.accessToken}
  assert(json(await send(auth+'toi','GET',bearer)).accountId===jwt.sub)
  return bearer
}

export async function logoutAll(){
  const results=await Promise.allSettled(sessions.map(async cookie=>{
    check(await send(auth+'dang-xuat','POST',{...csrf,cookie}),204)
  }))
  assert(results.every(r=>r.status==='fulfilled'),'logout failed')
}
export {admin,auth,login,origin,csrf,permissions,digest,session,sessions,send,check,json}
