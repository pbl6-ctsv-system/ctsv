#requires -Version 7.4
param([Parameter(Mandatory)][switch]$ApproveD6Fixture,[string]$Root='D:\PBL6-Deployment\d2')
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
if (!$ApproveD6Fixture) { throw 'Explicit approval required for D6 synthetic source changes' }
$dk=@('--context','desktop-linux')
$c='ctsv-d2-integration-sqlserver-1'
& "$PSScriptRoot/d2-sql.ps1" -Mode integration -Root $Root -Task status | Out-Null
$members=docker @dk network inspect --format '{{range .Containers}}{{.Name}} {{end}}' ctsv-d2-integration_data
if ($members.Trim() -ne $c) {throw 'Stop Integration services before the backup'}
$dir=Join-Path $Root ('backup-d6-'+(Get-Date -Format yyyyMMddHHmmss))
& "$PSScriptRoot/check-d2-path.ps1" $dir
New-Item -ItemType Directory -Path $dir | Out-Null
$sid=[Security.Principal.WindowsIdentity]::GetCurrent().User.Value
icacls.exe $dir /inheritance:r /grant:r "*${sid}:(OI)(CI)F" '*S-1-5-18:(OI)(CI)F' | Out-Null
function Invoke-D6Sql([string]$query,[string]$db='sis_demo') {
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
    Invoke-D6Sql $backup $db | Out-Null
    $file="/var/opt/mssql/backup/$stamp-$db.bak"
    $hash=(docker @dk exec $c sha256sum $file).Split(' ')[0]
    docker @dk cp "${c}:$file" "$dir/$db.bak"
    if ((Get-FileHash "$dir/$db.bak").Hash -ne $hash) {throw 'Backup copy mismatch'}
    Add-Content "$dir/SHA256SUMS" "$hash  $db.bak"
    "$db backup verified $dir"
}

Invoke-D6Sql @'
SET XACT_ABORT ON;
IF DB_NAME()<>N'sis_demo' OR SERVERPROPERTY('InstanceName') IS NOT NULL
 OR @@SERVICENAME<>N'MSSQLSERVER' OR CHANGE_TRACKING_CURRENT_VERSION() IS NULL
 THROW 52600,'D2 Integration SIS with change tracking required',1;
BEGIN TRAN;
UPDATE dbo.Lop SET HinhThuc=N'HT1' WHERE ID=4101 AND MaLop=N'D4LOP01' AND HinhThuc IS NULL;
IF @@ROWCOUNT<>1 THROW 52601,'Unexpected class',1;
UPDATE dbo.HocVu SET HPDangKy=1 WHERE ID=4101 AND HoSoSVID=4101 AND IDCodeHoc=N'2610' AND HPDangKy IS NULL;
IF @@ROWCOUNT<>1 THROW 52602,'Unexpected academic result',1;
UPDATE dbo.HoSoCanBo SET MaChucVu=N'CV1209' WHERE ID=4101 AND MaHS=N'D4CB01' AND MaChucVu=N'GV' AND MaBP=N'199';
IF @@ROWCOUNT<>1 THROW 52603,'Unexpected advisor',1;
COMMIT;
SELECT CHANGE_TRACKING_CURRENT_VERSION() AS version_after;
'@
