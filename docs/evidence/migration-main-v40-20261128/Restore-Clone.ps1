$ErrorActionPreference='Stop'
$name='ctsv_v40_clone_20261128';$proof=Get-Content (Join-Path $PSScriptRoot 'backup.json') -Raw|ConvertFrom-Json
if($proof.database -ne 'ctsv_dev' -or -not $proof.verified){throw 'Verified DEV backup required'}
$c=[Data.SqlClient.SqlConnection]::new('Server=localhost\DEV2022;Database=master;Integrated Security=true;Encrypt=true;TrustServerCertificate=true');try{
 $c.Open();$q=$c.CreateCommand();$q.CommandTimeout=180;$q.CommandText="SELECT DB_ID(N'$name')";if($q.ExecuteScalar() -isnot [DBNull]){throw 'Clone exists; never overwrite/reset'}
 $q.CommandText="SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultDataPath'))";$folder=[IO.Path]::GetFullPath([string]$q.ExecuteScalar())
 $files=@((Join-Path $folder ($name+'.mdf')),(Join-Path $folder ($name+'_log.ldf')));foreach($file in $files){$resolved=[IO.Path]::GetFullPath($file);if(-not $resolved.StartsWith($folder,[StringComparison]::OrdinalIgnoreCase) -or (Test-Path -LiteralPath $resolved)){throw 'Unsafe/existing clone file'}}
 $q.CommandText="RESTORE DATABASE [$name] FROM DISK=@backup WITH MOVE N'ctsv_dev' TO @mdf,MOVE N'ctsv_dev_log' TO @ldf,CHECKSUM,RECOVERY";[void]$q.Parameters.AddWithValue('@backup',$proof.backup);[void]$q.Parameters.AddWithValue('@mdf',$files[0]);[void]$q.Parameters.AddWithValue('@ldf',$files[1]);[void]$q.ExecuteNonQuery();$q.Parameters.Clear()
 $q.CommandText="USE [$name];IF DB_NAME()<>N'$name' THROW 51540,N'Clone target mismatch',1;EXEC sys.sp_addextendedproperty @name=N'v40_clone_owner',@value=N'ctsv-v40-reconcile-20261128';SELECT IIF(owner_sid=SUSER_SID(),1,0) FROM sys.databases WHERE database_id=DB_ID()";if($q.ExecuteScalar() -ne 1){throw 'Clone owner mismatch'}
 @{database=$name;sourceBackup=$proof.backup;ownerVerified=$true;replaced=$false;at=(Get-Date).ToString('o')}|ConvertTo-Json|Set-Content (Join-Path $PSScriptRoot 'clone-restore.json');Write-Output "Restored new guarded clone: $name"
}finally{$c.Dispose()}
