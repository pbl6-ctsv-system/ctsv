#requires -Version 7.0
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot 'Scheduling.Fixture.ps1')
$checks=0
function Check([bool]$condition,[string]$name){if(-not $condition){throw "FAIL: $name"};$script:checks++;Write-Output "PASS: $name"}
$fixture=New-ShcnSchedulingFixture
Check ($fixture.Courses.Count -eq 2) 'exactly two signed-teacher course mappings'
Check (($fixture.Courses.Teacher | Sort-Object -Unique) -join ',' -ceq 'DEV-SHCN-GV-001,DEV-SHCN-GV-B') 'teacher codes match effective assignment'
Check (@($fixture.Courses | Where-Object {$_.Code.Substring(7,4) -cne '2610' -or $_.Semester -cne '2610'}).Count -eq 0) 'CSV-compatible semester position and explicit semester'
Check ($fixture.Rooms.Count -eq 14) 'fourteen room scenarios'
Check (@($fixture.Rooms | Where-Object {$_.Present -and -not $_.Locked -and -not $_.Unused}).Count -eq 11) 'eleven usable rooms'
Check ((@($fixture.Rooms.Building | Sort-Object -Unique) -join ',') -ceq 'A,B,C,E,F,G,H,S') 'priority and fallback buildings'
Check (@($fixture.Rooms | Where-Object {$_.Code.Length -gt 32}).Count -eq 0) 'persistable room codes'
Check ($fixture.Locks.Count -eq 3 -and $fixture.LockDetails.Count -eq 3) 'three joined lock examples'
$courses=@{};foreach($c in $fixture.Courses){$courses[$c.Code]=$c.Teacher}
Check (@($fixture.Usage | Where-Object {$_.Course -and -not $courses.ContainsKey($_.Course)}).Count -eq 0) 'every teaching slot has an exact course mapping'
Check (@($fixture.Usage | Where-Object {$_.First -lt 1 -or $_.Last -gt 14 -or $_.First -gt $_.Last}).Count -eq 0) 'valid source periods'
Check (@($fixture.Usage | Where-Object {[datetime]$_.Date -lt [datetime]$fixture.From -or [datetime]$_.Date -gt [datetime]$fixture.Until}).Count -eq 0) 'all source dates within fixture range'
foreach($kind in @('Hidden','Online','Exam','Holiday')){Check (@($fixture.Usage | Where-Object {$_[$kind]}).Count -gt 0) "R8 $kind scenario exists"}
foreach($table in @('Rooms','Usage','Locks','LockDetails')){Check ((@($fixture[$table].Key | Sort-Object -Unique).Count) -eq $fixture[$table].Count) "unique ownership keys: $table"}
Check (@($fixture.Usage | Where-Object {$_.Date -eq '2026-12-09' -and $courses[$_.Course] -eq 'DEV-SHCN-GV-001' -and $_.First -eq 11 -and $_.Last -eq 12}).Count -eq 1) 'current online teacher busy in priority slot'
Check (@($fixture.Usage | Where-Object {$_.Date -eq '2026-12-09' -and $_.Course -and $courses[$_.Course] -eq 'DEV-SHCN-GV-001' -and $_.Last -ge 13}).Count -eq 0) 'current online teacher has evening fallback'
Check (@($fixture.Usage | Where-Object {$_.Date -eq '2026-12-17' -and $_.Course -and $courses[$_.Course] -eq 'DEV-SHCN-GV-B' -and $_.First -le 12 -and $_.Last -ge 11}).Count -eq 0) 'current offline B teacher free in priority slot'
Check (@($fixture.Usage | Where-Object {$_.Date -eq '2027-01-01' -and $_.Holiday}).Count -eq 1) 'holiday marker independent of teacher mapping'
$meta=[pscustomobject]@{dbname='ctsv_dev';instance_name='DEV2022';owned=1;compatibility_level=160;collation_name='Vietnamese_100_CI_AS_SC';marker='ctsv-local-dev-v1'}
Assert-ShcnSchedulingTarget $meta;Check $true 'exact DEV metadata accepted'
foreach($key in @('dbname','instance_name','owned','compatibility_level','collation_name','marker')){
 $bad=[pscustomobject]@{};foreach($p in $meta.PSObject.Properties){$bad|Add-Member -NotePropertyName $p.Name -NotePropertyValue $p.Value};$bad.$key=if($key -in @('owned','compatibility_level')){0}else{'WRONG'}
 $rejected=$false;try{Assert-ShcnSchedulingTarget $bad}catch{$rejected=$true};Check $rejected "reject wrong target: $key"
}
Write-Output "RESULT: $checks checks PASS; SQL=NONE; HTTP=NONE"
