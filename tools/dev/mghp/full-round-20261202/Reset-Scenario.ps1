param([ValidateSet('backup','purge')][string]$Action='backup')
$ErrorActionPreference='Stop'
$out=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../../../docs/mghp/full-round-20261202'))
$proof=Join-Path $out 'backup.json'
if($Action -eq 'purge' -and ((Test-Path -LiteralPath (Join-Path $out 'after-purge.json')) -or (Test-Path -LiteralPath (Join-Path $out 'deleted-rows.json')))){
 throw 'This one-time cleanup already completed. Refusing before SQL connection; never reuse its old backup proof.'
}
$db=[Data.SqlClient.SqlConnection]::new('Server=tcp:localhost,56826;Database=ctsv_dev;Integrated Security=True;Encrypt=True;TrustServerCertificate=True;Connect Timeout=8')
$db.Open()
function Scalar([string]$sql){$q=$db.CreateCommand();$q.CommandText=$sql;$q.CommandTimeout=240;try{$q.ExecuteScalar()}finally{$q.Dispose()}}
try{
 if((Scalar "SELECT IIF(DB_NAME()=N'ctsv_dev' AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND owner_sid=SUSER_SID() AND EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1'),1,0) FROM sys.databases WHERE database_id=DB_ID()") -ne 1){throw 'Wrong target/owner/marker'}
 if($Action -eq 'backup'){
  if(Test-Path -LiteralPath $proof){throw 'Backup proof already exists; inspect it, do not overwrite'}
  $folder=[string](Scalar "SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'))")
  if(-not [IO.Path]::IsPathRooted($folder)){throw 'Invalid backup folder'}
  $path=Join-Path $folder ('ctsv_dev_before_full_round_'+(Get-Date -Format yyyyMMdd_HHmmss)+'.bak')
  $safe=$path.Replace("'","''")
  [void](Scalar "BACKUP DATABASE ctsv_dev TO DISK=N'$safe' WITH COPY_ONLY,CHECKSUM,INIT")
  [void](Scalar "RESTORE VERIFYONLY FROM DISK=N'$safe' WITH CHECKSUM")
  @{database='ctsv_dev';instance='DEV2022';backup=$path;verified=$true;at=(Get-Date -Format o);version=[int](Scalar 'SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1')} | ConvertTo-Json | Set-Content -LiteralPath $proof -Encoding utf8
  Get-Content -LiteralPath $proof
 }else{
  if(-not(Test-Path -LiteralPath $proof)){throw 'Verified backup required'}
  $before=Get-Content -LiteralPath $proof -Raw|ConvertFrom-Json
  if(-not $before.verified -or $before.database -ne 'ctsv_dev' -or $before.version -ne 55){throw 'Backup proof mismatch'}
  $q=$db.CreateCommand();$q.CommandTimeout=240;$q.CommandText=[IO.File]::ReadAllText((Join-Path $PSScriptRoot 'purge-owned-data.sql'))
  $reader=$q.ExecuteReader();$deleted=[Data.DataTable]::new();$deleted.Load($reader)
  @($deleted.Rows | ForEach-Object {@{name=[string]$_.name;rowsDeleted=[long]$_.rowsDeleted}}) | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $out 'deleted-rows.json') -Encoding utf8
  $deleted | Format-Table
  if(-not $reader.IsClosed){do{while($reader.Read()){Write-Output ('Retained tables verified: '+$reader.GetValue(0))}}while($reader.NextResult())}
  $reader.Dispose()
  $q.Dispose()
  $facts=[string](Scalar "SELECT(SELECT (SELECT COUNT(*) FROM dbo.mghp_dot_xet) rounds,(SELECT COUNT(*) FROM dbo.mghp_ho_so) applications,(SELECT COUNT(*) FROM dbo.mghp_cong_bo) publications,(SELECT COUNT(*) FROM dbo.van_ban WHERE ma_phan_he=N'MGHP') documents,(SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1) version FOR JSON PATH,WITHOUT_ARRAY_WRAPPER)")
  [IO.File]::WriteAllText((Join-Path $out 'after-purge.json'),$facts)
  Write-Output $facts
 }
}finally{$db.Dispose()}
