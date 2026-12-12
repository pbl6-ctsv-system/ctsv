#requires -Version 7.0
[CmdletBinding()]param([switch]$ApplySyntheticGrant,[switch]$PrepareSyntheticFixture)
# Historical contract only; never run this journey against the configured-group schema.
throw 'NCTDT07_RETIRED_TOOL: Use NhomCtdt.Smoke.ps1 / NhomCtdtUi.Smoke.ps1. No legacy receipts are remapped or reseeded.'
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot;$config=Read-DevConfig $taskHome
$state=Get-Content (Join-Path $taskHome 'processes.json') -Raw|ConvertFrom-Json
foreach($process in @($state.Backend,$state.Frontend)){
 if(-not(Test-DevProcessIdentity $process (Get-DevProcess $process.Pid))){throw 'Daily launcher identity mismatch'}
}
if((Get-Content (Join-Path $taskHome 'build-source.sha256') -Raw).Trim() -cne (Get-DevSourceHash $taskRoot)){throw 'DEV source/JAR mismatch'}
& (Join-Path $PSScriptRoot 'Check-BanXuatDatabase.ps1') -Target Dev -Mode Guard
if(-not $?){throw 'DEV guard failed'}
$fixturePath=Join-Path $taskHome 'hocbong-t091a-fixture.json'
$publishedPath=Join-Path $taskHome 'hocbong-hbaz-sample.json'
if(-not(Test-Path $publishedPath)){$publishedPath=Join-Path $taskHome 'hocbong-t091a-smoke.json'}
$emptyReceipt=@{Marker='SYN-HB-T091A-20261211';Database='ctsv_dev'}
$fixture=if(Test-Path $fixturePath){Get-Content $fixturePath -Raw|ConvertFrom-Json}elseif($PrepareSyntheticFixture){$emptyReceipt}else{throw 'Prepare the owned HBAZ sample first'}
$published=if(Test-Path $publishedPath){Get-Content $publishedPath -Raw|ConvertFrom-Json}elseif($PrepareSyntheticFixture){$emptyReceipt}else{throw 'Prepare the owned HBAZ sample first'}
if($fixture.Marker -cne 'SYN-HB-T091A-20261211' -or $fixture.Database -cne 'ctsv_dev' -or $published.Marker -cne $fixture.Marker -or $published.Database -cne 'ctsv_dev'){throw 'Owned fixture receipt mismatch'}
$names=@('CTSV_HB_DEV_ACCOUNTS','CTSV_HB_DEV_FIXTURE','CTSV_HB_DEV_PUBLISHED','CTSV_HB_APPLY_GRANT','CTSV_HB_PREPARE_FIXTURE','CTSV_DEV_HOME','CTSV_FRONTEND_ORIGIN','NODE_EXTRA_CA_CERTS','NODE_TLS_REJECT_UNAUTHORIZED','DEBUG','NODE_DEBUG','PWDEBUG');$before=@{};$accounts=@{}
foreach($name in $names){$before[$name]=[Environment]::GetEnvironmentVariable($name,'Process')}
try {
 foreach($role in @('admin','specialist','student')){
  $account=$config.Accounts.$role
  if(-not $account.Username.StartsWith('dev.')){throw 'Only configured synthetic DEV accounts are permitted'}
  $accounts[$role]=@{username=$account.Username;password=(Open-DevSecret $account.Password)}
 }
 $env:CTSV_HB_DEV_ACCOUNTS=$accounts|ConvertTo-Json -Compress
 $env:CTSV_HB_DEV_FIXTURE=$fixture|ConvertTo-Json -Depth 8 -Compress
 $env:CTSV_HB_DEV_PUBLISHED=$published|ConvertTo-Json -Depth 8 -Compress
 $env:CTSV_HB_APPLY_GRANT=if($ApplySyntheticGrant){'true'}else{'false'}
 $env:CTSV_HB_PREPARE_FIXTURE=if($PrepareSyntheticFixture){'true'}else{'false'}
 $env:CTSV_DEV_HOME=$taskHome;$env:CTSV_FRONTEND_ORIGIN='https://127.0.0.1:'+$config.FrontendPort
 $env:NODE_EXTRA_CA_CERTS=Join-Path $taskHome 'https-cert.pem';$env:NODE_TLS_REJECT_UNAUTHORIZED='1';$env:DEBUG=$null;$env:NODE_DEBUG=$null;$env:PWDEBUG=$null
 Push-Location (Join-Path $taskRoot 'frontend/e2e')
 try {& node hocbong-authz-dev.mjs;if($LASTEXITCODE -ne 0){throw 'HBAZ DEV browser smoke failed'}} finally {Pop-Location}
} finally {
 foreach($name in $names){[Environment]::SetEnvironmentVariable($name,$before[$name],'Process')}
 $accounts.Clear()
}
