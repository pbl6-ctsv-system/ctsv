#requires -Version 7.0
[CmdletBinding()]
param([switch]$Discover)
$ErrorActionPreference='Stop'
. "$PSScriptRoot/Authz.Dev.Common.ps1"
$oldCredentials=[Environment]::GetEnvironmentVariable('SHCN_AUTHZ_DEV_CREDENTIALS','Process')
$oldCertificate=[Environment]::GetEnvironmentVariable('NODE_EXTRA_CA_CERTS','Process')
try{
 Open-ShcnTarget
 $names=if($Discover){@('11088')}else{@('11088','10355','10130','11333','123230213','123230108','10125')}
 $credentials=@{}
 foreach($name in $names){
  $null=Get-ShcnAccount $name
  $credentials[$name]=Open-DevSecret (Get-ShcnEncryptedPassword $name)
 }
 $env:SHCN_AUTHZ_DEV_CREDENTIALS=$credentials|ConvertTo-Json -Compress
 $env:NODE_EXTRA_CA_CERTS=Join-Path $shcnHome 'https-cert.pem'
 $arguments=@((Join-Path $shcnRoot 'frontend/e2e/shcn-authz-dev-real.mjs'))
 if($Discover){$arguments+='--discover'}
 & node.exe @arguments
 if($LASTEXITCODE -ne 0){throw 'Real desktop SHCN Authz smoke failed; inspect the redacted browser report.'}
}finally{
 if(Get-Variable credentials -ErrorAction SilentlyContinue){$credentials.Clear()}
 [Environment]::SetEnvironmentVariable('SHCN_AUTHZ_DEV_CREDENTIALS',$oldCredentials,'Process')
 [Environment]::SetEnvironmentVariable('NODE_EXTRA_CA_CERTS',$oldCertificate,'Process')
 Close-ShcnTask
}
