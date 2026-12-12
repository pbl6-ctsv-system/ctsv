#requires -Version 7.0
[CmdletBinding()]param([switch]$ReadOnly,[switch]$LayoutOnly)
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot;$config=Read-DevConfig $taskHome
$state=Get-Content (Join-Path $taskHome 'processes.json') -Raw|ConvertFrom-Json
foreach($process in @($state.Backend,$state.Frontend)){if(-not(Test-DevProcessIdentity $process (Get-DevProcess $process.Pid))){throw 'Daily launcher identity mismatch'}}
if((Get-Content (Join-Path $taskHome 'build-source.sha256') -Raw).Trim() -cne (Get-DevSourceHash $taskRoot)){throw 'DEV source/JAR mismatch'}
& (Join-Path $PSScriptRoot 'NhomCtdt.Fixture.ps1') # Guard/PLAN only. Never Apply or change source/CSV.
$fixture=Get-Content (Join-Path $taskHome 'hocbong-nctdt-fixture.json') -Raw|ConvertFrom-Json
$published=Get-Content (Join-Path $taskHome 'hocbong-nctdt-smoke.json') -Raw|ConvertFrom-Json
if($fixture.Marker -cne 'SYN-HB-NCTDT-20261212' -or $fixture.Database -cne 'ctsv_dev' -or $published.Marker -cne $fixture.Marker -or $published.Database -cne 'ctsv_dev'){throw 'Owned fixture receipt mismatch'}
$names=@('CTSV_HB_DEV_ACCOUNTS','CTSV_HB_DEV_FIXTURE','CTSV_HB_DEV_PUBLISHED','CTSV_DEV_HOME','CTSV_FRONTEND_ORIGIN','NODE_EXTRA_CA_CERTS','NODE_TLS_REJECT_UNAUTHORIZED','DEBUG','NODE_DEBUG','PWDEBUG');$before=@{};$accounts=@{}
foreach($n in $names){$before[$n]=[Environment]::GetEnvironmentVariable($n,'Process')}
try{
 foreach($role in @('specialist','student')){$a=$config.Accounts.$role;$accounts[$role]=@{username=$a.Username;password=(Open-DevSecret $a.Password)}}
 $env:CTSV_HB_DEV_ACCOUNTS=$accounts|ConvertTo-Json -Compress;$env:CTSV_HB_DEV_FIXTURE=$fixture|ConvertTo-Json -Depth 8 -Compress;$env:CTSV_HB_DEV_PUBLISHED=$published|ConvertTo-Json -Depth 8 -Compress
 $env:CTSV_DEV_HOME=$taskHome;$env:CTSV_FRONTEND_ORIGIN='https://127.0.0.1:'+$config.FrontendPort;$env:NODE_EXTRA_CA_CERTS=Join-Path $taskHome 'https-cert.pem';$env:NODE_TLS_REJECT_UNAUTHORIZED='1';$env:DEBUG=$null;$env:NODE_DEBUG=$null;$env:PWDEBUG=$null
 Push-Location (Join-Path $taskRoot 'frontend/e2e');try{$taskArgs=@($(if($LayoutOnly){'hocbong-configured-groups-layout-dev.mjs'}else{'hocbong-configured-groups-dev.mjs'}));if($ReadOnly){$taskArgs+='--read-only'};& node @taskArgs;if($LASTEXITCODE -ne 0){throw 'NCTDT DEV browser smoke failed'}}finally{Pop-Location}
}finally{foreach($n in $names){[Environment]::SetEnvironmentVariable($n,$before[$n],'Process')};$accounts.Clear()}
