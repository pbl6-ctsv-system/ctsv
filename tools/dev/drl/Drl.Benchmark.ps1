#requires -Version 7.0
[CmdletBinding()]
param(
    [switch]$ConfirmExclusiveTestDatabase,
    [ValidateSet("Scoring", "Results", "Roster")]
    [string]$Scenario = "Scoring",
    [string]$MavenExecutable,
    [string]$OutputDirectory
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$benchmarkRoot = (Resolve-Path (Join-Path $PSScriptRoot '../../..')).Path
$benchmarkDatabase = 'ctsv_drl_fresh_test'
if (-not $ConfirmExclusiveTestDatabase) { throw 'Confirm exclusive access to DEV2022/ctsv_drl_fresh_test before running the benchmark.' }
$task = @{ Scoring = '109'; Results = '117'; Roster = '106' }[$Scenario]
$testClass = @{ Scoring = 'DrlScoringScaleBenchmark'; Results = 'DrlResultScaleBenchmark'; Roster = 'DrlRosterScaleBenchmark' }[$Scenario]
if (-not $OutputDirectory) { $OutputDirectory = Join-Path $benchmarkRoot "target/drl-$task-benchmark" }
$OutputDirectory = [IO.Path]::GetFullPath($OutputDirectory)
$benchmarkTargetRoot = [IO.Path]::GetFullPath((Join-Path $benchmarkRoot 'target')) + [IO.Path]::DirectorySeparatorChar
if (-not $OutputDirectory.StartsWith($benchmarkTargetRoot, [StringComparison]::OrdinalIgnoreCase)) { throw 'Benchmark artifacts must stay inside this checkout target directory.' }
if (-not $MavenExecutable) { $MavenExecutable = Join-Path $benchmarkRoot 'mvnw.cmd' }
if (-not (Test-Path -LiteralPath $MavenExecutable -PathType Leaf)) { throw 'The selected Maven executable does not exist.' }
if ((Test-Path -LiteralPath $OutputDirectory) -and (Get-ChildItem -LiteralPath $OutputDirectory -Force | Select-Object -First 1)) {
    throw 'Use a new empty output directory so benchmark evidence cannot be mixed with an earlier run.'
}
New-Item -ItemType Directory -Path $OutputDirectory -Force | Out-Null
$benchmarkPort = [int](Get-ItemPropertyValue -LiteralPath 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll' -Name TcpDynamicPorts)
if ($benchmarkPort -lt 1 -or $benchmarkPort -gt 65535) { throw 'DEV2022 registry TCP port is not usable.' }
$benchmarkServer = "localhost,$benchmarkPort"
$benchmarkRunId = [guid]::NewGuid().ToString()
$benchmarkBackupPath = $null
$benchmarkStarted = $false
$benchmarkVerified = $false
$benchmarkFailure = $null
$evidenceSince = [datetime]::UtcNow
$benchmarkResult = [ordered]@{
    scenario = $Scenario
    runId = $benchmarkRunId; startedAt = $evidenceSince.ToString('o')
    instance = 'DEV2022'; database = $benchmarkDatabase; sqlPort = $benchmarkPort
    preflightValidationExitCode = $null; preflightBaselineMatches = $false
    backupVerified = $false; benchmarkExitCode = $null; restored = $false
    baselineMatches = $false; validationExitCode = $null; finalBaselineMatches = $false
}
$benchmarkSavedPort = [Environment]::GetEnvironmentVariable('P00_SQL_PORT', 'Process')
$benchmarkSavedPath = [Environment]::GetEnvironmentVariable('PATH', 'Process')

function Invoke-DrlBenchmarkSql([string]$Database, [string]$Query) {
    $arguments = @('-S', $benchmarkServer, '-d', $Database, '-E', '-C', '-b', '-r', '1', '-y', '0', '-w', '65535', '-Q', "SET NOCOUNT ON; $Query")
    $lines = & sqlcmd.exe @arguments 2>&1
    if ($LASTEXITCODE -ne 0) { throw "SQL benchmark operation failed on the guarded target (exit $LASTEXITCODE)." }
    return (@($lines | ForEach-Object { [string]$_ }) -join '').Trim()
}

function Test-DrlBenchmarkTransport {
    $json = Invoke-DrlBenchmarkSql 'master' @'
SELECT TOP (100) ROW_NUMBER() OVER(ORDER BY object_id) AS ordinal,
       REPLICATE(CONVERT(nvarchar(max),N'x'),511) AS payload
FROM sys.all_objects ORDER BY object_id FOR JSON PATH;
'@
    $rows = ConvertFrom-Json -InputObject $json
    if ($rows.Count -ne 100 -or @($rows | Where-Object { $_.payload -cne ('x' * 511) }).Count -ne 0 -or
        $rows[0].ordinal -ne 1 -or $rows[-1].ordinal -ne 100) {
        throw 'sqlcmd changed or truncated the synthetic JSON transport probe.'
    }
    if ((Invoke-DrlBenchmarkSql 'master' "SELECT N'OK';") -cne 'OK') {
        throw 'sqlcmd scalar transport probe failed.'
    }
    return [ordered]@{ database = 'master'; rows = $rows.Count; payloadLength = 511; jsonCharacters = $json.Length; valid = $true }
}

function Assert-DrlBenchmarkTarget {
    $json = Invoke-DrlBenchmarkSql 'master' @'
IF CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))<>N'DEV2022'
    THROW 51000,'Unexpected benchmark instance',1;
IF NOT EXISTS (SELECT 1 FROM sys.databases WHERE name=N'ctsv_drl_fresh_test'
    AND SUSER_SNAME(owner_sid)=ORIGINAL_LOGIN() AND state_desc=N'ONLINE')
    THROW 51000,'Unexpected benchmark database owner or state',1;
SELECT name,compatibility_level,collation_name,is_read_committed_snapshot_on,
       SUSER_SNAME(owner_sid) AS owner_name,ORIGINAL_LOGIN() AS login_name
FROM sys.databases WHERE name=N'ctsv_drl_fresh_test' FOR JSON PATH,WITHOUT_ARRAY_WRAPPER;
'@
    $metadata = ConvertFrom-Json -InputObject $json -AsHashtable
    $owner = Invoke-DrlBenchmarkSql $benchmarkDatabase "IF IS_MEMBER('db_owner')<>1 THROW 51000,'Benchmark database owner membership required',1; SELECT N'OK';"
    if ($owner -cne 'OK') { throw 'Benchmark target owner check failed.' }
    return $metadata
}

