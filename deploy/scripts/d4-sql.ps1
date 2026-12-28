#requires -Version 7.4
param([Parameter(Mandatory)][ValidateSet('seed','seed-delta','source','verify','status')][string]$Task,
    [ValidateSet('baseline','delta','final')][string]$Stage='baseline',[string]$Root='D:\PBL6-Deployment\d2')
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
& "$PSScriptRoot/d2-sql.ps1" -Mode integration -Root $Root -Task status | Out-Null
$cfg=ConvertFrom-StringData (Get-Content "$Root/integration/d3.env" -Raw)
$epoch=[guid]$cfg.SIS_SOURCE_EPOCH
if ($cfg.SOURCE_CODE -cne 'SIMULATED' -or $epoch -eq [guid]::Empty) {throw 'Unexpected D3 source'}
$db=if ($Task.StartsWith('seed')) {'sis_demo'} else {'ctsv_demo'}
$sql=@'
SET NOCOUNT ON;
IF ISNULL(CONVERT(sysname,SERVERPROPERTY('ServerName')), '') <> 'sqlserver' OR SERVERPROPERTY('InstanceName') IS NOT NULL
 OR @@SERVICENAME <> 'MSSQLSERVER' OR ISNULL(CONVERT(sysname,SERVERPROPERTY('MachineName')), '') <> 'sqlserver'
 OR NOT EXISTS (SELECT 1 FROM sys.extended_properties WHERE class=0 AND name='D2Synthetic' AND CONVERT(sysname,value)=DB_NAME())
 THROW 52409,'Expected synthetic SQL instance',1;
GO
'@
if($Task -eq 'status'){
    $sql+="`nSELECT (SELECT COUNT(*) FROM dong_bo_trang_thai) checkpoints,(SELECT COUNT(*) FROM dong_bo_goi) groups_count,(SELECT COUNT(*) FROM dong_bo_luot) runs;"
} else {
    $sql+="`n"+(Get-Content -Raw "$PSScriptRoot/../d4/$Task.sql")
}
$command='export SQLCMDPASSWORD="$MSSQL_SA_PASSWORD" SSL_CERT_FILE=/run/ctsv/sql-ca.crt; exec /opt/mssql-tools18/bin/sqlcmd -S tcp:sqlserver,1433 -N -U sa -l 5 -t 120 -b -W -d '+$db+' -v SourceCode=SIMULATED ExpectedEpoch='+$epoch+' Stage='+$Stage
$sql | docker --context desktop-linux exec -i ctsv-d2-integration-sqlserver-1 sh -c $command
