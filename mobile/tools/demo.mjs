import {mkdirSync,readFileSync,writeFileSync,copyFileSync} from 'node:fs';
import {join} from 'node:path';

export function demoGradle(source){
  const marker=/    }\r?\n    packagingOptions \{/;
  if(!marker.test(source)||!source.includes('    buildTypes {')||source.includes('        demo {'))
    throw Error('Review generated Android build types');
  return source.replace(marker,`        demo {
            initWith release
            matchingFallbacks = ['release']
            applicationIdSuffix ".demo"
            debuggable false
            signingConfig signingConfigs.debug
        }
    }
    packagingOptions {`);
}
export const security=`<network-security-config>
  <base-config cleartextTrafficPermitted="false"/>
  <domain-config cleartextTrafficPermitted="false">
    <domain includeSubdomains="false">127.0.0.1</domain>
    <trust-anchors><certificates src="@raw/ctsv_dev"/></trust-anchors>
  </domain-config>
</network-security-config>`;
export const manifest=`<manifest xmlns:android="http://schemas.android.com/apk/res/android" xmlns:tools="http://schemas.android.com/tools">
  <uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" tools:node="remove"/>
  <uses-permission android:name="android.permission.READ_EXTERNAL_STORAGE" tools:node="remove"/>
  <uses-permission android:name="android.permission.WRITE_EXTERNAL_STORAGE" tools:node="remove"/>
  <application android:allowBackup="false" android:usesCleartextTraffic="false" android:networkSecurityConfig="@xml/ctsv_network"/>
</manifest>`;

export function prepareDemo(){
  const app='android/app';
  const dir=join(app,'src/demo');
  const gradle=join(app,'build.gradle');
  const updated=demoGradle(readFileSync(gradle,'utf8'));
  for(const res of ['xml','raw','values'])mkdirSync(join(dir,'res',res),{recursive:true});
  copyFileSync(join(app,'src/debug/res/raw/ctsv_dev.cer'),join(dir,'res/raw/ctsv_dev.cer'));
  writeFileSync(join(dir,'AndroidManifest.xml'),manifest);
  writeFileSync(join(dir,'res/xml/ctsv_network.xml'),security);
  writeFileSync(join(dir,'res/values/strings.xml'),'<resources><string name="app_name">CTSV DUT · DEV</string></resources>');
  writeFileSync(gradle,updated);
}
