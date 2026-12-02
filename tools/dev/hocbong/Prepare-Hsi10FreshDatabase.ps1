#requires -Version 7.0
[CmdletBinding()]param([switch]$Apply)
# HSI-10 only. Default PLAN. New isolated DB, never resets/drops/cleans or changes an existing application row.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskDatabase='ctsv_hocbong_hsi10_fresh_test'
$taskMarker='ctsv-hocbong-hsi10-fresh-20261202'
$taskPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
function Open-Hsi10Fresh([string]$Database){
 $connection=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,$taskPort;Initial Catalog=$Database;Integrated Security=SSPI;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
 $connection.Open();return $connection
}
$taskMaster=Open-Hsi10Fresh 'master'
try{
 $command=$taskMaster.CreateCommand();$command.CommandTimeout=30
 $command.CommandText="SELECT CASE WHEN CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND CONVERT(int,SERVERPROPERTY('ProductMajorVersion'))=16 THEN 1 ELSE 0 END"
 if([int]$command.ExecuteScalar() -ne 1){throw 'Unexpected SQL Server target'}
 $command.CommandText="SELECT DB_ID(N'ctsv_hocbong_hsi10_fresh_test')"
 $exists=$command.ExecuteScalar() -isnot [DBNull]
 if(-not $Apply){Write-Output "PLAN ONLY: exact new DB $taskDatabase on DEV2022; exists=$exists. No writes. -Apply requires explicit authorization to create this DB.";return}
 if(-not $exists){
  $command.CommandText='CREATE DATABASE [ctsv_hocbong_hsi10_fresh_test] COLLATE Vietnamese_100_CI_AS_SC'
  [void]$command.ExecuteNonQuery()
 }
}finally{$taskMaster.Dispose()}
$taskConnection=Open-Hsi10Fresh $taskDatabase
try{
 $command=$taskConnection.CreateCommand();$command.CommandTimeout=30
 $command.CommandText="SELECT CASE WHEN DB_NAME()=N'ctsv_hocbong_hsi10_fresh_test' AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND SUSER_SNAME(owner_sid)=ORIGINAL_LOGIN() AND compatibility_level=160 AND collation_name=N'Vietnamese_100_CI_AS_SC' THEN 1 ELSE 0 END FROM sys.databases WHERE database_id=DB_ID()"
 if([int]$command.ExecuteScalar() -ne 1){throw 'Fresh DB owner/instance/options mismatch'}
 $command.CommandText="SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'hoc_bong_hsi10_fresh_owner'"
 $marker=$command.ExecuteScalar()
 if($null -eq $marker -or $marker -is [DBNull]){
  # Only the database created by this invocation may be marked. Never take over a pre-existing DB.
  if($exists){throw 'Existing unmarked DB; refusing takeover'}
  $command.CommandText='SELECT COUNT(*) FROM sys.tables WHERE is_ms_shipped=0'
  if([int]$command.ExecuteScalar() -ne 0){throw 'New DB is unexpectedly nonempty'}
  $command.CommandText="EXEC sys.sp_addextendedproperty @name=N'hoc_bong_hsi10_fresh_owner',@value=N'ctsv-hocbong-hsi10-fresh-20261202'"
  [void]$command.ExecuteNonQuery()
 }elseif([string]$marker -cne $taskMarker){throw 'Existing DB marker mismatch'}
 Write-Output 'HSI10 fresh DB owner/marker/options verified. Existing rows unchanged. No migrations executed by prepare.'
}finally{$taskConnection.Dispose()}
