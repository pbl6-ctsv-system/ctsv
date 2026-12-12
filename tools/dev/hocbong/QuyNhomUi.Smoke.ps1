#requires -Version 7.0
[CmdletBinding()]param([ValidateSet('T03.6','T03.8')][string]$Task='T03.6')
# Historical contract only; never run this journey against the configured-group schema.
throw 'NCTDT07_RETIRED_TOOL: Use NhomCtdt.Smoke.ps1 / NhomCtdtUi.Smoke.ps1. No legacy receipts are remapped or reseeded.'
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot;$config=Read-DevConfig $taskHome
$state=Get-Content (Join-Path $taskHome 'processes.json') -Raw|ConvertFrom-Json
foreach($p in @($state.Backend,$state.Frontend)){if(-not(Test-DevProcessIdentity $p (Get-DevProcess $p.Pid))){throw 'Owned daily launcher must be running'}}
if((Get-Content (Join-Path $taskHome 'build-source.sha256') -Raw).Trim() -cne (Get-DevSourceHash $taskRoot)){throw 'DEV source/JAR mismatch'}
& (Join-Path $PSScriptRoot 'QuyNhom.Fixture.ps1')
& (Join-Path $PSScriptRoot 'QuyNhomUi.Fixture.ps1')
$fixture=@{group=(Get-Content (Join-Path $taskHome 'hocbong-group-fixture.json') -Raw|ConvertFrom-Json);current=(Get-Content (Join-Path $taskHome 'hocbong-t035-fixture.json') -Raw|ConvertFrom-Json);fresh=(Get-Content (Join-Path $taskHome 'hocbong-t036-fixture.json') -Raw|ConvertFrom-Json)}
$accounts=@{};$names=@('CTSV_HB_DEV_ACCOUNTS','CTSV_HB_DEV_FIXTURE','CTSV_DEV_HOME','CTSV_FRONTEND_ORIGIN','NODE_EXTRA_CA_CERTS','NODE_TLS_REJECT_UNAUTHORIZED','DEBUG','NODE_DEBUG','PWDEBUG');$previous=@{}
foreach($n in $names){$previous[$n]=[Environment]::GetEnvironmentVariable($n,'Process')}
try{
 foreach($role in @('specialist','student')){$a=$config.Accounts.$role;$accounts[$role]=@{username=$a.Username;password=(Open-DevSecret $a.Password)}}
 $env:CTSV_HB_DEV_ACCOUNTS=$accounts|ConvertTo-Json -Compress;$env:CTSV_HB_DEV_FIXTURE=$fixture|ConvertTo-Json -Depth 10 -Compress;$env:CTSV_DEV_HOME=$taskHome;$env:CTSV_FRONTEND_ORIGIN='https://127.0.0.1:'+$config.FrontendPort
 $env:NODE_EXTRA_CA_CERTS=Join-Path $taskHome 'https-cert.pem';$env:NODE_TLS_REJECT_UNAUTHORIZED='1';$env:DEBUG=$null;$env:NODE_DEBUG=$null;$env:PWDEBUG=$null
 Push-Location (Join-Path $taskRoot 'frontend/e2e');try{& node hocbong-funds-dev.mjs $Task;if($LASTEXITCODE -ne 0){throw "$Task browser DEV failed"}}finally{Pop-Location}
}finally{foreach($n in $names){[Environment]::SetEnvironmentVariable($n,$previous[$n],'Process')};$accounts.Clear()}
