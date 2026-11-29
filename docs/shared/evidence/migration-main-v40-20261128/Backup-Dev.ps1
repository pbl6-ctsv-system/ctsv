$ErrorActionPreference='Stop'
$c=[Data.SqlClient.SqlConnection]::new('Server=localhost\DEV2022;Database=ctsv_dev;Integrated Security=true;Encrypt=true;TrustServerCertificate=true');try{
 $c.Open();$q=$c.CreateCommand();$q.CommandTimeout=180
 $q.CommandText="SELECT IIF(DB_NAME()=N'ctsv_dev' AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND owner_sid=SUSER_SID() AND (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner')=N'ctsv-local-dev-v1',1,0) FROM sys.databases WHERE database_id=DB_ID()";if($q.ExecuteScalar() -ne 1){throw 'Exact DEV guard failed'}
 $q.CommandText="SELECT COUNT(*) FROM dbo.kkht_dot_xet WHERE quy_tac_id IS NOT NULL";$references=$q.ExecuteScalar();if($references -ne 0){throw "Incoming V34 requires existing rule references to be resolved by module owner: $references rows. No DB changes made."}
 $q.CommandText="SELECT CONVERT(nvarchar(1024),SERVERPROPERTY('InstanceDefaultBackupPath'))";$folder=[IO.Path]::GetFullPath([string]$q.ExecuteScalar());$backup=Join-Path $folder ('ctsv_dev_pre_v40_'+(Get-Date -Format 'yyyyMMdd_HHmmss')+'_'+[guid]::NewGuid().ToString('N').Substring(0,6)+'.bak')
 $q.CommandText='BACKUP DATABASE [ctsv_dev] TO DISK=@backup WITH COPY_ONLY,CHECKSUM';[void]$q.Parameters.AddWithValue('@backup',$backup);[void]$q.ExecuteNonQuery()
 $q.CommandText='RESTORE VERIFYONLY FROM DISK=@backup WITH CHECKSUM';[void]$q.ExecuteNonQuery()
 @{database='ctsv_dev';instance='DEV2022';backup=$backup;verified=$true;copyOnly=$true;scholarshipRuleReferences=$references;at=(Get-Date).ToString('o')}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $PSScriptRoot 'backup.json')
 Write-Output "Verified COPY_ONLY backup: $backup"
}finally{$c.Dispose()}
