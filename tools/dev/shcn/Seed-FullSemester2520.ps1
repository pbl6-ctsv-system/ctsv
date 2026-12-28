#requires -Version 7.0
[CmdletBinding()]
param([ValidateSet('plan','apply','status')][string]$Action='plan',[long]$RoundId=10071,
      [string[]]$StudentOnlyClasses=@())
$ErrorActionPreference='Stop'
. "$PSScriptRoot/Authz.Dev.Common.ps1"
. "$PSScriptRoot/FullSemester2520.Plan.ps1"
$package='ctsv.shcn.full2520.v1';$marker='shcn_dev_full2520_v1';$mode='SIMULATED_NO_CA'
$out=Join-Path $shcnRoot 'target/shcn-full2520-20261227';[void][IO.Directory]::CreateDirectory($out)
$seedDb=$null;$script:seedTx=$null
$secretaries=@{'101'='11317';'102'='10222';'103'='10046';'105'='11280';'106'='10106';'107'='10043';'110'='10966';'118'='10050';'121'='10045'}
$heads=@{'101'='10062';'102'='11333';'103'='10237';'105'='10189';'106'='10514';'107'='10354';'110'='10477';'118'='10508';'121'='10412'}
function Rows([string]$Sql,[object[]]$Values=@()){
 $q=$seedDb.CreateCommand();$q.CommandTimeout=120;$q.CommandText='SET NOCOUNT ON; SET QUOTED_IDENTIFIER ON; SET ARITHABORT ON; '+$Sql
 if($script:seedTx){$q.Transaction=$script:seedTx}
 for($i=0;$i -lt $Values.Count;$i++){[void]$q.Parameters.AddWithValue("@p$i",$(if($null -eq $Values[$i]){[DBNull]::Value}else{$Values[$i]}))}
 try{$r=$q.ExecuteReader();try{while($r.Read()){$item=[ordered]@{};for($i=0;$i -lt $r.FieldCount;$i++){$value=if($r.IsDBNull($i)){$null}else{$r.GetValue($i)};if($value -is [datetime] -or $value -is [datetimeoffset]){$value=$value.ToString('o')};if($value -is [byte[]]){$value=[Convert]::ToHexString($value)};$column=$r.GetName($i);if([string]::IsNullOrEmpty($column)){$column='value'+$i};$item[$column]=$value};[pscustomobject]$item}}finally{$r.Dispose()}}finally{$q.Dispose()}
}
function Scalar([string]$Sql,[object[]]$Values=@()){$r=@(Rows $Sql $Values);if($r.Count -ne 1){throw 'Exactly one scalar required.'};return $r[0].PSObject.Properties.Value|Select-Object -First 1}
function Encode($Value){ConvertTo-Json -InputObject $Value -Depth 35 -Compress}
function Hash([string]$Value){[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($Value)))}
function Ledger{$raw=Scalar 'SELECT (SELECT CONVERT(nvarchar(4000),value) FROM sys.extended_properties WHERE class=0 AND name=@p0) value' @($marker);if($raw){return ConvertFrom-Json -InputObject $raw -AsHashtable};return $null}
function TableHash([string]$Schema,[string]$Table,[string]$Where='',[object[]]$Values=@()){
 if($Schema -cnotin @('dbo','shcn') -or $Table -notmatch '^[A-Za-z0-9_]+$'){throw 'Table whitelist required.'}
 $key=[string](Scalar "SELECT STRING_AGG(QUOTENAME(c.name),',') WITHIN GROUP(ORDER BY x.key_ordinal) FROM sys.indexes i JOIN sys.index_columns x ON x.object_id=i.object_id AND x.index_id=i.index_id JOIN sys.columns c ON c.object_id=x.object_id AND c.column_id=x.column_id WHERE i.is_primary_key=1 AND i.object_id=OBJECT_ID(@p0)" @($Schema+'.'+$Table))
 if(-not $key){throw "Primary key required for $Schema.$Table"}
 return Scalar ("SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',CONVERT(varbinary(max),(SELECT * FROM [$Schema].[$Table] $Where ORDER BY $key FOR JSON PATH,INCLUDE_NULL_VALUES))),2) value") $Values
}
function Protected{
 $result=[ordered]@{}
 foreach($table in @(Rows "SELECT t.name,CASE WHEN EXISTS(SELECT 1 FROM sys.columns c WHERE c.object_id=t.object_id AND c.name=N'ma_dot') THEN 1 ELSE 0 END has_round FROM sys.tables t JOIN sys.schemas s ON s.schema_id=t.schema_id WHERE s.name=N'shcn' ORDER BY t.name")){
  $where=if($table.name -cin @('shcn_bien_ban_lop','shcn_bao_cao_khoa','shcn_kien_nghi')){'WHERE ma_dot<>@p0'}else{''}
  $result['shcn.'+$table.name]=TableHash 'shcn' $table.name $where @($RoundId)
 }
 foreach($table in @('TaiKhoan','TaiKhoan_VaiTro','phan_quyen_nguoi_dung','vai_tro','quyen','vai_tro_quyen','vai_tro_tran_quyen','flyway_schema_history','can_bo','sinh_vien','phan_cong_lop','phan_cong_co_van_lop','du_lieu_hoc_vu_dong_bo','phan_lop_ren_luyen','lop_sinh_hoat','hoc_ky','don_vi','yeu_cau_ky','lan_goi_dich_vu_ky','bien_nhan_ky','tep_ket_qua_ky','van_ban','phien_ban_van_ban','tep_dinh_kem')){$result['dbo.'+$table]=TableHash 'dbo' $table}
 $result.existingCompletedMinutes=TableHash 'shcn' 'shcn_bien_ban_lop' "WHERE ma_dot=@p0 AND (JSON_VALUE(thong_tin_chot,'$.fixture') IS NULL OR JSON_VALUE(thong_tin_chot,'$.fixture')<>@p1)" @($RoundId,$package)
 return $result
}
function OwnedHash{
 $parts=@(foreach($table in @('shcn_bien_ban_lop','shcn_bao_cao_khoa','shcn_kien_nghi')){TableHash 'shcn' $table 'WHERE ma_dot=@p0' @($RoundId)})
 return Hash ($parts -join ':')
}
function Sources{
 return @(Rows @'
SELECT l.id schedule_id,l.ma_lop class_code,c.ten class_name,l.ma_khoa faculty_code,f.ten faculty_name,k.ma cohort,
 l.ma_giao_vien teacher_code,g.ho_ten teacher_name,CONVERT(varchar(10),l.ngay_hop,23) meeting_date,l.tiet_dau first_period,l.tiet_cuoi last_period,l.hinh_thuc mode,l.ma_phong room,
 b.id minutes_id,b.trang_thai minutes_state,b.tong_so_sv total,b.so_sv_co_mat present,b.so_sv_vang_mat absent,b.ma_ho_so_tai_lieu document_ref,b.thong_tin_chot facts
FROM shcn.shcn_lich_hop_lop l WITH(HOLDLOCK)
JOIN dbo.lop_sinh_hoat c ON c.ma=l.ma_lop AND c.he_thong_nguon_id=@p0 AND c.dang_hien_dien_nguon=1
JOIN dbo.don_vi f ON f.ma=l.ma_khoa AND f.he_thong_nguon_id=@p0 AND f.dang_hien_dien_nguon=1
JOIN dbo.can_bo g ON g.ma_cb=l.ma_giao_vien AND g.he_thong_nguon_id=@p0 AND g.dang_hien_dien_nguon=1
LEFT JOIN dbo.khoa_hoc k ON k.id=c.khoa_hoc_id AND k.he_thong_nguon_id=@p0
LEFT JOIN shcn.shcn_bien_ban_lop b WITH(HOLDLOCK) ON b.ma_lich_hop=l.id
WHERE l.ma_dot=@p1 ORDER BY l.ma_khoa,l.ma_lop
'@ @($shcnSourceId,$RoundId))
}
try{
 Open-ShcnTarget
 $seedDb=[Data.SqlClient.SqlConnection]::new("Server=127.0.0.1,$shcnSqlPort;Database=ctsv_dev;Integrated Security=true;Encrypt=true;TrustServerCertificate=true;Connect Timeout=10;Application Name=SHCN full2520 simulated fixture v1")
 $seedDb.Open()
 $rounds=@(Rows "SELECT d.id,d.ten_dot,d.trang_thai,h.id semester_id,h.ten semester_name,h.nam_hoc_nguon FROM shcn.shcn_dot_sinh_hoat d JOIN dbo.hoc_ky h ON h.ma=d.ma_hoc_ky AND h.he_thong_nguon_id=@p0 AND h.dang_hien_dien_nguon=1 WHERE d.id=@p1 AND d.ma_hoc_ky=N'2520'" @($shcnSourceId,$RoundId))
 if($rounds.Count -ne 1 -or $rounds[0].trang_thai -cne 'DA_PHAT_HANH' -or $rounds[0].nam_hoc_nguon -cne '2025-2026'){throw 'Exactly the published HK2/2025-2026 round is required.'}
 $round=$rounds[0];$saved=Ledger
 if($StudentOnlyClasses.Count -and $round.ten_dot -cne '[DEMO] SHCN đợt 2'){throw 'Portable recommendation counts require a demo round.'}
 if($saved -and ($saved.package -cne $package -or $saved.round -ne $RoundId -or $saved.mode -cne $mode)){throw 'Existing foreign seed ledger. No takeover.'}
 $templates=@(Rows "SELECT id,cau_hinh_hanh_chinh FROM shcn.shcn_mau_bien_ban WHERE ma_dot=@p0 AND trang_thai='DA_KHOA'" @($RoundId))
 if($templates.Count -ne 1){throw 'One locked existing minutes template required.'};$template=$templates[0]
 $admin=ConvertFrom-Json -InputObject $template.cau_hinh_hanh_chinh -AsHashtable
 $sections=@(Rows 'SELECT ma_muc,la_muc_he_thong,cau_hinh_truong FROM shcn.shcn_muc_bien_ban WHERE ma_mau=@p0 ORDER BY thu_tu_hien_thi' @($template.id))
 $sourceText=Get-Content -Raw -Encoding UTF8 (Join-Path $shcnRoot 'src/main/java/pbl6/ctsv/shcn/shared/roster/SemesterRosterSql.java')
 $rosterCte=Get-Full2520RosterCte $sourceText
 $rosterQuery=$rosterCte+@'
SELECT e.class_code,e.mssv,e.ho_ten,CASE WHEN EXISTS(SELECT 1 FROM dbo.phan_cong_lop o WHERE o.he_thong_nguon_id=e.he_thong_nguon_id AND o.hoc_ky_id=e.hoc_ky_id AND o.lop_id=e.class_id AND o.sinh_vien_id=e.student_id AND o.dang_hien_dien_nguon=1 AND CONVERT(varbinary(128),o.ma_chuc_vu_nguon)=CONVERT(varbinary(128),N'LT')) THEN 1 ELSE 0 END is_president FROM eligible e ORDER BY e.class_code,e.mssv
'@
 $students=@(Rows $rosterQuery @($shcnSourceId,$round.semester_id))
 $byClass=@{};foreach($group in @($students|Group-Object class_code)){$byClass[$group.Name]=@($group.Group)}
 $rows=Sources;$expected=[int](Scalar 'SELECT COUNT(*) FROM shcn.shcn_lich_hop_lop WHERE ma_dot=@p0' @($RoundId))
 if($rows.Count -ne $expected -or $rows.Count -ne 396 -or @($rows.faculty_code|Sort-Object -Unique).Count -ne 9){throw 'Expected 396 existing published schedules / nine faculties. Review changed scope.'}
 $fallback=@()
 foreach($row in $rows){if(-not $byClass.ContainsKey($row.class_code) -or $byClass[$row.class_code].Count -lt 1 -or -not $row.meeting_date -or -not $row.teacher_name){throw "Existing eligible students and published context required for $($row.class_code)"};if(@($byClass[$row.class_code]|Where-Object is_president -eq 1).Count -ne 1){$fallback+=$row.class_code}}
 $people=@{}
 foreach($faculty in $secretaries.Keys){
  $staff=@(Rows "SELECT id,ma_cb,ho_ten,nguoi_dung_id FROM dbo.can_bo WHERE he_thong_nguon_id=@p0 AND ma_cb IN(@p1,@p2) AND don_vi_nguon_id=(SELECT id FROM dbo.don_vi WHERE he_thong_nguon_id=@p0 AND ma=@p3 AND dang_hien_dien_nguon=1) AND dang_hien_dien_nguon=1 AND COALESCE(TRIM(huu_tri_nguon),N'') IN(N'',N'0') AND COALESCE(TRIM(het_hieu_luc_nguon),N'') IN(N'',N'0')" @($shcnSourceId,$secretaries[$faculty],$heads[$faculty],$faculty))
  if($staff.Count -ne 2 -or @($staff|Where-Object ma_cb -CEQ $secretaries[$faculty]).Count -ne 1 -or @($staff|Where-Object ma_cb -CEQ $heads[$faculty]).Count -ne 1){throw 'Approved faculty secretary/head mapping changed.'}
  $people[$faculty]=$staff
 }
 $missing=@($rows|Where-Object {-not $_.minutes_id});$existingReports=[int](Scalar 'SELECT COUNT(*) FROM shcn.shcn_bao_cao_khoa WHERE ma_dot=@p0' @($RoundId))
 $plan=[ordered]@{package=$package;action=$Action;mode=$mode;round=$RoundId;semester='2520';classes=$rows.Count;missingMinutes=$missing.Count;existingMinutes=$rows.Count-$missing.Count;existingReports=$existingReports;expectedReports=9;mockLeaderClasses=$fallback;signingCalls=0;sourceAssignmentsChanged=$false}
 if($Action -ne 'apply'){$plan.ledgerPresent=[bool]$saved;$plan.counts=@(Rows "SELECT ma_khoa,trang_thai,COUNT(*) amount FROM shcn.shcn_bien_ban_lop WHERE ma_dot=@p0 GROUP BY ma_khoa,trang_thai ORDER BY ma_khoa" @($RoundId));$plan|ConvertTo-Json -Depth 12|Set-Content -Encoding utf8 (Join-Path $out ($Action+'.json'));$plan|ConvertTo-Json -Depth 12;return}
 if($saved){if($saved.state -cne 'READY' -or $saved.outputHash -cne (OwnedHash)){throw 'Seeded data changed or seed incomplete; no automatic re-seed.'};$plan.idempotent=$true;$plan|ConvertTo-Json -Depth 12;return}
 if($existingReports -ne 0 -or @($rows|Where-Object {$_.minutes_id -and $_.minutes_state -cne 'HOAN_TAT'}).Count){throw 'Unowned existing report or unfinished minutes. Preserve and review before seeding.'}
 $before=Protected;$inputHash=Hash (Encode $rows);$rosterHash=Hash (Encode $students)
 $backup=Join-Path $out ('ctsv_dev-before-full2520-'+[datetime]::UtcNow.ToString('yyyyMMddHHmmssfffffff')+'.bak')
 if(-not [IO.Path]::GetFullPath($backup).StartsWith([IO.Path]::GetFullPath($out)+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase) -or (Test-Path -LiteralPath $backup)){throw 'New backup path must remain in the task directory.'}
 [void](Rows 'BACKUP DATABASE [ctsv_dev] TO DISK=@p0 WITH COPY_ONLY,COMPRESSION,CHECKSUM' @($backup))
 [void](Rows 'RESTORE VERIFYONLY FROM DISK=@p0 WITH CHECKSUM' @($backup))
 $actor=Get-ShcnAccount $shcnConfig.Accounts.admin.Username
 $script:seedTx=$seedDb.BeginTransaction([Data.IsolationLevel]::Serializable)
 try{
  [void](Rows "DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=N'shcn.dev.full2520.v1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;IF @r<0 THROW 59160,'SHCN fixture lock unavailable',1;")
  if((Ledger) -or (Hash (Encode (Sources))) -cne $inputHash -or (Hash (Encode @(Rows $rosterQuery @($shcnSourceId,$round.semester_id)))) -cne $rosterHash){throw 'Seed raced or source/target changed. No overwrite.'}
  $now=[datetimeoffset]::UtcNow;$created=[Collections.Generic.List[long]]::new();$reports=[Collections.Generic.List[long]]::new()
  foreach($row in $missing){
   $members=@($byClass[$row.class_code]);$leaders=@($members|Where-Object is_president -eq 1);$leader=if($leaders.Count -eq 1){$leaders[0]}else{$members[0]}
   $facts=[ordered]@{tenDot=$round.ten_dot;maHocKy='2520';tenHocKy=$round.semester_name;namHoc='2025-2026';maLop=$row.class_code;tenLop=$row.class_name;khoaHoc=$row.cohort;maKhoa=$row.faculty_code;tenKhoa=$row.faculty_name;maGiaoVien=$row.teacher_code;tenGiaoVien=$row.teacher_name;hinhThuc=$row.mode;ngayHop=$row.meeting_date;tietDau=[int]$row.first_period;tietCuoi=[int]$row.last_period;maPhong=$row.room;phongHienThi=if($row.mode -ceq 'ONLINE'){'Trực tuyến / Ms Teams'}else{$row.room};mssvLopTruong=$leader.mssv;tenLopTruong=$leader.ho_ten;cauHinhHanhChinh=$admin;lanSinhHoatMacDinh='1';synthetic=$true;fixture=$package;signing=$mode;lopTruongMoPhong=($leaders.Count -ne 1)}
   $content=New-Full2520Content $sections $row.class_name $row.meeting_date
   $id=[long](Scalar "INSERT shcn.shcn_bien_ban_lop(ma_dot,ma_khoa,ma_lich_hop,ma_mau,tong_so_sv,so_sv_co_mat,so_sv_vang_mat,noi_dung,thong_tin_chot,ma_sinh_vien_lop_truong,ma_giao_vien_ky,trang_thai,ma_ho_so_tai_lieu,ngay_tao,ngay_cap_nhat) VALUES(@p0,@p1,@p2,@p3,@p4,@p4,0,@p5,@p6,@p7,NULL,'DANG_SOAN',@p8,@p9,@p9);SELECT CAST(SCOPE_IDENTITY() AS bigint)" @($RoundId,$row.faculty_code,$row.schedule_id,$template.id,$members.Count,(Encode $content),(Encode $facts),$leader.mssv,($package+':minutes:'+$row.schedule_id),$now))
   foreach($kind in @('SINH_VIEN','GVCN')){
    if($kind -eq 'GVCN' -and $row.class_code -cin $StudentOnlyClasses){continue}
    $text=if($kind -ceq 'SINH_VIEN'){"[MÔ PHỎNG DEV 2520] Lớp $($row.class_name) đề nghị bổ sung tài liệu học tập và cải thiện điều kiện phòng tự học. Không phải kiến nghị thực tế."}else{"[MÔ PHỎNG DEV 2520] GVCN lớp $($row.class_name) đề nghị tăng hướng dẫn kế hoạch học tập và hỗ trợ sinh viên. Không phải ý kiến thực tế."}
    [void](Rows "INSERT shcn.shcn_kien_nghi(ma_dot,loai_ban_ghi,ma_bien_ban,ma_khoa,loai_nguoi_de_xuat,noi_dung,duoc_chon_gui_ctsv,trang_thai_phan_loai,ma_nguoi_cap_nhat,ngay_tao,ngay_cap_nhat) VALUES(@p0,'GOC',@p1,@p2,@p3,@p4,0,'CHUA_PHAN_LOAI',@p5,@p6,@p6)" @($RoundId,$id,$row.faculty_code,$kind,$text,[string]$actor.user_id,$now))
   }
   [void](Rows "UPDATE shcn.shcn_bien_ban_lop SET trang_thai='HOAN_TAT',ma_giao_vien_ky=@p1,ngay_cap_nhat=@p2 WHERE id=@p0 AND trang_thai='DANG_SOAN'" @($id,$row.teacher_code,$now));$created.Add($id)
  }
  $completed=Sources
  if(@($completed|Where-Object minutes_state -CNE 'HOAN_TAT').Count -or $completed.Count -ne 396){throw 'All 396 class minutes must be complete before creating reports.'}
  foreach($group in @($completed|Group-Object faculty_code|Sort-Object Name)){
   $faculty=$group.Name;$staff=$people[$faculty];$secretary=@($staff|Where-Object ma_cb -CEQ $secretaries[$faculty])[0]
   $summary=New-Full2520Summary $group.Group ([string]$admin.lanSinhHoat) ([string]$admin.canCuThongBao)
   $content=[ordered]@{tinhHinhThucHien="[MÔ PHỎNG DEV — KHÔNG KÝ CA] Khoa đã tổng hợp $($group.Count)/$($group.Count) biên bản lớp của HK2 năm học 2025-2026. Trạng thái gửi/ký là dữ liệu kiểm thử.";yKienSvVoiKhoa='[MÔ PHỎNG DEV] Đề nghị tăng điều kiện tự học và tài liệu học tập.';yKienSvVoiTruong='[MÔ PHỎNG DEV] Đề nghị cải thiện cơ sở vật chất và phổ biến chính sách hỗ trợ.';kienNghiGvcn='[MÔ PHỎNG DEV] Tăng phối hợp theo dõi kế hoạch học tập, rèn luyện.';kienNghiKhoaVoiTruong='[MÔ PHỎNG DEV] Chuyển các kiến nghị lớp tới đơn vị xử lý phù hợp.';ketLuanChung='[MÔ PHỎNG DEV] Báo cáo giả lập đã gửi CTSV để kiểm thử tiếp nhận và phân loại; không có chữ ký số hay biên nhận CA.'}
   $id=[long](Scalar "INSERT shcn.shcn_bao_cao_khoa(ma_dot,ma_khoa,ma_thu_ky_khoa,muc_i_tong_hop,muc_ii_noi_dung,trang_thai,ngay_tao,ngay_cap_nhat) VALUES(@p0,@p1,@p2,@p3,@p4,'DANG_SOAN',@p5,@p5);SELECT CAST(SCOPE_IDENTITY() AS bigint)" @($RoundId,$faculty,$secretaries[$faculty],(Encode $summary),(Encode $content),$now))
   [void](Rows "UPDATE shcn.shcn_kien_nghi SET duoc_chon_gui_ctsv=1,ma_nguoi_cap_nhat=@p2,ngay_cap_nhat=@p3 WHERE ma_dot=@p0 AND ma_khoa=@p1 AND loai_ban_ghi='GOC' AND duoc_chon_gui_ctsv=0" @($RoundId,$faculty,[string]$secretary.nguoi_dung_id,$now))
   [void](Rows "UPDATE shcn.shcn_bao_cao_khoa SET trang_thai='CHO_TRUONG_KHOA_KY',ma_ho_so_tai_lieu=@p1,ngay_cap_nhat=@p2 WHERE id=@p0 AND trang_thai='DANG_SOAN'" @($id,($package+':report:'+$faculty),$now))
   [void](Rows "UPDATE shcn.shcn_bao_cao_khoa SET trang_thai='HOAN_TAT_DA_GUI_CTSV',ma_truong_khoa=@p1,ngay_gui_ctsv=@p2,ngay_cap_nhat=@p2 WHERE id=@p0 AND trang_thai='CHO_TRUONG_KHOA_KY'" @($id,$heads[$faculty],$now));$reports.Add($id)
  }
  $after=Protected;$changed=@($before.Keys|Where-Object {$before[$_] -cne $after[$_]});if($changed.Count){throw ('Protected data changed: '+($changed -join ','))}
  $record=[ordered]@{package=$package;version='1.0.0';mode=$mode;state='READY';source=$shcnSourceId;semester='2520';round=$RoundId;createdMinutes=$created.Count;reportIds=$reports.ToArray();preservedMinutes=@($rows|Where-Object minutes_id|ForEach-Object minutes_id);outputHash=(OwnedHash);createdUtc=$now.ToString('o');caCalls=0}
  $ledgerJson=Encode $record;if([Text.Encoding]::Unicode.GetByteCount($ledgerJson) -gt 7400){throw 'Ledger exceeds SQL extended property size.'}
  [void](Rows 'EXEC sys.sp_addextendedproperty @name=@p0,@value=@p1' @($marker,$ledgerJson))
  [void](Rows "INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,ly_do,thoi_diem_tao) VALUES(@p0,N'user',@p1,N'SHCN_DEV_FULL2520_SEEDED',N'shcn_dot',@p2,N'Owner-approved SIMULATED_NO_CA fixture: 395 class minutes and 9 faculty reports; no CA, signing receipts or verified artifacts; existing signed minutes preserved',@p3)" @([guid]::NewGuid().ToString(),$actor.user_id,[string]$RoundId,$now))
  $script:seedTx.Commit();$script:seedTx=$null
  $result=[ordered]@{status='READY';package=$package;mode=$mode;round=$RoundId;semester='2520';totalMinutes=396;newMinutes=$created.Count;preservedMinutes=$record.preservedMinutes;facultyReports=$reports.Count;reportIds=$reports.ToArray();recommendations=[int](Scalar "SELECT COUNT(*) FROM shcn.shcn_kien_nghi WHERE ma_dot=@p0 AND loai_ban_ghi='GOC'" @($RoundId));mockLeaderClasses=$fallback;backup=$backup;protectedGroups=$before.Count;protectedChanges=@();caCalls=0;pdfSignedArtifactsCreated=0}
  $result|ConvertTo-Json -Depth 12|Set-Content -Encoding utf8 (Join-Path $out 'apply.json');$result|ConvertTo-Json -Depth 12
 }catch{if($script:seedTx){$script:seedTx.Rollback();$script:seedTx=$null};throw}
}finally{if($seedDb){$seedDb.Dispose()};Close-ShcnTask}
