param([ValidateSet('state','backup','backup-dev','clone','compare')][string]$Action='state')
$ErrorActionPreference='Stop'
$backpayOut=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../../../docs/mghp/backpay-20261202'))
[void][IO.Directory]::CreateDirectory($backpayOut)
$db=[Data.SqlClient.SqlConnection]::new('Server=tcp:localhost,56826;Database=ctsv_dev;Integrated Security=True;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5');$db.Open()
function Scalar([string]$sql){$q=$db.CreateCommand();$q.CommandTimeout=240;$q.CommandText=$sql;try{$q.ExecuteScalar()}finally{$q.Dispose()}}
function Rows([string]$sql){$q=$db.CreateCommand();$q.CommandTimeout=240;$q.CommandText=$sql;$t=[Data.DataTable]::new();$reader=$q.ExecuteReader();try{$t.Load($reader)}finally{$reader.Dispose();$q.Dispose()};return ,$t}
try {
 if((Scalar "SELECT IIF(DB_NAME()=N'ctsv_dev' AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND owner_sid=SUSER_SID() AND compatibility_level=160 AND collation_name=N'Vietnamese_100_CI_AS_SC',1,0) FROM sys.databases WHERE database_id=DB_ID()") -ne 1){throw 'DEV target/instance/owner/options mismatch'}
 if((Scalar "SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner'") -ne 'ctsv-local-dev-v1'){throw 'DEV marker mismatch'}
 if($Action -in @('state','compare')) {
  $proof=@(foreach($name in @('mghp_ho_so','mghp_phien_ban_ho_so','mghp_ket_qua_hoc_ky','mghp_cong_bo','bien_nhan_ky','tep_ket_qua_ky')){
   $body=[string](Scalar "SELECT (SELECT * FROM dbo.[$name] ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES)")
   [pscustomobject]@{table=$name;rows=[long](Scalar "SELECT COUNT_BIG(*) FROM dbo.[$name]");hash=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($body)))}
  })
  if($Action -eq 'state') {
   if(Test-Path "$backpayOut/dev-before.json"){throw 'Before state already recorded; no overwrite'}
   $proof|ConvertTo-Json|Set-Content "$backpayOut/dev-before.json" -Encoding utf8
  } else {
   $before=Get-Content "$backpayOut/dev-before.json" -Raw|ConvertFrom-Json
   foreach($p in $proof){$old=$before|Where-Object table -eq $p.table;if(-not $old -or $old.rows -ne $p.rows -or $old.hash -ne $p.hash){throw "Protected data changed: $($p.table)"}}
   $proof|ConvertTo-Json|Set-Content "$backpayOut/dev-preserved.json" -Encoding utf8
  }
  $proof|Format-Table -AutoSize
 }
 if($Action -in @('backup','backup-dev')) {
  $evidenceFile=if($Action -eq 'backup-dev'){'backup-dev.json'}else{'backup.json'}
  if(Test-Path (Join-Path $backpayOut $evidenceFile)){throw 'Backup evidence already exists; use existing verified backup'}
  $version=Scalar 'SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1'
  if($version -ne 64){throw 'Expected reviewed V64; re-review main/history before proceeding'}
  $folder=[string](Scalar "SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'))")
  $file=Join-Path $folder ('ctsv_dev_before_backpay_'+(Get-Date -Format yyyyMMdd_HHmmss)+'.bak');$safe=$file.Replace("'","''")
  [void](Scalar "BACKUP DATABASE ctsv_dev TO DISK=N'$safe' WITH COPY_ONLY,CHECKSUM")
  [void](Scalar "RESTORE VERIFYONLY FROM DISK=N'$safe' WITH CHECKSUM")
  @{database='ctsv_dev';version=$version;verified=$true;backup=$file;at=(Get-Date -Format o)}|ConvertTo-Json|Set-Content (Join-Path $backpayOut $evidenceFile) -Encoding utf8
  Get-Content (Join-Path $backpayOut $evidenceFile)
 }
 if($Action -eq 'clone') {
  $b=Get-Content "$backpayOut/backup.json" -Raw|ConvertFrom-Json
  if(-not $b.verified -or $b.version -ne 64){throw 'Reviewed verified V64 backup required'}
  if((Scalar "SELECT DB_ID(N'ctsv_backpay_test_20261202')") -isnot [DBNull]){throw 'Test target exists; do not overwrite/reset'}
  $safe=$b.backup.Replace("'","''");$files=Rows "RESTORE FILELISTONLY FROM DISK=N'$safe'"
  if($files.Rows.Count -ne 2){throw 'Expected two logical database files'}
  $moves=@(foreach($f in $files.Rows){
   $prop=if($f.Type -eq 'L'){'InstanceDefaultLogPath'}else{'InstanceDefaultDataPath'}
   $folder=[string](Scalar "SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('$prop'))")
   $suffix=if($f.Type -eq 'L'){'_log.ldf'}else{'.mdf'}
   $file=[IO.Path]::GetFullPath((Join-Path $folder ('ctsv_backpay_test_20261202'+$suffix)))
   if(-not $file.StartsWith([IO.Path]::GetFullPath($folder),[StringComparison]::OrdinalIgnoreCase)){throw 'Outside SQL data folder'}
   "MOVE N'$(([string]$f.LogicalName).Replace("'","''"))' TO N'$($file.Replace("'","''"))'"
  })
  [void](Scalar ("RESTORE DATABASE [ctsv_backpay_test_20261202] FROM DISK=N'$safe' WITH CHECKSUM,RECOVERY,"+($moves -join ',')))
  [void](Scalar "EXEC ctsv_backpay_test_20261202.sys.sp_addextendedproperty @name=N'backpay_test_owner',@value=N'ctsv-backpay-20261202'")
  Write-Output 'Created authorized backpay test clone; no DROP/RESET/REPLACE'
 }
}finally{$db.Dispose()}
