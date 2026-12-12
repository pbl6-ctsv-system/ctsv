#requires -Version 7.0
[CmdletBinding()]param([switch]$Apply)
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
# Owner 12/12/2026 reserved V83-V86. Fixed TEST target; never executes migration SQL.
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
$taskSource=Join-Path $taskRoot 'src/main/resources/db/migration/V87__hoc_bong_authz_integration.sql'
$taskHash='322b0a365eb1777749988c8f4bc9d5ed2d38aa953269d1d511b7e10e3ca94cf5'
$taskChecksum=2114576444
$taskText=[IO.File]::ReadAllText($taskSource).TrimStart([char]0xFEFF).Replace("`r`n","`n")
$taskCanonicalHash=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($taskText))).ToLowerInvariant()
if($taskCanonicalHash -cne $taskHash){throw 'HBAZ source changed; refused'}
$taskPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$taskConnection=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,$taskPort;Initial Catalog=ctsv_hocbong_test;Integrated Security=SSPI;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
function Read-TaskRows([string]$sql){
 $cmd=$taskConnection.CreateCommand();$cmd.CommandTimeout=10;$cmd.CommandText=$sql
 $table=[Data.DataTable]::new();$adapter=[Data.SqlClient.SqlDataAdapter]::new($cmd);[void]$adapter.Fill($table);return ,$table
}
try{
 $taskConnection.Open()
 $taskGuard=Read-TaskRows "SELECT DB_NAME() AS db,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) AS instance,SUSER_SNAME(owner_sid) AS owner,ORIGINAL_LOGIN() AS caller,compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'hoc_bong_test_owner') AS marker FROM sys.databases WHERE database_id=DB_ID()"
 $g=$taskGuard.Rows[0]
 if($g.db -cne 'ctsv_hocbong_test' -or $g.instance -cne 'DEV2022' -or $g.owner -cne $g.caller -or $g.compatibility_level -ne 160 -or $g.collation_name -cne 'Vietnamese_100_CI_AS_SC' -or $g.marker -cne 'ctsv-hoc-bong-t01-20261119'){throw 'Fixed target/owner/marker guard failed'}
 $taskRows=Read-TaskRows "SELECT installed_rank,version,script,checksum,success FROM dbo.flyway_schema_history WHERE script IN('V83__hoc_bong_authz_integration.sql','V84__hoc_bong_authz_integration.sql','V87__hoc_bong_authz_integration.sql') ORDER BY installed_rank"
 $taskReceipt=Read-TaskRows "SELECT CONVERT(nvarchar(max),value) AS receipt FROM sys.extended_properties WHERE class=0 AND name=N'hoc_bong_hbaz_v87_reconciliation'"
 if($taskRows.Rows.Count -eq 1 -and $taskRows.Rows[0].version -eq '87' -and $taskRows.Rows[0].script -ceq 'V87__hoc_bong_authz_integration.sql' -and $taskRows.Rows[0].checksum -eq $taskChecksum -and $taskRows.Rows[0].success -and $taskReceipt.Rows.Count -eq 1){'HBAZ V87 history already reconciled; no write';return}
 if($taskRows.Rows.Count -ne 1 -or $taskRows.Rows[0].version -ne '84' -or $taskRows.Rows[0].script -cne 'V84__hoc_bong_authz_integration.sql' -or $taskRows.Rows[0].checksum -ne $taskChecksum -or -not $taskRows.Rows[0].success -or $taskReceipt.Rows.Count -ne 0){throw 'History does not exactly match HBAZ; refused'}
 if(-not $Apply){'PLAN: HBAZ V84 -> V87 history only; checksum/SQL/data retained; backup and audit required';return}
 $taskBackupCommand=$taskConnection.CreateCommand();$taskBackupCommand.CommandTimeout=120;$taskBackupCommand.CommandText="SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'))"
 $taskDirectory=[string]$taskBackupCommand.ExecuteScalar();if(-not [IO.Path]::IsPathFullyQualified($taskDirectory)){throw 'Nonabsolute backup directory'}
 $taskBackup=Join-Path $taskDirectory ('ctsv_hocbong_test_before_hbaz_v87_'+[guid]::NewGuid().ToString('N')+'.bak')
 $taskBackupCommand.CommandText='BACKUP DATABASE [ctsv_hocbong_test] TO DISK=@path WITH COPY_ONLY,CHECKSUM';[void]$taskBackupCommand.Parameters.AddWithValue('@path',$taskBackup);[void]$taskBackupCommand.ExecuteNonQuery()
 $taskBackupCommand.CommandText='RESTORE VERIFYONLY FROM DISK=@path WITH CHECKSUM';[void]$taskBackupCommand.ExecuteNonQuery()
 $taskAudit=@{Task='HBAZ';Database='ctsv_hocbong_test';OldVersion='84';NewVersion='87';PriorAudit='hoc_bong_hbaz_v84_reconciliation';Checksum=$taskChecksum;SourceSha256=$taskHash;InstalledRank=[int]$taskRows.Rows[0].installed_rank;Backup=$taskBackup;Verify='PASS';Utc=[DateTimeOffset]::UtcNow.ToString('O')}|ConvertTo-Json -Compress
 $taskTransaction=$taskConnection.BeginTransaction()
 try{
  $taskCommand=$taskConnection.CreateCommand();$taskCommand.Transaction=$taskTransaction;$taskCommand.CommandTimeout=15
  $taskCommand.CommandText=@'
SET XACT_ABORT ON;
DECLARE @lock int,@unused int;
SELECT TOP(0) @unused=installed_rank FROM dbo.flyway_schema_history;
EXEC @lock=sys.sp_getapplock @Resource=N'ctsv:hocbong:hbaz:version87',@LockMode=N'Exclusive',@LockOwner=N'Transaction',@LockTimeout=5000;
IF @lock<0 THROW 58410,N'HBAZ reconciliation lock failed',1;
IF EXISTS(SELECT 1 FROM dbo.flyway_schema_history WITH(UPDLOCK,HOLDLOCK) WHERE version='87') THROW 58411,N'V87 already exists',1;
IF NOT EXISTS(SELECT 1 FROM dbo.flyway_schema_history WITH(UPDLOCK,HOLDLOCK) WHERE installed_rank=@rank AND version='84' AND script='V84__hoc_bong_authz_integration.sql' AND checksum=2114576444 AND success=1) THROW 58412,N'HBAZ history changed',1;
UPDATE dbo.flyway_schema_history SET version='87',script='V87__hoc_bong_authz_integration.sql' WHERE installed_rank=@rank AND version='84' AND checksum=2114576444 AND success=1;
IF @@ROWCOUNT<>1 THROW 58413,N'HBAZ history CAS failed',1;
EXEC sys.sp_addextendedproperty @name=N'hoc_bong_hbaz_v87_reconciliation',@value=@audit;
'@
  [void]$taskCommand.Parameters.AddWithValue('@rank',[int]$taskRows.Rows[0].installed_rank);[void]$taskCommand.Parameters.AddWithValue('@audit',$taskAudit);[void]$taskCommand.ExecuteNonQuery();$taskTransaction.Commit()
 }catch{$taskTransaction.Rollback();throw}finally{$taskTransaction.Dispose()}
 $taskAudit|Set-Content -LiteralPath (Join-Path $taskRoot 'target/hbaz-v87-reconciliation.json')
 'HBAZ V84 -> V87 reconciled with backup/VERIFYONLY/audit; SQL/checksum retained'
}finally{$taskConnection.Dispose()}
