param(
    [Parameter(Mandatory)][string]$BuildRoot,
    [ValidateSet('x86_64','arm64-v8a')][string]$Abi = 'x86_64',
    [switch]$Demo
)
$ErrorActionPreference = 'Stop'
$source = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$target = [IO.Path]::GetFullPath($BuildRoot)
if (Test-Path -LiteralPath $target) { throw 'Choose a new, empty build path.' }
if (!(Test-Path "$env:ANDROID_HOME\platform-tools\adb.exe")) { throw 'ANDROID_HOME is missing.' }
if (!$env:JAVA_HOME -or
    !(Test-Path -LiteralPath "$env:JAVA_HOME\bin\java.exe" -PathType Leaf) -or
    !(Test-Path -LiteralPath "$env:JAVA_HOME\bin\javac.exe" -PathType Leaf) -or
    !(Test-Path -LiteralPath "$env:JAVA_HOME\release" -PathType Leaf) -or
    !(Select-String -LiteralPath "$env:JAVA_HOME\release" -Pattern '^JAVA_VERSION="21[."]')) {
    throw 'Set JAVA_HOME to a JDK 21 installation (including javac).'
}
New-Item -ItemType Directory -Path $target | Out-Null
foreach ($item in 'app.json','package.json','package-lock.json','assets','src','index.ts','App.tsx','tsconfig.json','tools') {
    Copy-Item -LiteralPath (Join-Path $source $item) -Destination $target -Recurse
}
Push-Location $target
$oldApi = $env:EXPO_PUBLIC_CTSV_API
$oldOrigin = $env:EXPO_PUBLIC_CTSV_ORIGIN
$oldMode = $env:NODE_ENV
try {
    npm.cmd ci --prefer-offline --no-audit --no-fund
    if ($LASTEXITCODE) { throw 'npm ci failed' }
    & .\node_modules\.bin\expo.cmd prebuild --platform android --no-install
    if ($LASTEXITCODE) { throw 'Android prebuild failed' }
    $variant = if ($Demo) { 'demo' } else { 'debug' }
    node.exe (Join-Path $PSScriptRoot 'prepare-dev.mjs') $variant
    if ($LASTEXITCODE) { throw 'Launcher verification failed' }
    if ($Demo) {
        $origins = Get-Content -LiteralPath .env.production.local -Raw | ConvertFrom-StringData
        $env:EXPO_PUBLIC_CTSV_API = $origins.EXPO_PUBLIC_CTSV_API
        $env:EXPO_PUBLIC_CTSV_ORIGIN = $origins.EXPO_PUBLIC_CTSV_ORIGIN
        $env:NODE_ENV = 'production'
    }
    if (!(Select-String android/gradle.properties -Pattern '^EX_DEV_CLIENT_NETWORK_INSPECTOR=false$')) {
        throw 'Unexpected inspector setting'
    }
    Set-Location android
    $task = if ($Demo) { ':app:assembleDemo' } else { ':app:assembleDebug' }
    .\gradlew.bat --init-script "$target\tools\jdk21.gradle" `
        '-Porg.gradle.java.installations.auto-download=false' `
        '-Porg.gradle.java.installations.auto-detect=false' `
        "-Porg.gradle.java.installations.paths=$env:JAVA_HOME" `
        "-PreactNativeArchitectures=$Abi" --max-workers=3 --console plain $task
    if ($LASTEXITCODE) { throw 'Gradle failed' }
    (Resolve-Path "app/build/outputs/apk/$variant/app-$variant.apk").Path
} finally {
    $env:EXPO_PUBLIC_CTSV_API = $oldApi
    $env:EXPO_PUBLIC_CTSV_ORIGIN = $oldOrigin
    $env:NODE_ENV = $oldMode
    Pop-Location
}
