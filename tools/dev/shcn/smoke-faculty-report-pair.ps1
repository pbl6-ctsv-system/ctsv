#requires -Version 7.0
param([ValidateSet('pair','head-recovery')][string]$Scenario='pair')
# Existing DPAPI credentials are passed only in the child environment, never command arguments/evidence.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$smokeRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $smokeRoot 'tools/dev/Dev.Common.ps1')
$smokeConfig=Read-DevConfig (Get-DevHome $smokeRoot)
if($smokeConfig.Root -cne $smokeRoot -or $smokeConfig.FrontendPort -ne 5173){throw 'Exact DEV checkout required'}
try{
 $env:SHCN_PAIR_STAFF_PASSWORD=Open-DevSecret $smokeConfig.Accounts.admin.Password
 $env:SHCN_PAIR_CV_PASSWORD=Open-DevSecret $smokeConfig.Accounts.specialist.Password
 Push-Location (Join-Path $smokeRoot 'frontend')
 try{$entry=if($Scenario -eq 'head-recovery'){'e2e/shcn-head-recovery-real.mjs'}else{'e2e/shcn-faculty-report-pair-real.mjs'};& node.exe $entry;if($LASTEXITCODE -ne 0){throw 'Real desktop smoke failed; inspect redacted evidence.'}}finally{Pop-Location}
}finally{$env:SHCN_PAIR_STAFF_PASSWORD=$null;$env:SHCN_PAIR_CV_PASSWORD=$null}
