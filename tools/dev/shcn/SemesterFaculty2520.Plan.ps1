#requires -Version 7.0
Set-StrictMode -Version Latest

function New-SemesterFaculty2520Plan([object[]]$Classes,[object[]]$Source,[object[]]$Candidates,[int]$RandomSeed=20261227){
 $random=[Random]::new($RandomSeed)
 $seen=@{};$byClass=@{};$byStaff=@{};$pools=@{};$loads=@{}
 foreach($c in $Candidates){
  if($byStaff.ContainsKey([string]$c.staff_id)){throw 'Duplicate candidate identity'}
  $byStaff[[string]$c.staff_id]=$c
  if(-not $pools.ContainsKey($c.faculty_code)){$pools[$c.faculty_code]=[Collections.Generic.List[object]]::new()}
  $pools[$c.faculty_code].Add($c)
  $loads[[string]$c.staff_id]=0
 }
 foreach($s in $Source){
  $key=[string]$s.class_id
  if(-not $byClass.ContainsKey($key)){$byClass[$key]=[Collections.Generic.List[object]]::new()}
  $byClass[$key].Add($s)
 }
 $lines=[Collections.Generic.List[object]]::new();$pending=[Collections.Generic.List[object]]::new()
 foreach($class in @($Classes|Sort-Object faculty_code,class_code)){
  if($seen.ContainsKey($class.class_code)){throw 'Duplicate class code in semester'}
  $seen[$class.class_code]=$true
  $key=[string]$class.class_id
  $sources=@(if($byClass.ContainsKey($key)){$byClass[$key].ToArray()})
  $staffIds=@($sources|Where-Object {$null -ne $_.gvcn_id}|ForEach-Object {[string]$_.gvcn_id}|Sort-Object -Unique)
  $candidate=if($staffIds.Count -eq 1 -and $byStaff.ContainsKey($staffIds[0])){$byStaff[$staffIds[0]]}else{$null}
  $reason=if(-not $sources.Count){'NO_SOURCE_ASSIGNMENT'}elseif(-not $staffIds.Count){'SOURCE_MISSING_GVCN'}elseif($staffIds.Count -gt 1){'AMBIGUOUS_SOURCE_GVCN'}elseif($null -eq $candidate -or $candidate.faculty_code -cne $class.faculty_code){'SOURCE_GVCN_NOT_SELECTABLE_IN_FACULTY'}else{$null}
  $refs=(@($sources|ForEach-Object {[string]$_.source_id}) -join ',')
  $oldTeacher=(@($sources|Where-Object {$_.source_teacher_code}|ForEach-Object {[string]$_.source_teacher_code}|Sort-Object -Unique) -join ',')
  $line=[pscustomobject][ordered]@{faculty=$class.faculty_code;classId=$key;maLop=$class.class_code;tenLop=$class.class_name;maGiaoVien=$null;hoTenGvcn=$null;ghiChu=$null;origin=$null;reason=$reason;sourceIds=$refs;sourceTeacher=$oldTeacher}
  if($null -eq $reason){
   $line.maGiaoVien=[string]$candidate.teacher_code;$line.hoTenGvcn=[string]$candidate.teacher_name
   $line.origin='SIS_GVCN'
   $line.ghiChu="DEV - ke thua GVCN phan_cong_co_van_lop.can_bo_chu_nhiem_id, HK2 2025-2026, ky 2520; source ID $refs; 27/12/2026."
   $loads[[string]$candidate.staff_id]++
  }else{$pending.Add($line)}
  $lines.Add($line)
 }
 foreach($line in $pending){
  if(-not $pools.ContainsKey($line.faculty) -or -not $pools[$line.faculty].Count){throw "No eligible existing same-faculty teacher for $($line.faculty)"}
  $pool=@($pools[$line.faculty].ToArray())
  # Prefer staff with an existing verified login, then balance the new load.
  $withLogin=@($pool|Where-Object has_login)
  if($withLogin.Count){$pool=$withLogin}
  $minimum=($pool|ForEach-Object {$loads[[string]$_.staff_id]}|Measure-Object -Minimum).Minimum
  $choices=@($pool|Where-Object {$loads[[string]$_.staff_id] -eq $minimum}|Sort-Object teacher_code)
  $chosen=$choices[$random.Next($choices.Count)]
  $line.maGiaoVien=[string]$chosen.teacher_code;$line.hoTenGvcn=[string]$chosen.teacher_name
  $line.origin='DEV_RANDOM_SAME_FACULTY'
  $line.ghiChu="DEV - gan bo sung ngau nhien can bo hien co cung khoa, HK2 2025-2026, ky 2520; $($line.reason); GVCN nguon $($line.sourceTeacher); source ID $($line.sourceIds); owner 27/12/2026. Can Khoa ra soat."
  $loads[[string]$chosen.staff_id]++
 }
 @{lines=$lines.ToArray();preserved=@($lines|Where-Object origin -CEQ 'SIS_GVCN').Count;added=$pending.Count}
}
