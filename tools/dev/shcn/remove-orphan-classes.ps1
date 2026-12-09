#requires -Version 7.0
[CmdletBinding()]param([ValidateSet('plan','delete')][string]$Action='plan')
# v1.0.0: owner-requested removal of exactly five reviewed synthetic DEV classes.
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskConfig=Read-DevConfig (Get-DevHome $taskRoot)
if($taskConfig.Root -cne $taskRoot){throw 'DEV checkout mismatch'}
$taskPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
if($taskPort -lt 1 -or $taskPort -gt 65535){throw 'Verified local SQL port required'}
$taskDb=[Data.SqlClient.SqlConnection]::new("Server=127.0.0.1,$taskPort;Database=ctsv_dev;Integrated Security=true;Encrypt=true;TrustServerCertificate=true;Connect Timeout=5")
$script:taskTx=$null
function Rows([string]$sql){
 $cmd=$taskDb.CreateCommand();$cmd.CommandText=$sql;$cmd.CommandTimeout=20
 if($script:taskTx){$cmd.Transaction=$script:taskTx}
 try{$r=$cmd.ExecuteReader();try{while($r.Read()){$row=[ordered]@{};for($i=0;$i -lt $r.FieldCount;$i++){$row[$r.GetName($i)]=if($r.IsDBNull($i)){$null}else{$r.GetValue($i)}};[pscustomobject]$row}}finally{$r.Dispose()}}finally{$cmd.Dispose()}
}
try{
 $taskDb.Open()
 $meta=@(Rows "SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,CASE WHEN SUSER_SNAME(owner_sid)=SUSER_SNAME() THEN 1 ELSE 0 END owned,compatibility_level,collation_name FROM sys.databases WHERE database_id=DB_ID()")
 if($meta.Count -ne 1 -or $meta[0].dbname -cne 'ctsv_dev' -or $meta[0].instance_name -cne 'DEV2022' -or $meta[0].owned -ne 1 -or $meta[0].compatibility_level -ne 160 -or $meta[0].collation_name -cne 'Vietnamese_100_CI_AS_SC'){throw 'DEV target/owner mismatch'}
 $script:taskTx=$taskDb.BeginTransaction([Data.IsolationLevel]::Serializable)
 try{
  [void](Rows 'SET XACT_ABORT ON; SET ANSI_NULLS ON; SET QUOTED_IDENTIFIER ON; SET ANSI_WARNINGS ON; SET ANSI_PADDING ON; SET ARITHABORT ON; SET CONCAT_NULL_YIELDS_NULL ON; SET NUMERIC_ROUNDABORT OFF; SELECT id FROM shcn.shcn_danh_sach_phan_cong_tong_hop WITH(UPDLOCK,HOLDLOCK) WHERE nam_hoc=''2026-2027'' AND trang_thai=''NHAP'';')
  if(@(Rows "SELECT id FROM dbo.he_thong_ngoai WHERE id=1 AND ma='DEV-SIS-SYNC' AND dang_hoat_dong=1").Count -ne 1){throw 'Source ownership mismatch'}
  $classes=@(Rows 'SELECT * FROM dbo.lop_sinh_hoat WITH(UPDLOCK,HOLDLOCK) WHERE id IN (2,3,4,5,6) ORDER BY id')
  $expected=@{2='DEV-CV03-L2020';3='DEV-CV03-L2023';4='DEV-CV03-L2024';5='DEV-CV03-L2025';6='DEV-CV03-RL01'}
  if($classes.Count -eq 0){
   if(@(Rows "SELECT id FROM dbo.lop_sinh_hoat WHERE ma IN ('DEV-CV03-L2020','DEV-CV03-L2023','DEV-CV03-L2024','DEV-CV03-L2025','DEV-CV03-RL01')").Count){throw 'Class IDs changed; stop'}
   $script:taskTx.Rollback();'{"Status":"Already absent","DeletedClasses":0}';return
  }
  if($classes.Count -ne 5){throw 'Expected exactly five reviewed classes'}
  foreach($c in $classes){if($expected[[int]$c.id] -cne $c.ma -or $null -ne $c.khoa_quan_ly_id -or $c.he_thong_nguon_id -ne 1 -or $c.phien_ban_anh_xa -cne 'SHCN-CV03-SYNTHETIC-20261124-v1' -or -not $c.ma_dinh_danh_ben_ngoai.StartsWith('SHCN-CV03-SYNTHETIC-20261124/class/')){throw 'Synthetic class identity mismatch'}}
  $students=@(Rows 'SELECT * FROM dbo.sinh_vien WITH(UPDLOCK,HOLDLOCK) WHERE lop_hien_tai_id IN (2,3,4,5,6) ORDER BY id')
  if($students.Count -ne 10){throw 'Expected ten reviewed student references'}
  foreach($s in $students){if($s.mssv -notmatch '^DEV-CV03-S(0[1-9]|10)$' -or $s.he_thong_nguon_id -ne 1 -or $s.phien_ban_anh_xa -cne 'SHCN-CV03-SYNTHETIC-20261124-v1'){throw 'Non-owned student reference'}}
  $training=@(Rows 'SELECT * FROM dbo.phan_lop_ren_luyen WITH(UPDLOCK,HOLDLOCK) WHERE lop_ren_luyen_id IN (2,3,4,5,6) ORDER BY id')
  if($training.Count -ne 2){throw 'Expected two reviewed training assignments'}
  foreach($r in $training){if($r.id -notin @(1,2) -or $r.lop_ren_luyen_id -ne 6 -or $r.sinh_vien_id -notin @(8,9) -or $r.he_thong_nguon_id -ne 1 -or $r.phien_ban_anh_xa -cne 'SHCN-CV03-SYNTHETIC-20261124-v1'){throw 'Non-owned training reference'}}
  $portal=@(Rows 'SELECT * FROM dbo.cong_sv_thong_tin_sv WITH(UPDLOCK,HOLDLOCK) WHERE ma_lop IN (SELECT ma FROM dbo.lop_sinh_hoat WHERE id IN (2,3,4,5,6)) ORDER BY id')
  if($portal.Count -ne 10){throw 'Expected ten reviewed portal references'}
  foreach($p in $portal){if($p.mssv -notmatch '^DEV-CV03-S(0[1-9]|10)$' -or $p.sinh_vien_nguon_id -notin @($students.id)){throw 'Non-owned portal reference'}}
  $backupPath=$null
  if($Action -eq 'delete'){
   $backupPath=Join-Path $taskRoot ('target/shcn-orphan-removal-backup-'+[DateTime]::UtcNow.ToString('yyyyMMddTHHmmssfffffff')+'.clixml')
   [ordered]@{Package='ctsv.shcn.dev.remove-orphan-classes';Version='1.0.0';Database='ctsv_dev';Instance='DEV2022';Classes=$classes;Students=$students;Training=$training;Portal=$portal}|Export-Clixml -LiteralPath $backupPath -Encoding utf8 -Depth 12
   if(-not (Test-Path -LiteralPath $backupPath)){throw 'Backup required before delete'}
   $result=@(Rows @'
UPDATE dbo.sinh_vien SET lop_hien_tai_id=NULL,thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE lop_hien_tai_id IN (2,3,4,5,6);
IF @@ROWCOUNT<>10 THROW 51901,'Student reference count changed',1;
UPDATE dbo.cong_sv_thong_tin_sv SET ma_lop=NULL,thoi_diem_dong_bo=SYSDATETIMEOFFSET() WHERE ma_lop IN (SELECT ma FROM dbo.lop_sinh_hoat WHERE id IN (2,3,4,5,6));
IF @@ROWCOUNT<>10 THROW 51901,'Portal reference count changed',1;
DELETE dbo.phan_lop_ren_luyen WHERE id IN (1,2) AND lop_ren_luyen_id=6;
IF @@ROWCOUNT<>2 THROW 51901,'Training reference count changed',1;
DELETE dbo.lop_sinh_hoat WHERE id IN (2,3,4,5,6) AND he_thong_nguon_id=1 AND khoa_quan_ly_id IS NULL;
IF @@ROWCOUNT<>5 THROW 51901,'Class deletion count changed',1;
INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,hanh_dong,loai_doi_tuong,doi_tuong_id,ly_do,thoi_diem_tao)
VALUES(NEWID(),N'dev_maintenance',N'SHCN_DEV_ORPHAN_CLASSES_REMOVED',N'lop_sinh_hoat',N'2,3,4,5,6',N'Owner requested deletion of five DEV-CV03 synthetic classes on 2026-12-03. Preserve ten students; clear current/portal class links; remove two synthetic training assignments. Package v1.0.0; local CLIXML backup.',SYSDATETIMEOFFSET());
SELECT COUNT(*) remaining_classes FROM dbo.lop_sinh_hoat WHERE id IN (2,3,4,5,6);
'@)
   if($result[0].remaining_classes -ne 0){throw 'Deletion verification failed'}
   if(@(Rows "SELECT id FROM dbo.sinh_vien WHERE id BETWEEN 2 AND 11 AND mssv LIKE 'DEV-CV03-S%' AND lop_hien_tai_id IS NULL").Count -ne 10){throw 'Student preservation verification failed'}
   $script:taskTx.Commit()
  }else{$script:taskTx.Rollback()}
  [ordered]@{Package='ctsv.shcn.dev.remove-orphan-classes';Version='1.0.0';Action=$Action;Database='ctsv_dev';Instance='DEV2022';Classes=@($classes.ma);DeletedClasses=$(if($Action -eq 'delete'){5}else{0});StudentsPreserved=10;StudentLinksCleared=$(if($Action -eq 'delete'){10}else{0});PortalLinksCleared=$(if($Action -eq 'delete'){10}else{0});TrainingAssignmentsRemoved=$(if($Action -eq 'delete'){2}else{0});Backup=$backupPath;SchemaChanges=$false}|ConvertTo-Json -Depth 4
 }catch{try{$script:taskTx.Rollback()}catch{};throw}finally{$script:taskTx.Dispose();$script:taskTx=$null}
}finally{$taskDb.Dispose()}
