#requires -Version 7.0
[CmdletBinding()]
param([ValidateSet('plan','apply')][string]$Action='plan')
# Owner 24/12/2026: exact HK2/2520 legacy data, all nine faculties, specialist inbox.
# A guarded one-off DEV import; it does not change production validation or BGH approval.
$ErrorActionPreference='Stop'
. "$PSScriptRoot/Authz.Dev.Common.ps1"
. "$PSScriptRoot/LegacyFacultyAssignments.Plan.ps1"
$taskPackage='ctsv.shcn.dev.legacy-faculty-2520'
$taskVersion='1.0.0'
$taskOperation=[guid]'b4c50d89-0811-4083-8a50-a1b8df0837e6'
$taskOut=Join-Path $shcnRoot 'target/shcn-legacy-faculty-2520'
$taskConnection=$null;$taskTx=$null

function Invoke-LegacyDb([string]$Sql,[object[]]$Values=@()){
 $command=$taskConnection.CreateCommand();$command.CommandText=$Sql;$command.CommandTimeout=45
 if($taskTx){$command.Transaction=$taskTx}
 for($i=0;$i -lt $Values.Count;$i++){[void]$command.Parameters.AddWithValue("@p$i",$(if($null -eq $Values[$i]){[DBNull]::Value}else{$Values[$i]}))}
 try{
  $reader=$command.ExecuteReader()
  try{while($reader.Read()){$row=[ordered]@{};for($i=0;$i -lt $reader.FieldCount;$i++){$row[$reader.GetName($i)]=if($reader.IsDBNull($i)){$null}else{$reader.GetValue($i)}};[pscustomobject]$row}}
  finally{$reader.Dispose()}
 }finally{$command.Dispose()}
}
function Get-LegacyProtectedSnapshot {
 $fingerprints=[ordered]@{}
 foreach($table in @('can_bo','lop_sinh_hoat','phan_cong_co_van_lop','hoc_ky','don_vi','phan_quyen_nguoi_dung','phan_quyen_nguoi_dung_tu_choi','quyen','vai_tro_quyen','vai_tro_tran_quyen','flyway_schema_history')){
  $keys=@(Invoke-LegacyDb 'SELECT c.name FROM sys.indexes i JOIN sys.index_columns x ON x.object_id=i.object_id AND x.index_id=i.index_id JOIN sys.columns c ON c.object_id=x.object_id AND c.column_id=x.column_id WHERE i.is_primary_key=1 AND i.object_id=OBJECT_ID(@p0) ORDER BY x.key_ordinal' @('dbo.'+$table))
  if(-not $keys.Count){throw 'Stable primary key required for preservation proof'}
  $order=(@($keys|ForEach-Object {if($_.name -notmatch '^[A-Za-z0-9_]+$'){throw 'Invalid primary key'};'['+$_.name+']'}) -join ',')
  $json=@(Invoke-LegacyDb "SELECT (SELECT * FROM dbo.[$table] ORDER BY $order FOR JSON PATH,INCLUDE_NULL_VALUES) value")[0].value
  $fingerprints[$table]=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes([string]$json)))
 }
 $json=@(Invoke-LegacyDb @'
SELECT
 (SELECT * FROM shcn.shcn_danh_sach_phan_cong_khoa WHERE nam_hoc<>N'2025-2026' ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES) other_roots,
 (SELECT d.* FROM shcn.shcn_phan_cong_gvcn_khoa d JOIN shcn.shcn_danh_sach_phan_cong_khoa r ON r.id=d.ma_danh_sach_khoa WHERE r.nam_hoc<>N'2025-2026' ORDER BY d.id FOR JSON PATH,INCLUDE_NULL_VALUES) other_lines,
 (SELECT * FROM shcn.shcn_danh_sach_phan_cong_tong_hop ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES) consolidated,
 (SELECT * FROM shcn.shcn_tong_hop_nguon_khoa ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES) consolidated_sources,
 (SELECT COUNT_BIG(*) FROM dbo.TaiKhoan) accounts,
 (SELECT COUNT_BIG(*) FROM dbo.nguoi_dung) users
'@)|ConvertTo-Json -Depth 4 -Compress
 $fingerprints['other_assignments_consolidated_and_accounts']=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($json)))
 $fingerprints
}
try {
 Open-ShcnTarget
 [void][IO.Directory]::CreateDirectory($taskOut)
 $semesters=@(Read-ShcnRows "SELECT id,ma,ten,ma_dinh_danh_ben_ngoai FROM dbo.hoc_ky WHERE he_thong_nguon_id=@p0 AND ma=N'2520' AND nam_hoc_nguon=N'2025-2026' AND dang_hien_dien_nguon=1" @($shcnSourceId))
 if($semesters.Count -ne 1 -or $semesters[0].id -ne 10110 -or $semesters[0].ma_dinh_danh_ben_ngoai -cne '17'){throw 'Reviewed HK2 semester identity changed'}
 $rows=@(Read-ShcnRows @'
SELECT h.ma semester_code,h.nam_hoc_nguon school_year,p.id assignment_local_id,p.ma_dinh_danh_ben_ngoai assignment_source_id,
 l.ma class_code,l.ten class_name,f.ma faculty_code,f.ten faculty_name,p.can_bo_chu_nhiem_id gvcn_id,c.ma_cb teacher_code,c.ho_ten teacher_name,
 CASE WHEN c.don_vi_nguon_id IS NULL OR c.don_vi_nguon_id<>l.khoa_quan_ly_id THEN 1 ELSE 0 END current_faculty_differs,
 CASE WHEN l.id IS NOT NULL AND c.id IS NOT NULL AND f.id IS NOT NULL AND l.dang_hien_dien_nguon=1 AND c.dang_hien_dien_nguon=1 AND f.dang_hien_dien_nguon=1 AND TRIM(f.ma_bo_phan_nguon)=N'199'
  AND CONVERT(nvarchar(128),CONVERT(varchar(32),l.ma)) COLLATE Latin1_General_100_BIN2=l.ma COLLATE Latin1_General_100_BIN2
  AND CONVERT(nvarchar(128),CONVERT(varchar(32),c.ma_cb)) COLLATE Latin1_General_100_BIN2=c.ma_cb COLLATE Latin1_General_100_BIN2
  AND (SELECT COUNT_BIG(*) FROM dbo.lop_sinh_hoat x WHERE x.he_thong_nguon_id=p.he_thong_nguon_id AND x.ma=l.ma)=1
  AND (SELECT COUNT_BIG(*) FROM dbo.can_bo x WHERE x.he_thong_nguon_id=p.he_thong_nguon_id AND x.ma_cb=c.ma_cb)=1 THEN 1 ELSE 0 END mapping_valid
FROM dbo.phan_cong_co_van_lop p JOIN dbo.hoc_ky h ON h.id=p.hoc_ky_id AND h.he_thong_nguon_id=p.he_thong_nguon_id AND h.dang_hien_dien_nguon=1
LEFT JOIN dbo.lop_sinh_hoat l ON l.id=p.lop_id AND l.he_thong_nguon_id=p.he_thong_nguon_id
LEFT JOIN dbo.don_vi f ON f.id=l.khoa_quan_ly_id AND f.he_thong_nguon_id=p.he_thong_nguon_id
LEFT JOIN dbo.can_bo c ON c.id=p.can_bo_chu_nhiem_id AND c.he_thong_nguon_id=p.he_thong_nguon_id
WHERE p.he_thong_nguon_id=@p0 AND p.dang_hien_dien_nguon=1 AND h.ma=N'2520' AND h.nam_hoc_nguon=N'2025-2026'
ORDER BY f.ma,l.ma,p.id
'@ @($shcnSourceId))
 $plan=New-LegacyFacultyAssignmentPlan $rows
 if($plan.sourceRows -ne 482 -or $plan.lines.Count -ne 470 -or $plan.missing.Count -ne 12){throw 'Reviewed 482/470/12 source counts changed'}
 $hash=Get-LegacyFacultyAssignmentHash $plan.lines
 $summary=@($plan.lines|Group-Object faculty|ForEach-Object {[ordered]@{faculty=$_.Name;assignments=$_.Count;currentFacultyDiffers=@($_.Group|Where-Object currentFacultyDiffers).Count}})
 if($summary.Count -ne 9){throw 'Nine source faculties required'}
 $rows|Export-Csv -LiteralPath (Join-Path $taskOut 'all-source-rows.csv') -Encoding utf8BOM
 $plan.missing|Export-Csv -LiteralPath (Join-Path $taskOut 'missing-gvcn.csv') -Encoding utf8BOM
 $plan.lines|Export-Csv -LiteralPath (Join-Path $taskOut 'import-plan.csv') -Encoding utf8BOM
 $planResult=[ordered]@{package=$taskPackage;version=$taskVersion;operation=$taskOperation.ToString();database='ctsv_dev';semester='2520';ctsvSemesterId=10110;sisSemesterId='17';schoolYear='2025-2026';sourceRows=482;importableExactRelations=470;missingGvcn=12;payloadHash=$hash;faculties=$summary;policy='EXACT_LEGACY_SOURCE_ONLY_KEEP_HISTORICAL_TEACHER_NO_BGH_APPROVAL';recordedAtUtc=[DateTime]::UtcNow.ToString('o')}
 $planResult|ConvertTo-Json -Depth 8|Set-Content -LiteralPath (Join-Path $taskOut 'plan.json') -Encoding utf8
 if($Action -ceq 'plan'){$summary|ForEach-Object {[pscustomobject]$_}|Format-Table -AutoSize|Out-String|Write-Output;Write-Output 'Plan: 482 source rows, 470 GVCN relations, 12 missing; no business writes.';return}

 $actor=Get-ShcnAccount '11088'
 $token=Get-ShcnToken '11088'
 $coverageBefore=Invoke-ShcnApi GET '/api/shcn/phan-cong-tong-hop/tinh-hinh-khoa?namHoc=2025-2026' $token
 Assert-ShcnResponse $coverageBefore @(200) 'Verify existing specialist access'
 $taskConnection=[Data.SqlClient.SqlConnection]::new("Server=127.0.0.1,$shcnSqlPort;Database=ctsv_dev;Integrated Security=true;Encrypt=true;TrustServerCertificate=true;Connect Timeout=5;ApplicationIntent=ReadWrite;Application Name=SHCN DEV legacy faculty 2520 v1")
 $taskConnection.Open()
 $taskTx=$taskConnection.BeginTransaction([Data.IsolationLevel]::Serializable)
 try {
  $before=Get-LegacyProtectedSnapshot
  $reason="DEV legacy import HK2/2520 năm 2025-2026 theo yêu cầu owner 24/12/2026; chỉ tiếp nhận dữ liệu hệ thống cũ cho Chuyên viên, không xác nhận hoặc ký BGH. 470 quan hệ nguyên nguồn; 12 lớp chưa có GVCN tách báo cáo; khoa theo quản lý lớp hiện có. $taskPackage/$taskVersion; operation $taskOperation; payload $hash"
  $sql=Get-Content -LiteralPath (Join-Path $PSScriptRoot 'Import-LegacyFaculty2520.sql') -Raw -Encoding utf8
  $result=@(Invoke-LegacyDb $sql @($shcnSourceId,[long]$actor.user_id,[string]$actor.account_id,$taskOperation,(ConvertTo-Json -InputObject @($plan.lines) -Depth 6 -Compress),$reason))
  $saved=@(Invoke-LegacyDb @'
SELECT r.ma_khoa faculty,d.ma_lop maLop,d.ma_giao_vien maGiaoVien,d.ghi_chu ghiChu
FROM shcn.shcn_danh_sach_phan_cong_khoa r JOIN shcn.shcn_phan_cong_gvcn_khoa d ON d.ma_danh_sach_khoa=r.id
WHERE r.nam_hoc=N'2025-2026' ORDER BY r.ma_khoa,d.ma_lop
'@)
  if($saved.Count -ne 470 -or (Get-LegacyFacultyAssignmentHash $saved) -cne $hash){throw 'Persisted legacy dataset differs from exact source plan'}
  $after=Get-LegacyProtectedSnapshot
  foreach($key in $before.Keys){if($before[$key] -cne $after[$key]){throw "Protected data changed: $key"}}
  $taskTx.Commit()
 }catch{if($taskTx.Connection){$taskTx.Rollback()};throw}finally{$taskTx.Dispose();$taskTx=$null}
 $coverageAfter=Invoke-ShcnApi GET '/api/shcn/phan-cong-tong-hop/tinh-hinh-khoa?namHoc=2025-2026' $token
 Assert-ShcnResponse $coverageAfter @(200) 'Verify imported legacy lists in specialist inbox'
 if($coverageAfter.Body.soKhoaDaGui -ne 9 -or $coverageAfter.Body.soLopDaPhanCong -ne 470){throw 'Specialist coverage differs from imported legacy dataset'}
 $verification=[ordered]@{package=$taskPackage;version=$taskVersion;operation=$taskOperation.ToString();status='IMPORTED_EXACT_LEGACY_RELATIONS_TO_SPECIALIST';semester='2520';schoolYear='2025-2026';results=$result;sourceRows=482;importedGvcnRelations=470;missingGvcn=12;currentFacultyDiffersPreserved=38;sourcePayloadHash=$hash;protectedGroupsUnchanged=$before.Count;reused=[bool]$result[0].reused;coverage=$coverageAfter.Body;bgApprovalCreated=$false;schemaChanged=$false;foundationWrites=0;authzWrites=0;httpEvents=$shcnHttpEvents.ToArray();checkedAtUtc=[DateTime]::UtcNow.ToString('o')}
 $suffix=if($result[0].reused){'repeat'}else{'first'}
 $verification|ConvertTo-Json -Depth 20|Set-Content -LiteralPath (Join-Path $taskOut ('result-'+$suffix+'.json')) -Encoding utf8
 $before|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $taskOut ('protected-'+$suffix+'-before.json')) -Encoding utf8
 $after|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $taskOut ('protected-'+$suffix+'-after.json')) -Encoding utf8
 $result|Format-Table -AutoSize|Out-String|Write-Output
 Write-Output ("Verified: 470 exact source assignments; 12 missing; $($before.Count) protected groups unchanged; reused=$($result[0].reused).")
} finally {
 if($taskTx){$taskTx.Dispose()}
 if($taskConnection){$taskConnection.Dispose()}
 Close-ShcnTask
}
