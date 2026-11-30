#requires -Version 7.0
[CmdletBinding()]
param([switch]$Apply)
# HB-REFACTOR-BACKEND only. Creates a new isolated race target; never resets an existing DB.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskDatabase='ctsv_hocbong_refactor_race_test'
$taskMarker='ctsv-hocbong-refactor-race-20261130'
$taskPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
function Open-TaskDatabase([string]$Database){
 $connection=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,$taskPort;Initial Catalog=$Database;Integrated Security=SSPI;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
 $connection.Open();return $connection
}
$taskMaster=Open-TaskDatabase 'master'
try{
 $command=$taskMaster.CreateCommand();$command.CommandTimeout=30
 $command.CommandText="SELECT CASE WHEN CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND CONVERT(int,SERVERPROPERTY('ProductMajorVersion'))=16 THEN 1 ELSE 0 END"
 if([int]$command.ExecuteScalar() -ne 1){throw 'Unexpected SQL Server target'}
 $command.CommandText="SELECT DB_ID(N'ctsv_hocbong_refactor_race_test')"
 $exists=$command.ExecuteScalar() -isnot [DBNull]
 if(-not $Apply){Write-Output "PLAN: exact new DB $taskDatabase on DEV2022; exists=$exists. No writes. -Apply requires task authorization.";return}
 if(-not $exists){
  $command.CommandText='CREATE DATABASE [ctsv_hocbong_refactor_race_test] COLLATE Vietnamese_100_CI_AS_SC'
  [void]$command.ExecuteNonQuery()
 }
}finally{$taskMaster.Dispose()}
$taskConnection=Open-TaskDatabase $taskDatabase
try{
 $command=$taskConnection.CreateCommand();$command.CommandTimeout=30
 $command.CommandText="SELECT CASE WHEN DB_NAME()=N'ctsv_hocbong_refactor_race_test' AND SUSER_SNAME(owner_sid)=ORIGINAL_LOGIN() AND compatibility_level=160 AND collation_name=N'Vietnamese_100_CI_AS_SC' THEN 1 ELSE 0 END FROM sys.databases WHERE database_id=DB_ID()"
 if([int]$command.ExecuteScalar() -ne 1){throw 'Race DB owner/options mismatch'}
 $command.CommandText="SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'hoc_bong_refactor_race_owner'"
 $marker=$command.ExecuteScalar()
 if($null -eq $marker -or $marker -is [DBNull]){
  $command.CommandText='SELECT COUNT(*) FROM sys.tables WHERE is_ms_shipped=0'
  if([int]$command.ExecuteScalar() -ne 0){throw 'Existing unmarked nonempty DB; refusing takeover'}
  $command.CommandText="EXEC sys.sp_addextendedproperty @name=N'hoc_bong_refactor_race_owner',@value=N'ctsv-hocbong-refactor-race-20261130'"
  [void]$command.ExecuteNonQuery()
 }elseif([string]$marker -cne $taskMarker){throw 'Existing DB marker mismatch'}
 Write-Output 'Race DB owner/marker/options verified. No existing rows changed. Source Flyway migrations are applied by the guarded race test helper.'
}finally{$taskConnection.Dispose()}
