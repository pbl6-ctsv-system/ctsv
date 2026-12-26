param(
    [Parameter(Mandatory)][string]$BuildRoot,
    [ValidateSet('x86_64','arm64-v8a')][string]$Abi = 'x86_64'
)
$ErrorActionPreference = 'Stop'
$source = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$target = [IO.Path]::GetFullPath($BuildRoot)
if (Test-Path -LiteralPath $target) { throw 'Choose a new, empty build path.' }
if (!(Test-Path "$env:ANDROID_HOME\platform-tools\adb.exe")) { throw 'ANDROID_HOME is missing.' }
if (!(Select-String -LiteralPath "$env:JAVA_HOME\release" -Pattern '^JAVA_VERSION="17\.')) {
    throw 'Use the Android JDK 17 shell.'
}
New-Item -ItemType Directory -Path $target | Out-Null
foreach ($item in 'app.json','package.json','package-lock.json','assets','src','index.ts','App.tsx','tsconfig.json','tools') {
    Copy-Item -LiteralPath (Join-Path $source $item) -Destination $target -Recurse
}
Push-Location $target
try {
    npm.cmd ci --prefer-offline --no-audit --no-fund
    if ($LASTEXITCODE) { throw 'npm ci failed' }
    & .\node_modules\.bin\expo.cmd prebuild --platform android --no-install
    if ($LASTEXITCODE) { throw 'Android prebuild failed' }
    node.exe (Join-Path $PSScriptRoot 'prepare-dev.mjs')
    if ($LASTEXITCODE) { throw 'Launcher verification failed' }
    if (!(Select-String android/gradle.properties -Pattern '^EX_DEV_CLIENT_NETWORK_INSPECTOR=false$')) {
        throw 'Unexpected inspector setting'
    }
    Set-Location android
    .\gradlew.bat :app:assembleDebug "-PreactNativeArchitectures=$Abi" --max-workers=3 --console plain
    if ($LASTEXITCODE) { throw 'Gradle failed' }
    (Resolve-Path app/build/outputs/apk/debug/app-debug.apk).Path
} finally {
    Pop-Location
}
