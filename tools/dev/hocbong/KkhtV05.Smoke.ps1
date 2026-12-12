#requires -Version 7.0
# Daily launcher/ctsv_dev only. Passwords/tokens/cookies stay in process memory.
# Historical contract only; never run this journey against the configured-group schema.
throw 'NCTDT07_RETIRED_TOOL: Use NhomCtdt.Smoke.ps1 / NhomCtdtUi.Smoke.ps1. No legacy receipts are remapped or reseeded.'
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskDevHome=Get-DevHome $taskRoot;$taskConfig=Read-DevConfig $taskDevHome
$taskState=Get-Content (Join-Path $taskDevHome 'processes.json') -Raw|ConvertFrom-Json
foreach($saved in @($taskState.Backend,$taskState.Frontend)){if(-not(Test-DevProcessIdentity $saved (Get-DevProcess $saved.Pid))){throw 'Expected daily launcher processes; no alternative backend/test DB fallback'}}
if((Get-Content (Join-Path $taskDevHome 'build-source.sha256') -Raw).Trim() -ne (Get-DevSourceHash $taskRoot)){throw 'DEV source/JAR is stale; build/start through dev.ps1 first'}
& (Join-Path $PSScriptRoot 'KkhtV05.Fixture.ps1') # Read-only DB/config/owner guard, no seed from smoke/start.
$taskManifest=Get-Content (Join-Path $taskDevHome 'hocbong-v05-fixture.json') -Raw|ConvertFrom-Json
if($taskManifest.database -ne 'ctsv_dev' -or $taskManifest.marker -ne 'SYN-HB-V05-20261130'){throw 'Unexpected fixture owner/target'}
$taskAccounts=@{}
foreach($role in @('specialist','student')){$taskAccounts[$role]=@{username=$taskConfig.Accounts.$role.Username;password=(Open-DevSecret $taskConfig.Accounts.$role.Password)}}
$taskNames=@('CTSV_DEV_HOME','CTSV_FRONTEND_ORIGIN','CTSV_HB_DEV_FIXTURE','CTSV_HB_DEV_ACCOUNTS','CTSV_HB_KEEP_ON_FAILURE','CTSV_CHROME_PATH','NODE_EXTRA_CA_CERTS','NODE_TLS_REJECT_UNAUTHORIZED','DEBUG','NODE_DEBUG','PWDEBUG')
$taskPrevious=@{};foreach($name in $taskNames){$taskPrevious[$name]=[Environment]::GetEnvironmentVariable($name,'Process')}
try{
 $env:CTSV_DEV_HOME=$taskDevHome;$env:CTSV_FRONTEND_ORIGIN='https://127.0.0.1:'+$taskConfig.FrontendPort
 $env:CTSV_HB_DEV_FIXTURE=$taskManifest|ConvertTo-Json -Compress;$env:CTSV_HB_DEV_ACCOUNTS=$taskAccounts|ConvertTo-Json -Compress
 $env:CTSV_HB_KEEP_ON_FAILURE='1'
 $env:NODE_EXTRA_CA_CERTS=Join-Path $taskDevHome 'https-cert.pem';$env:NODE_TLS_REJECT_UNAUTHORIZED='1'
 $env:DEBUG=$null;$env:NODE_DEBUG=$null;$env:PWDEBUG=$null
 if(-not $env:CTSV_CHROME_PATH -and (Test-Path 'C:/Program Files/Google/Chrome/Application/chrome.exe')){$env:CTSV_CHROME_PATH='C:/Program Files/Google/Chrome/Application/chrome.exe'}
 Push-Location $taskRoot
 try{& node frontend/e2e/hocbong-v05-dev.mjs;$taskResult=$LASTEXITCODE}finally{Pop-Location}
 if($taskResult -ne 0){throw 'DEV KKHT0.5 smoke failed; inspect terminal, preserve fixture and read backend before retry'}
}finally{foreach($name in $taskNames){[Environment]::SetEnvironmentVariable($name,$taskPrevious[$name],'Process')};$taskAccounts.Clear()}
