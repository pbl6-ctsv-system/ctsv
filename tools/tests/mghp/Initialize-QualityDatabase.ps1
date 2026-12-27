#requires -Version 7.0
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateSet('Recreate','CaptureBaseline','RestoreBaseline','Backup')][string]$Action,
    [Parameter(Mandatory)][string]$RunDirectory
)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$RunDirectory = [IO.Path]::GetFullPath($RunDirectory)
if (-not $RunDirectory.StartsWith('D:\ctsv-test-artifacts\mghp\', [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Unapproved artifact location'
}
$manifest = Get-Content -Raw -LiteralPath (Join-Path $RunDirectory 'run.json') | ConvertFrom-Json
if ($manifest.database -ne 'ctsv_mghp_quality_test' -or $manifest.sqlInstance -ne 'localhost\DEV2022') {
    throw 'The run manifest does not authorize this exact quality database'
}
$backupDirectory = Join-Path $RunDirectory 'backups'
New-Item -ItemType Directory -Path $backupDirectory -Force | Out-Null
$sqlArgs = @('-S','localhost\DEV2022','-E','-d','master','-b','-r','1','-h','-1','-W')
function Invoke-QualitySql([string]$Sql) {
    $output = & sqlcmd @sqlArgs '-Q' $Sql
    if ($LASTEXITCODE -ne 0) { throw 'Guarded quality SQL operation failed' }
    return $output
}
$guard = @'
SET NOCOUNT ON;
IF CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))<>N'DEV2022'
 OR DB_ID(N'ctsv_mghp_quality_test') IS NULL
 THROW 51001,N'Wrong quality target',1;
IF NOT EXISTS(SELECT 1 FROM sys.databases WHERE name=N'ctsv_mghp_quality_test' AND owner_sid=SUSER_SID())
 THROW 51002,N'Quality owner mismatch',1;
IF NOT EXISTS(SELECT 1 FROM ctsv_mghp_quality_test.sys.extended_properties
 WHERE class=0 AND name=N'mghp_quality_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-mghp-quality-20261226')
 THROW 51003,N'Quality marker mismatch',1;
'@
Invoke-QualitySql $guard | Out-Null
$serviceAccount = @(Invoke-QualitySql "SET NOCOUNT ON; SELECT TOP(1) service_account FROM sys.dm_server_services WHERE filename LIKE N'%sqlservr.exe%';") |
    Where-Object { -not [string]::IsNullOrWhiteSpace($_) } | Select-Object -First 1
if (-not $serviceAccount) { throw 'Cannot determine the SQL service identity for the task-owned backup directory' }
$serviceAccount = $serviceAccount.Trim()
& icacls.exe $backupDirectory '/grant' "$($serviceAccount):(OI)(CI)M" | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'Cannot grant SQL access to the task-owned backup directory' }
$stamp = [DateTime]::UtcNow.ToString('yyyyMMdd-HHmmssfff')
$backupPath = Join-Path $backupDirectory ('before-' + $Action + '-' + $stamp + '.bak')
$escapedBackup = $backupPath.Replace("'","''")
Invoke-QualitySql ($guard + "`nBACKUP DATABASE [ctsv_mghp_quality_test] TO DISK=N'$escapedBackup' WITH COPY_ONLY,INIT,CHECKSUM; RESTORE VERIFYONLY FROM DISK=N'$escapedBackup' WITH CHECKSUM;") | Out-Null
$baseline = Join-Path $backupDirectory 'schema-baseline.bak'
switch ($Action) {
    'Recreate' {
        # Only data created by this approved quality task is present. The backup above is mandatory.
        Invoke-QualitySql ($guard + @'

ALTER DATABASE [ctsv_mghp_quality_test] SET SINGLE_USER WITH ROLLBACK IMMEDIATE;
DROP DATABASE [ctsv_mghp_quality_test];
CREATE DATABASE [ctsv_mghp_quality_test] COLLATE Vietnamese_100_CI_AS_SC;
'@) | Out-Null
        & sqlcmd '-S' 'localhost\DEV2022' '-E' '-d' 'ctsv_mghp_quality_test' '-b' '-Q' "EXEC sys.sp_addextendedproperty @name=N'mghp_quality_owner',@value=N'ctsv-mghp-quality-20261226';"
        if ($LASTEXITCODE -ne 0) { throw 'Cannot mark the recreated quality database' }
    }
    'CaptureBaseline' {
        if (Test-Path -LiteralPath $baseline) { throw 'A schema baseline already exists; refusing to overwrite it' }
        $escapedBaseline = $baseline.Replace("'","''")
        Invoke-QualitySql ($guard + "`nIF EXISTS(SELECT 1 FROM ctsv_mghp_quality_test.dbo.mghp_dot_xet) THROW 51004,N'Baseline contains business rounds',1; BACKUP DATABASE [ctsv_mghp_quality_test] TO DISK=N'$escapedBaseline' WITH COPY_ONLY,INIT,CHECKSUM;") | Out-Null
    }
    'RestoreBaseline' {
        if (-not (Test-Path -LiteralPath $baseline)) { throw 'The quality schema baseline is missing' }
        $escapedBaseline = $baseline.Replace("'","''")
        Invoke-QualitySql ($guard + "`nRESTORE VERIFYONLY FROM DISK=N'$escapedBaseline' WITH CHECKSUM; ALTER DATABASE [ctsv_mghp_quality_test] SET SINGLE_USER WITH ROLLBACK IMMEDIATE; RESTORE DATABASE [ctsv_mghp_quality_test] FROM DISK=N'$escapedBaseline' WITH REPLACE,CHECKSUM; ALTER DATABASE [ctsv_mghp_quality_test] SET MULTI_USER;") | Out-Null
    }
}
Invoke-QualitySql $guard | Out-Null
[ordered]@{action=$Action;database='ctsv_mghp_quality_test';utc=[DateTime]::UtcNow.ToString('o');backup=$backupPath;baseline=$baseline} |
    ConvertTo-Json | Set-Content -LiteralPath (Join-Path $RunDirectory ('database-' + $Action + '-' + $stamp + '.json')) -Encoding utf8
Write-Output "$Action completed on ctsv_mghp_quality_test; verified backup: $backupPath"
