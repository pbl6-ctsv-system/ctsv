#requires -Version 7.0
$ErrorActionPreference='Stop'
. "$PSScriptRoot/LegacyFacultyAssignments.Plan.ps1"
$passed=0
function Check([string]$Name,[scriptblock]$Body){&$Body;$script:passed++;Write-Output "PASS: $Name"}
function ExampleRow([string]$Class='1022301'){
 [pscustomobject]@{semester_code='2520';school_year='2025-2026';class_code=$Class;faculty_code='102';teacher_code='10125';assignment_source_id='11';assignment_local_id='10011';gvcn_id=10125;mapping_valid=$true;current_faculty_differs=$false}
}
function MustFail([scriptblock]$Body){$failed=$false;try{&$Body|Out-Null}catch{$failed=$true};if(-not $failed){throw 'Expected rejection'}}
Check 'Import preserves the exact source teacher even if the current faculty differs' {
 $row=ExampleRow;$row.current_faculty_differs=$true;$p=New-LegacyFacultyAssignmentPlan @($row)
 if($p.lines.Count -ne 1 -or $p.lines[0].maGiaoVien -cne '10125' -or -not $p.lines[0].currentFacultyDiffers){throw 'Historical relation was changed/dropped'}
}
Check 'A source row without GVCN is reported and never fabricated' {
 $missing=ExampleRow '1022302';$missing.gvcn_id=$null;$missing.teacher_code=$null
 $p=New-LegacyFacultyAssignmentPlan @((ExampleRow),$missing)
 if($p.lines.Count -ne 1 -or $p.missing.Count -ne 1 -or $p.sourceRows -ne 2){throw 'Missing source teacher was not accounted for'}
}
Check 'Another semester is rejected instead of inheriting from it' {$row=ExampleRow;$row.semester_code='2510';MustFail {New-LegacyFacultyAssignmentPlan @($row)}}
Check 'Another school year is rejected' {$row=ExampleRow;$row.school_year='2026-2027';MustFail {New-LegacyFacultyAssignmentPlan @($row)}}
Check 'Duplicate class assignments require review' {MustFail {New-LegacyFacultyAssignmentPlan @((ExampleRow),(ExampleRow))}}
Check 'Unresolved mappings stop the import' {$row=ExampleRow;$row.mapping_valid=$false;MustFail {New-LegacyFacultyAssignmentPlan @($row)}}
Check 'Every retained line records the source period and ID' {
 $p=New-LegacyFacultyAssignmentPlan @((ExampleRow));if($p.lines[0].ghiChu -notmatch '2520.*source ID 11, CTSV ID 10011'){throw 'Source provenance missing'}
}
Check 'Reconciliation detects a changed teacher but ignores row ordering' {
 $p=New-LegacyFacultyAssignmentPlan @((ExampleRow),(ExampleRow '1022302'))
 $hash=Get-LegacyFacultyAssignmentHash $p.lines
 if($hash -cne (Get-LegacyFacultyAssignmentHash @($p.lines[1],$p.lines[0]))){throw 'Hash depends on row ordering'}
 $p.lines[0].maGiaoVien='10085';if($hash -ceq (Get-LegacyFacultyAssignmentHash $p.lines)){throw 'Teacher edit was not detected'}
}
Write-Output "$passed offline planner checks passed; no DB/API/fixtures."