function Assert-DrlBenchmarkExclusive {
    $count = Invoke-DrlBenchmarkSql 'master' @'
SELECT COUNT(*) FROM sys.dm_exec_sessions s WHERE s.session_id<>@@SPID AND s.is_user_process=1
AND (s.database_id=DB_ID(N'ctsv_drl_fresh_test') OR EXISTS (
    SELECT 1 FROM sys.dm_tran_locks locks WHERE locks.request_session_id=s.session_id
      AND locks.resource_database_id=DB_ID(N'ctsv_drl_fresh_test')));
'@
    if ([int]$count -ne 0) { throw 'Another session is using the benchmark DB. Keep it unchanged and wait for exclusive access.' }
}

function Get-DrlBenchmarkBaseline {
    $json = Invoke-DrlBenchmarkSql $benchmarkDatabase @'
DECLARE @data table(schema_name sysname,table_name sysname,row_count bigint,data_sha256 varchar(64),identity_last nvarchar(128));
DECLARE @schema sysname,@table sysname,@object int,@order nvarchar(max),@sql nvarchar(max),@count bigint,@hash varchar(64),@identity nvarchar(128);
DECLARE tables CURSOR LOCAL FAST_FORWARD FOR
    SELECT SCHEMA_NAME(schema_id),name,object_id FROM sys.tables WHERE is_ms_shipped=0 ORDER BY SCHEMA_NAME(schema_id),name;
OPEN tables;
FETCH NEXT FROM tables INTO @schema,@table,@object;
WHILE @@FETCH_STATUS=0
BEGIN
    SELECT @order=STRING_AGG(CONVERT(nvarchar(max),QUOTENAME(c.name)),N',') WITHIN GROUP(ORDER BY ic.key_ordinal)
    FROM sys.indexes i JOIN sys.index_columns ic ON ic.object_id=i.object_id AND ic.index_id=i.index_id
    JOIN sys.columns c ON c.object_id=ic.object_id AND c.column_id=ic.column_id
    WHERE i.object_id=@object AND i.is_primary_key=1;
    SET @sql=N'SELECT @n=COUNT_BIG(*) FROM '+QUOTENAME(@schema)+N'.'+QUOTENAME(@table)+N';';
    IF @order IS NOT NULL
        SET @sql+=N'SELECT @h=CONVERT(varchar(64),HASHBYTES(''SHA2_256'',CONVERT(varbinary(max),(SELECT * FROM '
           +QUOTENAME(@schema)+N'.'+QUOTENAME(@table)+N' ORDER BY '+@order
           +N' FOR JSON PATH,INCLUDE_NULL_VALUES))),2);';
    ELSE
        SET @sql+=N'SELECT @h=CONVERT(varchar(64),HASHBYTES(''SHA2_256'',CONVERT(varbinary(max),('
           +N'SELECT row_values.[value] FROM OPENJSON((SELECT * FROM '+QUOTENAME(@schema)+N'.'+QUOTENAME(@table)
           +N' FOR JSON PATH,INCLUDE_NULL_VALUES)) row_values ORDER BY row_values.[value] COLLATE Latin1_General_100_BIN2'
           +N' FOR JSON PATH,INCLUDE_NULL_VALUES))),2);';
    EXEC sys.sp_executesql @sql,N'@n bigint OUTPUT,@h varchar(64) OUTPUT',@n=@count OUTPUT,@h=@hash OUTPUT;
    SELECT @identity=CONVERT(nvarchar(128),last_value) FROM sys.identity_columns WHERE object_id=@object;
    INSERT @data VALUES(@schema,@table,@count,@hash,@identity);
    SET @identity=NULL;
    FETCH NEXT FROM tables INTO @schema,@table,@object;
END;
CLOSE tables;
DEALLOCATE tables;
SELECT JSON_QUERY((SELECT * FROM @data ORDER BY schema_name,table_name FOR JSON PATH,INCLUDE_NULL_VALUES)) AS tables,
       JSON_QUERY((SELECT installed_rank,version,description,type,script,checksum,success FROM dbo.flyway_schema_history ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES)) AS flyway,
       CONVERT(varchar(64),HASHBYTES('SHA2_256',CONVERT(varbinary(max),(
         SELECT SCHEMA_NAME(o.schema_id) AS schema_name,o.name,o.type,OBJECT_DEFINITION(o.object_id) AS definition
         FROM sys.objects o WHERE o.is_ms_shipped=0 ORDER BY SCHEMA_NAME(o.schema_id),o.name,o.type
         FOR JSON PATH,INCLUDE_NULL_VALUES))),2) AS schema_sha256
FOR JSON PATH,WITHOUT_ARRAY_WRAPPER;
'@
    return ConvertFrom-Json -InputObject $json -AsHashtable
}

