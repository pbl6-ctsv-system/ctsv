import assert from 'node:assert/strict'
import {test} from 'node:test'
import {publicOrigin, verifyResources} from './test-d9-mobile.mjs'
import {networkPolicy} from '../../mobile/tools/deploy.mjs'
import {manifest} from '../../mobile/tools/demo.mjs'

const host='ctsv.school.edu.vn'
const origin='https://'+host
const config={WEB_HOST:host,EXPO_PUBLIC_CTSV_API:origin,EXPO_PUBLIC_CTSV_ORIGIN:origin,EXPO_NO_DOTENV:'1'}
const policy='<network-security-config><base-config cleartextTrafficPermitted="false"/></network-security-config>'

test('one exact HTTPS origin with dotenv disabled',()=>{
  assert.equal(publicOrigin(config),origin)
  for(const value of [undefined,origin+'/',origin+':443',origin+'/api',origin+'?a',origin+'#f','http://'+host]){
    for(const key of ['EXPO_PUBLIC_CTSV_API','EXPO_PUBLIC_CTSV_ORIGIN']){
      assert.throws(()=>publicOrigin({...config,[key]:value}))
    }
  }
  assert.throws(()=>publicOrigin({...config,EXPO_NO_DOTENV:'0'}))
})

test('reject private names, IP addresses and URL tricks even if origins agree',()=>{
  for(const name of ['ctsv.home.arpa','localhost','a.local','a.internal','a.invalid','a.example.com',
    '10.0.2.2','[::1]','127.1','host@other.vn','bad..vn','a.com:443','site.vn/path']){
    assert.throws(()=>publicOrigin({...config,WEB_HOST:name,
      EXPO_PUBLIC_CTSV_API:'https://'+name,EXPO_PUBLIC_CTSV_ORIGIN:'https://'+name}))
  }
})

test('reject the actual D6 network policy, local roots, secrets and local endpoints',()=>{
  const verify=(xml=policy,files=[],bundle=origin)=>verifyResources(origin,manifest,xml,files,bundle)
  verify()
  assert.throws(()=>verify(networkPolicy))
  assert.throws(()=>verify(policy.replace('false','true')))
  for(const name of ['res/raw/ctsv_d5.cer','res/raw/ctsv_dev.der','keys/deploy.p12','assets/.env.local']){
    assert.throws(()=>verify(policy,[name]))
  }
  for(const url of ['https://ctsv.home.arpa','http://localhost:8443','https://192.168.2.2','https://[::1]']){
    assert.throws(()=>verify(policy,[],origin+' '+url))
  }
  assert.throws(()=>verify(policy,[],'https://other.vn'))
  for(const suffix of ['.evil.test',':8443','@other.vn','/api']){
    assert.throws(()=>verify(policy,[],origin+suffix))
  }
})
