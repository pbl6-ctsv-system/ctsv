#requires -Version 7.0
[CmdletBinding()]
param([ValidateSet('plan','seed','status')][string]$Action='plan')
# ctsv.shcn.dev.round-audiences v1.0.0
# Owner 09/12/2026: prepare synthetic semester 2610 for CV-03/04.
# Standalone DEV maintenance; no migration, role provisioning, SIS writes or trigger bypass.
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest
$seedRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $seedRoot 'tools/dev/Dev.Common.ps1')
$seedConfig=Read-DevConfig (Get-DevHome $seedRoot)
if($seedConfig.Root -cne $seedRoot){throw 'DEV checkout mismatch'}
$seedPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
if($seedPort -lt 1 -or $seedPort -gt 65535){throw 'Verified DEV SQL port required'}
$seedDb=[Data.SqlClient.SqlConnection]::new("Server=127.0.0.1,$seedPort;Database=ctsv_dev;Integrated Security=true;Encrypt=true;TrustServerCertificate=true;Connect Timeout=5;Application Name=SHCN round audience seed v1")
$seedTx=$null
$seedMarker='shcn_dev_round_audiences_2610_v1'
$seedOperation=[guid]'995ae758-cb36-4ead-99c9-9b097d8dc850'
$seedLegacyVersion='SHCN-CV03-SYNTHETIC-20261124-v1'
$seedPrefix='SHCN-ROUND-SYNTHETIC-20261209'
$seedEvidence=Join-Path $seedRoot 'target/shcn-round-audiences-seed'
function Rows([string]$sql,[object[]]$values=@(),[int]$timeout=20){
 $cmd=$seedDb.CreateCommand();$cmd.CommandText=$sql;$cmd.CommandTimeout=$timeout
 if($null -ne $seedTx){$cmd.Transaction=$seedTx}
 for($i=0;$i -lt $values.Count;$i++){[void]$cmd.Parameters.AddWithValue("@p$i",$(if($null -eq $values[$i]){[DBNull]::Value}else{$values[$i]}))}
 try{$reader=$cmd.ExecuteReader();try{while($reader.Read()){$row=[ordered]@{};for($i=0;$i -lt $reader.FieldCount;$i++){$row[$reader.GetName($i)]=if($reader.IsDBNull($i)){$null}else{$reader.GetValue($i)}};[pscustomobject]$row}}finally{$reader.Dispose()}}finally{$cmd.Dispose()}
}
function Scalar([string]$sql,[object[]]$values=@(),[int]$timeout=20){
 $rows=@(Rows $sql $values $timeout);if($rows.Count -ne 1){throw 'Expected one scalar row'}
 ($rows[0].PSObject.Properties|Select-Object -First 1).Value
}
function Json([string]$sql,[object[]]$values=@()){
 $json=[string](Scalar ('SELECT ('+$sql+' FOR JSON PATH,INCLUDE_NULL_VALUES) value') $values)
 if([string]::IsNullOrEmpty($json)){'[]'}else{$json}
}
function Ledger([string]$name){
 $value=Scalar 'SELECT (SELECT CONVERT(nvarchar(4000),value) FROM sys.extended_properties WHERE class=0 AND name=@p0) value' @($name)
 if($value){$value|ConvertFrom-Json -AsHashtable}else{$null}
}
function Hash([string]$value){[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($value)))}
function Protected-Snapshot {
 $result=[ordered]@{}
 foreach($table in @('shcn_danh_sach_phan_cong_tong_hop','shcn_tong_hop_nguon_khoa','shcn_danh_sach_phan_cong_khoa','shcn_phan_cong_gvcn_khoa','shcn_dot_sinh_hoat','shcn_doi_tuong_ap_dung','shcn_mau_bien_ban','shcn_muc_bien_ban','shcn_lich_hop_lop')){
  $result[$table]=Hash (Json ('SELECT * FROM shcn.'+$table+' WITH(HOLDLOCK) ORDER BY id'))
 }
 $result.History=Hash (Json 'SELECT * FROM dbo.flyway_schema_history WITH(HOLDLOCK) ORDER BY installed_rank')
 $result.CatalogLedger=Hash ([string](Scalar "SELECT CONVERT(nvarchar(4000),value) value FROM sys.extended_properties WHERE class=0 AND name=N'shcn_dev_catalog_v1'"))
 $result.PackageLedger=Hash ([string](Scalar "SELECT CONVERT(nvarchar(4000),value) value FROM sys.extended_properties WHERE class=0 AND name=N'shcn_dev_seed_package_v1'"))
 $result.AcademicRows=Hash (Json 'SELECT * FROM dbo.du_lieu_hoc_vu_dong_bo WITH(HOLDLOCK) ORDER BY id')
 $result.Triggers=Hash (Json "SELECT name,parent_id,is_disabled,CONVERT(varchar(64),HASHBYTES('SHA2_256',OBJECT_DEFINITION(object_id)),2) definition_hash FROM sys.triggers ORDER BY object_id")
 $result
}
function Owned-Snapshot {
 [ordered]@{
  Classes=(Json 'SELECT id,ma,khoa_quan_ly_id,khoa_hoc_id,chuong_trinh_dao_tao_id,he_thong_nguon_id,dang_hien_dien_nguon FROM dbo.lop_sinh_hoat WHERE id IN(@p0,@p1,@p2) ORDER BY id' @($seedBase.ClassA1,$seedBase.ClassA2,$seedBase.ClassB))
  Students=(Json "SELECT id,mssv,lop_hien_tai_id,khoa_quan_ly_hien_tai_id,khoa_hoc_hien_tai_id,chuong_trinh_hien_tai_id FROM dbo.sinh_vien WHERE phien_ban_anh_xa=@p0 AND mssv LIKE N'DEV-CV03-S%' ORDER BY mssv" @($seedLegacyVersion))
  Memberships=(Json 'SELECT id,he_thong_nguon_id,ma_dinh_danh_ben_ngoai,phien_ban_anh_xa,hoc_ky_id,sinh_vien_id,lop_ren_luyen_id,dang_hien_dien_nguon FROM dbo.phan_lop_ren_luyen WHERE phien_ban_anh_xa=@p0 ORDER BY id' @($seedPrefix+'-v1'))
 }
}
function Assert-Target {
 $m=@(Rows "SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,CASE WHEN SUSER_SNAME(owner_sid)=SUSER_SNAME() THEN 1 ELSE 0 END owned,compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner') marker FROM sys.databases WHERE database_id=DB_ID()")
 if($m.Count -ne 1 -or $m[0].dbname -cne 'ctsv_dev' -or $m[0].instance_name -cne 'DEV2022' -or $m[0].owned -ne 1 -or $m[0].compatibility_level -ne 160 -or $m[0].collation_name -cne 'Vietnamese_100_CI_AS_SC' -or $m[0].marker -cne 'ctsv-local-dev-v1'){throw 'Exact DEV target/owner/marker mismatch'}
 if([int](Scalar 'SELECT COUNT(*) value FROM dbo.flyway_schema_history WHERE success=0') -ne 0 -or [int](Scalar "SELECT COUNT(*) value FROM dbo.flyway_schema_history WHERE version IN ('78','84') AND success=1") -ne 2){throw 'Successfully applied V78 and V84 required; this tool never migrates'}
 if([int](Scalar "SELECT COUNT(*) value FROM shcn.shcn_danh_sach_phan_cong_tong_hop WHERE id=4 AND nam_hoc=N'2026-2027' AND phien_ban=2 AND trang_thai='CO_HIEU_LUC'") -ne 1){throw 'Expected signed assignment ID 4 required; no replacement or signing'}
}
function Plan {
 Assert-Target
 $script:seedBase=Ledger 'shcn_dev_catalog_v1'
 if(-not $seedBase){throw 'Existing owned synthetic faculty catalogue required'}
 if([int](Scalar "SELECT COUNT(*) value FROM dbo.he_thong_ngoai WHERE id=@p0 AND ma=N'DEV-SIS-SYNC' AND dang_hoat_dong=1" @($seedBase.Source)) -ne 1){throw 'Source ownership mismatch'}
 $semesters=@(Rows "SELECT id FROM dbo.hoc_ky WHERE ma=N'2610' AND nam_hoc_nguon=N'2026-2027' AND he_thong_nguon_id=@p0 AND dang_hien_dien_nguon=1" @($seedBase.Source))
 if($semesters.Count -ne 1){throw 'Exact semester 2610 required'}
 $script:seedSemester=[long]$semesters[0].id
 $script:seedCohorts=@{}
 foreach($year in @('2023','2024','2025')){
  $cohorts=@(Rows 'SELECT id FROM dbo.khoa_hoc WHERE ma=@p0 AND nam_tuyen_sinh_nguon=@p1 AND he_thong_nguon_id=@p2 AND phien_ban_anh_xa=@p3 AND ma_dinh_danh_ben_ngoai=@p4 AND dang_hien_dien_nguon=1' @(('DEV-CV03-K'+$year),$year,$seedBase.Source,$seedLegacyVersion,('SHCN-CV03-SYNTHETIC-20261124/cohort/'+$year)))
  if($cohorts.Count -ne 1){throw "Owned synthetic cohort $year required"};$seedCohorts[$year]=[long]$cohorts[0].id
 }
 $classSpecs=@(@('ClassA1','DEV-SHCN-LOP-A1','FacultyA','ProgramA','2024'),@('ClassA2','DEV-SHCN-LOP-A2','FacultyA','ProgramA','2023'),@('ClassB','DEV-SHCN-LOP-B','FacultyB','ProgramB','2025'))
 $record=Ledger $seedMarker
 foreach($spec in $classSpecs){
  $classes=@(Rows 'SELECT l.khoa_hoc_id,u.ma faculty_code FROM dbo.lop_sinh_hoat l JOIN dbo.don_vi u ON u.id=l.khoa_quan_ly_id WHERE l.id=@p0 AND l.ma=@p1 AND l.he_thong_nguon_id=@p2 AND l.khoa_quan_ly_id=@p3 AND l.chuong_trinh_dao_tao_id=@p4 AND l.dang_hien_dien_nguon=1 AND u.he_thong_nguon_id=@p2 AND u.dang_hien_dien_nguon=1' @($seedBase[$spec[0]],$spec[1],$seedBase.Source,$seedBase[$spec[2]],$seedBase[$spec[3]]))
  if($classes.Count -ne 1){throw 'Owned class/source/faculty/program changed'}
  if(($null -eq $record -and $null -ne $classes[0].khoa_hoc_id) -or ($null -ne $record -and $classes[0].khoa_hoc_id -ne $seedCohorts[$spec[4]])){throw 'Class cohort edited; no automatic overwrite'}
  if([int](Scalar 'SELECT COUNT(*) value FROM shcn.shcn_tong_hop_nguon_khoa n JOIN shcn.shcn_danh_sach_phan_cong_khoa k ON k.id=n.ma_danh_sach_khoa JOIN shcn.shcn_phan_cong_gvcn_khoa d ON d.ma_danh_sach_khoa=k.id WHERE n.ma_danh_sach_tong_hop=4 AND d.ma_lop=@p0 AND k.ma_khoa=@p1' @($spec[1],$classes[0].faculty_code)) -ne 1){throw 'Class must already belong to signed assignment; do not add uncovered classes'}
 }
 $students=@(Rows 'SELECT id,mssv,lop_hien_tai_id,he_thong_nguon_id,phien_ban_anh_xa,dang_hien_dien_nguon FROM dbo.sinh_vien WHERE mssv LIKE @p0 ORDER BY mssv' @('DEV-CV03-S%'))
 if($students.Count -ne 10){throw 'Reviewed ten legacy synthetic students required'}
 $script:seedStudents=@{}
 for($i=1;$i -le 10;$i++){
  $code='DEV-CV03-S'+$i.ToString('00');$student=$students[$i-1]
  if($student.mssv -cne $code -or $student.he_thong_nguon_id -ne $seedBase.Source -or $student.phien_ban_anh_xa -cne $seedLegacyVersion -or -not $student.dang_hien_dien_nguon){throw 'Non-owned synthetic student; no takeover'}
  if($null -eq $record -and $null -ne $student.lop_hien_tai_id){throw 'Student class was edited; no overwrite'}
  if([int](Scalar 'SELECT COUNT(*) value FROM dbo.du_lieu_hoc_vu_dong_bo WHERE sinh_vien_id=@p0 AND hoc_ky_id=@p1 AND he_thong_nguon_id=@p2 AND phien_ban_anh_xa=@p3 AND dang_hien_dien_nguon=1' @($student.id,$seedSemester,$seedBase.Source,$seedLegacyVersion)) -ne 1){throw 'Owned semester academic evidence changed'}
  $seedStudents[$code]=[long]$student.id
 }
 $memberships=@(Rows 'SELECT id,sinh_vien_id,lop_ren_luyen_id,ma_dinh_danh_ben_ngoai,phien_ban_anh_xa,dang_hien_dien_nguon FROM dbo.phan_lop_ren_luyen WHERE he_thong_nguon_id=@p0 AND hoc_ky_id=@p1 ORDER BY id' @($seedBase.Source,$seedSemester))
 if($record){
  if($record.Package -cne 'ctsv.shcn.dev.round-audiences' -or $record.Version -cne '1.0.0' -or $record.Semester -cne '2610' -or $record.Source -ne $seedBase.Source -or $record.Assignment -ne 4){throw 'Foreign seed ledger; no replay'}
  if($memberships.Count -ne 2 -or [int](Scalar 'SELECT COUNT(*) value FROM dbo.nhat_ky_thao_tac WHERE ma_lien_ket_yeu_cau=@p0 AND hanh_dong=N''SHCN_DEV_ROUND_AUDIENCES_SEEDED''' @($seedOperation)) -ne 1){throw 'Membership/audit set changed; no automatic re-seed'}
  foreach($code in @('DEV-CV03-S08','DEV-CV03-S09')){
   if(@($memberships|Where-Object {$_.sinh_vien_id -eq $seedStudents[$code] -and $_.lop_ren_luyen_id -eq $seedBase.ClassA2 -and $_.ma_dinh_danh_ben_ngoai -ceq ($seedPrefix+'/2610/'+$code) -and $_.phien_ban_anh_xa -ceq ($seedPrefix+'-v1') -and $_.dang_hien_dien_nguon}).Count -ne 1){throw 'Owned delayed membership changed'}
  }
  if((Hash ((Owned-Snapshot)|ConvertTo-Json -Depth 5 -Compress)) -cne $record.OwnedHash){throw 'Owned seed data edited; no automatic overwrite'}
 }else{
  if($memberships.Count -ne 0 -or [int](Scalar 'SELECT COUNT(*) value FROM dbo.phan_lop_ren_luyen WHERE ma_dinh_danh_ben_ngoai LIKE @p0' @($seedPrefix+'/%')) -ne 0){throw 'Unexpected delayed data exists; inspect instead of takeover'}
  if([int](Scalar 'SELECT COUNT(*) value FROM dbo.nhat_ky_thao_tac WHERE ma_lien_ket_yeu_cau=@p0' @($seedOperation)) -ne 0){throw 'Existing operation without ledger'}
 }
 [ordered]@{Package='ctsv.shcn.dev.round-audiences';Version='1.0.0';Database='DEV2022/ctsv_dev';Semester='2610';AcademicYear='2026-2027';AlreadyApplied=($null -ne $record);Classes=3;RegularCohorts=2;DelayedClasses=1;SyntheticStudents=10;ExpectedEligibleRegularStudents=7;ExpectedDelayedStudents=2;ExcludedWithdrawnStudents=1;KeepSignedAssignmentId=4;MigrationExecuted=$false;PermissionsChanged=$false;Operation=$seedOperation}
}
try{
 $seedDb.Open();$plan=Plan
 if($Action -ne 'seed' -or $plan.AlreadyApplied){$plan|ConvertTo-Json -Depth 5;return}
 $attempt=Join-Path $seedEvidence ((Get-Date -Format yyyyMMdd_HHmmss)+'_'+[guid]::NewGuid().ToString('N').Substring(0,8))
 [void](New-Item -ItemType Directory -Path $attempt -Force)
 $backupDir=[IO.Path]::GetFullPath([string](Scalar "SELECT CONVERT(nvarchar(1024),SERVERPROPERTY('InstanceDefaultBackupPath')) value"))
 $backup=Join-Path $backupDir ('ctsv_dev_pre_shcn_round_seed_'+(Get-Date -Format yyyyMMdd_HHmmss)+'_'+[guid]::NewGuid().ToString('N').Substring(0,8)+'.bak')
 [void](Rows 'BACKUP DATABASE [ctsv_dev] TO DISK=@p0 WITH COPY_ONLY,CHECKSUM' @($backup) 180)
 [void](Rows 'RESTORE VERIFYONLY FROM DISK=@p0 WITH CHECKSUM' @($backup) 180)
 @{Database='DEV2022/ctsv_dev';Path=$backup;CopyOnly=$true;Checksum=$true;VerifyOnly=$true}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $attempt 'backup.json') -Encoding utf8
 $seedTx=$seedDb.BeginTransaction([Data.IsolationLevel]::Serializable)
 try{
  [void](Rows "SET XACT_ABORT ON;SET LOCK_TIMEOUT 10000;DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=N'shcn.dev.fixture.v1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;IF @r<0 THROW 51921,'DEV fixture lock unavailable',1;")
  $locked=Plan;if($locked.AlreadyApplied){throw 'Concurrent seed committed; rerun status'}
  $before=Protected-Snapshot;$before|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $attempt 'protected-before.json') -Encoding utf8
  (Owned-Snapshot)|Export-Clixml -LiteralPath (Join-Path $attempt 'owned-before.clixml') -Depth 8
  foreach($spec in @(@('ClassA1','2024'),@('ClassA2','2023'),@('ClassB','2025'))){
   [void](Rows 'UPDATE dbo.lop_sinh_hoat SET khoa_hoc_id=@p0 WHERE id=@p1 AND khoa_hoc_id IS NULL AND he_thong_nguon_id=@p2;IF @@ROWCOUNT<>1 THROW 51921,''Class changed during seed'',1;' @($seedCohorts[$spec[1]],$seedBase[$spec[0]],$seedBase.Source))
  }
  for($i=1;$i -le 10;$i++){
   $code='DEV-CV03-S'+$i.ToString('00')
   # Delayed members keep a regular current-profile class; the period roster independently selects A2.
   $isA=$i -le 4 -or $i -in @(8,9)
   $class=if($isA){$seedBase.ClassA1}else{$seedBase.ClassB};$faculty=if($isA){$seedBase.FacultyA}else{$seedBase.FacultyB};$program=if($isA){$seedBase.ProgramA}else{$seedBase.ProgramB};$cohort=if($isA){$seedCohorts['2024']}else{$seedCohorts['2025']}
   [void](Rows 'UPDATE dbo.sinh_vien SET lop_hien_tai_id=@p0,khoa_quan_ly_hien_tai_id=@p1,khoa_hoc_hien_tai_id=@p2,chuong_trinh_hien_tai_id=@p3 WHERE id=@p4 AND mssv=@p5 AND phien_ban_anh_xa=@p6 AND lop_hien_tai_id IS NULL;IF @@ROWCOUNT<>1 THROW 51921,''Student changed during seed'',1;' @($class,$faculty,$cohort,$program,$seedStudents[$code],$code,$seedLegacyVersion))
  }
  foreach($code in @('DEV-CV03-S08','DEV-CV03-S09')){
   [void](Rows 'INSERT dbo.phan_lop_ren_luyen(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,phien_ban_anh_xa,dang_hien_dien_nguon,hoc_ky_id,sinh_vien_id,lop_ren_luyen_id) VALUES(@p0,@p1,@p2,1,@p3,@p4,@p5)' @($seedBase.Source,($seedPrefix+'/2610/'+$code),($seedPrefix+'-v1'),$seedSemester,$seedStudents[$code],$seedBase.ClassA2))
  }
  $after=Protected-Snapshot;foreach($key in $before.Keys){if($before[$key] -cne $after[$key]){throw "Protected data changed: $key"}}
  $ownedAfter=Owned-Snapshot
  $ledger=[ordered]@{Package='ctsv.shcn.dev.round-audiences';Version='1.0.0';Semester='2610';Source=$seedBase.Source;Assignment=4;OwnedHash=(Hash ($ownedAfter|ConvertTo-Json -Depth 5 -Compress));Operation=$seedOperation;CreatedAtUtc=[datetime]::UtcNow.ToString('o')}
  [void](Rows 'EXEC sys.sp_addextendedproperty @name=@p0,@value=@p1' @($seedMarker,($ledger|ConvertTo-Json -Compress)))
  [void](Rows "INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,hanh_dong,loai_doi_tuong,doi_tuong_id,ma_lien_ket_yeu_cau,ly_do,thoi_diem_tao) VALUES(NEWID(),N'dev_maintenance',N'SHCN_DEV_ROUND_AUDIENCES_SEEDED',N'hoc_ky',N'2610',@p0,@p1,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))" @($seedOperation,'Owner 09/12/2026 yêu cầu seed synthetic cho CV-03/04: nối ba lớp đã có trong phân công BGH ID 4 với khóa học, 10 hồ sơ synthetic cũ và 2 phân lớp trễ tiến độ đúng kỳ 2610. Giữ nguyên phân công/PDF đã ký, học vụ, quyền, Flyway và trigger; không tạo tài khoản, không chạy migration.'))
  if(-not (Plan).AlreadyApplied){throw 'Seed verification failed'}
  $after|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $attempt 'protected-after.json') -Encoding utf8
  $ownedAfter|Export-Clixml -LiteralPath (Join-Path $attempt 'owned-after.clixml') -Depth 8
  $seedTx.Commit()
 }catch{if($null -ne $seedTx.Connection){$seedTx.Rollback()};throw}finally{$seedTx.Dispose();$seedTx=$null}
 $result=Plan;$result['Status']='SEEDED';$result['Backup']=$backup;$result['Evidence']=$attempt;$result['ProtectedDataUnchanged']=$true
 $result|ConvertTo-Json -Depth 5|Set-Content -LiteralPath (Join-Path $seedEvidence 'result.json') -Encoding utf8
 $result|ConvertTo-Json -Depth 5
}finally{$seedDb.Dispose()}
