#requires -Version 7.0
Set-StrictMode -Version Latest

function New-RandomFaculty2520Plan([object[]]$Classes,[object[]]$Existing,[object[]]$Candidates,[Random]$Random=[Random]::new()){
 $classesByCode=@{};$currentByCode=@{};$pool=@{}
 foreach($class in $Classes){
  $code=[string]$class.class_code
  if(-not $code -or $classesByCode.ContainsKey($code)){throw 'The selected source semester must contain unique class codes'}
  $classesByCode[$code]=$class
 }
 foreach($line in $Existing){
  $code=[string]$line.maLop
  if(-not $classesByCode.ContainsKey($code) -or $currentByCode.ContainsKey($code) -or $line.faculty -cne $classesByCode[$code].faculty_code){throw 'An existing assignment is duplicated, outside the source period or in another faculty'}
  $currentByCode[$code]=$line
 }
 foreach($candidate in $Candidates){
  if(-not $candidate.selectable){continue}
  $faculty=[string]$candidate.faculty
  if(-not $pool.ContainsKey($faculty)){$pool[$faculty]=[Collections.Generic.List[object]]::new()}
  if(@($pool[$faculty]|Where-Object teacher_code -CEQ $candidate.teacher_code).Count){throw 'Candidate code is ambiguous'}
  $pool[$faculty].Add($candidate)
 }
 $complete=[Collections.Generic.List[object]]::new();$added=[Collections.Generic.List[object]]::new()
 foreach($class in @($Classes|Sort-Object faculty_code,class_code)){
  $code=[string]$class.class_code;$faculty=[string]$class.faculty_code
  if($currentByCode.ContainsKey($code)){
   $old=$currentByCode[$code]
   $complete.Add([pscustomobject][ordered]@{faculty=$faculty;maLop=$code;maGiaoVien=[string]$old.maGiaoVien;ghiChu=$old.ghiChu;origin='EXISTING_LEGACY'})
   continue
  }
  if(-not $pool.ContainsKey($faculty) -or -not $pool[$faculty].Count){throw "No eligible existing same-faculty teacher for $faculty; do not use another faculty"}
  $choices=@($pool[$faculty]|Sort-Object teacher_code)
  $teacher=$choices[$Random.Next($choices.Count)]
  $note='DEV - GVCN gán ngẫu nhiên theo yêu cầu owner 25/12/2026 cho lớp thiếu phân công HK2/2025-2026, mã kỳ 2520; chỉ dùng cán bộ hiện có cùng khoa. Đây là phân công bổ sung DEV, không phải quan hệ GVCN gốc SIS hoặc xác nhận BGH.'
  $line=[pscustomobject][ordered]@{faculty=$faculty;maLop=$code;maGiaoVien=[string]$teacher.teacher_code;ghiChu=$note;origin='DEV_RANDOM_SAME_FACULTY'}
  $complete.Add($line);$added.Add($line)
 }
 @{lines=@($complete.ToArray());added=@($added.ToArray());selectedClassCount=$Classes.Count;preserved=$Existing.Count}
}

function Get-RandomFaculty2520Hash([object[]]$Lines){
 $canonical=@($Lines|Sort-Object faculty,maLop|ForEach-Object {[ordered]@{faculty=[string]$_.faculty;maLop=[string]$_.maLop;maGiaoVien=[string]$_.maGiaoVien;ghiChu=$_.ghiChu}})
 $json=ConvertTo-Json -InputObject $canonical -Depth 5 -Compress
 [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($json)))
}
