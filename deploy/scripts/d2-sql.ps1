#requires -Version 7.4
param(
    [ValidateSet('small','large')][string]$S3Scale,
    [Parameter(Mandatory)][ValidateSet('integration','standalone')][string]$Mode,
    [Parameter(Mandatory)][string]$Root,
    [Parameter(Mandatory)][ValidateSet('bootstrap','verify','backup','restore','rebind','status','sample','check-sample','scholarship')][string]$Task,
    [ValidateSet('master','ctsv_demo','sis_demo')][string]$Database='master'
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$project = & "$PSScriptRoot/get-d2-project.ps1" -Mode $Mode -Root $Root -S3Scale $S3Scale
$runtime = Join-Path $Root $Mode
$docker = @('--context','desktop-linux')
$container = "$project-sqlserver-1"
$label = docker @docker inspect --format '{{index .Config.Labels "com.docker.compose.project"}} {{.State.Health.Status}} {{len .HostConfig.PortBindings}} {{.Image}}' $container
$image = (Get-Content "$PSScriptRoot/../.env.example" | Where-Object { $_ -match '^SQL_IMAGE=' }).Split('=')[1]
$imageId = docker @docker image inspect --format '{{.Id}}' $image
if ($label -ne "$project healthy 0 $imageId") { throw 'Unexpected container, image, health or host port' }
if ($Mode -eq 'standalone' -and ($Database -eq 'sis_demo' -or $Task -in 'backup','bootstrap','sample')) { throw 'Wrong project' }
if ($Mode -eq 'integration' -and $Task -in 'restore','rebind') { throw 'Wrong project' }
$admin = $Task -in 'bootstrap','restore','rebind','status'
if ($admin -ne ($Database -eq 'master')) { throw 'Wrong database' }
if ($Task -eq 'status') {
    $query = @"
SET NOCOUNT ON;
DECLARE @rc int;
EXEC @rc=sys.sp_getapplock @Resource=N'D2-Readiness', @LockMode=N'Exclusive', @LockOwner=N'Session', @LockTimeout=500;
IF @rc < 0 OR ISNULL(APPLOCK_MODE(N'public',N'D2-Readiness',N'Session'),N'') <> N'Exclusive'
    THROW 52090, 'Application lock unavailable, stop before migration.', 1;
SELECT @@SERVERNAME AS host, SERVERPROPERTY('InstanceName') AS instance_name, SERVERPROPERTY('ProductVersion') AS version,
       SERVERPROPERTY('Collation') AS collation, (SELECT encrypt_option FROM sys.dm_exec_connections WHERE session_id=@@SPID) AS encrypted;
SELECT name, state_desc, recovery_model_desc FROM sys.databases WHERE database_id>4;
SELECT name FROM sys.sql_logins WHERE name LIKE 'ctsv[_]%' OR name LIKE 'sis[_]%';
"@
} else {
    $query = Get-Content -Raw -LiteralPath "$PSScriptRoot/../sql/$Task.sql"
}
$parameters = @()
if ($Task -in 'bootstrap','rebind') {
    $keys = @('CtsvMigrate','CtsvRuntime')
    if ($Task -eq 'bootstrap') { $keys += 'SisMigrate','SisRuntime' }
    foreach ($key in $keys) {
        $file = ($key -creplace '([a-z])([A-Z])','$1_$2').ToLowerInvariant()
        $line = Get-Content -LiteralPath "$runtime/$file.env" | Where-Object { $_ -match '^D2_PASSWORD=' }
        if ($line -cnotmatch '^D2_PASSWORD=(xX9![a-zA-Z0-9+/]{40})$') { throw 'Unexpected demo credential format' }
        $parameters += ':setvar ' + $key + ' "' + $Matches[1] + '"'
    }
}
# Pass variable definitions through stdin, never via arguments or logs.
$statement = ($parameters + $query) -join [char]10
$command = 'export SQLCMDPASSWORD="$MSSQL_SA_PASSWORD" SSL_CERT_FILE=/run/ctsv/sql-ca.crt; exec /opt/mssql-tools18/bin/sqlcmd -S tcp:sqlserver,1433 -N -U sa -l 5 -t 120 -b -W -d ' + $Database
$PSNativeCommandUseErrorActionPreference = $false
$output = $statement | docker @docker exec -i $container bash -c $command 2>&1
$code = $LASTEXITCODE
if ($parameters.Count) {
    if ($code) { $output | Where-Object { "$_" -match '^Msg \d+,' } }
} else { $output }
if ($code) { throw "$Task failed ($code)" }
Write-Output "$Mode $Database $Task OK"
