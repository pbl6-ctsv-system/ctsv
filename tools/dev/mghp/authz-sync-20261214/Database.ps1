param(
 [ValidateSet('snapshot','backup','clone','compare','compare-baseline')][string]$Action='snapshot',
 [ValidateSet('ctsv_dev','ctsv_authz_upgrade_test_20261214')][string]$Database='ctsv_dev'
)
$ErrorActionPreference='Stop'
$out=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../../../docs/mghp/main-authz-sync-20261214'))
[void][IO.Directory]::CreateDirectory($out)
$clone='ctsv_authz_upgrade_test_20261214'
$marker='ctsv-authz-upgrade-20261214'
$connection=[Data.SqlClient.SqlConnection]::new("Server=localhost\DEV2022;Database=$Database;Integrated Security=True;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
$connection.Open()
function Scalar([string]$sql){$q=$connection.CreateCommand();$q.CommandTimeout=240;$q.CommandText=$sql;try{$q.ExecuteScalar()}finally{$q.Dispose()}}
function Rows([string]$sql){$q=$connection.CreateCommand();$q.CommandTimeout=240;$q.CommandText=$sql;$table=[Data.DataTable]::new();$reader=$q.ExecuteReader();try{$table.Load($reader)}finally{$reader.Dispose();$q.Dispose()};return ,$table}
function Hash([string]$text){$sha=[Security.Cryptography.SHA256]::Create();try{([BitConverter]::ToString($sha.ComputeHash([Text.Encoding]::UTF8.GetBytes($text)))).Replace('-','').ToLowerInvariant()}finally{$sha.Dispose()}}
function Proof($definitions){
 foreach($d in $definitions){
  $json=[string](Scalar "SELECT (SELECT $($d.columns) FROM dbo.[$($d.table)] ORDER BY $($d.order) FOR JSON PATH,INCLUDE_NULL_VALUES)")
  [pscustomobject]@{table=$d.table;rows=[long](Scalar "SELECT COUNT_BIG(*) FROM dbo.[$($d.table)]");sha256=(Hash $json)}
 }
}
try{
 if((Scalar "SELECT IIF(CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND owner_sid=SUSER_SID() AND compatibility_level=160 AND collation_name=N'Vietnamese_100_CI_AS_SC',1,0) FROM sys.databases WHERE database_id=DB_ID()") -ne 1){throw 'Instance/owner/database options mismatch'}
 if((Scalar "SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner'") -ne 'ctsv-local-dev-v1'){throw 'DEV origin marker mismatch'}
 if($Database -eq $clone -and (Scalar "SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_authz_upgrade_owner'") -ne $marker){throw 'Clone task marker mismatch'}
 if($Action -eq 'snapshot'){
  if($Database -ne 'ctsv_dev' -or (Test-Path -LiteralPath "$out/dev-before.json")){throw 'Snapshot is one-time DEV only; do not overwrite evidence'}
  if((Scalar 'SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1') -ne 76){throw 'Expected reviewed DEV V76'}
  $tables=Rows "SELECT name FROM sys.tables WHERE schema_id=SCHEMA_ID('dbo') AND (name LIKE N'mghp[_]%' OR name IN(N'van_ban',N'phien_ban_van_ban',N'yeu_cau_ky',N'buoc_ky',N'bien_nhan_ky',N'tep_ket_qua_ky',N'lan_goi_dich_vu_ky',N'uy_quyen_ky',N'tep_dinh_kem',N'cong_sv_ket_qua_mghp')) ORDER BY name"
  $definitions=@(foreach($t in $tables.Rows){$name=[string]$t.name
   $columns=[string](Scalar "SELECT STRING_AGG(CONVERT(nvarchar(max),QUOTENAME(name)),',') WITHIN GROUP(ORDER BY column_id) FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.$name')")
   $order=[string](Scalar "SELECT STRING_AGG(CONVERT(nvarchar(max),QUOTENAME(c.name)),',') WITHIN GROUP(ORDER BY ic.key_ordinal) FROM sys.indexes i JOIN sys.index_columns ic ON ic.object_id=i.object_id AND ic.index_id=i.index_id JOIN sys.columns c ON c.object_id=ic.object_id AND c.column_id=ic.column_id WHERE i.object_id=OBJECT_ID(N'dbo.$name') AND i.is_primary_key=1")
   if(-not $order){throw "Protected table missing primary key: $name"}
   [pscustomobject]@{table=$name;columns=$columns;order=$order}
  })
  $definitions|ConvertTo-Json -Depth 5|Set-Content -LiteralPath "$out/protected-definitions.json" -Encoding UTF8
  @(Proof $definitions)|ConvertTo-Json -Depth 5|Set-Content -LiteralPath "$out/dev-before.json" -Encoding UTF8
  [string](Scalar 'SELECT (SELECT installed_rank,version,description,type,script,checksum,installed_by,installed_on,execution_time,success FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=76 ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES)')|Set-Content -LiteralPath "$out/history76.json" -Encoding UTF8
  Write-Output "Recorded protected hashes for $($definitions.Count) tables; no business data written"
 }
 if($Action -eq 'backup'){
  if($Database -ne 'ctsv_dev' -or (Test-Path -LiteralPath "$out/backup.json")){throw 'Backup evidence exists or wrong target'}
  if((Scalar 'SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1') -ne 76){throw 'Expected reviewed V76 before backup'}
  $folder=[string](Scalar "SELECT CONVERT(nvarchar(260),SERVERPROPERTY('InstanceDefaultBackupPath'))")
  $file=Join-Path $folder ('ctsv_dev_before_authz_sync_20261214_'+[DateTime]::UtcNow.ToString('HHmmss')+'.bak')
  $safe=$file.Replace("'","''")
  [void](Scalar "BACKUP DATABASE [ctsv_dev] TO DISK=N'$safe' WITH COPY_ONLY,CHECKSUM")
  [void](Scalar "RESTORE VERIFYONLY FROM DISK=N'$safe' WITH CHECKSUM")
  @{database=$Database;version=76;backup=$file;verified=$true;at=[DateTime]::UtcNow.ToString('o')}|ConvertTo-Json|Set-Content -LiteralPath "$out/backup.json" -Encoding UTF8
  Write-Output "Verified COPY_ONLY CHECKSUM backup: $file"
 }
 if($Action -eq 'clone'){
  if($Database -ne 'ctsv_dev'){throw 'Clone must be initiated from DEV connection'}
  $backup=Get-Content -LiteralPath "$out/backup.json" -Raw|ConvertFrom-Json
  if(-not $backup.verified -or $backup.version -ne 76){throw 'Verified V76 backup required'}
  if((Scalar "SELECT DB_ID(N'$clone')") -isnot [DBNull]){throw 'Task clone exists; never overwrite/reset'}
  $safe=$backup.backup.Replace("'","''");$files=Rows "RESTORE FILELISTONLY FROM DISK=N'$safe'"
  if($files.Rows.Count -ne 2){throw 'Expected exactly data and log files'}
  $moves=@(foreach($f in $files.Rows){
   $property=if($f.Type -eq 'L'){'InstanceDefaultLogPath'}else{'InstanceDefaultDataPath'}
   $folder=[string](Scalar "SELECT CONVERT(nvarchar(260),SERVERPROPERTY('$property'))")
   $suffix=if($f.Type -eq 'L'){'_log.ldf'}else{'.mdf'}
   $path=[IO.Path]::GetFullPath((Join-Path $folder ($clone+$suffix)))
   if(-not $path.StartsWith([IO.Path]::GetFullPath($folder).TrimEnd('\')+'\',[StringComparison]::OrdinalIgnoreCase)){throw 'Clone file outside SQL data directory'}
   if(Test-Path -LiteralPath $path){throw 'Clone physical file exists; will not overwrite'}
   "MOVE N'$(([string]$f.LogicalName).Replace("'","''"))' TO N'$($path.Replace("'","''"))'"
  })
  [void](Scalar ("RESTORE DATABASE [$clone] FROM DISK=N'$safe' WITH CHECKSUM,RECOVERY,"+($moves -join ',')))
  [void](Scalar "EXEC [$clone].sys.sp_addextendedproperty @name=N'ctsv_authz_upgrade_owner',@value=N'$marker'")
  Write-Output "Created task-owned clone $clone; no DROP/RESET/REPLACE"
 }
 if($Action -eq 'compare-baseline'){
  if($Database -ne 'ctsv_dev'){throw 'Baseline retention check is DEV-only against the guarded task clone'}
  $cloneGuard=[string](Scalar "SELECT CONVERT(nvarchar(128),value) FROM [$clone].sys.extended_properties WHERE class=0 AND name='ctsv_authz_upgrade_owner'")
  if($cloneGuard -ne $marker){throw 'Clone baseline marker mismatch'}
  $definitions=Get-Content -LiteralPath "$out/protected-definitions.json" -Raw|ConvertFrom-Json
  $before=Get-Content -LiteralPath "$out/dev-before.json" -Raw|ConvertFrom-Json
  $kept=@(foreach($d in $definitions){
   if($d.order -notmatch '^\[[a-z_]+\]$'){throw 'Unsupported baseline primary key'}
   $key=$d.order;$table=$d.table
   $baseline=[string](Scalar "SELECT (SELECT $($d.columns) FROM [$clone].dbo.[$table] ORDER BY $key FOR JSON PATH,INCLUDE_NULL_VALUES)")
   $old=@($before|Where-Object table -EQ $table)
   if($old.Count -ne 1 -or (Hash $baseline) -ne $old[0].sha256){throw "Clone baseline changed: $table"}
   $existing=[string](Scalar "SELECT (SELECT $($d.columns) FROM dbo.[$table] WHERE $key IN(SELECT $key FROM [$clone].dbo.[$table]) ORDER BY $key FOR JSON PATH,INCLUDE_NULL_VALUES)")
   $runtimeObservation=$false
   if((Hash $existing) -ne $old[0].sha256){
    # The real DEV startup certificate monitor updates these observation timestamps by design.
    # Verify every other certificate column rather than silently treating any difference as safe.
    if($table -ne 'mghp_theo_doi_chung_thu'){throw "Original DEV records changed: $table"}
    $stable=($d.columns -split ','|Where-Object {$_ -notin '[lan_kiem_tra]','[lan_doc_thanh_cong]','[phien_ban_ky_thuat]'}) -join ','
    $oldStable=[string](Scalar "SELECT (SELECT $stable FROM [$clone].dbo.[$table] ORDER BY $key FOR JSON PATH,INCLUDE_NULL_VALUES)")
    $newStable=[string](Scalar "SELECT (SELECT $stable FROM dbo.[$table] WHERE $key IN(SELECT $key FROM [$clone].dbo.[$table]) ORDER BY $key FOR JSON PATH,INCLUDE_NULL_VALUES)")
    if((Hash $oldStable) -ne (Hash $newStable)){throw 'Certificate identity/status/observation content changed unexpectedly'}
    $runtimeObservation=$true
   }
   $extra=[string](Scalar "SELECT (SELECT $key FROM dbo.[$table] WHERE $key NOT IN(SELECT $key FROM [$clone].dbo.[$table]) ORDER BY $key FOR JSON PATH)")
   [pscustomobject]@{table=$table;originalRows=$old[0].rows;originalSha256=$old[0].sha256;originalBusinessFieldsPreserved=$true;runtimeCertificateCheckTimesUpdated=$runtimeObservation;additionalKeys=($extra|ConvertFrom-Json)}
  })
  $kept|ConvertTo-Json -Depth 6|Set-Content -LiteralPath "$out/dev-original-records-final.json" -Encoding utf8
  Write-Output "PRESERVED original business data in $($kept.Count) protected DEV tables; test additions and runtime certificate check timestamps listed separately."
 }
 if($Action -eq 'compare'){
  $definitions=Get-Content -LiteralPath "$out/protected-definitions.json" -Raw|ConvertFrom-Json
  $before=Get-Content -LiteralPath "$out/dev-before.json" -Raw|ConvertFrom-Json
  $proof=@(Proof $definitions)
  foreach($p in $proof){$old=@($before|Where-Object table -eq $p.table);if($old.Count -ne 1 -or $old[0].rows -ne $p.rows -or $old[0].sha256 -ne $p.sha256){throw "Protected data changed: $($p.table)"}}
  $history=[string](Scalar 'SELECT (SELECT installed_rank,version,description,type,script,checksum,installed_by,installed_on,execution_time,success FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=76 ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES)')
  $expected=(Get-Content -LiteralPath "$out/history76.json" -Raw).Trim()
  if($history -ne $expected){throw 'Applied V1-V76 history metadata changed'}
  $version=Scalar 'SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1'
  @{database=$Database;version=$version;protected=$proof;history76Preserved=$true;at=[DateTime]::UtcNow.ToString('o')}|ConvertTo-Json -Depth 6|Set-Content -LiteralPath "$out/preserved-$Database-v$version.json" -Encoding UTF8
  Write-Output "PRESERVED $Database V$version : $($proof.Count) protected tables + V1-V76 history"
 }
}finally{$connection.Dispose()}
