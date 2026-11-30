#requires -Version 7.0
# Parse and execute ownership guard only. No DB/config/network/credentials.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$tokens=$null;$errors=$null
$ast=[Management.Automation.Language.Parser]::ParseFile((Join-Path $PSScriptRoot 'KkhtV05.Fixture.ps1'),[ref]$tokens,[ref]$errors)
if($errors.Count){throw ($errors|Out-String)}
$guard=$ast.Find({param($n)$n -is [Management.Automation.Language.FunctionDefinitionAst] -and $n.Name -eq 'Assert-HbFixtureRow'},$true)
. ([scriptblock]::Create($guard.Extent.Text))
$passed=0
foreach($case in @(
 @{name='owned exact';row=@{ma='SYN';he_thong_nguon_id=$null};expected=@{ma='SYN'};reject=$false},
 @{name='foreign collision';row=@{ma='USER'};expected=@{ma='SYN'};reject=$true},
 @{name='case collision';row=@{ma='syn'};expected=@{ma='SYN'};reject=$true},
 @{name='SIS row';row=@{ma='SYN';he_thong_nguon_id=1};expected=@{ma='SYN'};reject=$true},
 @{name='deleted row';row=@{ma='SYN';thoi_diem_xoa=[datetime]::Today};expected=@{ma='SYN'};reject=$true},
 @{name='missing field';row=@{};expected=@{ma='SYN'};reject=$true},
 @{name='date normalization';row=@{date=[datetime]'2094-01-01'};expected=@{date='2094-01-01'};reject=$false},
 @{name='decimal scale';row=@{ratio=[decimal]'0.5000000000'};expected=@{ratio=[decimal]'0.5'};reject=$false},
 @{name='changed decimal';row=@{ratio=[decimal]'0.6'};expected=@{ratio=[decimal]'0.5'};reject=$true},
 @{name='null mismatch';row=@{id=1};expected=@{id=$null};reject=$true}
)){
 $rejected=$false;try{Assert-HbFixtureRow $case.row $case.expected}catch{$rejected=$true}
 if($rejected -ne $case.reject){throw ('FAIL '+$case.name)};$passed++
}
Write-Output "$passed fixture ownership/parse checks PASS; no DB accessed."
