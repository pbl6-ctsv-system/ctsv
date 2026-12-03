param([ValidateSet('before','backup','clone','compare')][string]$Action,[ValidateSet('ctsv_dev','ctsv_upgrade_v64_test_20261202')][string]$Database='ctsv_dev')
$ErrorActionPreference='Stop'
$out=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../../../docs/mghp/upgrade-v64-20261202'));[void][IO.Directory]::CreateDirectory($out)
$db=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,56826;Database=$Database;Integrated Security=True;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5");$db.Open()
function Scalar([string]$sql){$q=$db.CreateCommand();$q.CommandTimeout=240;$q.CommandText=$sql;try{$q.ExecuteScalar()}finally{$q.Dispose()}}
function Rows([string]$sql){$q=$db.CreateCommand();$q.CommandTimeout=240;$q.CommandText=$sql;$t=[Data.DataTable]::new();$rd=$q.ExecuteReader();try{$t.Load($rd)}finally{$rd.Dispose();$q.Dispose()};return ,$t}
try{
 if((Scalar "SELECT IIF(CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND owner_sid=SUSER_SID() AND compatibility_level=160 AND collation_name=N'Vietnamese_100_CI_AS_SC',1,0) FROM sys.databases WHERE database_id=DB_ID()") -ne 1){throw 'Instance/owner/options mismatch'}
 if((Scalar "SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner'") -ne 'ctsv-local-dev-v1'){throw 'DEV origin marker mismatch'}
 if($Database -ne 'ctsv_dev' -and (Scalar "SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'upgrade_v64_owner'") -ne 'ctsv-upgrade-v64-20261202'){throw 'Test owner marker mismatch'}
 if($Action -eq 'before'){
  if($Database -ne 'ctsv_dev' -or (Test-Path "$out/before.json")){throw 'Before proof is one-time DEV only'}
  if((Scalar 'SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1') -ne 55){throw 'Expected DEV55'}
  $tables=Rows "SELECT t.name FROM sys.tables t WHERE t.schema_id=SCHEMA_ID('dbo') AND (t.name LIKE N'mghp[_]%' OR t.name IN(N'van_ban',N'phien_ban_van_ban',N'yeu_cau_ky',N'buoc_ky',N'bien_nhan_ky',N'tep_ket_qua_ky',N'lan_goi_dich_vu_ky',N'uy_quyen_ky',N'tep_dinh_kem',N'TaiKhoan',N'VaiTro',N'ChucNang',N'TaiKhoan_VaiTro',N'VaiTro_ChucNang',N'nguoi_dung',N'vai_tro',N'phan_quyen_nguoi_dung',N'dinh_danh_dang_nhap',N'sinh_vien',N'qua_trinh_theo_hoc',N'cong_sv_ket_qua_mghp')) ORDER BY t.name"
  $defs=@(foreach($row in $tables.Rows){$name=[string]$row.name;$columns=[string](Scalar "SELECT STRING_AGG(CONVERT(nvarchar(max),QUOTENAME(name)),',') WITHIN GROUP(ORDER BY column_id) FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.$name')");$order=[string](Scalar "SELECT STRING_AGG(CONVERT(nvarchar(max),QUOTENAME(c.name)),',') WITHIN GROUP(ORDER BY ic.key_ordinal) FROM sys.indexes i JOIN sys.index_columns ic ON ic.object_id=i.object_id AND ic.index_id=i.index_id JOIN sys.columns c ON c.object_id=ic.object_id AND c.column_id=ic.column_id WHERE i.object_id=OBJECT_ID(N'dbo.$name') AND i.is_primary_key=1");if(-not $order){throw "Missing PK $name"};$where=if($name -ceq 'vai_tro'){' WHERE id<='+[string](Scalar 'SELECT MAX(id) FROM dbo.vai_tro')}else{''};@{table=$name;columns=$columns;order=$order;where=$where}})
  $defs|ConvertTo-Json -Depth 4|Set-Content "$out/definitions.json" -Encoding utf8
 }
 if($Action -in @('before','compare')){
  $defs=Get-Content "$out/definitions.json" -Raw|ConvertFrom-Json
  $proof=@(foreach($d in $defs){$json=[string](Scalar "SELECT (SELECT $($d.columns) FROM dbo.[$($d.table)] $($d.where) ORDER BY $($d.order) FOR JSON PATH,INCLUDE_NULL_VALUES)");$bytes=[Text.Encoding]::UTF8.GetBytes($json);@{table=$d.table;rows=[long](Scalar "SELECT COUNT_BIG(*) FROM dbo.[$($d.table)] $($d.where)");sha256=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes))}})
  if($Action -eq 'before'){$proof|ConvertTo-Json|Set-Content "$out/before.json" -Encoding utf8;[string](Scalar 'SELECT (SELECT installed_rank,version,script,checksum,success,installed_on FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=55 ORDER BY installed_rank FOR JSON PATH)')|Set-Content "$out/history55.json" -Encoding utf8;Write-Output ('Snapshot protected tables: '+$proof.Count)}else{
   $before=Get-Content "$out/before.json" -Raw|ConvertFrom-Json;$diff=@(foreach($p in $proof){$b=$before|Where-Object table -CEQ $p.table;if($b.sha256 -ne $p.sha256 -or $b.rows -ne $p.rows){$p.table}});if($diff.Count){$diff|ConvertTo-Json|Set-Content "$out/mismatch-$Database.json";throw ('Data differs: '+($diff -join ','))}
   $history=[string](Scalar 'SELECT (SELECT installed_rank,version,script,checksum,success,installed_on FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=55 ORDER BY installed_rank FOR JSON PATH)');if($history.Trim() -ne (Get-Content "$out/history55.json" -Raw).Trim()){throw 'V1–V55 history changed'}
   @{database=$Database;protectedTables=$proof.Count;identical=$true;version=(Scalar 'SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1');at=(Get-Date -Format o)}|ConvertTo-Json|Set-Content "$out/compare-$Database.json" -Encoding utf8;Get-Content "$out/compare-$Database.json"
  }
 }
 if($Action -eq 'backup'){
  if($Database -ne 'ctsv_dev' -or (Test-Path "$out/backup.json")){throw 'Backup proof already exists or wrong target'}
  $folder=[string](Scalar "SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'))");$file=Join-Path $folder ('ctsv_dev_before_v64_'+(Get-Date -Format yyyyMMdd_HHmmss)+'.bak');$safe=$file.Replace("'","''")
  [void](Scalar "BACKUP DATABASE ctsv_dev TO DISK=N'$safe' WITH COPY_ONLY,CHECKSUM");[void](Scalar "RESTORE VERIFYONLY FROM DISK=N'$safe' WITH CHECKSUM")
  @{backup=$file;verified=$true;database='ctsv_dev';version=55;at=(Get-Date -Format o)}|ConvertTo-Json|Set-Content "$out/backup.json" -Encoding utf8;Get-Content "$out/backup.json"
 }
 if($Action -eq 'clone'){
  if($Database -ne 'ctsv_dev'){throw 'Clone command must use guarded DEV origin connection'}
  $b=Get-Content "$out/backup.json" -Raw|ConvertFrom-Json;if(-not $b.verified -or $b.version -ne 55){throw 'Verified55 backup required'}
  if((Scalar "SELECT DB_ID(N'ctsv_upgrade_v64_test_20261202')") -isnot [DBNull]){throw 'Clone already exists; no overwrite/reset'}
  $safe=$b.backup.Replace("'","''");$list=Rows "RESTORE FILELISTONLY FROM DISK=N'$safe'";if($list.Rows.Count -ne 2){throw 'Expected2 logical files'}
  $moves=@(foreach($f in $list.Rows){$folder=[string](Scalar ("SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('"+$(if($f.Type -eq 'L'){'InstanceDefaultLogPath'}else{'InstanceDefaultDataPath'})+"'))"));$file=[IO.Path]::GetFullPath((Join-Path $folder ('ctsv_upgrade_v64_test_20261202'+$(if($f.Type -eq 'L'){'_log.ldf'}else{'.mdf'}))));if(-not $file.StartsWith([IO.Path]::GetFullPath($folder),[StringComparison]::OrdinalIgnoreCase)){throw 'Move path outside SQL data folder'};"MOVE N'$(([string]$f.LogicalName).Replace("'","''"))' TO N'$($file.Replace("'","''"))'"})
  [void](Scalar ("RESTORE DATABASE [ctsv_upgrade_v64_test_20261202] FROM DISK=N'$safe' WITH CHECKSUM,RECOVERY,"+($moves -join ',')))
  [void](Scalar "EXEC ctsv_upgrade_v64_test_20261202.sys.sp_addextendedproperty @name=N'upgrade_v64_owner',@value=N'ctsv-upgrade-v64-20261202'");Write-Output 'Created authorized test clone from verified backup; no REPLACE/DROP/RESET'
 }
}finally{$db.Dispose()}