function Save-DrlBenchmarkJson([string]$Name, $Value) {
    [IO.File]::WriteAllText((Join-Path $OutputDirectory $Name), (ConvertTo-Json -InputObject $Value -Depth 12), [Text.UTF8Encoding]::new($false))
}

function Test-DrlBenchmarkSame($First, $Second) {
    return (ConvertTo-Json -InputObject $First -Depth 12 -Compress) -ceq (ConvertTo-Json -InputObject $Second -Depth 12 -Compress)
}

function Assert-DrlBenchmarkEvidence([string]$Class, [string]$LogPath, [datetime]$Since, [string]$MeasurementPath) {
    if ([IO.File]::GetLastWriteTimeUtc($LogPath) -lt $Since) { throw "Missing or stale Maven log for $Class." }
    $logText = [IO.File]::ReadAllText($LogPath) -replace '\x1b\[[0-9;]*m', ''
    $summaries = [regex]::Matches($logText, 'Tests run: \d+, Failures: \d+, Errors: \d+, Skipped: \d+[^\r\n]*')
    $className = [regex]::Escape($Class)
    $classRuns = 0
    $total = 0
    foreach ($line in $summaries) {
        if ($line.Value -cnotmatch '^Tests run: ([1-9]\d*), Failures: 0, Errors: 0, Skipped: 0\b') {
            throw "Zero, failed, erroneous or skipped tests in $LogPath."
        }
        $count = [int]$Matches[1]
        if ($line.Value -cmatch "-- in pbl6\.ctsv\.drl\.\w+\.$className\s*$") { $classRuns += $count }
        elseif ($line.Value -cmatch 'Skipped: 0\s*$') { $total = $count }
    }
    if ($classRuns -eq 0 -or $classRuns -ne $total) { throw "Missing or inconsistent Surefire summary for $Class." }
    if ($Class -eq 'DrlScoringBenchmarkValidation') { return }
    if ($Class -eq 'DrlRosterScaleBenchmark') {
        # Each of three semesters emits the whole-school read/save, three edits and the opening.
        $school = 'DRL-SCALE commit students=15000 classes=396 faculties=9 previewMs=\d+ compactMs=\d+ compactBytes=\d+ checkMs=\d+ saveMs=\d+ summaryMs=\d+ summaryBytes=\d+ assignmentsMs=\d+ assignmentsBytes=\d+ cohortMs=\d+ pageMs=\d+ lookupMs=\d+'
        $edit = 'DRL-EDIT added=\d+ removed=\d+ previewMs=\d+ commitMs=\d+'
        $open = 'DRL-SCALE commit smallMs=\d+ nearMs=\d+ openMs=\d+'
        if ($classRuns -ne 3 -or [regex]::Matches($logText, $school).Count -ne 3 -or
            [regex]::Matches($logText, $edit).Count -ne 9 -or [regex]::Matches($logText, $open).Count -ne 3) {
            throw 'Incomplete roster measurements in benchmark.log.'
        }
        return
    }
    if ([IO.File]::GetLastWriteTimeUtc($MeasurementPath) -lt $Since) { throw "Missing or stale measurements for $Class." }
    $report = ConvertFrom-Json -InputObject ([IO.File]::ReadAllText($MeasurementPath)) -NoEnumerate
    if ($Class -eq 'DrlScoringScaleBenchmark') {
        # Ten operations per combination, including the queued request crossing the deadline.
        $rows = $report.results
        if ($classRuns -ne 2 -or $rows.Count -ne 60) { throw 'Incomplete scoring measurements.' }
        $common = @('SELF_FIRST_DRAFT','SELF_REPLACE_DRAFT','SELF_TWO_TAB_REPLACE','SELF_CONFIRM_SAVED',
            'SELF_FIRST_DIRECT_CONFIRM','SELF_TWO_TAB_CONFIRM','CLASS_FIRST_SAVE','CLASS_REPLACE_SAVE','SELF_WAIT_PAST_DEADLINE')
        foreach ($workers in 1,10,50) {
            foreach ($topology in 'SAME_CLASS','DIFFERENT_CLASSES') {
                $close = if ($workers -gt 1 -and $topology -eq 'SAME_CLASS') { 'CLASS_CLOSE_SAME_CLASS_CONTENTION' } else { 'CLASS_CLOSE' }
                $operations = @($rows | Where-Object {
                    $_.workers -eq $workers -and $_.topology -ceq $topology -and $_.samples -gt 0 -and
                    $_.wallMs -gt 0 -and $_.unexpectedRejectedRequests -eq 0
                } | Select-Object -ExpandProperty operation -Unique)
                if (Compare-Object ($common + $close) $operations -CaseSensitive) {
                    throw "Incomplete scoring measurements for $workers workers in $topology."
                }
            }
        }
        return
    }
    if ($Class -ne 'DrlResultScaleBenchmark' -or $report -isnot [array] -or $report.Count -ne 4) {
        throw "Unexpected measurements for $Class."
    }
    foreach ($operation in 'personal','progress','class','semester') {
        $rows = @($report | Where-Object { $_.operation -ceq $operation })
        if ($rows.Count -ne 1 -or $rows[0].readers -ne 20 -or $rows[0].samples -ne 100 -or
            $rows[0].p95Nanos -le 0 -or $rows[0].p95Nanos -gt 2000000000 -or $rows[0].maxNanos -lt $rows[0].p95Nanos) {
            throw "Missing or invalid result measurements for $operation."
        }
    }
}

