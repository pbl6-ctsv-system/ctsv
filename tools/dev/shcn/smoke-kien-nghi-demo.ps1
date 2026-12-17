#requires -Version 7.0
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $root 'tools/dev/Dev.Common.ps1')
$cfg=Read-DevConfig (Get-DevHome $root)
if($cfg.Root -cne $root -or $cfg.FrontendPort -ne 5173){throw 'Exact DEV checkout required'}
$fixture=Get-Content (Join-Path $root 'target/shcn-kn-dev-seed/seed-first.json') -Raw -Encoding utf8|ConvertFrom-Json
if($fixture.Package -cne 'ctsv.shcn.dev.recommendations-demo' -or $fixture.State -cne 'READY' -or $fixture.Round -le 0){throw 'Owned seeded fixture metadata required'}
try{
 $env:SHCN_KN_PASSWORD=Open-DevSecret $cfg.Accounts.specialist.Password;$env:SHCN_KN_ROUND_ID=[string]$fixture.Round
 Push-Location (Join-Path $root 'frontend');try{& node.exe e2e/shcn-kn-demo-real.mjs;if($LASTEXITCODE -ne 0){throw 'KN DEMO browser smoke failed; inspect retained context/evidence'}}finally{Pop-Location}
}finally{$env:SHCN_KN_PASSWORD=$null;$env:SHCN_KN_ROUND_ID=$null}
