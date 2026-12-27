#requires -Version 7.0
$ErrorActionPreference='Stop'
. "$PSScriptRoot/SisAssignments.Plan.ps1"
function Check([bool]$ok,[string]$name){if(-not $ok){throw "FAIL: $name"};Write-Output "PASS: $name"}
$class=@([pscustomobject]@{class_id='1';class_code='L1';class_name='Lớp giả lập trong bộ nhớ';faculty_code='A';faculty_name='Khoa A';selectable=$true})
function Source([long]$period,[string]$teacher,[int]$eligible=1,[string]$id='1'){
 [pscustomobject]@{class_id='1';period_rank=$period;gvcn_id=$(if($teacher){$teacher}else{$null});teacher_code=$teacher;teacher_name=$teacher;eligible=$eligible;source_assignment_id=$id;semester_code='2520';source_year='2025-2026'}
}
$missing=@(Resolve-SisFacultyAssignments $class @());Check ($missing[0].status -ceq 'MISSING_SOURCE_GVCN') 'Missing teacher never produces an invented assignment'
$old=Source 20252520 'GV1';$current=Source 20262610 'GV2'
$selected=@(Resolve-SisFacultyAssignments $class @($old,$current));Check ($selected[0].teacher_code -ceq 'GV2') 'Current eligible GVCN wins over history'
$selected=@(Resolve-SisFacultyAssignments $class @($old,(Source 20262610 '' 0)));Check ($selected[0].teacher_code -ceq 'GV1') 'Missing current GVCN inherits the latest eligible source relation'
$selected=@(Resolve-SisFacultyAssignments $class @((Source 20252520 'GV1'),(Source 20252520 'GV2')));Check ($selected[0].status -ceq 'AMBIGUOUS_SOURCE_GVCN') 'Two teachers in the selected period require review'
$selected=@(Resolve-SisFacultyAssignments $class @((Source 20252520 'GV1' 0)));Check ($selected[0].status -ceq 'SOURCE_GVCN_NOT_ELIGIBLE') 'Wrong faculty or inactive staff never becomes a replacement'
$selected=@(Resolve-SisFacultyAssignments $class @((Source 20252520 'GV1' 1 '1'),(Source 20252520 'GV1' 1 '2')));Check ($selected[0].source_assignment_ids -ceq '1,2') 'Duplicate evidence for the same source teacher is retained once'
$lines=@(Get-SisAssignmentLines $selected);Check ($lines.Count -eq 1 -and $lines[0].maGiaoVien -ceq 'GV1') 'Only ready rows produce source-derived API payload'
$copy=@([ordered]@{maLop='L1';maGiaoVien='GV1';ghiChu=$lines[0].ghiChu;id='server-id'})
Check ((Get-SisAssignmentHash $lines) -ceq (Get-SisAssignmentHash $copy)) 'API IDs do not affect content reconciliation'
$copy[0].ghiChu='Edited by owner';Check ((Get-SisAssignmentHash $lines) -cne (Get-SisAssignmentHash $copy)) 'Owner edits are detectable and cannot be overwritten silently'
Write-Output '9 planner checks passed; no SQL/API calls or external fixtures.'