function Invoke-DrlBenchmarkMaven([string[]]$Arguments, [string]$LogName) {
    Push-Location $benchmarkRoot
    try {
        & $MavenExecutable -o -B -ntp @Arguments *> (Join-Path $OutputDirectory $LogName)
        return $LASTEXITCODE
    } finally { Pop-Location }
}

try {
    Save-DrlBenchmarkJson 'transport.json' (Test-DrlBenchmarkTransport)
    $metadata = Assert-DrlBenchmarkTarget
    Assert-DrlBenchmarkExclusive
    Save-DrlBenchmarkJson 'database-before.json' $metadata
    $baseline = Get-DrlBenchmarkBaseline
    Save-DrlBenchmarkJson 'baseline-before.json' $baseline
    $backupDirectory = Invoke-DrlBenchmarkSql 'master' "SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'));"
    if ([string]::IsNullOrWhiteSpace($backupDirectory)) { throw 'SQL Server did not return its default backup directory.' }
    $backupDirectory = [IO.Path]::GetFullPath($backupDirectory)
    $benchmarkBackupPath = [IO.Path]::GetFullPath((Join-Path $backupDirectory "drl-$task-$benchmarkRunId.bak"))
    if (-not $benchmarkBackupPath.StartsWith($backupDirectory.TrimEnd('\') + '\', [StringComparison]::OrdinalIgnoreCase)) { throw 'Backup path escaped the SQL Server backup directory.' }
    $backupSql = $benchmarkBackupPath.Replace("'", "''")
    Invoke-DrlBenchmarkSql 'master' "BACKUP DATABASE [ctsv_drl_fresh_test] TO DISK=N'$backupSql' WITH COPY_ONLY,CHECKSUM,INIT; RESTORE VERIFYONLY FROM DISK=N'$backupSql' WITH CHECKSUM;" | Out-Null
    $benchmarkVerified = $true
    $benchmarkResult.backupVerified = $true
    $benchmarkResult.backupPath = $benchmarkBackupPath
    Save-DrlBenchmarkJson 'run.json' $benchmarkResult
    $env:P00_SQL_PORT = [string]$benchmarkPort
    $env:PATH = (Join-Path $env:USERPROFILE '.m2/repository/com/microsoft/sqlserver/mssql-jdbc_auth/12.10.2.x64') + ';' + $env:PATH
    $measurementPath = Join-Path $OutputDirectory 'measurements.json'
    # Cover preflight by the same restore boundary, including an unexpected validation side effect.
    $benchmarkStarted = $true
    $benchmarkResult.preflightValidationExitCode = Invoke-DrlBenchmarkMaven @('-Ddrl.test.enabled=true','-Dtest=DrlScoringBenchmarkValidation','test') 'preflight-validation.log'
    $preflightBaseline = Get-DrlBenchmarkBaseline
    Save-DrlBenchmarkJson 'baseline-preflight.json' $preflightBaseline
    $benchmarkResult.preflightBaselineMatches = Test-DrlBenchmarkSame $baseline $preflightBaseline
    if (-not $benchmarkResult.preflightBaselineMatches) { throw 'Read-only preflight changed the test database. Benchmark has not started.' }
    if ($benchmarkResult.preflightValidationExitCode -ne 0) { throw 'Read-only preflight failed. Resolve pending migrations, checksum or mapping failures separately before benchmarking.' }
    Assert-DrlBenchmarkEvidence 'DrlScoringBenchmarkValidation' (Join-Path $OutputDirectory 'preflight-validation.log') $evidenceSince
    $benchmarkResult.benchmarkExitCode = Invoke-DrlBenchmarkMaven @('-Ddrl.test.enabled=true','-Ddrl.benchmark.commit=true','-Ddrl.benchmark.backup.verified=true',"-Ddrl.benchmark.output=$measurementPath","-Dtest=$testClass",'test') 'benchmark.log'
    if ($benchmarkResult.benchmarkExitCode -ne 0) { throw 'Benchmark failed. Partial measurements and Maven output have been retained.' }
    Assert-DrlBenchmarkEvidence $testClass (Join-Path $OutputDirectory 'benchmark.log') $evidenceSince $measurementPath
} catch {
    $benchmarkFailure = $_.Exception.Message
} finally {
    try {
        if ($benchmarkVerified -and $benchmarkStarted) {
            Assert-DrlBenchmarkTarget | Out-Null
            Assert-DrlBenchmarkExclusive
            $backupSql = $benchmarkBackupPath.Replace("'", "''")
            Invoke-DrlBenchmarkSql 'master' @"
ALTER DATABASE [ctsv_drl_fresh_test] SET SINGLE_USER WITH NO_WAIT;
BEGIN TRY
    RESTORE DATABASE [ctsv_drl_fresh_test] FROM DISK=N'$backupSql' WITH REPLACE,CHECKSUM,RECOVERY;
    ALTER DATABASE [ctsv_drl_fresh_test] SET MULTI_USER;
END TRY
BEGIN CATCH
    ALTER DATABASE [ctsv_drl_fresh_test] SET MULTI_USER;
    THROW;
END CATCH;
"@ | Out-Null
            $benchmarkResult.restored = $true
            $restored = Get-DrlBenchmarkBaseline
            Save-DrlBenchmarkJson 'baseline-restored.json' $restored
            $benchmarkResult.baselineMatches = Test-DrlBenchmarkSame $baseline $restored
            if (-not $benchmarkResult.baselineMatches) { throw 'Restored test database does not match its recorded baseline.' }
            try {
                $benchmarkResult.validationExitCode = Invoke-DrlBenchmarkMaven @('-Ddrl.test.enabled=true','-Dtest=DrlScoringBenchmarkValidation','test') 'restore-validation.log'
            } finally {
                $finalBaseline = Get-DrlBenchmarkBaseline
                Save-DrlBenchmarkJson 'baseline-final.json' $finalBaseline
                $benchmarkResult.finalBaselineMatches = Test-DrlBenchmarkSame $baseline $finalBaseline
            }
            if (-not $benchmarkResult.finalBaselineMatches) { throw 'Post-validation test database differs from its recorded baseline.' }
            if ($benchmarkResult.validationExitCode -ne 0) { throw 'Flyway/Hibernate validation after restore failed.' }
            Assert-DrlBenchmarkEvidence 'DrlScoringBenchmarkValidation' (Join-Path $OutputDirectory 'restore-validation.log') $evidenceSince
            Save-DrlBenchmarkJson 'database-after.json' (Assert-DrlBenchmarkTarget)
        }
    } catch {
        $benchmarkResult.restoreError = $_.Exception.Message
        if ($benchmarkFailure) { $benchmarkFailure += ' Restoration/verification also failed.' }
        else { $benchmarkFailure = $_.Exception.Message }
    }
    $benchmarkResult.finishedAt = [datetime]::UtcNow.ToString('o')
    $benchmarkResult.status = if ($benchmarkFailure) { 'FAIL' } else { 'PASS' }
    if ($benchmarkFailure) { $benchmarkResult.error = $benchmarkFailure }
    Save-DrlBenchmarkJson 'run.json' $benchmarkResult
    [Environment]::SetEnvironmentVariable('P00_SQL_PORT', $benchmarkSavedPort, 'Process')
    [Environment]::SetEnvironmentVariable('PATH', $benchmarkSavedPath, 'Process')
}
if ($benchmarkFailure) { throw $benchmarkFailure }
Write-Output "DRL-$task benchmark PASS. Test database restored and verified. Evidence $OutputDirectory"
