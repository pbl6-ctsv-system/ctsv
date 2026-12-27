#requires -Version 7.0
$ErrorActionPreference='Stop'
. "$PSScriptRoot/SemesterFaculty2520.Plan.ps1"
. "$PSScriptRoot/SisAssignments.Plan.ps1"
function Require-SeedTest($Condition,[string]$Message){if(-not $Condition){throw $Message}}
$candidates=@(
 [pscustomobject]@{staff_id=1;teacher_code='T1';teacher_name='One';faculty_code='A';has_login=1},
 [pscustomobject]@{staff_id=2;teacher_code='T2';teacher_name='Two';faculty_code='B';has_login=1},
 [pscustomobject]@{staff_id=3;teacher_code='T3';teacher_name='Three';faculty_code='A';has_login=1}
)
$classes=@(
 [pscustomobject]@{class_id=10;class_code='L1';class_name='One';faculty_code='A'},
 [pscustomobject]@{class_id=11;class_code='L2';class_name='Two';faculty_code='A'},
 [pscustomobject]@{class_id=12;class_code='L3';class_name='Three';faculty_code='B'}
)
$source=@([pscustomobject]@{class_id=10;gvcn_id=1;source_id='S1';source_teacher_code='T1'})
$p=New-SemesterFaculty2520Plan $classes $source $candidates
Require-SeedTest ($p.lines.Count -eq 3 -and $p.preserved -eq 1 -and $p.added -eq 2) 'Coverage/source counts'
Require-SeedTest ($p.lines[0].maGiaoVien -ceq 'T1' -and $p.lines[0].origin -ceq 'SIS_GVCN') 'Original valid GVCN changed'
Require-SeedTest ($p.lines[1].maGiaoVien -ceq 'T3' -and $p.lines[2].maGiaoVien -ceq 'T2') 'Same-faculty selection and balanced completion'
$repeat=New-SemesterFaculty2520Plan $classes $source $candidates
Require-SeedTest ((Get-SisAssignmentHash $repeat.lines) -ceq (Get-SisAssignmentHash $p.lines)) 'Replay produced different teachers'
$bad=@([pscustomobject]@{class_id=10;gvcn_id=2;source_id='S1';source_teacher_code='T2'})
$moved=New-SemesterFaculty2520Plan @($classes[0]) $bad $candidates
Require-SeedTest ($moved.added -eq 1 -and $moved.lines[0].maGiaoVien -cne 'T2' -and $moved.lines[0].reason -ceq 'SOURCE_GVCN_NOT_SELECTABLE_IN_FACULTY' -and $moved.lines[0].sourceTeacher -ceq 'T2') 'Moved teacher was assigned to the wrong faculty or provenance lost'
$failed=$false
try{New-SemesterFaculty2520Plan @($classes[2]) @() @($candidates[0])|Out-Null}catch{$failed=$true}
Require-SeedTest $failed 'Missing same-faculty pool must fail'
$ambiguous=@($source[0],[pscustomobject]@{class_id=10;gvcn_id=3;source_id='S2';source_teacher_code='T3'})
$conflict=New-SemesterFaculty2520Plan @($classes[0]) $ambiguous $candidates
Require-SeedTest ($conflict.added -eq 1 -and $conflict.lines[0].reason -ceq 'AMBIGUOUS_SOURCE_GVCN') 'Ambiguous source was silently treated as authoritative'
$failed=$false
try{New-SemesterFaculty2520Plan @($classes[0],$classes[0]) @() $candidates|Out-Null}catch{$failed=$true}
Require-SeedTest $failed 'Duplicate semester class must fail'
Write-Output '8 planning checks passed. No database or HTTP calls.'
