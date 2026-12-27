#requires -Version 7.0
Set-StrictMode -Version Latest

function New-LegacyFacultyAssignmentPlan([object[]]$Rows){
 $selected=[Collections.Generic.List[object]]::new()
 $missing=[Collections.Generic.List[object]]::new()
 $seen=@{}
 foreach($row in $Rows){
  if($row.semester_code -cne '2520' -or $row.school_year -cne '2025-2026'){throw 'Only the owner-selected semester 2520 / 2025-2026 may be imported'}
  if($null -eq $row.gvcn_id){$missing.Add($row);continue}
  foreach($field in @('class_code','faculty_code','teacher_code','assignment_source_id')){
   $value=[string]$row.$field
   if([string]::IsNullOrWhiteSpace($value) -or $value -cne $value.Trim() -or $value.Length -gt 32){throw "Source mapping/code requires review: $field"}
  }
  if(-not $row.mapping_valid){throw 'Existing source class/staff/faculty mapping is not unique or lossless'}
  $key=[string]$row.class_code
  if($seen.ContainsKey($key)){throw 'Multiple source assignments for a class require review; never choose a random teacher'}
  $seen[$key]=$true
  $selected.Add([pscustomobject][ordered]@{
   faculty=[string]$row.faculty_code;maLop=$key;maGiaoVien=[string]$row.teacher_code
   sourceAssignmentId=[string]$row.assignment_source_id;sourceAssignmentLocalId=[string]$row.assignment_local_id
   currentFacultyDiffers=[bool]$row.current_faculty_differs
   ghiChu="DEV - nhập nguyên phân công GVCN hệ thống cũ; HK2 2025-2026, mã kỳ 2520; phan_cong_co_van_lop source ID $($row.assignment_source_id), CTSV ID $($row.assignment_local_id); không xác nhận BGH trên hệ thống mới."
  })
 }
 if(-not $selected.Count){throw 'No source GVCN assignments; refusing an empty seed'}
 @{lines=@($selected.ToArray()|Sort-Object faculty,maLop);missing=@($missing.ToArray());sourceRows=$Rows.Count}
}

function Get-LegacyFacultyAssignmentHash([object[]]$Lines){
 $canonical=@($Lines|Sort-Object faculty,maLop|ForEach-Object {
  [ordered]@{faculty=[string]$_.faculty;maLop=[string]$_.maLop;maGiaoVien=[string]$_.maGiaoVien;ghiChu=[string]$_.ghiChu}
 })
 $json=ConvertTo-Json -InputObject $canonical -Depth 5 -Compress
 [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($json)))
}
