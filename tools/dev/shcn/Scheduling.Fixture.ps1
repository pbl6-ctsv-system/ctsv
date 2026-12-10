#requires -Version 7.0
# ctsv.shcn.dev.scheduling 1.0.0; synthetic data only, no SQL or HTTP in this file.
function Assert-ShcnSchedulingTarget([object]$Metadata){
 if($null -eq $Metadata -or $Metadata.dbname -cne 'ctsv_dev' -or $Metadata.instance_name -cne 'DEV2022' -or $Metadata.owned -ne 1 -or $Metadata.compatibility_level -ne 160 -or $Metadata.collation_name -cne 'Vietnamese_100_CI_AS_SC' -or $Metadata.marker -cne 'ctsv-local-dev-v1'){throw 'Exact DEV target/owner/marker mismatch; no write allowed'}
}
function New-ShcnSchedulingFixture {
 $prefix='SHCN-SCHEDULE-SYNTHETIC-20261210'
 $rooms=@(
  foreach($code in @('F101','F102','H201','H202','E301','E302','B401','A101','C101','G101','S101')){
   [ordered]@{Key="$prefix/room/$code";Code="DEV-$code";Building=$code.Substring(0,1);Locked=0;Unused=0;Present=1}
  }
  [ordered]@{Key="$prefix/room/F-LOCKED";Code='DEV-F-LOCKED';Building='F';Locked=1;Unused=0;Present=1}
  [ordered]@{Key="$prefix/room/F-UNUSED";Code='DEV-F-UNUSED';Building='F';Locked=0;Unused=1;Present=1}
  [ordered]@{Key="$prefix/room/F-ABSENT";Code='DEV-F-ABSENT';Building='F';Locked=0;Unused=0;Present=0}
 )
 $courses=@(
  [ordered]@{Code='DEVLHP-2610-001';Semester='2610';Name='SYNTHETIC DEV - TKB GVCN A';Teacher='DEV-SHCN-GV-001'}
  [ordered]@{Code='DEVLHP-2610-002';Semester='2610';Name='SYNTHETIC DEV - TKB GVCN B';Teacher='DEV-SHCN-GV-B'}
 )
 $usage=[Collections.Generic.List[object]]::new()
 function Add-Usage([string]$Day,[string]$Kind,[string]$Course,[string]$Room,[int]$First,[int]$Last,[int]$Hidden=0,[int]$Online=0,[int]$Exam=0,[int]$Holiday=0){
  $usage.Add([ordered]@{Key="$prefix/usage/$Day/$Kind";Course=if($Course){$Course}else{$null};Room=if($Room){$Room}else{$null};Date=$Day;First=$First;Last=$Last;Hidden=$Hidden;Online=$Online;Exam=$Exam;Holiday=$Holiday})
 }
 for($day=[datetime]'2026-09-01';$day -le [datetime]'2027-01-31';$day=$day.AddDays(1)){
  $date=$day.ToString('yyyy-MM-dd');$weekday=[int]$day.DayOfWeek
  if($weekday -in @(3,4,5,6)){Add-Usage $date 'teacher-a-evening' $courses[0].Code 'DEV-F101' 11 12}
  if($weekday -in @(1,2)){Add-Usage $date 'teacher-b-morning' $courses[1].Code 'DEV-H201' 1 2}
  if($weekday -eq 4){Add-Usage $date 'teacher-b-evening' $courses[1].Code 'DEV-E301' 13 14}
  if($weekday -eq 1){Add-Usage $date 'hidden-teacher-b' $courses[1].Code 'DEV-E301' 3 4 -Hidden 1}
  if($weekday -eq 2){Add-Usage $date 'online-teacher-b' $courses[1].Code '' 6 7 -Online 1}
  if($weekday -eq 5){Add-Usage $date 'exam-teacher-b' $courses[1].Code 'DEV-B401' 8 9 -Exam 1;Add-Usage $date 'room-only' '' 'DEV-H201' 11 12}
 }
 Add-Usage '2027-01-01' 'new-year-holiday' '' '' 1 14 -Holiday 1
 $locks=@(
  [ordered]@{Key="$prefix/lock/F102";Code='DEV-SHCN-LOCK-F102';From='2026-09-01';Until='2027-01-31';Saturday=0;Sunday=0}
  [ordered]@{Key="$prefix/lock/H202";Code='DEV-SHCN-LOCK-H202';From='2026-12-09';Until='2026-12-19';Saturday=1;Sunday=1}
  [ordered]@{Key="$prefix/lock/E302";Code='DEV-SHCN-LOCK-E302';From='2026-12-17';Until='2026-12-18';Saturday=0;Sunday=0}
 )
 $details=@(
  [ordered]@{Key="$prefix/lock-detail/F102";Header='DEV-SHCN-LOCK-F102';Room='DEV-F102';From='2026-09-01';Until='2027-01-31';Morning=0;Afternoon=0;Evening=1}
  [ordered]@{Key="$prefix/lock-detail/H202";Header='DEV-SHCN-LOCK-H202';Room='DEV-H202';From='2026-12-09';Until='2026-12-19';Morning=1;Afternoon=0;Evening=0}
  [ordered]@{Key="$prefix/lock-detail/E302";Header='DEV-SHCN-LOCK-E302';Room='DEV-E302';From='2026-12-17';Until='2026-12-18';Morning=0;Afternoon=1;Evening=0}
 )
 [ordered]@{Package='ctsv.shcn.dev.scheduling';Version='1.0.0';Semester='2610';Prefix=$prefix;MappingVersion='SHCN-CV06-CV07-SYNTHETIC-20261210-v1';From='2026-09-01';Until='2027-01-31';Courses=$courses;Rooms=$rooms;Usage=$usage.ToArray();Locks=$locks;LockDetails=$details}
}
