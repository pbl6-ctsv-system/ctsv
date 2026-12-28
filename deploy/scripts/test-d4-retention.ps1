#requires -Version 7.4
param([Parameter(Mandatory)][switch]$ApproveCtCleanup,[string]$Root='D:\PBL6-Deployment\d2')
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
if (!$ApproveCtCleanup) { throw 'Explicit approval required for CT cleanup' }
$dk=@('--context','desktop-linux')
$c='ctsv-d2-integration-sqlserver-1'
& "$PSScriptRoot/d2-sql.ps1" -Mode integration -Root $Root -Task status | Out-Null
$members=docker @dk network inspect --format '{{range .Containers}}{{.Name}} {{end}}' ctsv-d2-integration_data
if ($members.Trim() -ne $c) {throw 'Stop Integration services before the backup'}
$dir=Join-Path $Root ('backup-d4-'+(Get-Date -Format yyyyMMddHHmmss))
& "$PSScriptRoot/check-d2-path.ps1" $dir
New-Item -ItemType Directory -Path $dir | Out-Null
$sid=[Security.Principal.WindowsIdentity]::GetCurrent().User.Value
icacls.exe $dir /inheritance:r /grant:r "*${sid}:(OI)(CI)F" '*S-1-5-18:(OI)(CI)F' | Out-Null
function Invoke-D4RetentionSql([string]$query,[string]$db='sis_demo') {
    $guard=@'
SET NOCOUNT ON;
IF DB_NAME() NOT IN ('ctsv_demo','sis_demo') OR ISNULL(CONVERT(sysname,SERVERPROPERTY('ServerName')),'')<>'sqlserver'
 OR NOT EXISTS (SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'D2Synthetic' AND CONVERT(sysname,value)=DB_NAME())
 THROW 52480,'Unexpected D2 database',1;
GO
'@
    $cmd='export SQLCMDPASSWORD="$MSSQL_SA_PASSWORD" SSL_CERT_FILE=/run/ctsv/sql-ca.crt; exec /opt/mssql-tools18/bin/sqlcmd -S tcp:sqlserver,1433 -N -U sa -l 5 -t 120 -b -W -h -1 -d '+$db
    ($guard+"`n"+$query) | docker @dk exec -i $c sh -c $cmd
}
$stamp=Split-Path $dir -Leaf
$backup=(Get-Content -Raw "$PSScriptRoot/../sql/backup.sql").Replace('/backup/',"/backup/$stamp-")
foreach($db in 'ctsv_demo','sis_demo') {
    Invoke-D4RetentionSql $backup $db | Out-Null
    $file="/var/opt/mssql/backup/$stamp-$db.bak"
    $hash=(docker @dk exec $c sha256sum $file).Split(' ')[0]
    docker @dk cp "${c}:$file" "$dir/$db.bak"
    if ((Get-FileHash "$dir/$db.bak").Hash -ne $hash) {throw 'Backup copy mismatch'}
    Add-Content "$dir/SHA256SUMS" "$hash  $db.bak"
    "$db backup verified $dir"
}
$baseline=[long](Invoke-D4RetentionSql @'
IF NOT EXISTS(SELECT 1 FROM sys.change_tracking_databases WHERE database_id=DB_ID() AND retention_period=90 AND retention_period_units_desc='DAYS' AND is_auto_cleanup_on=1)
 OR NOT EXISTS(SELECT 1 FROM dbo.QuocTich WHERE QuocTichID=4101 AND MaQuocTich='D4QT01' AND TenQuocTich='D4 Nation B')
 OR (SELECT COUNT(*) FROM ctsv_demo.dbo.dong_bo_trang_thai WHERE dang_ghi_do=0 AND ct_version=CHANGE_TRACKING_CURRENT_VERSION())<>27
 THROW 52481,'Require clean Integration checkpoints and D4 delta',1;
SELECT CHANGE_TRACKING_CURRENT_VERSION();
'@)
try {
    Invoke-D4RetentionSql @'
ALTER DATABASE [sis_demo] SET CHANGE_TRACKING(CHANGE_RETENTION=1 MINUTES,AUTO_CLEANUP=ON);
UPDATE dbo.QuocTich SET TenQuocTich=N'D4 Nation C' WHERE QuocTichID=4101 AND MaQuocTich='D4QT01' AND TenQuocTich='D4 Nation B';
IF @@ROWCOUNT<>1 THROW 52482,'Unexpected fixture',1;
'@
    Start-Sleep 75
    $deadline=(Get-Date).AddMinutes(4)
    do {
        Invoke-D4RetentionSql 'CHECKPOINT; EXEC sys.sp_flush_CT_internal_table_on_demand;' | Out-Null
        $minimum=[long](Invoke-D4RetentionSql "SELECT CHANGE_TRACKING_MIN_VALID_VERSION(OBJECT_ID(N'dbo.QuocTich'));")
        if ($minimum -gt $baseline) {break}
        Start-Sleep 10
    } while ((Get-Date) -lt $deadline)
    "checkpoint=$baseline minimum=$minimum"
    if ($minimum -le $baseline){throw 'Expiry not reached'}
} finally {
    Invoke-D4RetentionSql "ALTER DATABASE [sis_demo] SET CHANGE_TRACKING(CHANGE_RETENTION=90 DAYS,AUTO_CLEANUP=ON); SELECT retention_period,retention_period_units_desc,is_auto_cleanup_on FROM sys.change_tracking_databases WHERE database_id=DB_ID();"
}
