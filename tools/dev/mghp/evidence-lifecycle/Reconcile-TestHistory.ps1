$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../../..'))
$evidence=Join-Path $root 'docs/mghp/el-sync-checkpoint-20261130'
$mapping=Get-Content -LiteralPath (Join-Path $evidence 'migration-mapping.json') -Raw|ConvertFrom-Json
if($mapping.Count -ne 6){throw 'Expected exactly six EL migrations'}
$db=[Data.SqlClient.SqlConnection]::new('Server=tcp:localhost,56826;Database=ctsv_evidence_lifecycle_test_20261130;Integrated Security=True;Encrypt=True;TrustServerCertificate=True;Connect Timeout=8')
$db.Open()
function Scalar([string]$sql){$cmd=$db.CreateCommand();$cmd.CommandTimeout=240;$cmd.CommandText=$sql;try{$cmd.ExecuteScalar()}finally{$cmd.Dispose()}}
function Execute([string]$sql){$cmd=$db.CreateCommand();$cmd.CommandTimeout=240;$cmd.CommandText=$sql;try{[void]$cmd.ExecuteNonQuery()}finally{$cmd.Dispose()}}
try{
 if((Scalar "SELECT IIF(DB_NAME()=N'ctsv_evidence_lifecycle_test_20261130' AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND owner_sid=SUSER_SID() AND EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'el_test_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-el-20261130'),1,0) FROM sys.databases WHERE database_id=DB_ID()") -ne 1){throw 'Test target/owner/marker mismatch'}
 if((Scalar "SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)>46 OR success=0") -ne 0){throw 'Unexpected Flyway state'}
 foreach($m in $mapping){
  $path=Join-Path $root ('src/main/resources/db/migration/'+$m.newScript)
  if((Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant() -ne $m.sha256){throw 'SQL changed after mapping'}
  if((Scalar "SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE version=N'$($m.oldVersion)' AND script=N'$($m.oldScript)' AND checksum=$($m.checksum) AND success=1") -ne 1){throw 'EL history/checksum mismatch'}
 }
 $before=[string](Scalar "SELECT * FROM dbo.flyway_schema_history ORDER BY installed_rank FOR JSON PATH")
 $before|Set-Content -LiteralPath (Join-Path $evidence 'test-history-before.json') -Encoding utf8
 $dataHash=[string](Scalar "SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT id,ngu_canh_id,trang_thai FROM dbo.mghp_nghia_vu_minh_chung ORDER BY id FOR JSON PATH)),2)")
 $folder=[string](Scalar "SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'))")
 $file=Join-Path $folder ('ctsv_el_test_before_history_'+(Get-Date -Format yyyyMMdd_HHmmss)+'.bak');$safe=$file.Replace("'","''")
 Execute "BACKUP DATABASE [ctsv_evidence_lifecycle_test_20261130] TO DISK=N'$safe' WITH COPY_ONLY,CHECKSUM,INIT; RESTORE VERIFYONLY FROM DISK=N'$safe' WITH CHECKSUM;"
 $sql="SET XACT_ABORT ON;BEGIN TRAN;"
 foreach($m in $mapping){$description=($m.newScript -replace '^V\d+__','' -replace '\.sql$','').Replace('_',' ');$sql+="UPDATE dbo.flyway_schema_history SET version=N'$($m.newVersion)',script=N'$($m.newScript)',description=N'$description' WHERE version=N'$($m.oldVersion)' AND script=N'$($m.oldScript)' AND checksum=$($m.checksum) AND success=1; IF @@ROWCOUNT<>1 THROW 51998,N'History CAS mismatch',1;"}
 $sql+="COMMIT;";Execute $sql
 if($dataHash -ne [string](Scalar "SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT id,ngu_canh_id,trang_thai FROM dbo.mghp_nghia_vu_minh_chung ORDER BY id FOR JSON PATH)),2)")){throw 'Duty data changed'}
 ([string](Scalar "SELECT * FROM dbo.flyway_schema_history ORDER BY installed_rank FOR JSON PATH"))|Set-Content -LiteralPath (Join-Path $evidence 'test-history-after.json') -Encoding utf8
 [ordered]@{database='ctsv_evidence_lifecycle_test_20261130';backup=$file;backupVerified=$true;renamed=6;sqlRerun=$false;dutyHash=$dataHash}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $evidence 'test-reconciliation.json') -Encoding utf8
 Write-Output 'Reconciled only EL history V41–V46 → V47–V52. Checksums/ranks/timestamps/data preserved; no SQL rerun.'
}finally{$db.Dispose()}
