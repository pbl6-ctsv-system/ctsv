#requires -Version 7.0
[CmdletBinding()]
param([ValidateSet('plan','seed','status')][string]$Action='plan')
# ctsv.shcn.dev.scheduling v1.0.0; owner authorized DEV provisioning on 10/12/2026.
# Insert-only synthetic references; never migrate/reset, change grants, or write SHCN meetings.
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest
$seedRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $seedRoot 'tools/dev/Dev.Common.ps1')
. (Join-Path $PSScriptRoot 'Scheduling.Fixture.ps1')
$seedConfig=Read-DevConfig (Get-DevHome $seedRoot)
if($seedConfig.Root -cne $seedRoot){throw 'DEV checkout mismatch'}
$seedPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
if($seedPort -lt 1 -or $seedPort -gt 65535){throw 'Verified DEV SQL port required'}
$seedDb=[Data.SqlClient.SqlConnection]::new("Server=127.0.0.1,$seedPort;Database=ctsv_dev;Integrated Security=true;Encrypt=true;TrustServerCertificate=true;Connect Timeout=5;Application Name=SHCN scheduling seed v1")
$seedTx=$null
$seedFixture=New-ShcnSchedulingFixture
$seedMarker='shcn_dev_scheduling_2610_v1'
$seedOperation=[guid]'23aa26b2-8075-47f2-9fc5-2e84398504d4'
$seedEvidence=Join-Path $seedRoot 'target/shcn-scheduling-seed'
$seedSource=0L
function Hash([string]$value){[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($value)))}
$seedSpecHash=Hash ($seedFixture|ConvertTo-Json -Depth 10 -Compress)
$seedToolHash=Hash ((Get-FileHash -LiteralPath $PSCommandPath -Algorithm SHA256).Hash+(Get-FileHash -LiteralPath (Join-Path $PSScriptRoot 'Scheduling.Fixture.ps1') -Algorithm SHA256).Hash)
function Rows([string]$sql,[object[]]$values=@(),[int]$timeout=20){
 $cmd=$seedDb.CreateCommand();$cmd.CommandText=$sql;$cmd.CommandTimeout=$timeout
 if($null -ne $seedTx){$cmd.Transaction=$seedTx}
 for($i=0;$i -lt $values.Count;$i++){[void]$cmd.Parameters.AddWithValue("@p$i",$(if($null -eq $values[$i]){[DBNull]::Value}else{$values[$i]}))}
 try{$reader=$cmd.ExecuteReader();try{while($reader.Read()){$row=[ordered]@{};for($i=0;$i -lt $reader.FieldCount;$i++){$row[$reader.GetName($i)]=if($reader.IsDBNull($i)){$null}else{$reader.GetValue($i)}};[pscustomobject]$row}}finally{$reader.Dispose()}}finally{$cmd.Dispose()}
}
function Scalar([string]$sql,[object[]]$values=@(),[int]$timeout=20){$rows=@(Rows $sql $values $timeout);if($rows.Count -ne 1){throw 'Expected one scalar row'};($rows[0].PSObject.Properties|Select-Object -First 1).Value}
function Json([string]$sql,[object[]]$values=@()){$value=[string](Scalar ('SELECT ('+$sql+' FOR JSON PATH,INCLUDE_NULL_VALUES) value') $values);if($value){$value}else{'[]'}}
function Ledger([string]$name){$value=Scalar 'SELECT (SELECT CONVERT(nvarchar(4000),value) FROM sys.extended_properties WHERE class=0 AND name=@p0) value' @($name);if($value){$value|ConvertFrom-Json -AsHashtable}else{$null}}
function Owned-Snapshot {
 $result=[ordered]@{Courses=(Json 'SELECT * FROM shcn.shcn_lop_hoc_phan WHERE ma_lop_hoc_phan IN(@p0,@p1) ORDER BY ma_lop_hoc_phan' @($seedFixture.Courses[0].Code,$seedFixture.Courses[1].Code))}
 foreach($table in @('phong_hoc','lich_su_dung_phong','khoa_phong','chi_tiet_khoa_phong')){$result[$table]=Json ('SELECT * FROM dbo.'+$table+' WHERE he_thong_nguon_id=@p0 AND ma_dinh_danh_ben_ngoai LIKE @p1 ORDER BY ma_dinh_danh_ben_ngoai') @($seedSource,($seedFixture.Prefix+'/%'))}
 $result
}
function Protected-Snapshot {
 $result=[ordered]@{}
 foreach($table in @('shcn.shcn_danh_sach_phan_cong_tong_hop','shcn.shcn_tong_hop_nguon_khoa','shcn.shcn_danh_sach_phan_cong_khoa','shcn.shcn_phan_cong_gvcn_khoa','shcn.shcn_dot_sinh_hoat','shcn.shcn_doi_tuong_ap_dung','shcn.shcn_mau_bien_ban','shcn.shcn_muc_bien_ban','shcn.shcn_lich_hop_lop','dbo.lop_sinh_hoat','dbo.sinh_vien','dbo.khoa_hoc','dbo.phan_lop_ren_luyen','dbo.du_lieu_hoc_vu_dong_bo','dbo.can_bo','dbo.van_ban','dbo.phien_ban_van_ban','dbo.yeu_cau_ky','dbo.buoc_ky','dbo.tep_dinh_kem')){
  $result[$table]=Hash (Json ('SELECT * FROM '+$table+' WITH(HOLDLOCK) ORDER BY id'))
 }
 foreach($table in @('phong_hoc','lich_su_dung_phong','khoa_phong','chi_tiet_khoa_phong')){
  $result[$table]=Hash (Json ('SELECT * FROM dbo.'+$table+' WITH(HOLDLOCK) WHERE he_thong_nguon_id<>@p0 OR ma_dinh_danh_ben_ngoai NOT LIKE @p1 OR ISNULL(phien_ban_anh_xa,N'''')<>@p2 ORDER BY id') @($seedSource,($seedFixture.Prefix+'/%'),$seedFixture.MappingVersion))
 }
 $result.Courses=Hash (Json 'SELECT * FROM shcn.shcn_lop_hoc_phan WITH(HOLDLOCK) WHERE ma_lop_hoc_phan NOT IN(@p0,@p1) ORDER BY id' @($seedFixture.Courses[0].Code,$seedFixture.Courses[1].Code))
 $result.History=Hash (Json 'SELECT * FROM dbo.flyway_schema_history WITH(HOLDLOCK) ORDER BY installed_rank')
 $result.Ledgers=Hash (Json 'SELECT name,CONVERT(nvarchar(4000),value) value FROM sys.extended_properties WHERE class=0 AND name<>@p0 ORDER BY name' @($seedMarker))
 $result.Triggers=Hash (Json "SELECT name,parent_id,is_disabled,CONVERT(varchar(64),HASHBYTES('SHA2_256',OBJECT_DEFINITION(object_id)),2) definition_hash FROM sys.triggers ORDER BY object_id")
 $result
}
function Plan {
 $metadata=@(Rows "SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,CASE WHEN SUSER_SNAME(owner_sid)=SUSER_SNAME() THEN 1 ELSE 0 END owned,compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner') marker FROM sys.databases WHERE database_id=DB_ID()")
 if($metadata.Count -ne 1){throw 'DEV metadata required'};Assert-ShcnSchedulingTarget $metadata[0]
 if([int](Scalar "SELECT COUNT(*) value FROM dbo.flyway_schema_history WHERE success=0") -ne 0 -or [int](Scalar "SELECT COUNT(*) value FROM dbo.flyway_schema_history WHERE version='78' AND success=1") -ne 1){throw 'Applied V78 required; this tool never migrates'}
 $catalog=Ledger 'shcn_dev_catalog_v1';$audience=Ledger 'shcn_dev_round_audiences_2610_v1'
 if(-not $catalog -or -not $audience -or $audience.Package -cne 'ctsv.shcn.dev.round-audiences' -or $audience.Version -cne '1.0.0' -or $audience.Source -ne $catalog.Source){throw 'Owned catalog and round audience seed required'}
 $script:seedSource=[long]$catalog.Source
 if([int](Scalar "SELECT COUNT(*) value FROM dbo.he_thong_ngoai WHERE id=@p0 AND ma=N'DEV-SIS-SYNC' AND dang_hoat_dong=1" @($seedSource)) -ne 1){throw 'Exact source mismatch'}
 if([int](Scalar "SELECT COUNT(*) value FROM dbo.hoc_ky WHERE ma=N'2610' AND nam_hoc_nguon=N'2026-2027' AND he_thong_nguon_id=@p0 AND dang_hien_dien_nguon=1" @($seedSource)) -ne 1){throw 'Exact semester required'}
 if([int](Scalar "SELECT COUNT(*) value FROM shcn.shcn_danh_sach_phan_cong_tong_hop WHERE id=4 AND phien_ban=2 AND nam_hoc=N'2026-2027' AND trang_thai='CO_HIEU_LUC'") -ne 1){throw 'Keep signed BGH assignment 4/v2 required'}
 $assignments=@(Rows 'SELECT d.ma_lop,d.ma_giao_vien FROM shcn.shcn_tong_hop_nguon_khoa n JOIN shcn.shcn_phan_cong_gvcn_khoa d ON d.ma_danh_sach_khoa=n.ma_danh_sach_khoa WHERE n.ma_danh_sach_tong_hop=4 ORDER BY d.ma_lop')
 if($assignments.Count -ne 3 -or (($assignments.ma_lop|Sort-Object)-join ',') -cne 'DEV-SHCN-LOP-A1,DEV-SHCN-LOP-A2,DEV-SHCN-LOP-B' -or (($assignments.ma_giao_vien|Sort-Object -Unique)-join ',') -cne 'DEV-SHCN-GV-001,DEV-SHCN-GV-B'){throw 'Signed class/teacher mapping differs; inspect instead of inventing mappings'}
 $record=Ledger $seedMarker
 $owned=Owned-Snapshot
 $counts=[ordered]@{Courses=@($owned.Courses|ConvertFrom-Json).Count;Rooms=@($owned.phong_hoc|ConvertFrom-Json).Count;Usage=@($owned.lich_su_dung_phong|ConvertFrom-Json).Count;Locks=@($owned.khoa_phong|ConvertFrom-Json).Count;LockDetails=@($owned.chi_tiet_khoa_phong|ConvertFrom-Json).Count}
 if($record){
  if($record.Package -cne $seedFixture.Package -or $record.Version -cne $seedFixture.Version -or $record.Source -ne $seedSource -or $record.SpecHash -cne $seedSpecHash -or $record.ToolHash -cne $seedToolHash){throw 'Seed package/version/spec/tool changed; explicit new version required'}
  if((Hash ($owned|ConvertTo-Json -Depth 5 -Compress)) -cne $record.OwnedHash){throw 'Owned data edited; no automatic overwrite'}
  if([int](Scalar 'SELECT COUNT(*) value FROM dbo.nhat_ky_thao_tac WHERE ma_lien_ket_yeu_cau=@p0' @($seedOperation)) -ne 1){throw 'Seed audit mismatch'}
 }else{
  if(@($counts.Values|Where-Object {$_ -ne 0}).Count -ne 0){throw 'Conflicting owned codes exist without ledger; no takeover'}
  foreach($room in $seedFixture.Rooms){if([int](Scalar 'SELECT COUNT(*) value FROM dbo.phong_hoc WHERE he_thong_nguon_id=@p0 AND ma_phong_nguon=@p1' @($seedSource,$room.Code)) -ne 0){throw 'Room code already exists; no overwrite'}}
  if([int](Scalar "SELECT COUNT(*) value FROM shcn.shcn_lop_hoc_phan WHERE ma_lop_hoc_phan LIKE 'DEVLHP-2610-%'") -ne 0){throw 'Reserved course namespace already exists'}
  if([int](Scalar 'SELECT COUNT(*) value FROM dbo.nhat_ky_thao_tac WHERE ma_lien_ket_yeu_cau=@p0' @($seedOperation)) -ne 0){throw 'Existing audit without ledger'}
  if([int](Scalar "SELECT COUNT(*) value FROM shcn.shcn_lich_hop_lop WHERE ma_giao_vien IN(@p0,@p1) AND trang_thai_xep_lich IN('DA_XEP_LICH','DANG_XEP_LICH')" @($seedFixture.Courses[0].Teacher,$seedFixture.Courses[1].Teacher)) -ne 0){throw 'Teachers already have saved/running schedules; inspect conflicts before provisioning'}
 }
 [ordered]@{Package=$seedFixture.Package;Version=$seedFixture.Version;Database='DEV2022/ctsv_dev';Semester='2610';From=$seedFixture.From;Until=$seedFixture.Until;Source=$seedSource;KeepSignedAssignmentId=4;AlreadyApplied=($null -ne $record);Expected=[ordered]@{Courses=$seedFixture.Courses.Count;Rooms=$seedFixture.Rooms.Count;Usage=$seedFixture.Usage.Count;Locks=$seedFixture.Locks.Count;LockDetails=$seedFixture.LockDetails.Count};Actual=$counts;SpecHash=$seedSpecHash;ToolHash=$seedToolHash;Operation=$seedOperation;MigrationExecuted=$false;MeetingWrites=$false;PermissionsChanged=$false}
}
function Insert-Reference([string]$table,[Collections.IDictionary]$fields){
 $names=@($fields.Keys);$parameters=for($i=0;$i -lt $names.Count;$i++){"@p$i"}
 [void](Rows ('INSERT dbo.'+$table+'('+($names-join ',')+') VALUES('+($parameters-join ',')+');IF @@ROWCOUNT<>1 THROW 51931,''Reference insert count mismatch'',1;') @($fields.Values))
}
function Common-Fields([Collections.IDictionary]$item){[ordered]@{he_thong_nguon_id=$seedSource;ma_dinh_danh_ben_ngoai=$item.Key;phien_ban_anh_xa=$seedFixture.MappingVersion;dang_hien_dien_nguon=1;trang_thai_chuan_hoa='SYNTHETIC_DEV'}}
try{
 $seedDb.Open();$plan=Plan
 if($Action -ne 'seed' -or $plan.AlreadyApplied){$plan|ConvertTo-Json -Depth 6;return}
 $attempt=Join-Path $seedEvidence ((Get-Date -Format yyyyMMdd_HHmmss)+'_'+[guid]::NewGuid().ToString('N').Substring(0,8));[void](New-Item -ItemType Directory -Path $attempt -Force)
 $backupDir=[IO.Path]::GetFullPath([string](Scalar "SELECT CONVERT(nvarchar(1024),SERVERPROPERTY('InstanceDefaultBackupPath')) value"))
 $backup=Join-Path $backupDir ('ctsv_dev_pre_shcn_scheduling_seed_'+(Get-Date -Format yyyyMMdd_HHmmss)+'_'+[guid]::NewGuid().ToString('N').Substring(0,8)+'.bak')
 [void](Rows 'BACKUP DATABASE [ctsv_dev] TO DISK=@p0 WITH COPY_ONLY,CHECKSUM' @($backup) 180)
 [void](Rows 'RESTORE VERIFYONLY FROM DISK=@p0 WITH CHECKSUM' @($backup) 180)
 @{Database='DEV2022/ctsv_dev';Path=$backup;CopyOnly=$true;Checksum=$true;VerifyOnly=$true}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $attempt 'backup.json') -Encoding utf8
 $seedTx=$seedDb.BeginTransaction([Data.IsolationLevel]::Serializable)
 try{
  [void](Rows "SET XACT_ABORT ON;SET LOCK_TIMEOUT 10000;DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=N'shcn.dev.fixture.v1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;IF @r<0 THROW 51931,'DEV fixture lock unavailable',1;EXEC @r=sys.sp_getapplock @Resource=N'shcn.lop_hoc_phan.import',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;IF @r<0 THROW 51931,'Course import lock unavailable',1;EXEC @r=sys.sp_getapplock @Resource=N'SHCN_SCHEDULING_GLOBAL',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;IF @r<0 THROW 51931,'Scheduling lock unavailable',1;")
  if((Plan).AlreadyApplied){throw 'Concurrent seed applied; rerun status'}
  $before=Protected-Snapshot;$before|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $attempt 'protected-before.json') -Encoding utf8
  (Owned-Snapshot)|Export-Clixml -LiteralPath (Join-Path $attempt 'owned-before.clixml') -Depth 8
  foreach($course in $seedFixture.Courses){[void](Rows "INSERT shcn.shcn_lop_hoc_phan(ma_lop_hoc_phan,ma_hoc_ky,ten_lop_hoc_phan,ma_giao_vien,ngay_cap_nhat) VALUES(@p0,@p1,@p2,@p3,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))" @($course.Code,$course.Semester,$course.Name,$course.Teacher))}
  foreach($room in $seedFixture.Rooms){$fields=Common-Fields $room;$fields.ma_phong_nguon=$room.Code;$fields.ma_giang_duong_nguon=$room.Building;$fields.co_khoa_nguon=$room.Locked;$fields.co_khong_su_dung_nguon=$room.Unused;$fields.dang_hien_dien_nguon=$room.Present;Insert-Reference 'phong_hoc' $fields}
  foreach($usage in $seedFixture.Usage){$fields=Common-Fields $usage;$fields.ma_lop_hoc_phan_nguon=$usage.Course;$fields.ma_phong_tham_chieu=$usage.Room;$fields.ngay_su_dung_nguon=[datetime]$usage.Date;$fields.tiet_dau_nguon=$usage.First;$fields.tiet_cuoi_nguon=$usage.Last;$fields.co_an_nguon=$usage.Hidden;$fields.co_hoc_truc_tuyen_nguon=$usage.Online;$fields.co_ngay_le_nguon=$usage.Holiday;$fields.co_lich_thi_nguon=$usage.Exam;Insert-Reference 'lich_su_dung_phong' $fields}
  foreach($lock in $seedFixture.Locks){$fields=Common-Fields $lock;$fields.ma_phieu_khoa_nguon=$lock.Code;$fields.tu_ngay_nguon=[datetime]$lock.From;$fields.den_ngay_nguon=[datetime]$lock.Until;$fields.co_khoa_thu_bay_nguon=$lock.Saturday;$fields.co_khoa_chu_nhat_nguon=$lock.Sunday;Insert-Reference 'khoa_phong' $fields}
  foreach($detail in $seedFixture.LockDetails){$fields=Common-Fields $detail;$fields.ma_phieu_khoa_tham_chieu=$detail.Header;$fields.ma_phong_tham_chieu=$detail.Room;$fields.tu_ngay_nguon=[datetime]$detail.From;$fields.den_ngay_nguon=[datetime]$detail.Until;$fields.co_khoa_sang_nguon=$detail.Morning;$fields.co_khoa_chieu_nguon=$detail.Afternoon;$fields.co_khoa_toi_nguon=$detail.Evening;Insert-Reference 'chi_tiet_khoa_phong' $fields}
  $after=Protected-Snapshot;foreach($key in $before.Keys){if($before[$key] -cne $after[$key]){throw "Protected data changed: $key"}}
  $ownedAfter=Owned-Snapshot
  $ledger=[ordered]@{Package=$seedFixture.Package;Version=$seedFixture.Version;Source=$seedSource;Semester='2610';Assignment=4;SpecHash=$seedSpecHash;ToolHash=$seedToolHash;OwnedHash=(Hash ($ownedAfter|ConvertTo-Json -Depth 5 -Compress));Operation=$seedOperation;CreatedAtUtc=[datetime]::UtcNow.ToString('o')}
  [void](Rows 'EXEC sys.sp_addextendedproperty @name=@p0,@value=@p1' @($seedMarker,($ledger|ConvertTo-Json -Compress)))
  [void](Rows "INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,hanh_dong,loai_doi_tuong,doi_tuong_id,ma_lien_ket_yeu_cau,ly_do,thoi_diem_tao) VALUES(NEWID(),N'dev_maintenance',N'SHCN_DEV_SCHEDULING_SEEDED',N'hoc_ky',N'2610',@p0,@p1,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))" @($seedOperation,'Owner requested complete synthetic DEV references for CV-06/CV-07: two signed teachers, courses, rooms, timetable/room occupancy and locks for semester 2610. Insert-only; preserve BGH 4/v2, all existing rounds/meetings, source data, grants, Flyway and triggers. No migration or automated scheduling writes.'))
  $verified=Plan;if(-not $verified.AlreadyApplied){throw 'Ledger verification failed'}
  foreach($key in $verified.Expected.Keys){if($verified.Expected[$key] -ne $verified.Actual[$key]){throw "Seed count mismatch: $key"}}
  $after|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $attempt 'protected-after.json') -Encoding utf8
  $ownedAfter|Export-Clixml -LiteralPath (Join-Path $attempt 'owned-after.clixml') -Depth 8
  $seedTx.Commit()
 }catch{if($null -ne $seedTx.Connection){$seedTx.Rollback()};throw}finally{$seedTx.Dispose();$seedTx=$null}
 $result=Plan;$result['Status']='SEEDED';$result['Backup']=$backup;$result['Evidence']=$attempt;$result['ProtectedDataUnchanged']=$true
 $result|ConvertTo-Json -Depth 6|Set-Content -LiteralPath (Join-Path $seedEvidence 'result.json') -Encoding utf8
 $result|ConvertTo-Json -Depth 6
}finally{$seedDb.Dispose()}
