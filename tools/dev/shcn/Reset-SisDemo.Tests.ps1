#requires -Version 7.0
$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'Reset-SisDemo.ps1')
$checks=0
function Check([bool]$condition,[string]$label){if(-not $condition){throw $label};$script:checks++}
$refs=@([pscustomobject]@{Child='items';Parent='root'},[pscustomobject]@{Child='root';Parent='root'},[pscustomobject]@{Child='leaf';Parent='items'})
$order=@(Get-DemoDeleteOrder @('root','items','leaf') $refs)
Check (($order -join ',') -ceq 'leaf,items,root') 'Delete children before parents and permit all-row deletion of self-referencing tables.'
$order=@(Get-DemoDeleteOrder @('root','root','items') @())
Check ($order.Count -eq 2) 'Delete each table only once.'
$blocked=$false;try{Get-DemoDeleteOrder @('a','b') @([pscustomobject]@{Child='a';Parent='b'},[pscustomobject]@{Child='b';Parent='a'})|Out-Null}catch{$blocked=$true}
Check $blocked 'Reject cross-table cycles instead of disabling foreign keys.'
foreach($name in @('dbo','shcn_dot_sinh_hoat','TaiKhoan_VaiTro')){Assert-DemoIdentifier $name;$checks++}
foreach($name in @('dbo.table','x]; DELETE FROM dbo.TaiKhoan;--','', 'a b')){$blocked=$false;try{Assert-DemoIdentifier $name}catch{$blocked=$true};Check $blocked 'Reject untrusted SQL identifiers.'}
$tokens=$null;$errors=$null
[void][Management.Automation.Language.Parser]::ParseFile((Join-Path $PSScriptRoot 'Reset-SisDemo.ps1'),[ref]$tokens,[ref]$errors)
Check ($errors.Count -eq 0) 'Maintenance script must parse without executing DEV operations.'
$scriptBody=Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot 'Reset-SisDemo.ps1')
Check ($scriptBody.Contains("version='107'") -and $scriptBody.Contains('Clean applied V107 required.')) 'Maintenance guard requires latest V107 sync target schema.'
Write-Output "SHCN SIS transition checks: $checks PASS (offline; no SQL)."
