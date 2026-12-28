#requires -Version 7.4
param([Parameter(Mandatory)][string]$BuildRoot, [switch]$CreateSigningKey, [switch]$Aws)
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
$dir='D:\PBL6-Deployment\d6-signing'
$key="$dir\deploy.p12"
$password="$dir\password.txt"
$inputApk=Join-Path $BuildRoot 'android/app/build/outputs/apk/release/app-release-unsigned.apk'
$apk=Join-Path $BuildRoot 'ctsv-d6-arm64.apk'
$tools="$env:ANDROID_HOME/build-tools/37.0.0"
if (!(Test-Path $inputApk -PathType Leaf) -or (Test-Path $apk)) {throw 'Expected a fresh release build'}
$info=& "$tools/aapt.exe" dump badging $inputApk
if ($info[0] -notmatch "^package: name='vn\.dut\.ctsv\.mobile\.deploy'" -or ($info -match 'application-debuggable') -or
    !($info -match "^native-code: 'arm64-v8a'\s*$")) { throw 'Unexpected APK manifest or ABI' }
& "$tools/zipalign.exe" -c -P 16 4 $inputApk
$archive=[IO.Compression.ZipFile]::OpenRead($inputApk)
try {
    if ($archive.Entries.FullName -match '(?i)\.(p12|pfx|jks|keystore|key|pem)$|ctsv_dev|(^|/)\.env($|\.)') {
        throw 'Unexpected private or DEV resource'
    }
    $bundle=$archive.GetEntry('assets/index.android.bundle').Open()
    $reader=[IO.StreamReader]::new($bundle,[Text.Encoding]::ASCII)
    try { $code=$reader.ReadToEnd() } finally { $reader.Dispose() }
    $origin=if($Aws){'https://ctsvdut.duckdns.org'}else{'https://ctsv.home.arpa'}
    if (!$code.Contains($origin) -or $code -match 'https?://(127\.0\.0\.1|localhost|10\.0\.2\.2):8443') {
        throw 'Missing deploy origin or unexpected backend'
    }
    if($Aws){
        if($code.Contains('ctsv.home.arpa') -or $archive.Entries.FullName -match '\.(cer|crt|der)$'){throw 'Unexpected CA or host'}
    } else {
    $hash=[Security.Cryptography.SHA256]::Create()
    $caFile='D:\PBL6-Deployment\d2\integration\caddy-d5-root.crt'
    $ca=[Security.Cryptography.X509Certificates.X509Certificate2]::CreateFromPem([IO.File]::ReadAllText($caFile))
    try {
        $expected=[Convert]::ToHexString($hash.ComputeHash($ca.RawData))
        $found=0
        foreach ($entry in $archive.Entries | Where-Object Length -eq $ca.RawData.Length) {
            $stream=$entry.Open()
            try { if ([Convert]::ToHexString($hash.ComputeHash($stream)) -eq $expected) { $found++ } }
            finally { $stream.Dispose() }
        }
        if ($found -ne 1) { throw 'Expected one D5 public CA' }
    } finally { $hash.Dispose(); $ca.Dispose() }
    }
} finally { $archive.Dispose() }
$sid=[Security.Principal.WindowsIdentity]::GetCurrent().User.Value
if ($CreateSigningKey) {
    if (Test-Path -LiteralPath $dir) {throw 'Do not replace signing material'}
    New-Item -ItemType Directory -Path $dir | Out-Null
    icacls.exe $dir /inheritance:r /grant:r "*${sid}:(OI)(CI)F" | Out-Null
}
foreach ($path in @('D:\PBL6-Deployment',$dir)) {
    if (((Get-Item $path).Attributes -band [IO.FileAttributes]::ReparsePoint) -or (Test-Path "$path/.git")) {
        throw 'Signing directory must be outside Git and junctions'
    }
}
function Assert-PrivateFile($path) {
    $acl=Get-Acl -LiteralPath $path
    if ($acl.Access.Count -ne 1 -or $acl.Access[0].IdentityReference.Translate([Security.Principal.SecurityIdentifier]).Value -ne $sid) {
        throw 'Signing path must be accessible only to the current user'
    }
}
Assert-PrivateFile $dir
if ($CreateSigningKey) {
    $random=[Security.Cryptography.RandomNumberGenerator]::GetBytes(36)
    [IO.File]::WriteAllText($password,[Convert]::ToBase64String($random))
    & "$env:JAVA_HOME/bin/keytool.exe" -genkeypair -alias ctsv-d6 -dname 'CN=CTSV D6 Local' -keyalg RSA -keysize 3072 -validity 3650 -keystore $key -storetype PKCS12 -storepass:file $password
}
Assert-PrivateFile $key
Assert-PrivateFile $password
& "$tools/apksigner.bat" sign --ks $key --ks-key-alias ctsv-d6 --ks-pass "file:$password" --out $apk $inputApk
& "$tools/apksigner.bat" verify --verbose --print-certs $apk
& "$tools/zipalign.exe" -c -P 16 4 $apk
Get-FileHash $apk
