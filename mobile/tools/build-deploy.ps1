#requires -Version 7.4
param(
    [Parameter(Mandatory)][string]$BuildRoot,
    [switch]$Aws
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$source = (Resolve-Path "$PSScriptRoot/..").Path
$target = [IO.Path]::GetFullPath($BuildRoot)
if ($target -notmatch '^[A-Za-z]:\\ctsv-d6-[a-zA-Z0-9-]+$' -or (Test-Path -LiteralPath $target)) {
    throw 'Choose a fresh, short path such as D:\ctsv-d6-build'
}
$ca = if ($Aws) {'aws'} else {(Resolve-Path -LiteralPath 'D:\PBL6-Deployment\d2\integration\caddy-d5-root.crt').Path}
$origin = if ($Aws) {'https://ctsvdut.duckdns.org'} else {'https://ctsv.home.arpa'}
if (!(Test-Path "$env:JAVA_HOME/bin/javac.exe") -or
    !(Select-String -LiteralPath "$env:JAVA_HOME/release" -Pattern '^JAVA_VERSION="21[."]')) {
    throw 'JDK 21 required'
}
$gradle = @(Get-ChildItem "$HOME/.gradle/wrapper/dists/gradle-9.4.1-bin/*/gradle-9.4.1/bin/gradle.bat")
if ($gradle.Count -ne 1) { throw 'Expected cached Gradle 9.4.1' }

New-Item -ItemType Directory -Path "$target/tools" | Out-Null
foreach ($item in 'app.json','package.json','package-lock.json','assets','src','index.ts','App.tsx','tsconfig.json','tools/with-network.cjs') {
    Copy-Item -LiteralPath "$source/$item" -Destination "$target/$item" -Recurse
}

# Only this process and its children receive the two public origins.
$vars = @{
    EXPO_PUBLIC_CTSV_API=$origin
    EXPO_PUBLIC_CTSV_ORIGIN=$origin
    EXPO_OFFLINE='1'
    EXPO_NO_TELEMETRY='1'
    EXPO_NO_DOTENV='1'
    NODE_ENV='production'
    npm_config_offline='true'
    CI='1'
}
$old = @{}
Push-Location $target
try {
    foreach ($key in $vars.Keys) {
        $old[$key] = [Environment]::GetEnvironmentVariable($key)
        [Environment]::SetEnvironmentVariable($key, $vars[$key])
    }
    npm.cmd ci --include=dev --offline --no-audit --no-fund
    & .\node_modules\.bin\expo.cmd prebuild --platform android --no-install
    node.exe "$PSScriptRoot/deploy.mjs" $ca
    if (!(Select-String android/gradle.properties -Pattern '^EX_DEV_CLIENT_NETWORK_INSPECTOR=false$')) {
        throw 'Unexpected inspector setting'
    }
    Set-Location android
    & $gradle[0].FullName --offline --no-daemon --init-script "$PSScriptRoot/jdk21.gradle" `
        '-Porg.gradle.java.installations.auto-download=false' `
        '-Porg.gradle.java.installations.auto-detect=false' `
        "-Porg.gradle.java.installations.paths=$env:JAVA_HOME" `
        '-Pandroid.builder.sdkDownload=false' '-PreactNativeArchitectures=arm64-v8a' `
        --max-workers=3 --console plain :app:assembleRelease
    (Resolve-Path 'app/build/outputs/apk/release/app-release-unsigned.apk').Path
} finally {
    foreach ($key in $old.Keys) { [Environment]::SetEnvironmentVariable($key,$old[$key]) }
    Pop-Location
}
