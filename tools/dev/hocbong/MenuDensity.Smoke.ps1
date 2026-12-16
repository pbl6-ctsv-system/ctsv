#requires -Version 7.0
[CmdletBinding()]param([switch]$PauseAfterBaseline,[switch]$DesktopOnly,[switch]$PauseAfterVerification)
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot;$config=Read-DevConfig $taskHome
$state=Get-Content (Join-Path $taskHome 'processes.json') -Raw|ConvertFrom-Json
foreach($p in @($state.Backend,$state.Frontend)){if(-not(Test-DevProcessIdentity $p (Get-DevProcess $p.Pid))){throw 'Daily launcher identity mismatch'}}
$taskEnvironment=@('CTSV_HB_DEV_ACCOUNTS','CTSV_FRONTEND_ORIGIN','CTSV_HB_DENSITY_PAUSE','CTSV_HB_UI_DESKTOP_ONLY','CTSV_HB_UI_VISUAL_REVIEW','NODE_EXTRA_CA_CERTS','NODE_TLS_REJECT_UNAUTHORIZED','DEBUG','NODE_DEBUG','PWDEBUG');$taskPrevious=@{}
foreach($name in $taskEnvironment){$taskPrevious[$name]=[Environment]::GetEnvironmentVariable($name,'Process')}
$accounts=@{};try{
 $env:NODE_EXTRA_CA_CERTS=Join-Path $taskHome 'https-cert.pem';$env:NODE_TLS_REJECT_UNAUTHORIZED='1';$env:DEBUG=$null;$env:NODE_DEBUG=$null;$env:PWDEBUG=$null
 foreach($role in @('admin','specialist','student')){$a=$config.Accounts.$role;$accounts[$role]=@{username=$a.Username;password=(Open-DevSecret $a.Password)}}
 $env:CTSV_HB_DEV_ACCOUNTS=$accounts|ConvertTo-Json -Compress
 $env:CTSV_FRONTEND_ORIGIN='https://127.0.0.1:'+$config.FrontendPort
 $env:CTSV_HB_UI_DESKTOP_ONLY=if($DesktopOnly){'1'}else{'0'}
 $env:CTSV_HB_DENSITY_PAUSE=if($PauseAfterBaseline){'1'}else{'0'}
 $env:CTSV_HB_UI_VISUAL_REVIEW=if($PauseAfterVerification){'1'}else{'0'}
 Push-Location $taskRoot
 try{node frontend/e2e/hocbong-menu-density-dev.mjs;if($LASTEXITCODE -ne 0){throw 'HB menu/density DEV browser failed'}}finally{Pop-Location}
}finally{foreach($role in $accounts.Keys){$accounts[$role].password=$null};$accounts.Clear();foreach($name in $taskEnvironment){[Environment]::SetEnvironmentVariable($name,$taskPrevious[$name],'Process')}}
