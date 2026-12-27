#requires -Version 7.0
[CmdletBinding()]
param(
 [ValidateSet('plan','rehearse','apply','status')][string]$Action='plan'
)
# Owner 27/12/2026 requested a fresh SHCN workflow for HK2 2025-2026 (2520).
# Scope is SHCN configuration and assignment records only. Identity sequences,
# SIS projections, shared signed documents/files and audit history stay intact.
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot
$taskConfig=Read-DevConfig $taskHome
if($taskConfig.Root -cne $taskRoot){throw 'DEV checkout mismatch'}
$taskPort=Get-Dev2022Port
$taskDb=[Data.SqlClient.SqlConnection]::new("Server=127.0.0.1,$taskPort;Database=ctsv_dev;Integrated Security=true;Encrypt=true;TrustServerCertificate=true;Connect Timeout=8;Application Name=SHCN reset semester 2520 v1")
$taskTx=$null
$taskEvidence=Join-Path $taskRoot 'target/shcn-reset-2520-20261227'
$taskPlanFile=Join-Path $taskEvidence 'plan.json'
$taskResultFile=Join-Path $taskEvidence 'result.json'
$taskOperation=[guid]'53f47784-429f-49da-ae3a-9dc12f985bfc'

function Get-ResetRows([string]$Sql,[object[]]$Values=@(),[int]$Timeout=90){
 $command=$taskDb.CreateCommand()
 $command.CommandText=$Sql
 $command.CommandTimeout=$Timeout
 if($taskTx){$command.Transaction=$taskTx}
 for($i=0;$i -lt $Values.Count;$i++){
  [void]$command.Parameters.AddWithValue("@p$i",$(if($null -eq $Values[$i]){[DBNull]::Value}else{$Values[$i]}))
 }
 try{
  $reader=$command.ExecuteReader()
  try{
   while($reader.Read()){
    $row=[ordered]@{}
    for($i=0;$i -lt $reader.FieldCount;$i++){
     $value=if($reader.IsDBNull($i)){$null}else{$reader.GetValue($i)}
     $columnName=$reader.GetName($i)
     if([string]::IsNullOrEmpty($columnName)){$columnName="value_$i"}
     $row[$columnName]=$value
    }
    [pscustomobject]$row
   }
  }finally{$reader.Dispose()}
 }finally{$command.Dispose()}
}
function Get-ResetScalar([string]$Sql,[object[]]$Values=@(),[int]$Timeout=90){
 $rows=@(Get-ResetRows $Sql $Values $Timeout)
 if($rows.Count -ne 1){throw 'Expected one scalar result'}
 ($rows[0].PSObject.Properties | Select-Object -First 1).Value
}
function Test-ResetTarget {
 $target=@(Get-ResetRows @"
SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,
 CASE WHEN owner_sid=SUSER_SID() THEN 1 ELSE 0 END owned,
 (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner') marker
 FROM sys.databases WHERE database_id=DB_ID()
"@)[0]
 if($target.dbname -cne 'ctsv_dev' -or $target.instance_name -cne 'DEV2022' -or $target.owned -ne 1 -or $target.marker -cne 'ctsv-local-dev-v1'){throw 'Exact DEV database, instance, owner and marker required'}
 if([long](Get-ResetScalar "SELECT COUNT_BIG(*) FROM dbo.hoc_ky WHERE ma=N'2520' AND nam_hoc_nguon=N'2025-2026' AND he_thong_nguon_id=1 AND dang_hien_dien_nguon=1") -ne 1){throw 'Expected exactly one 2520 SIS semester'}
}
function New-ResetScope {
 [void](Get-ResetRows @"
SET XACT_ABORT ON; SET QUOTED_IDENTIFIER ON; SET ANSI_NULLS ON; SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON; SET ARITHABORT ON; SET CONCAT_NULL_YIELDS_NULL ON; SET NUMERIC_ROUNDABORT OFF;
DROP TABLE IF EXISTS #rounds,#consolidated,#faculties,#schedule,#templates,#lines;
SELECT id INTO #rounds FROM shcn.shcn_dot_sinh_hoat WHERE ma_hoc_ky=N'2520';
SELECT id INTO #consolidated FROM shcn.shcn_danh_sach_phan_cong_tong_hop
 WHERE nam_hoc=N'2025-2026' AND ma_hoc_ky=N'2520';
SELECT id INTO #faculties FROM shcn.shcn_danh_sach_phan_cong_khoa WHERE nam_hoc=N'2025-2026';
SELECT id INTO #schedule FROM shcn.shcn_lich_hop_lop WHERE ma_dot IN(SELECT id FROM #rounds);
SELECT id INTO #templates FROM shcn.shcn_mau_bien_ban WHERE ma_dot IN(SELECT id FROM #rounds);
SELECT id INTO #lines FROM shcn.shcn_phan_cong_gvcn_khoa WHERE ma_danh_sach_khoa IN(SELECT id FROM #faculties);
IF EXISTS(SELECT 1 FROM shcn.shcn_tong_hop_nguon_khoa WHERE ma_danh_sach_khoa IN(SELECT id FROM #faculties)
 AND ma_danh_sach_tong_hop NOT IN(SELECT id FROM #consolidated))
 THROW 51779,'An annual faculty assignment is shared with another semester. No reset.',1;
IF EXISTS(SELECT 1 FROM shcn.shcn_dot_sinh_hoat WHERE id NOT IN(SELECT id FROM #rounds)
 AND ma_danh_sach_phan_cong_tong_hop IN(SELECT id FROM #consolidated))
 THROW 51779,'Another semester uses the assignment being reset.',1;
IF EXISTS(SELECT 1 FROM shcn.shcn_lich_hop_lop WHERE id NOT IN(SELECT id FROM #schedule)
 AND ma_phan_cong_khoa IN(SELECT id FROM #lines))
 THROW 51779,'Another round uses these faculty assignment lines.',1;
IF EXISTS(SELECT 1 FROM shcn.shcn_danh_sach_phan_cong_khoa WHERE id NOT IN(SELECT id FROM #faculties)
 AND ma_danh_sach_truoc IN(SELECT id FROM #faculties))
 THROW 51779,'Another year inherits a target faculty list.',1;
IF EXISTS(SELECT 1 FROM shcn.shcn_danh_sach_phan_cong_tong_hop WHERE id NOT IN(SELECT id FROM #consolidated)
 AND ma_danh_sach_truoc IN(SELECT id FROM #consolidated))
 THROW 51779,'Another assignment inherits a target consolidated list.',1;
IF EXISTS(SELECT 1 FROM shcn.shcn_lich_hop_lop WHERE ma_dot IN(SELECT id FROM #rounds)
 AND ma_dat_phong IS NOT NULL AND ma_dat_phong NOT LIKE N'LOCAL-SHCN-%')
 THROW 51779,'Nonlocal room reservations need the allocation service.',1;
IF EXISTS(SELECT 1 FROM dbo.thong_bao WHERE ma_phan_he=N'SHCN')
 THROW 51779,'Published notifications need a separately scoped dependency plan.',1;
IF EXISTS(SELECT 1 FROM shcn.shcn_dot_sinh_hoat WHERE id IN(SELECT id FROM #rounds)
 AND (ngay_phat_hanh IS NOT NULL OR trang_thai=N'DA_PHAT_HANH'))
 THROW 51779,'This reset was reviewed for an unpublished semester.',1;
"@)
}
# Child-first order preserves all foreign keys. Self references are deleted in one statement.
$taskFilters=[ordered]@{
 'shcn.shcn_kien_nghi'='t.ma_dot IN(SELECT id FROM #rounds)'
 'shcn.shcn_bao_cao_khoa'='t.ma_dot IN(SELECT id FROM #rounds)'
 'shcn.shcn_bien_ban_lop'='t.ma_dot IN(SELECT id FROM #rounds)'
 'shcn.shcn_thong_bao_dot'='t.ma_dot IN(SELECT id FROM #rounds)'
 'shcn.shcn_muc_bien_ban'='t.ma_mau IN(SELECT id FROM #templates)'
 'shcn.shcn_mau_bien_ban'='t.id IN(SELECT id FROM #templates)'
 'shcn.shcn_lich_hop_lop'='t.id IN(SELECT id FROM #schedule)'
 'shcn.shcn_doi_tuong_ap_dung'='t.ma_dot IN(SELECT id FROM #rounds)'
 'shcn.shcn_dot_sinh_hoat'='t.id IN(SELECT id FROM #rounds)'
 'shcn.shcn_tong_hop_nguon_khoa'='t.ma_danh_sach_tong_hop IN(SELECT id FROM #consolidated)'
 'shcn.shcn_danh_sach_phan_cong_tong_hop'='t.id IN(SELECT id FROM #consolidated)'
 'shcn.shcn_phan_cong_gvcn_khoa'='t.id IN(SELECT id FROM #lines)'
 'shcn.shcn_danh_sach_phan_cong_khoa'='t.id IN(SELECT id FROM #faculties)'
}
function Get-ResetFingerprint([string]$Table,[string]$Where='1=1') {
 if($Table -cnotmatch '^[A-Za-z_][A-Za-z0-9_]*\.[A-Za-z_][A-Za-z0-9_]*$'){throw 'Unexpected table identifier'}
 $parts=$Table.Split('.')
 $primary=@(Get-ResetRows @"
SELECT c.name FROM sys.indexes i JOIN sys.index_columns ic ON ic.object_id=i.object_id AND ic.index_id=i.index_id
 JOIN sys.columns c ON c.object_id=ic.object_id AND c.column_id=ic.column_id
 WHERE i.object_id=OBJECT_ID(@p0) AND i.is_primary_key=1 ORDER BY ic.key_ordinal
"@ @($Table))
 if(-not $primary.Count){throw "Missing primary key for $Table"}
 $order=($primary | ForEach-Object {if($_.name -cnotmatch '^[A-Za-z_][A-Za-z0-9_]*$'){throw 'Unexpected key'};'t.['+$_.name+']'}) -join ','
 $text="FROM [$($parts[0])].[$($parts[1])] t WHERE $Where"
 $row=@(Get-ResetRows "SELECT (SELECT COUNT_BIG(*) $text) n, CONVERT(varchar(64),HASHBYTES('SHA2_256',CONVERT(varbinary(max),(SELECT t.* $text ORDER BY $order FOR JSON PATH,INCLUDE_NULL_VALUES))),2) hash")[0]
 [ordered]@{Rows=[long]$row.n;Hash=[string]$row.hash}
}
function Get-ResetInventory {
 $inventory=[ordered]@{}
 foreach($table in $taskFilters.Keys){$inventory[$table]=Get-ResetFingerprint $table $taskFilters[$table]}
 $inventory
}
function Get-ResetProtected {
 $result=[ordered]@{}
 # Everything in dbo stays byte-for-byte stable except the one maintenance audit
 # record. This includes all SIS projections, accounts, permissions and signed PDFs.
 foreach($table in @(Get-ResetRows "SELECT s.name+'.'+t.name name FROM sys.tables t JOIN sys.schemas s ON s.schema_id=t.schema_id WHERE s.name=N'dbo' AND t.name<>N'nhat_ky_thao_tac' AND EXISTS(SELECT 1 FROM sys.indexes i WHERE i.object_id=t.object_id AND i.is_primary_key=1) ORDER BY t.name")){
  $result[$table.name]=Get-ResetFingerprint $table.name
 }
 foreach($table in @(Get-ResetRows "SELECT N'shcn.'+name name FROM sys.tables WHERE schema_id=SCHEMA_ID(N'shcn') ORDER BY name")){
  $where=if($taskFilters.Contains($table.name)){'NOT ('+$taskFilters[$table.name]+')'}else{'1=1'}
  $result[$table.name]=Get-ResetFingerprint $table.name $where
 }
 $result
}
function Get-ResetSchema {
 [string](Get-ResetScalar @"
SELECT (SELECT tr.name,tr.parent_id,tr.is_disabled,CONVERT(varchar(64),HASHBYTES('SHA2_256',OBJECT_DEFINITION(tr.object_id)),2) definition_hash
 FROM sys.triggers tr WHERE OBJECT_SCHEMA_NAME(tr.parent_id)=N'shcn' ORDER BY tr.name FOR JSON PATH)
"@)
}
function Get-ResetJson($Value){ConvertTo-Json -InputObject $Value -Depth 14 -Compress}
function Assert-ResetSnapshot($Before,$After,[string]$Label) {
 if((Get-ResetJson $Before) -cne (Get-ResetJson $After)){throw "Changed protected snapshot: $Label"}
}
function Save-ResetBackup {
 $folder=[string](Get-ResetScalar "SELECT CONVERT(nvarchar(1024),SERVERPROPERTY('InstanceDefaultBackupPath'))")
 $backup=Join-Path $folder ('ctsv_dev_pre_shcn_reset_2520_'+(Get-Date -Format yyyyMMdd_HHmmss)+'_'+[guid]::NewGuid().ToString('N').Substring(0,8)+'.bak')
 [void](Get-ResetRows 'BACKUP DATABASE [ctsv_dev] TO DISK=@p0 WITH COPY_ONLY,CHECKSUM' @($backup) 240)
 [void](Get-ResetRows 'RESTORE VERIFYONLY FROM DISK=@p0 WITH CHECKSUM' @($backup) 240)
 $backup
}
try {
 $taskDb.Open()
 Test-ResetTarget
 New-ResetScope
 $inventory=Get-ResetInventory
 if($Action -eq 'status'){
  [ordered]@{Semester='2520';Year='2025-2026';Inventory=$inventory}|ConvertTo-Json -Depth 8
  return
 }
 [void](New-Item -ItemType Directory -Path $taskEvidence -Force)
 if($Action -eq 'plan'){
  $plan=[ordered]@{Package='ctsv.shcn.reset-semester2520';Version=1;Semester='2520';Year='2025-2026';CreatedUtc=[datetime]::UtcNow.ToString('o');Inventory=$inventory}
  $plan|ConvertTo-Json -Depth 10|Set-Content -LiteralPath $taskPlanFile -Encoding utf8
  $plan|ConvertTo-Json -Depth 10
  return
 }
 if(-not (Test-Path -LiteralPath $taskPlanFile)){throw 'Run plan first'}
 $plan=Get-Content -LiteralPath $taskPlanFile -Raw|ConvertFrom-Json -AsHashtable
 if($plan.Package -cne 'ctsv.shcn.reset-semester2520' -or $plan.Version -ne 1){throw 'Unexpected plan'}
 if(($inventory.Values | ForEach-Object { [long]$_['Rows'] } | Measure-Object -Sum).Sum -eq 0){Write-Output 'Already empty; nothing deleted';return}
 Assert-ResetSnapshot $plan.Inventory $inventory 'reviewed target inventory'
 if(@(Get-NetTCPConnection -LocalPort ([int]$taskConfig.BackendPort) -State Listen -ErrorAction SilentlyContinue).Count){throw 'Stop the owned DEV launcher before maintenance'}
 $attempt=Join-Path $taskEvidence ((Get-Date -Format yyyyMMdd_HHmmss)+'_'+$Action)
 [void](New-Item -ItemType Directory -Path $attempt -Force)
 $backup=Save-ResetBackup
 [ordered]@{Database='DEV2022/ctsv_dev';Path=$backup;CopyOnly=$true;Checksum=$true;VerifyOnly=$true}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $attempt 'backup.json') -Encoding utf8
 $taskTx=$taskDb.BeginTransaction([Data.IsolationLevel]::Serializable)
 try {
  [void](Get-ResetRows "DECLARE @result int;EXEC @result=sys.sp_getapplock @Resource=N'shcn.dev.reset-semester2520.v1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;IF @result<0 THROW 51779,'Maintenance lock unavailable',1;")
  foreach($table in $taskFilters.Keys){[void](Get-ResetRows "SELECT COUNT_BIG(*) n FROM $table WITH(TABLOCKX,HOLDLOCK)")}
  New-ResetScope
  Assert-ResetSnapshot $inventory (Get-ResetInventory) 'target changed since review'
  $protected=Get-ResetProtected
  $schema=Get-ResetSchema
  $protected|ConvertTo-Json -Depth 10|Set-Content -LiteralPath (Join-Path $attempt 'protected-before.json') -Encoding utf8
  $triggers=@(Get-ResetRows "SELECT tr.name,OBJECT_NAME(tr.parent_id) table_name FROM sys.triggers tr WHERE OBJECT_SCHEMA_NAME(tr.parent_id)=N'shcn' AND tr.is_disabled=0 ORDER BY tr.name")
  foreach($trigger in $triggers){
   $table='shcn.'+$trigger.table_name
   if($taskFilters.Contains($table) -and $inventory[$table].Rows -gt 0){
    if($trigger.name -cnotmatch '^[A-Za-z_][A-Za-z0-9_]*$'){throw 'Unexpected trigger identifier'}
    [void](Get-ResetRows "DISABLE TRIGGER [$($trigger.name)] ON $table")
   }
  }
  $removed=[ordered]@{}
  foreach($table in $taskFilters.Keys){
   $filter=$taskFilters[$table]
   $removed[$table]=[long](Get-ResetScalar "DELETE t FROM $table t WHERE $filter;SELECT CAST(@@ROWCOUNT AS bigint) n")
   if($removed[$table] -ne $inventory[$table].Rows){throw "Unexpected delete count for $table"}
  }
  foreach($trigger in $triggers){
   $table='shcn.'+$trigger.table_name
   if($taskFilters.Contains($table) -and $inventory[$table].Rows -gt 0){[void](Get-ResetRows "ENABLE TRIGGER [$($trigger.name)] ON $table")}
  }
  $after=Get-ResetInventory
  if(($after.Values | ForEach-Object { [long]$_['Rows'] } | Measure-Object -Sum).Sum -ne 0){throw 'Target records remain'}
  Assert-ResetSnapshot $protected (Get-ResetProtected) 'SIS, accounts, rights, files, signatures and other SHCN periods'
  if($schema -cne (Get-ResetSchema)){throw 'Trigger definition or enabled state changed'}
  foreach($table in $taskFilters.Keys){
   if(@(Get-ResetRows "DBCC CHECKCONSTRAINTS (N'$table') WITH ALL_CONSTRAINTS").Count){throw "Foreign key or check constraint violation in $table"}
  }
  $reason="Owner 27/12/2026 requested reset of SHCN 2520, including annual faculty lists 2025-2026 used only by this semester. COPY_ONLY verified backup $backup. Shared SIS/accounts/rights/documents/signatures and other years preserved."
  [void](Get-ResetRows @"
INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,hanh_dong,loai_doi_tuong,doi_tuong_id,ma_lien_ket_yeu_cau,ly_do,thoi_diem_tao)
 VALUES(@p0,N'system',N'SHCN_DEV_RESET_SEMESTER',N'shcn_semester',N'2520',@p1,@p2,SYSDATETIMEOFFSET())
"@ @([guid]::NewGuid().ToString(),$taskOperation.ToString(),$reason))
  $result=[ordered]@{Status=$(if($Action -eq 'rehearse'){'REHEARSAL_ROLLED_BACK'}else{'APPLIED'});Semester='2520';AppliedUtc=[datetime]::UtcNow.ToString('o');Removed=$removed;ProtectedTables=$protected.Count;Backup=$backup;SchemaChanged=$false;IdentityReseeded=$false;Evidence=$attempt}
  $result|ConvertTo-Json -Depth 10|Set-Content -LiteralPath (Join-Path $attempt 'result.json') -Encoding utf8
  if($Action -eq 'rehearse'){$taskTx.Rollback()}else{$taskTx.Commit();$result|ConvertTo-Json -Depth 10|Set-Content -LiteralPath $taskResultFile -Encoding utf8}
  $result|ConvertTo-Json -Depth 10
 }catch{
  if($taskTx.Connection){$taskTx.Rollback()}
  throw
 }finally{$taskTx.Dispose();$taskTx=$null}
}finally{$taskDb.Dispose()}
