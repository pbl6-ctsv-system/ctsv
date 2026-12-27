#requires -Version 7.0
[CmdletBinding()]
param([ValidateSet('plan','apply')][string]$Action='plan')
# Owner 27/12/2026 requested all eligible classes of 2520 with automatic
# same-faculty completion from existing staff. This creates native API drafts.
$ErrorActionPreference='Stop'
. "$PSScriptRoot/Authz.Dev.Common.ps1"
. "$PSScriptRoot/SisAssignments.Plan.ps1"
. "$PSScriptRoot/SemesterFaculty2520.Plan.ps1"
$taskPackage='ctsv.shcn.seed-current-semester2520.v1'
$taskOut=Join-Path $shcnRoot 'target/shcn-seed-current-2520-20261227'
$stateFile=Join-Path $taskOut 'state.json'
$taskState=$null
function Save-Seed2520State {
 $taskState|ConvertTo-Json -Depth 12|Set-Content -LiteralPath ($stateFile+'.tmp') -Encoding utf8
 Move-Item -LiteralPath ($stateFile+'.tmp') -Destination $stateFile -Force
}
function Get-Seed2520Inputs {
 $java=Get-Content -LiteralPath (Join-Path $shcnRoot 'src/main/java/pbl6/ctsv/shcn/shared/roster/SemesterRosterSql.java') -Raw -Encoding utf8
 $blocks=[regex]::Matches($java,'(?s)"""(.*?)"""')
 if($blocks.Count -lt 2 -or $blocks[1].Groups[1].Value -notmatch 'HAVING COUNT_BIG\(\*\)=1 AND MAX\(a.hp_dang_ky\)>0'){throw 'Semester eligibility source changed'}
 $cte=$blocks[0].Groups[1].Value.Replace('?','@p0')+' AND h.ma=@p1 '+$blocks[1].Groups[1].Value.Replace('%s','')
 $classes=@(Read-ShcnRows ($cte+@'
SELECT class_id,class_code,class_name,faculty_id,faculty_code,faculty_name,COUNT_BIG(*) students
FROM eligible GROUP BY class_id,class_code,class_name,faculty_id,faculty_code,faculty_name
ORDER BY faculty_code,class_code OPTION(RECOMPILE)
'@) @($shcnSourceId,'2520'))
 $source=@(Read-ShcnRows @'
SELECT p.id local_source_id,p.ma_dinh_danh_ben_ngoai source_id,p.lop_id class_id,
 p.can_bo_chu_nhiem_id gvcn_id,c.ma_cb source_teacher_code
FROM dbo.phan_cong_co_van_lop p JOIN dbo.hoc_ky h ON h.id=p.hoc_ky_id
 AND h.he_thong_nguon_id=p.he_thong_nguon_id AND h.dang_hien_dien_nguon=1
LEFT JOIN dbo.can_bo c ON c.id=p.can_bo_chu_nhiem_id AND c.he_thong_nguon_id=p.he_thong_nguon_id
WHERE p.he_thong_nguon_id=@p0 AND p.dang_hien_dien_nguon=1
 AND h.ma=@p1 AND h.nam_hoc_nguon=N'2025-2026' ORDER BY p.id
'@ @($shcnSourceId,'2520'))
 $candidates=@(Read-ShcnRows @'
SELECT c.id staff_id,c.ma_cb teacher_code,c.ho_ten teacher_name,d.ma faculty_code,
 CASE WHEN EXISTS(SELECT 1 FROM dbo.nguoi_dung u JOIN dbo.dinh_danh_dang_nhap i
 ON i.nguoi_dung_id=u.id AND i.ma_nha_cung_cap=@p1 AND i.thoi_diem_xac_minh IS NOT NULL
 JOIN dbo.TaiKhoan a ON CONVERT(varchar(36),a.ID)=i.ma_chu_the_dang_nhap AND a.TrangThai=1
 WHERE u.id=c.nguoi_dung_id AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL) THEN 1 ELSE 0 END has_login
FROM dbo.can_bo c JOIN dbo.don_vi d ON d.id=c.don_vi_nguon_id
 AND d.he_thong_nguon_id=c.he_thong_nguon_id AND d.dang_hien_dien_nguon=1
WHERE c.he_thong_nguon_id=@p0 AND c.dang_hien_dien_nguon=1
 AND ISNULL(c.huu_tri_nguon,N'0')<>N'1' AND ISNULL(c.het_hieu_luc_nguon,N'0')<>N'1'
 AND TRIM(d.ma_bo_phan_nguon)=N'199'
 AND c.ma_cb IS NOT NULL AND LEN(c.ma_cb) BETWEEN 1 AND 32
 AND CONVERT(nvarchar(128),CONVERT(varchar(32),c.ma_cb)) COLLATE Latin1_General_100_BIN2=CONVERT(nvarchar(128),c.ma_cb) COLLATE Latin1_General_100_BIN2
 AND (SELECT COUNT_BIG(*) FROM dbo.can_bo x WHERE x.he_thong_nguon_id=c.he_thong_nguon_id AND x.ma_cb=c.ma_cb)=1
ORDER BY d.ma,c.ma_cb,c.id
'@ @($shcnSourceId,$shcnBase))
 $heads=@(Read-ShcnRows @'
SELECT d.ma faculty_code,c.ma_cb staff_code,u.id user_id,a.TenDangNhap username,LOWER(CONVERT(varchar(36),a.ID)) account_id
FROM dbo.can_bo c JOIN dbo.don_vi d ON d.id=c.don_vi_nguon_id AND d.he_thong_nguon_id=c.he_thong_nguon_id AND d.dang_hien_dien_nguon=1
JOIN dbo.nguoi_dung u ON u.id=c.nguoi_dung_id AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
JOIN dbo.dinh_danh_dang_nhap i ON i.nguoi_dung_id=u.id AND i.ma_nha_cung_cap=@p1 AND i.thoi_diem_xac_minh IS NOT NULL
JOIN dbo.TaiKhoan a ON CONVERT(varchar(36),a.ID)=i.ma_chu_the_dang_nhap AND a.TrangThai=1
 AND a.TenDangNhapChuanHoa=c.ma_cb COLLATE Latin1_General_100_BIN2
WHERE c.he_thong_nguon_id=@p0 AND c.dang_hien_dien_nguon=1
 AND TRIM(d.ma_bo_phan_nguon)=N'199' AND TRIM(c.ma_chuc_vu_nguon)=N'CV1209'
 AND ISNULL(c.huu_tri_nguon,N'0')<>N'1' AND ISNULL(c.het_hieu_luc_nguon,N'0')<>N'1'
ORDER BY d.ma,c.id
'@ @($shcnSourceId,$shcnBase))
 @{classes=$classes;source=$source;candidates=$candidates;heads=$heads}
}
function Get-Seed2520Protected {
 $tables=@('can_bo','sinh_vien','du_lieu_hoc_vu_dong_bo','phan_lop_ren_luyen','phan_cong_co_van_lop','phan_cong_lop','lop_sinh_hoat','hoc_ky','don_vi','khoa_hoc','phan_quyen_nguoi_dung','phan_quyen_nguoi_dung_tu_choi','quyen','vai_tro_quyen','vai_tro_tran_quyen','TaiKhoan_VaiTro','LienKetHoSo','dinh_danh_dang_nhap','flyway_schema_history')
 $snap=[ordered]@{}
 foreach($table in $tables){
  $keys=@(Read-ShcnRows 'SELECT c.name FROM sys.indexes i JOIN sys.index_columns x ON x.object_id=i.object_id AND x.index_id=i.index_id JOIN sys.columns c ON c.object_id=x.object_id AND c.column_id=x.column_id WHERE i.is_primary_key=1 AND i.object_id=OBJECT_ID(@p0) ORDER BY x.key_ordinal' @('dbo.'+$table))
  if(-not $keys.Count){throw 'Stable primary key required'}
  $order=($keys|ForEach-Object {'['+$_.name+']'}) -join ','
  $row=@(Read-ShcnRows "SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',CONVERT(varbinary(max),(SELECT * FROM dbo.[$table] ORDER BY $order FOR JSON PATH,INCLUDE_NULL_VALUES))),2) value")[0]
  $snap[$table]=[string]$row.value
 }
 foreach($table in @(Read-ShcnRows "SELECT name FROM sys.tables WHERE schema_id=SCHEMA_ID(N'shcn') ORDER BY name")){
  $where=switch -Exact ($table.name){
   'shcn_danh_sach_phan_cong_khoa' {"nam_hoc<>N'2025-2026'"}
   'shcn_phan_cong_gvcn_khoa' {"ma_danh_sach_khoa IN(SELECT id FROM shcn.shcn_danh_sach_phan_cong_khoa WHERE nam_hoc<>N'2025-2026')"}
   default {'1=1'}
  }
  $snap[$table.name]=[string](@(Read-ShcnRows "SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',CONVERT(varbinary(max),(SELECT * FROM shcn.[$($table.name)] WHERE $where ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES))),2) value")[0].value)
 }
 $snap['passwords']=[string](@(Read-ShcnRows "SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',CONVERT(varbinary(max),(SELECT ID,MatKhauHash FROM dbo.TaiKhoan ORDER BY ID FOR JSON PATH,INCLUDE_NULL_VALUES))),2) value")[0].value)
 $snap
}
try {
 Open-ShcnTarget
 [void][IO.Directory]::CreateDirectory($taskOut)
 $inputData=Get-Seed2520Inputs
 $plan=New-SemesterFaculty2520Plan $inputData.classes $inputData.source $inputData.candidates
 if($plan.lines.Count -ne $inputData.classes.Count -or -not $plan.lines.Count){throw 'Incomplete semester plan'}
 $groups=@($plan.lines|Group-Object faculty|Sort-Object Name)
 foreach($group in $groups){if(@($inputData.heads|Where-Object faculty_code -CEQ $group.Name).Count -ne 1){throw "One verified existing faculty head required for $($group.Name)"}}
 $plan.lines|Export-Csv -LiteralPath (Join-Path $taskOut 'assignments.csv') -Encoding utf8BOM
 @($plan.lines|Where-Object origin -CEQ 'DEV_RANDOM_SAME_FACULTY')|Export-Csv -LiteralPath (Join-Path $taskOut 'automatic-assignments.csv') -Encoding utf8BOM
 $summary=@($groups|ForEach-Object {[ordered]@{faculty=$_.Name;classes=$_.Count;fromSource=@($_.Group|Where-Object origin -CEQ 'SIS_GVCN').Count;automatic=@($_.Group|Where-Object origin -CEQ 'DEV_RANDOM_SAME_FACULTY').Count}})
 $planHash=Get-SisAssignmentHash $plan.lines
 [ordered]@{package=$taskPackage;semester='2520';year='2025-2026';classes=$plan.lines.Count;fromSource=$plan.preserved;automatic=$plan.added;hash=$planHash;faculty=$summary;state='NHAP'}|ConvertTo-Json -Depth 10|Set-Content -LiteralPath (Join-Path $taskOut 'plan.json') -Encoding utf8
 if($Action -eq 'plan'){$summary|ForEach-Object {[pscustomobject]$_}|Format-Table -AutoSize|Out-String|Write-Output;return}
 if(Test-Path -LiteralPath $stateFile){$taskState=Get-Content -LiteralPath $stateFile -Raw|ConvertFrom-Json -AsHashtable}
 else{$taskState=[ordered]@{package=$taskPackage;hash=$planHash;faculty=[ordered]@{}};Save-Seed2520State}
 if($taskState.package -cne $taskPackage -or $taskState.hash -cne $planHash){throw 'Inputs changed from the existing seed; preserve previous work for review'}
 $before=Get-Seed2520Protected
 $before|ConvertTo-Json -Depth 5|Set-Content -LiteralPath (Join-Path $taskOut 'protected-before.json') -Encoding utf8
 $results=[Collections.Generic.List[object]]::new()
 foreach($group in $groups){
  $faculty=$group.Name;$head=@($inputData.heads|Where-Object faculty_code -CEQ $faculty)[0]
  $token=Get-ShcnToken $head.username
  $scope=Invoke-ShcnApi GET '/api/shcn/khoa/pham-vi' $token
  Assert-ShcnResponse $scope @(200) "Faculty scope $faculty"
  if(@($scope.Body.khoa|Where-Object {$_.maKhoa -ceq $faculty -and $_.duocLapNhap -and $_.coTheChon}).Count -ne 1){throw "Head does not currently have prepare scope for $faculty"}
  $lines=@($group.Group|ForEach-Object {[ordered]@{maLop=$_.maLop;maGiaoVien=$_.maGiaoVien;ghiChu=$_.ghiChu}})
  $hash=Get-SisAssignmentHash $lines
  if(-not $taskState.faculty.Contains($faculty)){
   $existing=@(Read-ShcnRows "SELECT id FROM shcn.shcn_danh_sach_phan_cong_khoa WHERE nam_hoc=N'2025-2026' AND ma_khoa=@p0" @($faculty))
   if($existing.Count){throw "Preserve existing faculty work for $faculty"}
   $taskState.faculty[$faculty]=[ordered]@{id=$null;reason="DEV seed 2520 theo yeu cau owner 27/12/2026. $taskPackage. Faculty $faculty. "+[guid]::NewGuid().ToString();hash=$hash;version=$null;step='CREATE_INTENT'}
   Save-Seed2520State
  }
  $entry=$taskState.faculty[$faculty]
  if($entry.hash -cne $hash){throw 'Faculty payload changed'}
  if(-not $entry.id){
   $recover=@(Read-ShcnRows "SELECT CONVERT(varchar(32),id) id FROM shcn.shcn_danh_sach_phan_cong_khoa WHERE nam_hoc=N'2025-2026' AND ma_khoa=@p0 AND ly_do_dieu_chinh=@p1 AND ma_nguoi_lap=@p2" @($faculty,$entry.reason,$head.account_id))
   if($recover.Count -gt 1){throw 'Ambiguous seed recovery'}
   if($recover.Count){$entry.id=$recover[0].id}
   else{
    $created=Invoke-ShcnApi POST '/api/shcn/khoa/phan-cong' $token @{maKhoa=$faculty;namHoc='2025-2026';maDanhSachTruoc=$null;lyDoDieuChinh=$entry.reason}
    Assert-ShcnResponse $created @(201) "Create faculty draft $faculty"
    $entry.id=[string]$created.Body.id
   }
   $entry.step='CREATED';Save-Seed2520State
  }
  $response=Invoke-ShcnApi GET ('/api/shcn/khoa/phan-cong/'+$entry.id) $token
  Assert-ShcnResponse $response @(200) 'Read owned draft'
  $detail=$response.Body
  if($detail.namHoc -cne '2025-2026' -or $detail.maKhoa -cne $faculty -or $detail.lyDoDieuChinh -cne $entry.reason -or $detail.maNguoiLap -ine $head.account_id){throw 'Draft ownership changed'}
  if((Get-SisAssignmentHash @($detail.cacPhanCong)) -cne $hash){
   if($detail.trangThai -cne 'NHAP' -or ($entry.version -and $detail.version -cne $entry.version) -or ($detail.cacPhanCong.Count -gt 0 -and $entry.step -cne 'SAVE_INTENT')){throw 'Preserve changed or locked faculty work'}
   $entry.version=$detail.version;$entry.step='SAVE_INTENT';Save-Seed2520State
   $saved=Invoke-ShcnApi PUT ('/api/shcn/khoa/phan-cong/'+$entry.id) $token @{expectedVersion=$detail.version;lyDoDieuChinh=$entry.reason;cacPhanCong=$lines}
   Assert-ShcnResponse $saved @(200) "Save source-derived faculty assignments $faculty"
   $detail=$saved.Body
  }
  if((Get-SisAssignmentHash @($detail.cacPhanCong)) -cne $hash -or $detail.lopChuaPhanCong.Count -ne 0 -or @($detail.cacPhanCong|Where-Object {-not $_.lopHienTai.coTheChon -or -not $_.giangVienHienTai.coTheChon}).Count){throw "Saved assignments incomplete or unselectable for $faculty"}
  $entry.version=$detail.version;$entry.step='SAVED';Save-Seed2520State
  $results.Add([ordered]@{faculty=$faculty;id=$entry.id;state=$detail.trangThai;classes=$detail.cacPhanCong.Count;missing=$detail.lopChuaPhanCong.Count;fromSource=@($group.Group|Where-Object origin -CEQ 'SIS_GVCN').Count;automatic=@($group.Group|Where-Object origin -CEQ 'DEV_RANDOM_SAME_FACULTY').Count})
 }
 $after=Get-Seed2520Protected
 if((ConvertTo-Json -InputObject $before -Compress -Depth 5) -cne (ConvertTo-Json -InputObject $after -Compress -Depth 5)){throw 'Protected source, credentials, rights or another workflow changed'}
 $writes=@($script:shcnHttpEvents | Where-Object {$_.path.StartsWith('/api/shcn/') -and $_.method -cne 'GET'}).Count
 $report=[ordered]@{package=$taskPackage;status='DRAFTS_READY';semester='2520';year='2025-2026';classes=$plan.lines.Count;fromSource=$plan.preserved;automatic=$plan.added;results=$results.ToArray();protectedGroups=$before.Count;nativeWrites=$writes;checkedAtUtc=[datetime]::UtcNow.ToString('o');httpEvents=$script:shcnHttpEvents.ToArray()}
 $report|ConvertTo-Json -Depth 15|Set-Content -LiteralPath (Join-Path $taskOut 'result.json') -Encoding utf8
 $results.ToArray()|ForEach-Object {[pscustomobject]$_}|Format-Table -AutoSize|Out-String|Write-Output
 Write-Output "$($plan.lines.Count) assignments ready in faculty drafts. Native writes this run $writes. Evidence $taskOut"
}finally{Close-ShcnTask}
