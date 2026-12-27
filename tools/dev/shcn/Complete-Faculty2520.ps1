#requires -Version 7.0
[CmdletBinding()]
param([ValidateSet('plan','apply')][string]$Action='plan')
# Owner 25/12/2026 explicitly selected the 482 source classes, only 12 random gaps.
$ErrorActionPreference='Stop'
. "$PSScriptRoot/Authz.Dev.Common.ps1"
. "$PSScriptRoot/RandomFaculty2520.Plan.ps1"
$taskPackage='ctsv.shcn.dev.complete-faculty-2520';$taskVersion='1.0.0'
$taskOperation=[guid]'55a741bc-a04a-4bc0-8b25-79812b86df5d'
$taskOut=Join-Path $shcnRoot 'target/shcn-random-completion-2520'
$taskStateDir=Join-Path $shcnHome 'shcn-complete-faculty-2520-v1'
$taskStateFile=Join-Path $taskStateDir 'plan.json'
$taskConnection=$null;$taskTx=$null
$taskMutex=[Threading.Mutex]::new($false,'Local\CTSV-shcn-complete-faculty-2520-v1');$taskLocked=$false

function Invoke-CompletionDb([string]$Sql,[object[]]$Values=@()){
 $q=$taskConnection.CreateCommand();$q.CommandText=$Sql;$q.CommandTimeout=45
 if($taskTx){$q.Transaction=$taskTx}
 for($i=0;$i -lt $Values.Count;$i++){[void]$q.Parameters.AddWithValue("@p$i",$(if($null -eq $Values[$i]){[DBNull]::Value}else{$Values[$i]}))}
 try{$reader=$q.ExecuteReader();try{while($reader.Read()){$row=[ordered]@{};for($i=0;$i -lt $reader.FieldCount;$i++){$row[$reader.GetName($i)]=if($reader.IsDBNull($i)){$null}else{$reader.GetValue($i)}};[pscustomobject]$row}}finally{$reader.Dispose()}}finally{$q.Dispose()}
}
function Get-CompletionProtectedSnapshot {
 $proof=[ordered]@{}
 foreach($table in @('can_bo','lop_sinh_hoat','phan_cong_co_van_lop','hoc_ky','don_vi','phan_quyen_nguoi_dung','phan_quyen_nguoi_dung_tu_choi','quyen','vai_tro_quyen','vai_tro_tran_quyen','flyway_schema_history')){
  $keys=@(Invoke-CompletionDb 'SELECT c.name FROM sys.indexes i JOIN sys.index_columns x ON x.object_id=i.object_id AND x.index_id=i.index_id JOIN sys.columns c ON c.object_id=x.object_id AND c.column_id=x.column_id WHERE i.is_primary_key=1 AND i.object_id=OBJECT_ID(@p0) ORDER BY x.key_ordinal' @('dbo.'+$table))
  if(-not $keys.Count){throw 'Stable primary key required'}
  $order=(@($keys|ForEach-Object {if($_.name -notmatch '^[A-Za-z0-9_]+$'){throw 'Unexpected key'};'['+$_.name+']'}) -join ',')
  $json=@(Invoke-CompletionDb "SELECT (SELECT * FROM dbo.[$table] ORDER BY $order FOR JSON PATH,INCLUDE_NULL_VALUES) value")[0].value
  $proof[$table]=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes([string]$json)))
 }
 $json=@(Invoke-CompletionDb @'
SELECT
 (SELECT * FROM shcn.shcn_danh_sach_phan_cong_khoa WHERE nam_hoc<>N'2025-2026' ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES) other_roots,
 (SELECT d.* FROM shcn.shcn_phan_cong_gvcn_khoa d JOIN shcn.shcn_danh_sach_phan_cong_khoa r ON r.id=d.ma_danh_sach_khoa WHERE r.nam_hoc<>N'2025-2026' ORDER BY d.id FOR JSON PATH,INCLUDE_NULL_VALUES) other_lines,
 (SELECT * FROM shcn.shcn_danh_sach_phan_cong_tong_hop ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES) consolidated,
 (SELECT * FROM shcn.shcn_tong_hop_nguon_khoa ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES) consolidated_sources,
 (SELECT COUNT_BIG(*) FROM dbo.TaiKhoan) accounts,
 (SELECT COUNT_BIG(*) FROM dbo.nguoi_dung) users
'@)|ConvertTo-Json -Depth 4 -Compress
 $proof['other_assignments_consolidated_and_accounts']=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($json)))
 $original=@(Invoke-CompletionDb "SELECT (SELECT d.* FROM shcn.shcn_phan_cong_gvcn_khoa d WHERE d.ma_danh_sach_khoa BETWEEN 72 AND 80 ORDER BY d.id FOR JSON PATH,INCLUDE_NULL_VALUES) value")[0].value
 $proof['all_470_original_legacy_rows']=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes([string]$original)))
 $unchanged=@(Invoke-CompletionDb "SELECT (SELECT * FROM shcn.shcn_danh_sach_phan_cong_khoa WHERE nam_hoc=N'2025-2026' AND ma_khoa NOT IN('101','103','106','107') ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES) value")[0].value
 $proof['five_unaffected_faculty_roots']=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes([string]$unchanged)))
 $proof
}
try {
 try{$taskLocked=$taskMutex.WaitOne(0)}catch [Threading.AbandonedMutexException]{$taskLocked=$true}
 if(-not $taskLocked){throw 'Another completion process is running'}
 Open-ShcnTarget
 [void][IO.Directory]::CreateDirectory($taskOut)
 $classes=@(Read-ShcnRows @'
SELECT l.ma class_code,l.ten class_name,f.ma faculty_code,f.ten faculty_name,p.can_bo_chu_nhiem_id source_teacher_id
FROM dbo.phan_cong_co_van_lop p JOIN dbo.hoc_ky h ON h.id=p.hoc_ky_id AND h.he_thong_nguon_id=p.he_thong_nguon_id AND h.dang_hien_dien_nguon=1
JOIN dbo.lop_sinh_hoat l ON l.id=p.lop_id AND l.he_thong_nguon_id=p.he_thong_nguon_id AND l.dang_hien_dien_nguon=1
JOIN dbo.don_vi f ON f.id=l.khoa_quan_ly_id AND f.he_thong_nguon_id=p.he_thong_nguon_id AND f.dang_hien_dien_nguon=1 AND TRIM(f.ma_bo_phan_nguon)=N'199'
WHERE p.he_thong_nguon_id=@p0 AND p.dang_hien_dien_nguon=1 AND h.id=10110 AND h.ma=N'2520' AND h.nam_hoc_nguon=N'2025-2026'
ORDER BY f.ma,l.ma
'@ @($shcnSourceId))
 $parents=@(Read-ShcnRows @'
SELECT r.id,r.ma_khoa faculty,CONVERT(varchar(16),CONVERT(binary(8),r.phien_ban_ghi),2) token
FROM shcn.shcn_danh_sach_phan_cong_khoa r JOIN dbo.nhat_ky_thao_tac a ON a.doi_tuong_id=CONVERT(nvarchar(32),r.id) AND a.loai_doi_tuong=N'shcn_danh_sach_phan_cong_khoa'
WHERE r.nam_hoc=N'2025-2026' AND a.ma_lien_ket_yeu_cau=@p0 AND a.hanh_dong=N'SHCN_DEV_LEGACY_FACULTY_IMPORTED' ORDER BY r.ma_khoa
'@ @([guid]'b4c50d89-0811-4083-8a50-a1b8df0837e6'))
 $existing=@(Read-ShcnRows @'
SELECT r.ma_khoa faculty,d.ma_lop maLop,d.ma_giao_vien maGiaoVien,d.ghi_chu ghiChu
FROM shcn.shcn_danh_sach_phan_cong_khoa r JOIN shcn.shcn_phan_cong_gvcn_khoa d ON d.ma_danh_sach_khoa=r.id
WHERE r.id BETWEEN 72 AND 80 AND r.nam_hoc=N'2025-2026' ORDER BY r.ma_khoa,d.ma_lop
'@)
 $candidates=@(Read-ShcnRows @'
SELECT f.ma faculty,c.ma_cb teacher_code,c.ho_ten teacher_name,CAST(1 AS bit) selectable
FROM dbo.can_bo c JOIN dbo.don_vi f ON f.id=c.don_vi_nguon_id AND f.he_thong_nguon_id=c.he_thong_nguon_id
WHERE c.he_thong_nguon_id=@p0 AND c.dang_hien_dien_nguon=1 AND f.dang_hien_dien_nguon=1 AND TRIM(f.ma_bo_phan_nguon)=N'199'
 AND ISNULL(c.huu_tri_nguon,N'0')<>N'1' AND ISNULL(c.het_hieu_luc_nguon,N'0')<>N'1'
 AND c.ma_cb IS NOT NULL AND DATALENGTH(c.ma_cb)>0 AND DATALENGTH(c.ma_cb)<=64 AND c.ma_cb=TRIM(c.ma_cb)
 AND CONVERT(nvarchar(128),CONVERT(varchar(32),c.ma_cb)) COLLATE Latin1_General_100_BIN2=c.ma_cb COLLATE Latin1_General_100_BIN2
 AND (SELECT COUNT_BIG(*) FROM dbo.can_bo x WHERE x.he_thong_nguon_id=c.he_thong_nguon_id AND x.ma_cb=c.ma_cb)=1
ORDER BY f.ma,c.ma_cb
'@ @($shcnSourceId))
 if($classes.Count -ne 482 -or @($classes|Where-Object {$null -eq $_.source_teacher_id}).Count -ne 12 -or $existing.Count -ne 470 -or $parents.Count -ne 9){throw 'Reviewed 482/470/12 scope or original roots changed'}
 $sourceHash=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes((ConvertTo-Json -InputObject $classes -Depth 5 -Compress))))
 $baselineHash=Get-RandomFaculty2520Hash $existing
 if(Test-Path -LiteralPath $taskStateFile){
  $state=Get-Content -LiteralPath $taskStateFile -Raw -Encoding utf8|ConvertFrom-Json -AsHashtable
  if($state.package -cne $taskPackage -or $state.version -cne $taskVersion -or $state.root -cne $shcnRoot -or $state.scope -cne 'SOURCE_482_ONLY' -or $state.sourceHash -cne $sourceHash -or $state.baselineHash -cne $baselineHash -or $state.operation -cne $taskOperation.ToString()){throw 'Saved random plan belongs to another target/scope or source/legacy data changed'}
  if((Get-RandomFaculty2520Hash @($state.plan.lines)) -cne $state.payloadHash){throw 'Saved random plan was edited'}
 }else{
  $plan=New-RandomFaculty2520Plan $classes $existing $candidates
  $state=[ordered]@{package=$taskPackage;version=$taskVersion;root=$shcnRoot;operation=$taskOperation.ToString();scope='SOURCE_482_ONLY';schoolYear='2025-2026';semester='2520';sourceHash=$sourceHash;baselineHash=$baselineHash;parents=$parents;plan=$plan;payloadHash=(Get-RandomFaculty2520Hash $plan.lines);plannedAtUtc=[DateTime]::UtcNow.ToString('o')}
  [void][IO.Directory]::CreateDirectory($taskStateDir)
  $temporary=Join-Path $taskStateDir ('pending-'+[guid]::NewGuid().ToString('N')+'.json')
  $allowed=[IO.Path]::GetFullPath($taskStateDir)+[IO.Path]::DirectorySeparatorChar
  foreach($path in @($temporary,$taskStateFile)){if(-not [IO.Path]::GetFullPath($path).StartsWith($allowed,[StringComparison]::OrdinalIgnoreCase)){throw 'Plan path escaped owned directory'}}
  [IO.File]::WriteAllText($temporary,($state|ConvertTo-Json -Depth 16),[Text.UTF8Encoding]::new($false));[IO.File]::Move($temporary,$taskStateFile,$true)
 }
 if($state.plan.lines.Count -ne 482 -or $state.plan.added.Count -ne 12){throw 'Saved completion must contain exactly 482 / 12 assignments'}
 foreach($line in $state.plan.added){if(@($candidates|Where-Object {$_.faculty -ceq $line.faculty -and $_.teacher_code -ceq $line.maGiaoVien -and $_.selectable}).Count -ne 1){throw 'A selected teacher is no longer eligible; do not silently rerandomize'}}
 $classMap=@{};foreach($class in $classes){$classMap[[string]$class.class_code]=$class}
 $staff=@(Read-ShcnRows 'SELECT ma_cb,ho_ten FROM dbo.can_bo WHERE he_thong_nguon_id=@p0' @($shcnSourceId))
 $staffMap=@{};foreach($person in $staff){$staffMap[[string]$person.ma_cb]=$person.ho_ten}
 $export=@($state.plan.lines|ForEach-Object {[pscustomobject]@{faculty=$_.faculty;facultyName=$classMap[[string]$_.maLop].faculty_name;classCode=$_.maLop;className=$classMap[[string]$_.maLop].class_name;teacherCode=$_.maGiaoVien;teacherName=$staffMap[[string]$_.maGiaoVien];origin=$_.origin;note=$_.ghiChu}})
 $export|Export-Csv -LiteralPath (Join-Path $taskOut 'full-482-plan.csv') -Encoding utf8BOM
 @($export|Where-Object origin -CEQ 'DEV_RANDOM_SAME_FACULTY')|Export-Csv -LiteralPath (Join-Path $taskOut 'random-12-plan.csv') -Encoding utf8BOM
 $summary=@($state.plan.lines|Group-Object faculty|ForEach-Object {[pscustomobject]@{faculty=$_.Name;complete=$_.Count;added=@($_.Group|Where-Object origin -CEQ 'DEV_RANDOM_SAME_FACULTY').Count}})
 @{package=$taskPackage;version=$taskVersion;scope='SOURCE_482_ONLY';semester='2520';selectedClasses=482;preservedLegacy=470;randomAdded=12;payloadHash=$state.payloadHash;faculties=$summary}|ConvertTo-Json -Depth 7|Set-Content -LiteralPath (Join-Path $taskOut 'plan-summary.json') -Encoding utf8
 if($Action -ceq 'plan'){$summary|Format-Table -AutoSize|Out-String|Write-Output;Write-Output 'Saved random choices once; 482 planned, 470 preserved, 12 new; no business writes.';return}

 $heads=@(Read-ShcnRows "SELECT f.ma faculty,c.ma_cb username FROM dbo.can_bo c JOIN dbo.don_vi f ON f.id=c.don_vi_nguon_id AND f.he_thong_nguon_id=c.he_thong_nguon_id WHERE c.he_thong_nguon_id=@p0 AND c.dang_hien_dien_nguon=1 AND f.dang_hien_dien_nguon=1 AND TRIM(f.ma_bo_phan_nguon)=N'199' AND TRIM(c.ma_chuc_vu_nguon)=N'CV1209' AND ISNULL(c.huu_tri_nguon,N'0')<>N'1' AND ISNULL(c.het_hieu_luc_nguon,N'0')<>N'1'" @($shcnSourceId))
 foreach($faculty in @($state.plan.added|ForEach-Object faculty|Sort-Object -Unique)){
  $head=@($heads|Where-Object faculty -CEQ $faculty);if($head.Count -ne 1){throw 'One current faculty head is required'}
  $headToken=Get-ShcnToken $head[0].username
  $pool=Invoke-ShcnApi GET ('/api/shcn/khoa/giang-vien?maKhoa='+$faculty+'&page=0&size=100') $headToken
  Assert-ShcnResponse $pool @(200) 'Verify actual native GVCN selection pool'
  if($pool.Body.totalElements -gt 100){throw 'Native pool requires pagination before verification'}
  foreach($line in @($state.plan.added|Where-Object faculty -CEQ $faculty)){
   if(@($pool.Body.items|Where-Object {$_.maGiaoVien -ceq $line.maGiaoVien -and $_.maKhoaCongTac -ceq $faculty -and $_.coTheChon}).Count -ne 1){throw 'Selected teacher is not available in the native same-faculty picker'}
  }
 }
 $actor=Get-ShcnAccount '11088';$token=Get-ShcnToken '11088'
 $pre=Invoke-ShcnApi GET '/api/shcn/phan-cong-tong-hop/tinh-hinh-khoa?namHoc=2025-2026' $token
 Assert-ShcnResponse $pre @(200) 'Verify current specialist access'
 $taskConnection=[Data.SqlClient.SqlConnection]::new("Server=127.0.0.1,$shcnSqlPort;Database=ctsv_dev;Integrated Security=true;Encrypt=true;TrustServerCertificate=true;Connect Timeout=5;ApplicationIntent=ReadWrite;Application Name=SHCN complete 2520 source482 v1")
 $taskConnection.Open();$taskTx=$taskConnection.BeginTransaction([Data.IsolationLevel]::Serializable)
 try {
  $before=Get-CompletionProtectedSnapshot
  $reason="DEV - owner chốt 25/12/2026 chỉ 482 lớp nguồn HK2/2520 năm 2025-2026; giữ 470 phân công cũ, bổ sung ngẫu nhiên 12 GVCN hiện có cùng khoa. Không bao gồm 16 lớp ngoài nguồn, không xác nhận BGH. $taskPackage/$taskVersion; operation $taskOperation; payload $($state.payloadHash)"
  $sql=Get-Content -LiteralPath (Join-Path $PSScriptRoot 'Complete-Faculty2520.sql') -Raw -Encoding utf8
  $result=@(Invoke-CompletionDb $sql @($shcnSourceId,[long]$actor.user_id,[string]$actor.account_id,$taskOperation,(ConvertTo-Json -InputObject @($state.plan.lines) -Depth 6 -Compress),(ConvertTo-Json -InputObject @($state.parents) -Depth 5 -Compress),$reason))
  $saved=@(Invoke-CompletionDb "SELECT r.ma_khoa faculty,d.ma_lop maLop,d.ma_giao_vien maGiaoVien,d.ghi_chu ghiChu FROM shcn.shcn_danh_sach_phan_cong_khoa r JOIN shcn.shcn_phan_cong_gvcn_khoa d ON d.ma_danh_sach_khoa=r.id WHERE r.nam_hoc=N'2025-2026' AND r.trang_thai='DA_GUI_CHUYEN_VIEN' ORDER BY r.ma_khoa,d.ma_lop")
  if($saved.Count -ne 482 -or (Get-RandomFaculty2520Hash $saved) -cne $state.payloadHash){throw 'Saved current assignments differ from the reviewed completion'}
  $after=Get-CompletionProtectedSnapshot
  foreach($key in $before.Keys){if($before[$key] -cne $after[$key]){throw "Protected data changed: $key"}}
  $taskTx.Commit()
 }catch{if($taskTx.Connection){$taskTx.Rollback()};throw}finally{$taskTx.Dispose();$taskTx=$null}
 $coverage=Invoke-ShcnApi GET '/api/shcn/phan-cong-tong-hop/tinh-hinh-khoa?namHoc=2025-2026' $token
 Assert-ShcnResponse $coverage @(200) 'Verify completed source period in specialist inbox'
 if($coverage.Body.soKhoaDaGui -ne 9 -or $coverage.Body.soLopDaPhanCong -ne 482){throw 'Native specialist result differs from completed scope'}
 $report=[ordered]@{package=$taskPackage;version=$taskVersion;operation=$taskOperation.ToString();semester='2520';schoolYear='2025-2026';scope='SOURCE_482_ONLY';sourceClasses=482;assigned=482;missingInSelectedScope=0;originalLegacyPreserved=470;randomAssignments=12;reused=[bool]$result[0].reused;protectedGroupsUnchanged=$before.Count;results=$result;coverage=$coverage.Body;bgApprovalCreated=$false;schemaChanged=$false;foundationWrites=0;authzWrites=0;httpEvents=$shcnHttpEvents.ToArray();checkedAtUtc=[DateTime]::UtcNow.ToString('o')}
 $suffix=if($result[0].reused){'repeat'}else{'first'}
 $report|ConvertTo-Json -Depth 20|Set-Content -LiteralPath (Join-Path $taskOut ('result-'+$suffix+'.json')) -Encoding utf8
 $before|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $taskOut ('protected-'+$suffix+'-before.json')) -Encoding utf8
 $after|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $taskOut ('protected-'+$suffix+'-after.json')) -Encoding utf8
 $result|Format-Table -AutoSize|Out-String|Write-Output
 Write-Output ("Complete source scope: 482/482, 12 random, 470 preserved, $($before.Count) protected groups unchanged, reused=$($result[0].reused).")
} finally {
 if($taskTx){$taskTx.Dispose()};if($taskConnection){$taskConnection.Dispose()}
 if($taskLocked){$taskMutex.ReleaseMutex()};$taskMutex.Dispose()
 Close-ShcnTask
}
