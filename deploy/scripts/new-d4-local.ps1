#requires -Version 7.4
param([string]$Root='D:\PBL6-Deployment\d2')
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
$p=Join-Path $Root integration
& "$PSScriptRoot/check-d2-path.ps1" $p
if (!(Get-Acl $p).AreAccessRulesProtected -or !(Select-String -LiteralPath "$p/project.env" -Pattern '^DEPLOY_PROJECT=ctsv-d2-integration$' -Quiet)) { throw 'Integration only' }
foreach($file in 'd4.env','provider-d4.env','sync.env','accounts.env','sis-trust.p12') {
    if(Test-Path "$p/$file"){throw "Already exists: $file"}
}
function New-D4Secret { 'D4a!'+[Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24)) }
function Write-D4File($name,$lines) {
    $out=[IO.File]::Open("$p/$name",'CreateNew','Write','None')
    try { $out.Write([Text.Encoding]::UTF8.GetBytes(($lines -join [char]10)+[char]10)) } finally { $out.Dispose() }
}
$resources=(Get-Content "$PSScriptRoot/../../src/main/resources/contracts/ct26-resources.json" -Raw | ConvertFrom-Json).resource
if (($resources | Sort-Object -Unique).Count -ne 27) { throw 'Expected CT26 contract' }
$login=ConvertFrom-StringData (Get-Content "$p/sis_runtime.env" -Raw)
if ($login.D2_USER -ne 'sis_runtime' -or !$login.D2_PASSWORD -or !$login.D2_TRUST_PASSWORD) {throw 'Missing D2 credentials'}
$key=New-D4Secret
$pass=New-D4Secret
try {
    $env:D4_STORE_PASS=$pass
    keytool -importcert -noprompt -alias sis -file "$p/daotao-api.crt" -keystore "$p/sis-trust.p12" -storetype PKCS12 -storepass:env D4_STORE_PASS
} finally { Remove-Item Env:D4_STORE_PASS -ErrorAction SilentlyContinue }
Write-D4File 'd4.env' @('CTSV_IMAGE=ctsv-d4/ctsv:local')
Write-D4File 'provider-d4.env' @('SPRING_DATASOURCE_USERNAME=sis_runtime',"SPRING_DATASOURCE_PASSWORD=$($login.D2_PASSWORD)",
    "SQL_TRUST_PASSWORD=$($login.D2_TRUST_PASSWORD)","SIS_CT26_SERVICEKEYS_CTSV=$key","SIS_CT26_SERVICERESOURCES_CTSV=$($resources -join ',')")
Write-D4File 'sync.env' @("CTSV_SYNC_SERVICEKEY=$key","CTSV_SYNC_TRUSTPASSWORD=$pass",'CTSV_SYNC_EXPECTEDINSTANCE=default@sqlserver')
Write-D4File 'accounts.env' @(foreach($account in 'D4SV01','D4SV02','D4CB01','D4CB02','D4CB03') { "D4_PASSWORD_$account=$(New-D4Secret)" })
