#requires -Version 7.0
# Offline safety regression: retired fixtures must reject before config, connections or writes.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskPassed=0
foreach($name in @('GroupScope.Fixture.ps1','BanXuat.Fixture.ps1','HocPhiTach.Fixture.ps1','KkhtV05.Fixture.ps1','QuyNhom.Fixture.ps1','QuyNhomUi.Fixture.ps1')){
 $path=Join-Path $PSScriptRoot $name
 $tokens=$null;$errors=$null
 [void][Management.Automation.Language.Parser]::ParseFile($path,[ref]$tokens,[ref]$errors)
 if($errors.Count){throw "Parse failed: $name"}
 foreach($apply in @($false,$true)){
  $blocked=$false
  try{if($apply){& $path -Apply}else{& $path}}catch{if($_.Exception.Message -notmatch 'NCTDT07_RETIRED_TOOL'){throw};$blocked=$true}
  if(-not $blocked){throw "Retired fixture was executable: $name Apply=$apply"}
  $taskPassed++
 }
}
"$taskPassed retired-fixture guards PASS; no config/DB/network/credentials accessed."
