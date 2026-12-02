#requires -Version 7.0
[CmdletBinding()]param([ValidateSet('Test','Dev')][string]$Target='Test',[switch]$Apply)
# Owner02/12: reserve main V60/61; rename already-applied HSI60/61/62 to62/63/64.
# Default READ ONLY. Never executes migration SQL, repair, reset, clean or delete history.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
$taskDatabase=if($Target -eq 'Test'){'ctsv_hocbong_test'}else{'ctsv_dev'}
$taskProperty=if($Target -eq 'Test'){'hoc_bong_test_owner'}else{'ctsv_dev_owner'}
$taskMarker=if($Target -eq 'Test'){'ctsv-hoc-bong-t01-20261119'}else{'ctsv-local-dev-v1'}
$taskAuditName='hocbong_hsi_migration_renumber_20261202'
$taskMappings=@(
 @{Old='60';New='62';Suffix='foundation_academic_graduation_eligibility';Checksum=-126895907;Sha256='FFB12B81355041C1CBF8C5578CEA5D6AF0155EE624742CB5C82596981748C2F6'},
 @{Old='61';New='63';Suffix='foundation_paid_tuition';Checksum=1052675365;Sha256='805FE01E351333DD79D799D53D5E4F588A1293C6F0A3684C07B984DD44C6A446'},
 @{Old='62';New='64';Suffix='hocbong_foundation_semester_expand';Checksum=1132635799;Sha256='0EFB2DDDBCD3AC6C3AB6A7F1D036171C8F51CBC0B772917D5B646F5F6EC243FA'}
)
foreach($map in $taskMappings){
 $file=Join-Path $taskRoot ('src/main/resources/db/migration/V'+$map.New+'__'+$map.Suffix+'.sql')
 if(-not(Test-Path -LiteralPath $file) -or (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash -cne $map.Sha256){throw 'Renamed SQL must be byte-identical to the validated applied HSI script'}
}
if($Apply -and $Target -eq 'Dev'){
 . (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
 $homePath=Get-DevHome $taskRoot;$stateFile=Join-Path $homePath 'processes.json'
 if(Test-Path -LiteralPath $stateFile){
  $state=Get-Content -LiteralPath $stateFile -Raw|ConvertFrom-Json
  foreach($saved in @($state.Backend,$state.Frontend)){if($null -ne $saved -and (Test-DevProcessIdentity $saved (Get-DevProcess $saved.Pid))){throw 'Stop the owned DEV launcher before history reconciliation'}}
 }
}
$taskPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$taskConnection=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,$taskPort;Initial Catalog=$taskDatabase;Integrated Security=SSPI;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
$taskTx=$null
function Invoke-HsiHistory([string]$Sql,[hashtable]$Values=@{},[switch]$Execute){
 $cmd=$taskConnection.CreateCommand();$cmd.Transaction=$script:taskTx;$cmd.CommandTimeout=60;$cmd.CommandText=$Sql
 foreach($key in $Values.Keys){[void]$cmd.Parameters.AddWithValue('@'+$key,$(if($null -eq $Values[$key]){[DBNull]::Value}else{$Values[$key]}))}
 try{
  if($Execute){[void]$cmd.ExecuteNonQuery();return}
  $reader=$cmd.ExecuteReader()
  try{while($reader.Read()){$row=[ordered]@{};for($i=0;$i -lt $reader.FieldCount;$i++){$row[$reader.GetName($i)]=if($reader.IsDBNull($i)){$null}else{$reader.GetValue($i)}};[pscustomobject]$row}}finally{$reader.Close()}
 }finally{$cmd.Dispose()}
}
function Read-HsiHistory([switch]$Lock){
 $hint=if($Lock){' WITH(TABLOCKX,HOLDLOCK)'}else{''}
 @(Invoke-HsiHistory ("SELECT installed_rank,version,description,type,script,checksum,installed_by,installed_on,execution_time,success FROM dbo.flyway_schema_history"+$hint+' ORDER BY installed_rank'))
}
function Read-HsiData {
 $result=[ordered]@{}
 foreach($table in @('hb_hoc_ky','hb_anh_xa_ky_nguon','kkht_dot_xet','kkht_pham_vi_dot','kkht_nhom_pham_vi','kkht_phien_ban_quy_tac','hb_nhat_ky','hb_to_hop_dao_tao','hoc_ky','nganh_quoc_gia','chuong_trinh_dao_tao','sinh_vien','du_lieu_hoc_vu_dong_bo','diem_ky_hoc','hoc_phan','hb_lan_dong_bo','kkht_ho_so_ky','kkht_snapshot_sinh_vien','kkht_snapshot_hoc_phan','kkht_hoc_phi_sinh_vien_ky','hoc_phi_sinh_vien_ky')){
  $rows=@(Invoke-HsiHistory ("SELECT COUNT_BIG(*) AS count,CHECKSUM_AGG(BINARY_CHECKSUM(*)) AS checksum FROM dbo.[$table]"))
  $result[$table]=$rows[0]
 }
 $result|ConvertTo-Json -Depth 4 -Compress
}
function Test-HsiHistory($History,[bool]$New){
 if(($History.Count -ne 62 -and -not($New -and $History.Count -eq 64)) -or @($History|Where-Object{-not $_.success}).Count){return $false}
 # Earlier approved reconciliations can leave installed_rank different from version.
 # Preserve the execution order; verify the complete prefix as a set instead of renumbering ranks.
 $prefix=@($History|Select-Object -First 59)
 if((($prefix|ForEach-Object{[int]$_.version}|Sort-Object -Unique) -join ',') -cne ((1..59) -join ',')){return $false}
 foreach($map in $taskMappings){
  $version=if($New){$map.New}else{$map.Old}
  $foundRows=@($History|Where-Object{$_.version -ceq $version -and $_.script -ceq ('V'+$version+'__'+$map.Suffix+'.sql') -and $_.checksum -eq $map.Checksum -and $_.installed_rank -eq [int]$map.Old})
  if($foundRows.Count -ne 1){return $false}
 }
 if($History.Count -eq 64){
  $main=@(@{Version='60';Script='V60__authz_m1_schema.sql';Checksum=1878789899;Rank=63},@{Version='61';Script='V61__authz_m2_standby_catalogue.sql';Checksum=-864669631;Rank=64})
  foreach($item in $main){if(@($History|Where-Object{$_.version -ceq $item.Version -and $_.script -ceq $item.Script -and $_.checksum -eq $item.Checksum -and $_.installed_rank -eq $item.Rank}).Count -ne 1){return $false}}
 }
 return $true
}
try{
 $taskConnection.Open()
 $guard=@(Invoke-HsiHistory "SELECT CASE WHEN DB_NAME()=@db AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND SUSER_SNAME(owner_sid)=ORIGINAL_LOGIN() AND compatibility_level=160 AND collation_name=N'Vietnamese_100_CI_AS_SC' AND (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=@property)=@marker THEN 1 ELSE 0 END AS ok,ORIGINAL_LOGIN() AS actor FROM sys.databases WHERE database_id=DB_ID()" @{db=$taskDatabase;property=$taskProperty;marker=$taskMarker})
 if($guard.Count -ne 1 -or $guard[0].ok -ne 1){throw 'Wrong DB/instance/owner/marker/options'}
 $history=@(Read-HsiHistory)
 $priorAudit=@(Invoke-HsiHistory 'SELECT CONVERT(nvarchar(max),value) AS value FROM sys.extended_properties WHERE class=0 AND name=@name' @{name=$taskAuditName})
 if(Test-HsiHistory $history $true){
  if($priorAudit.Count -ne 1 -or ($priorAudit[0].value|ConvertFrom-Json).Task -cne 'HSI-00-04-version-reconciliation'){throw 'New history lacks this task audit; inspect rather than repair'}
  [pscustomobject]@{Database=$taskDatabase;State='ALREADY_RECONCILED';HistoryRows=$history.Count;Latest='64';Writes=0}|ConvertTo-Json -Compress;return
 }
 if(-not(Test-HsiHistory $history $false) -or $priorAudit.Count){throw 'History does not match the exact three applied HSI migrations; no writes'}
 if(-not $Apply){[pscustomobject]@{Database=$taskDatabase;State='PLAN_ONLY';Mapping='HSI60->62;61->63;62->64';Rows=3;Checksums='verified';SqlExecution='none'}|ConvertTo-Json -Compress;return}
 $backupDirectory=@(Invoke-HsiHistory "SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath')) AS path")[0].path
 if(-not[IO.Path]::IsPathFullyQualified($backupDirectory)){throw 'Nonabsolute backup path'}
 $backupPath=Join-Path $backupDirectory ($taskDatabase+'_before_hsi_renumber_'+[guid]::NewGuid().ToString('N')+'.bak')
 Invoke-HsiHistory ('BACKUP DATABASE ['+$taskDatabase+'] TO DISK=@path WITH COPY_ONLY,CHECKSUM') @{path=$backupPath} -Execute
 Invoke-HsiHistory 'RESTORE VERIFYONLY FROM DISK=@path WITH CHECKSUM' @{path=$backupPath} -Execute
 $script:taskTx=$taskConnection.BeginTransaction([Data.IsolationLevel]::Serializable)
 $before=@(Read-HsiHistory -Lock)
 if(($before|ConvertTo-Json -Depth 5 -Compress) -cne ($history|ConvertTo-Json -Depth 5 -Compress)){throw 'History changed after preflight/backup'}
 $dataBefore=Read-HsiData
 Invoke-HsiHistory @'
UPDATE dbo.flyway_schema_history SET
 version=CASE installed_rank WHEN 60 THEN '62' WHEN 61 THEN '63' WHEN 62 THEN '64' END,
 script=CASE installed_rank WHEN 60 THEN N'V62__foundation_academic_graduation_eligibility.sql'
   WHEN 61 THEN N'V63__foundation_paid_tuition.sql' WHEN 62 THEN N'V64__hocbong_foundation_semester_expand.sql' END
WHERE installed_rank IN(60,61,62);
IF @@ROWCOUNT<>3 THROW 51962,N'Unexpected HSI history row count.',1;
'@ @{} -Execute
 $after=@(Read-HsiHistory -Lock)
 if(-not(Test-HsiHistory $after $true)){throw 'Unexpected new history'}
 for($i=0;$i -lt $before.Count;$i++){
  foreach($property in $before[$i].PSObject.Properties.Name){
   if($property -in @('version','script') -and $i -ge 59){continue}
   if($before[$i].$property -cne $after[$i].$property){throw 'Immutable execution metadata changed'}
  }
 }
 if((Read-HsiData) -cne $dataBefore){throw 'Business/source/history data changed'}
 $audit=[ordered]@{Task='HSI-00-04-version-reconciliation';Database=$taskDatabase;Marker=$taskMarker;Actor=$guard[0].actor;Utc=[DateTimeOffset]::UtcNow.ToString('O');Backup=$backupPath;Before=@($before|Select-Object -Last 3);After=@($after|Select-Object -Last 3);SourceSha256=@($taskMappings.Sha256);PreservedTables=21;ExecutedMigrationSql=$false}
 $auditJson=$audit|ConvertTo-Json -Depth 6 -Compress
 if([Text.Encoding]::Unicode.GetByteCount($auditJson) -gt 7500){throw 'Audit exceeds extended property capacity'}
 Invoke-HsiHistory 'EXEC sys.sp_addextendedproperty @name=@name,@value=@value' @{name=$taskAuditName;value=$auditJson} -Execute
 $script:taskTx.Commit();$script:taskTx.Dispose();$script:taskTx=$null
 $audit|ConvertTo-Json -Depth 6|Set-Content -LiteralPath (Join-Path $taskRoot ('target/hsi-renumber-'+$taskDatabase+'.json'))
 [pscustomobject]@{Database=$taskDatabase;State='RECONCILED';HistoryRows=62;Latest='64';PreservedTables=21;ChecksumsAndExecutionMetadata='unchanged';Backup='COPY_ONLY/CHECKSUM/VERIFYONLY';AuditProperty=$taskAuditName;ExecutedMigrationSql=$false}|ConvertTo-Json -Compress
}catch{if($null -ne $script:taskTx){try{$script:taskTx.Rollback()}catch{}};throw}
finally{if($null -ne $script:taskTx){$script:taskTx.Dispose()};$taskConnection.Dispose()}
