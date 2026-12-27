#requires -Version 7.0
Set-StrictMode -Version Latest

function Resolve-SisFacultyAssignments([object[]]$Classes,[object[]]$History){
 $byClass=@{}
 foreach($row in $History){
  $key=[string]$row.class_id
  if(-not $byClass.ContainsKey($key)){$byClass[$key]=[Collections.Generic.List[object]]::new()}
  $byClass[$key].Add($row)
 }
 foreach($class in $Classes){
  $historyRows=if($byClass.ContainsKey([string]$class.class_id)){@($byClass[[string]$class.class_id].ToArray())}else{@()}
  $eligible=@($historyRows|Where-Object {[int]$_.eligible -eq 1}|Sort-Object -Property @{Expression={[long]$_.period_rank};Descending=$true})
  $chosen=$null;$status='MISSING_SOURCE_GVCN';$refs=@()
  if(-not [bool]$class.selectable){$status='CLASS_NOT_SELECTABLE'}
  elseif($eligible.Count){
   $latest=[long]$eligible[0].period_rank
   $samePeriod=@($historyRows|Where-Object {[long]$_.period_rank -eq $latest -and $null -ne $_.gvcn_id})
   $identities=@($samePeriod|ForEach-Object {[string]$_.gvcn_id}|Sort-Object -Unique)
   if($identities.Count -ne 1){$status='AMBIGUOUS_SOURCE_GVCN'}
   else{
    $chosen=$eligible[0];$status='READY';$refs=@($samePeriod|ForEach-Object {[string]$_.source_assignment_id}|Sort-Object -Unique)
   }
  }
  elseif(@($historyRows|Where-Object {$null -ne $_.gvcn_id}).Count){$status='SOURCE_GVCN_NOT_ELIGIBLE'}
  [pscustomobject][ordered]@{
   faculty_code=[string]$class.faculty_code;faculty_name=[string]$class.faculty_name
   class_id=[string]$class.class_id;class_code=[string]$class.class_code;class_name=[string]$class.class_name
   status=$status;teacher_code=$(if($chosen){[string]$chosen.teacher_code}else{$null})
   teacher_name=$(if($chosen){[string]$chosen.teacher_name}else{$null})
   source_semester=$(if($chosen){[string]$chosen.semester_code}else{$null})
   source_school_year=$(if($chosen){[string]$chosen.source_year}else{$null})
   source_assignment_ids=($refs -join ',')
  }
 }
}

function Get-SisAssignmentLines([object[]]$Rows){
 @($Rows|Where-Object status -CEQ 'READY'|Sort-Object class_code|ForEach-Object {
  [ordered]@{maLop=$_.class_code;maGiaoVien=$_.teacher_code;ghiChu="DEV: kế thừa GVCN SIS kỳ $($_.source_semester), năm $($_.source_school_year), bản ghi nguồn $($_.source_assignment_ids); theo chấp thuận owner 24/12/2026."}
 })
}

function Get-SisAssignmentHash([object[]]$Lines){
 $canonical=@($Lines|Sort-Object { [string]$_.maLop }|ForEach-Object {[ordered]@{maLop=[string]$_.maLop;maGiaoVien=[string]$_.maGiaoVien;ghiChu=$_.ghiChu}})
 $json=ConvertTo-Json -InputObject $canonical -Depth 5 -Compress
 [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($json)))
}
