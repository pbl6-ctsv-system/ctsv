# Pure SHCN fixture builders. No SQL mutations, account changes or CA calls.
function Get-Full2520RosterCte([string]$SourceText){
 $terms=[regex]::Match($SourceText,'(?s)private static final String TERMS = """(.*?)""";')
 $members=[regex]::Match($SourceText,'(?s)private static final String MEMBER_QUERY = """(.*?)""";')
 if(-not $terms.Success -or -not $members.Success -or -not $members.Groups[1].Value.Contains('MAX(a.hp_dang_ky)>0')){throw 'Production SHCN semester roster source changed. Review before seeding.'}
 return $terms.Groups[1].Value.Replace('?','@p0')+' AND h.id=@p1 '+$members.Groups[1].Value.Replace('%s','s.mssv,s.ho_ten,')
}
function New-Full2520Content($Sections,[string]$ClassName,[string]$Date){
 $content=[ordered]@{}
 foreach($section in $Sections){
  if($section.la_muc_he_thong){continue}
  $fields=ConvertFrom-Json -InputObject $section.cau_hinh_truong -AsHashtable
  $values=[ordered]@{}
  foreach($field in $fields){
   if($field.nguonDien -ceq 'HE_THONG'){continue}
   $values[$field.maTruong]=switch -CaseSensitive ($field.kieuDuLieu){
    'CHUOI' {"[MÔ PHỎNG DEV 2520] Lớp $ClassName đã trao đổi nội dung sinh hoạt theo kế hoạch. Không phải nội dung họp thực tế."}
    'VAN_BAN' {"[MÔ PHỎNG DEV 2520 — KHÔNG KÝ CA] Lớp $ClassName đã phổ biến kế hoạch học tập, rèn luyện và ghi nhận ý kiến sinh viên. Dữ liệu phục vụ kiểm thử tiến độ và tiếp nhận báo cáo."}
    'SO_NGUYEN' {0}
    'BOOLEAN' {$true}
    'NGAY' {$Date}
    default {throw "Unknown stored template field type $($field.kieuDuLieu)"}
   }
  }
  $content[$section.ma_muc]=$values
 }
 return $content
}
function New-Full2520Summary($Rows,[string]$MeetingNumber,[string]$Notice){
 if(@($Rows).Count -eq 0){throw 'A faculty report needs at least one class.'}
 $seen=@{};$items=[Collections.Generic.List[object]]::new();[long]$total=0;[long]$present=0;[long]$absent=0;$offline=0;$online=0
 foreach($row in @($Rows|Sort-Object class_code)){
  if($seen.ContainsKey([string]$row.schedule_id) -or $row.minutes_state -cne 'HOAN_TAT' -or -not $row.minutes_id -or -not $row.document_ref){throw 'Completed, unique class minutes and document references required.'}
  $seen[[string]$row.schedule_id]=$true
  if([long]$row.present + [long]$row.absent -ne [long]$row.total){throw 'Invalid attendance totals.'}
  if($row.mode -ceq 'ONLINE'){$online++;$note='Trực tuyến / Ms Teams'}elseif($row.mode -ceq 'OFFLINE' -and $row.room){$offline++;$note=$row.room}else{throw 'Published meeting mode/room required.'}
  if(-not $row.meeting_date -or -not $row.first_period -or -not $row.last_period){throw 'Published meeting time required.'}
  $items.Add([ordered]@{tt=$items.Count+1;bienBanId=[string]$row.minutes_id;maLop=$row.class_code;tenLop=$row.class_name;tenGiaoVien=$row.teacher_name;
   tongSoSv=[int]$row.total;soSvCoMat=[int]$row.present;soSvVangMat=[int]$row.absent;ghiChu=$note;maHoSoTaiLieu=$row.document_ref;
   thoiGianSinhHoat=[ordered]@{ngayHop=$row.meeting_date;tietDau=[int]$row.first_period;tietCuoi=[int]$row.last_period}})
  $total += [long]$row.total;$present += [long]$row.present;$absent += [long]$row.absent
 }
 $rate=if($total -eq 0){'0.00'}else{([decimal]::Round(([decimal]$present*100/[decimal]$total),2,[MidpointRounding]::AwayFromZero)).ToString('F2',[Globalization.CultureInfo]::InvariantCulture)}
 return [ordered]@{lanSinhHoat=$MeetingNumber;canCuThongBao=$Notice;danhSachLop=$items.ToArray();tongSoLop=$items.Count;soLopOffline=$offline;soLopOnline=$online;
  tongSoSv=$total;tongSoSvCoMat=$present;tongSoSvVangMat=$absent;tyLeThamDu=$rate;synthetic=$true;fixture='ctsv.shcn.full2520.v1';signing='SIMULATED_NO_CA'}
}
