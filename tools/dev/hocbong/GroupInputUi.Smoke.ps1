#requires -Version 7.0
[CmdletBinding()]param()
# Historical contract only; never run this journey against the configured-group schema.
throw 'NCTDT07_RETIRED_TOOL: Use NhomCtdt.Smoke.ps1 / NhomCtdtUi.Smoke.ps1. No legacy receipts are remapped or reseeded.'
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot;$taskConfig=Read-DevConfig $taskHome
$taskState=Get-Content (Join-Path $taskHome 'processes.json') -Raw|ConvertFrom-Json
foreach($p in @($taskState.Backend,$taskState.Frontend)){if(-not(Test-DevProcessIdentity $p (Get-DevProcess $p.Pid))){throw 'Expected owned daily launcher processes'}}
if((Get-Content (Join-Path $taskHome 'build-source.sha256') -Raw).Trim() -cne (Get-DevSourceHash $taskRoot)){throw 'DEV source/JAR mismatch'}
& (Join-Path $PSScriptRoot 'DirectInput.Fixture.ps1')
$fixture=Get-Content (Join-Path $taskHome 'hocbong-group-fixture.json') -Raw|ConvertFrom-Json
$old=Get-Content (Join-Path $taskHome 'hocbong-t043-fixture.json') -Raw|ConvertFrom-Json
if($fixture.marker -cne 'SYN-HB-GROUP-20261202' -or $fixture.database -cne 'ctsv_dev' -or $old.marker -cne 'SYN-HB-T043-20261201' -or $old.database -cne 'ctsv_dev'){throw 'Wrong synthetic receipt'}
$fixture|Add-Member -NotePropertyName legacyRoundId -NotePropertyValue ([string]$old.roundId)
$accounts=@{}
$taskNames=@('CTSV_HB_DEV_ACCOUNTS','CTSV_HB_DEV_FIXTURE','CTSV_DEV_HOME','CTSV_FRONTEND_ORIGIN','NODE_EXTRA_CA_CERTS','NODE_TLS_REJECT_UNAUTHORIZED','DEBUG','NODE_DEBUG','PWDEBUG')
$previous=@{};foreach($name in $taskNames){$previous[$name]=[Environment]::GetEnvironmentVariable($name,'Process')}
try{
 foreach($role in @('specialist','student')){$account=$taskConfig.Accounts.$role;$accounts[$role]=@{username=$account.Username;password=(Open-DevSecret $account.Password)}}
 $env:CTSV_HB_DEV_ACCOUNTS=$accounts|ConvertTo-Json -Compress;$env:CTSV_HB_DEV_FIXTURE=$fixture|ConvertTo-Json -Compress;$env:CTSV_DEV_HOME=$taskHome;$env:CTSV_FRONTEND_ORIGIN='https://127.0.0.1:'+$taskConfig.FrontendPort
 $env:NODE_EXTRA_CA_CERTS=Join-Path $taskHome 'https-cert.pem';$env:NODE_TLS_REJECT_UNAUTHORIZED='1'
 $env:DEBUG=$null;$env:NODE_DEBUG=$null;$env:PWDEBUG=$null
 Push-Location (Join-Path $taskRoot 'frontend/e2e')
 try{& node hocbong-hsi07-dev.mjs;if($LASTEXITCODE -ne 0){throw 'HSI07 browser DEV failed'}}finally{Pop-Location}
}finally{foreach($name in $taskNames){[Environment]::SetEnvironmentVariable($name,$previous[$name],'Process')};$accounts.Clear()}
