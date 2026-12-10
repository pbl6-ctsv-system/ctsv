#requires -Version 7.0
[CmdletBinding()]
param([ValidateSet('plan','apply','status')][string]$Action='plan')
# ctsv.shcn.dev.remove-legacy-round v1.0.0
# Owner 09/12/2026: remove the reviewed legacy round 1 and its configuration; preserve new assignments.
# This command never runs migrations, seeds, resets identities, changes permissions or calls CA.
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskConfig=Read-DevConfig (Get-DevHome $taskRoot)
if($taskConfig.Root -cne $taskRoot){throw 'DEV checkout mismatch'}
$taskPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
if($taskPort -lt 1 -or $taskPort -gt 65535){throw 'Verified DEV SQL port required'}
$taskDb=[Data.SqlClient.SqlConnection]::new("Server=127.0.0.1,$taskPort;Database=ctsv_dev;Integrated Security=true;Encrypt=true;TrustServerCertificate=true;Connect Timeout=5;Application Name=SHCN legacy round removal v1")
$taskTx=$null
$taskOperation=[guid]'5638ea80-b162-496a-a5d0-de76b2143378'
$taskReason='Owner 09/12/2026 yêu cầu xóa cấu hình/data cũ để dùng bộ dữ liệu mới: chỉ xóa đợt NHAP ID 1 SHCN ĐỢT 1, bốn đối tượng và mẫu năm mục; giữ nguyên phân công BGH ID 4 và dữ liệu tham chiếu. SQL DEV maintenance, không phải thao tác HTTP; không chạy migration.'
$taskEvidence=Join-Path $taskRoot 'target/shcn-v78-legacy-round-removal'
function Rows([string]$sql,[object[]]$values=@(),[int]$timeout=20){
 $command=$taskDb.CreateCommand();$command.CommandText=$sql;$command.CommandTimeout=$timeout
 if($null -ne $taskTx){$command.Transaction=$taskTx}
 for($i=0;$i -lt $values.Count;$i++){[void]$command.Parameters.AddWithValue("@p$i",$values[$i])}
 try{$reader=$command.ExecuteReader();try{while($reader.Read()){$row=[ordered]@{};for($i=0;$i -lt $reader.FieldCount;$i++){$row[$reader.GetName($i)]=if($reader.IsDBNull($i)){$null}else{$v=$reader.GetValue($i);if($v -is [byte[]]){[Convert]::ToHexString($v)}else{$v}}};[pscustomobject]$row}}finally{$reader.Dispose()}}finally{$command.Dispose()}
}
function Scalar([string]$sql,[object[]]$values=@(),[int]$timeout=20){$r=@(Rows $sql $values $timeout);if($r.Count -ne 1){throw 'Expected single scalar row'};($r[0].PSObject.Properties|Select-Object -First 1).Value}
function Assert-Target {
 $m=@(Rows "SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,CASE WHEN SUSER_SNAME(owner_sid)=SUSER_SNAME() THEN 1 ELSE 0 END owned,compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner') marker FROM sys.databases WHERE database_id=DB_ID()")
 if($m.Count -ne 1 -or $m[0].dbname -cne 'ctsv_dev' -or $m[0].instance_name -cne 'DEV2022' -or $m[0].owned -ne 1 -or $m[0].compatibility_level -ne 160 -or $m[0].collation_name -cne 'Vietnamese_100_CI_AS_SC' -or $m[0].marker -cne 'ctsv-local-dev-v1'){throw 'Exact DEV target/owner/marker mismatch'}
 if([int](Scalar 'SELECT COUNT(*) count FROM dbo.flyway_schema_history WHERE success=0') -ne 0){throw 'Failed history rows; inspect separately, no repair'}
 if([int](Scalar "SELECT COUNT(*) count FROM dbo.flyway_schema_history WHERE version='77' AND success=1") -ne 1){throw 'Applied V77 required'}
 if([int](Scalar "SELECT COUNT(*) count FROM shcn.shcn_danh_sach_phan_cong_tong_hop WHERE id=4 AND nam_hoc=N'2026-2027' AND phien_ban=2 AND trang_thai='CO_HIEU_LUC'") -ne 1){throw 'Expected new effective assignment ID 4; do not modify another state'}
}
function Plan {
 $audit=[int](Scalar "SELECT COUNT(*) count FROM dbo.nhat_ky_thao_tac WHERE ma_lien_ket_yeu_cau=@p0 AND hanh_dong=N'SHCN_DEV_LEGACY_ROUND_REMOVED' AND doi_tuong_id=N'1'" @($taskOperation))
 $remaining=[long](Scalar 'SELECT COUNT_BIG(*) count FROM shcn.shcn_dot_sinh_hoat WHERE id=1')
 if($remaining -eq 0 -and $audit -eq 1){return [ordered]@{Package='ctsv.shcn.dev.remove-legacy-round';Version='1.0.0';Database='DEV2022/ctsv_dev';AlreadyApplied=$true;RoundId=1;Operation=$taskOperation;MigrationExecuted=$false}}
 if($audit -ne 0){throw 'Audit/round mismatch; no replay'}
 if([int](Scalar "SELECT COUNT(*) count FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)>77") -ne 0 -or [int](Scalar "SELECT COUNT(*) count FROM sys.columns WHERE object_id=OBJECT_ID(N'shcn.shcn_dot_sinh_hoat') AND name=N'khung_ngay_bat_dau'") -ne 1){throw 'Only the reviewed pre-V78 legacy schema is supported'}
 $roots=@(Rows "SELECT id,ma_hoc_ky,ten_dot,trang_thai,trang_thai_phan_cong,ma_ho_so_duyet_dot,ma_ho_so_tai_lieu_phan_cong,ma_ho_so_trinh_lich,ngay_phat_hanh,ngay_huy,ngay_cong_bo_lich,CONVERT(varchar(16),CONVERT(binary(8),phien_ban_ghi),2) token FROM shcn.shcn_dot_sinh_hoat ORDER BY id")
 if($roots.Count -ne 1 -or $roots[0].id -ne 1 -or $roots[0].ma_hoc_ky -cne '2610' -or $roots[0].ten_dot -cne 'SHCN ĐỢT 1' -or $roots[0].trang_thai -cne 'NHAP' -or $roots[0].trang_thai_phan_cong -cne 'CHUA_DONG_BO'){throw 'Exact reviewed legacy draft changed'}
 $r=$roots[0];foreach($p in @('ma_ho_so_duyet_dot','ma_ho_so_tai_lieu_phan_cong','ma_ho_so_trinh_lich','ngay_phat_hanh','ngay_huy','ngay_cong_bo_lich')){if($null -ne $r.$p){throw 'Legacy round has workflow/publication references; no delete'}}
 $audiences=@(Rows 'SELECT id,loai_doi_tuong,ma_doi_tuong FROM shcn.shcn_doi_tuong_ap_dung WHERE ma_dot=1 ORDER BY id')
 if($audiences.Count -ne 4 -or ($audiences.id -join ',') -cne '1,2,3,4' -or ($audiences.ma_doi_tuong -join ',') -cne 'DEV-CV03-K2024,DEV-CV03-K2025,DEV-CV03-RL01,DEV-CV03-K2023'){throw 'Reviewed legacy audience set changed'}
 $templates=@(Rows 'SELECT id,trang_thai,CONVERT(varchar(16),CONVERT(binary(8),phien_ban_ghi),2) token FROM shcn.shcn_mau_bien_ban WHERE ma_dot=1')
 if($templates.Count -ne 1 -or $templates[0].id -ne 1 -or $templates[0].trang_thai -cne 'HOP_LE' -or [int](Scalar 'SELECT COUNT(*) count FROM shcn.shcn_muc_bien_ban WHERE ma_mau=1') -ne 5){throw 'Reviewed legacy template changed'}
 if([int](Scalar 'SELECT COUNT(*) count FROM shcn.shcn_lich_hop_lop WHERE ma_dot=1') -ne 0){throw 'Legacy round now has schedules; no delete'}
 if([int](Scalar "SELECT COUNT(*) count FROM sys.triggers WHERE OBJECT_SCHEMA_NAME(object_id)=N'shcn' AND name IN(N'tr_shcn_doi_tuong_bao_ve',N'tr_shcn_mau_bao_ve',N'tr_shcn_muc_bao_ve',N'tr_shcn_dot_bao_ve') AND is_disabled=0") -ne 4){throw 'All four original guards must be enabled'}
 [ordered]@{Package='ctsv.shcn.dev.remove-legacy-round';Version='1.0.0';Database='DEV2022/ctsv_dev';AlreadyApplied=$false;RoundId=1;RoundToken=$r.token;TemplateToken=$templates[0].token;Audiences=4;Templates=1;Sections=5;Schedules=0;KeepEffectiveAssignmentId=4;Operation=$taskOperation;MigrationExecuted=$false}
}
function Snapshot {
 $snapshot=[ordered]@{
  Round=[string](Scalar 'SELECT (SELECT * FROM shcn.shcn_dot_sinh_hoat WHERE id=1 FOR JSON PATH) value')
  Audiences=[string](Scalar 'SELECT (SELECT * FROM shcn.shcn_doi_tuong_ap_dung WHERE ma_dot=1 ORDER BY id FOR JSON PATH) value')
  Templates=[string](Scalar 'SELECT (SELECT * FROM shcn.shcn_mau_bien_ban WHERE ma_dot=1 ORDER BY id FOR JSON PATH) value')
  Sections=[string](Scalar 'SELECT (SELECT * FROM shcn.shcn_muc_bien_ban WHERE ma_mau=1 ORDER BY id FOR JSON PATH) value')
  Schedules=[string](Scalar 'SELECT (SELECT * FROM shcn.shcn_lich_hop_lop WHERE ma_dot=1 ORDER BY id FOR JSON PATH) value')
  Assignments=[string](Scalar 'SELECT (SELECT * FROM shcn.shcn_danh_sach_phan_cong_tong_hop ORDER BY id FOR JSON PATH) value')
  Sources=[string](Scalar 'SELECT (SELECT * FROM shcn.shcn_tong_hop_nguon_khoa ORDER BY id FOR JSON PATH) value')
  History=[string](Scalar 'SELECT (SELECT * FROM dbo.flyway_schema_history ORDER BY installed_rank FOR JSON PATH) value')
  Triggers=[string](Scalar "SELECT (SELECT name,parent_id,is_disabled,CONVERT(varchar(64),HASHBYTES('SHA2_256',OBJECT_DEFINITION(object_id)),2) definition_hash FROM sys.triggers WHERE OBJECT_SCHEMA_NAME(object_id)=N'shcn' ORDER BY name FOR JSON PATH) value")
 }
 # A scalar FOR JSON subquery can be SQL NULL for an empty result. Normalize its serialization;
 # deletion is independently checked with COUNT_BIG below, never inferred from this string.
 foreach($name in @($snapshot.Keys)){if([string]::IsNullOrEmpty($snapshot[$name])){$snapshot[$name]='[]'}}
 $snapshot
}
try{
 $taskDb.Open();Assert-Target;$plan=Plan
 if($Action -ne 'apply' -or $plan.AlreadyApplied){$plan|ConvertTo-Json -Depth 6;return}
 if(@(Get-NetTCPConnection -LocalPort ([int]$taskConfig.BackendPort) -State Listen -ErrorAction SilentlyContinue).Count){throw 'DEV backend must be stopped through its launcher before maintenance'}
 [void](New-Item -ItemType Directory -Path $taskEvidence -Force)
 $taskAttempt=Join-Path $taskEvidence ((Get-Date -Format yyyyMMdd_HHmmss)+'_'+[guid]::NewGuid().ToString('N').Substring(0,8))
 [void](New-Item -ItemType Directory -Path $taskAttempt)
 $directory=[IO.Path]::GetFullPath([string](Scalar "SELECT CONVERT(nvarchar(1024),SERVERPROPERTY('InstanceDefaultBackupPath')) value"))
 $backup=Join-Path $directory ('ctsv_dev_pre_shcn_legacy_round_'+(Get-Date -Format yyyyMMdd_HHmmss)+'_'+[guid]::NewGuid().ToString('N').Substring(0,8)+'.bak')
 [void](Rows 'BACKUP DATABASE [ctsv_dev] TO DISK=@p0 WITH COPY_ONLY,CHECKSUM' @($backup) 180)
 [void](Rows 'RESTORE VERIFYONLY FROM DISK=@p0 WITH CHECKSUM' @($backup) 180)
 @{Database='DEV2022/ctsv_dev';Path=$backup;CopyOnly=$true;Checksum=$true;VerifyOnly=$true}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $taskAttempt 'backup.json') -Encoding utf8
 $taskTx=$taskDb.BeginTransaction([Data.IsolationLevel]::Serializable)
 try{
  [void](Rows "SET XACT_ABORT ON;SET ANSI_NULLS ON;SET QUOTED_IDENTIFIER ON;SET ANSI_PADDING ON;SET ANSI_WARNINGS ON;SET ARITHABORT ON;SET CONCAT_NULL_YIELDS_NULL ON;SET NUMERIC_ROUNDABORT OFF;DECLARE @lock int;EXEC @lock=sys.sp_getapplock @Resource=N'shcn.dev.remove-legacy-round.v1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;IF @lock<0 THROW 51779,'SHCN maintenance lock unavailable',1;")
  # Child-table X locks exclude other writers while the legacy immutable-section trigger is disabled.
  foreach($table in @('shcn_dot_sinh_hoat','shcn_doi_tuong_ap_dung','shcn_mau_bien_ban','shcn_muc_bien_ban','shcn_lich_hop_lop')){[void](Rows ('SELECT COUNT_BIG(*) count FROM shcn.'+$table+' WITH(TABLOCKX,HOLDLOCK)'))}
  [void](Rows 'SELECT id FROM shcn.shcn_danh_sach_phan_cong_tong_hop WITH(HOLDLOCK) ORDER BY id')
  $locked=Plan;if($locked.AlreadyApplied -or $locked.RoundToken -cne $plan.RoundToken -or $locked.TemplateToken -cne $plan.TemplateToken){throw 'Reviewed rowversion changed; no delete'}
  $before=Snapshot;$before|Export-Clixml -LiteralPath (Join-Path $taskAttempt 'before.clixml') -Depth 10
  # V27 unconditionally forbids deleting system sections. Disable only this one trigger inside this TX;
  # Sch-M + table X locks are held through restoring it, verification, audit and commit. Rollback restores DDL.
  [void](Rows @'
DISABLE TRIGGER shcn.tr_shcn_muc_bao_ve ON shcn.shcn_muc_bien_ban;
DELETE FROM shcn.shcn_muc_bien_ban WHERE ma_mau=1;
IF @@ROWCOUNT<>5 THROW 51779,'Section set changed',1;
ENABLE TRIGGER shcn.tr_shcn_muc_bao_ve ON shcn.shcn_muc_bien_ban;
DELETE FROM shcn.shcn_mau_bien_ban WHERE id=1 AND ma_dot=1 AND trang_thai='HOP_LE' AND phien_ban_ghi=CONVERT(binary(8),@p0,2);
IF @@ROWCOUNT<>1 THROW 51779,'Template version changed',1;
DELETE FROM shcn.shcn_doi_tuong_ap_dung WHERE ma_dot=1 AND id IN(1,2,3,4);
IF @@ROWCOUNT<>4 THROW 51779,'Audience set changed',1;
DELETE FROM shcn.shcn_dot_sinh_hoat WHERE id=1 AND ma_hoc_ky='2610' AND trang_thai='NHAP' AND phien_ban_ghi=CONVERT(binary(8),@p1,2);
IF @@ROWCOUNT<>1 THROW 51779,'Round version changed',1;
INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,hanh_dong,loai_doi_tuong,doi_tuong_id,ma_lien_ket_yeu_cau,ly_do,thoi_diem_tao)
 VALUES(NEWID(),N'dev_maintenance',N'SHCN_DEV_LEGACY_ROUND_REMOVED',N'shcn_dot_sinh_hoat',N'1',@p2,@p3,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'));
'@ @($locked.TemplateToken,$locked.RoundToken,$taskOperation,$taskReason))
  $after=Snapshot
  foreach($scope in @(@('shcn_dot_sinh_hoat','id'),@('shcn_doi_tuong_ap_dung','ma_dot'),@('shcn_mau_bien_ban','ma_dot'),@('shcn_muc_bien_ban','ma_mau'),@('shcn_lich_hop_lop','ma_dot'))){if([long](Scalar ('SELECT COUNT_BIG(*) count FROM shcn.'+$scope[0]+' WHERE '+$scope[1]+'=1')) -ne 0){throw ('Legacy rows remain in '+$scope[0])}}
  foreach($key in @('Assignments','Sources','History','Triggers')){if($before[$key] -cne $after[$key]){throw "Protected snapshot changed: $key"}}
  foreach($key in @('Round','Audiences','Templates','Sections','Schedules')){if($after[$key] -cne '[]'){throw "Legacy records remain: $key"}}
  if(-not (Plan).AlreadyApplied){throw 'Removal/audit verification failed'}
  $after|Export-Clixml -LiteralPath (Join-Path $taskAttempt 'after.clixml') -Depth 10
  $taskTx.Commit()
 }catch{if($null -ne $taskTx.Connection){$taskTx.Rollback()};throw}finally{$taskTx.Dispose();$taskTx=$null}
 Assert-Target;$result=Plan;$result['Status']='APPLIED';$result['Backup']=$backup;$result['AttemptEvidence']=$taskAttempt;$result['ProtectedSnapshotsUnchanged']=@('all consolidated assignments including ID 4','faculty source links','Flyway history','trigger definitions and enabled states')
 $result|ConvertTo-Json -Depth 6|Set-Content -LiteralPath (Join-Path $taskEvidence 'result.json') -Encoding utf8
 $result|ConvertTo-Json -Depth 6
}finally{$taskDb.Dispose()}
