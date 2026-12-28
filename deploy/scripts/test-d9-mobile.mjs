// Read only. Never load dotenv, private keys or a network client.
import {readFileSync,readdirSync} from 'node:fs'
import {join} from 'node:path'
import {manifest} from '../../mobile/tools/demo.mjs'

const reserved=/(^|\.)(localhost|local|internal|arpa|invalid|test|example|example\.(com|org|net))$/

export function publicOrigin(env){
  const host=env.WEB_HOST
  if(!host || host.length>253 || reserved.test(host) ||
      !/^(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}$/.test(host)){
    throw Error('Expected a public DNS name in WEB_HOST')
  }
  const origin='https://'+host
  if(env.EXPO_PUBLIC_CTSV_API!==origin || env.EXPO_PUBLIC_CTSV_ORIGIN!==origin || env.EXPO_NO_DOTENV!=='1'){
    throw Error('Use the exact Web HTTPS origin twice and disable dotenv')
  }
  return origin
}

// Match the release overlay template before Android compiles the XML resources.
export const policy='<network-security-config><base-config cleartextTrafficPermitted="false"/></network-security-config>'
const normalize=xml=>xml.trim().replace(/>\s+</g,'><')

export function verifyResources(origin,releaseManifest,xml,files,bundle){
  if(normalize(releaseManifest)!==normalize(manifest) || normalize(xml)!==policy){
    throw Error('Expected the release manifest and system HTTPS trust only')
  }
  if(files.some(path=>/ctsv_(d5|dev)|\.(cer|crt|der|pem|key|p12|jks|keystore|pfx)$|(^|[\\/])\.env($|\.)/i.test(path))){
    throw Error('Unexpected certificate, signing or environment resource')
  }
  const exact=new RegExp('(?:^|[^a-zA-Z0-9+.-])'+origin.replaceAll('.','\\.')+'(?=$|[\\s"\'\\x00])')
  if(!exact.test(bundle) || /ctsv\.home\.arpa|https?:\/\/(?:localhost|127\.|10\.|0\.0\.0\.0|192\.168\.|172\.(?:1[6-9]|2\d|3[01])\.|\[::1\])/i.test(bundle)){
    throw Error('Missing public origin or local address in bundle')
  }
}

if(import.meta.main){
  const origin=publicOrigin(process.env)
  const [release,apk]=process.argv.slice(2)
  if(process.argv.length===4){
    verifyResources(origin,readFileSync(join(release,'AndroidManifest.xml'),'utf8'),
      readFileSync(join(release,'res/xml/ctsv_network.xml'),'utf8'),
      readdirSync(apk,{recursive:true,encoding:'utf8'}),
      readFileSync(join(apk,'assets/index.android.bundle'),'latin1'))
    console.log('D9 release XML, APK paths and bundle markers OK')
  }else if(process.argv.length===2){
    console.log('D9 origin syntax only. APK not inspected.')
  }else throw Error('Supply both the Android release source directory and extracted APK, or neither')
}
