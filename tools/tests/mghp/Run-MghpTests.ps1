#requires -Version 7.0
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateSet('Unit','Schema','IntegrationCore','IntegrationFaults','IntegrationRecovery','CloudinaryReal','IntegrationExternalReal','LoadServer','K6Baseline','K6Stress','K6Spike')][string]$Suite,
    [string]$RunDirectory,
    [int]$SqlPort = 61730
)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$repoRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
if (-not $RunDirectory) {
    $RunDirectory = Join-Path 'D:\ctsv-test-artifacts\mghp' ('quality-' + [DateTime]::UtcNow.ToString('yyyyMMdd-HHmmss'))
}
$RunDirectory = [IO.Path]::GetFullPath($RunDirectory)
if (-not $RunDirectory.StartsWith('D:\ctsv-test-artifacts\mghp\', [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Report/temp output must stay inside the owner-approved D: artifact directory'
}
New-Item -ItemType Directory -Path $RunDirectory,(Join-Path $RunDirectory 'tmp') -Force | Out-Null
$env:MGHP_QUALITY_RUN_DIR = $RunDirectory
$env:MGHP_QUALITY_SQL_PORT = [string]$SqlPort
if ($Suite -in @('K6Baseline','K6Stress','K6Spike')) {
    $loadMode = @{K6Baseline='baseline';K6Stress='stress';K6Spike='spike'}[$Suite]
    & (Get-Command pwsh).Source -NoProfile -File (Join-Path $PSScriptRoot 'Run-MghpK6.ps1') -Mode $loadMode -RunDirectory $RunDirectory
    exit $LASTEXITCODE
}
$nativeFolder = Join-Path $env:USERPROFILE '.m2/repository/com/microsoft/sqlserver/mssql-jdbc_auth/12.10.2.x64'
if (-not (Test-Path -LiteralPath (Join-Path $nativeFolder 'mssql-jdbc_auth-12.10.2.x64.dll'))) {
    throw 'The matching SQL JDBC integrated-auth library is not available'
}
$vmArguments = '-Xmx1536m -Djava.library.path=' + $nativeFolder + ' -Djava.io.tmpdir=' + (Join-Path $RunDirectory 'tmp')
$mavenArguments = @('--no-transfer-progress', '-Dmghp.quality.enabled=true', "-DargLine=$vmArguments", "-Djava.io.tmpdir=$RunDirectory\tmp")
if ($Suite -in @('CloudinaryReal','IntegrationExternalReal','IntegrationRecovery','LoadServer')) {
    . (Join-Path $repoRoot 'tools/dev/Dev.Common.ps1')
    $credentialHome = Get-DevHome $repoRoot
    $cloud = Get-DevCloudinaryEnvironment $credentialHome
    foreach ($key in @('CLOUDINARY_CLOUD_NAME','CLOUDINARY_API_KEY','CLOUDINARY_API_SECRET','CLOUDINARY_FOLDER','CLOUDINARY_FOLDER_MODE')) {
        if ([string]::IsNullOrWhiteSpace($cloud[$key])) { throw 'Cloudinary REAL configuration is incomplete; no mock fallback' }
        [Environment]::SetEnvironmentVariable($key,$cloud[$key],'Process')
    }
    $env:CLOUDINARY_FOLDER = $env:CLOUDINARY_FOLDER.TrimEnd('/') + '/mghp-quality/' + (Split-Path $RunDirectory -Leaf)
    $sampleSource = 'C:\Users\USER\Downloads\hoc phi hoc ky I nam hoc 2026 - 2027 cho sinh vien he dao tao chinh quy (2).pdf'
    $sampleDirectory = Join-Path $RunDirectory 'data'
    New-Item -ItemType Directory -Path $sampleDirectory -Force | Out-Null
    $env:MGHP_QUALITY_PDF = Join-Path $sampleDirectory 'mau-hoc-phi.pdf'
    if (-not (Test-Path -LiteralPath $env:MGHP_QUALITY_PDF)) { Copy-Item -LiteralPath $sampleSource -Destination $env:MGHP_QUALITY_PDF }
    if ((Get-FileHash -LiteralPath $sampleSource).Hash -ne (Get-FileHash -LiteralPath $env:MGHP_QUALITY_PDF).Hash) { throw 'The D: PDF does not match the user sample' }
    $mavenArguments += '-Dmghp.quality.storage-real=true'
    if ($Suite -eq 'IntegrationExternalReal') {
        $ca = Get-DevCaEnvironment (Join-Path $env:LOCALAPPDATA 'CTSV/ca-dut')
        foreach ($key in @('CA_DUT_URL','CA_DUT_CLIENT_ID','CA_DUT_CLIENT_SECRET')) {
            if ([string]::IsNullOrWhiteSpace($ca[$key])) { throw 'CA REAL configuration is incomplete; no mock fallback' }
            [Environment]::SetEnvironmentVariable($key,$ca[$key],'Process')
        }
        $mavenArguments += '-Dmghp.quality.ca-real=true'
    }
}
Push-Location $repoRoot
try {
    switch ($Suite) {
        'Unit' {
            $classes = @(rg --files src/test/java/pbl6/ctsv/mghp -g '*Test.java' | ForEach-Object {
                ($_ -replace '^src[\\/]test[\\/]java[\\/]','' -replace '\.java$','') -replace '[\\/]','.'
            })
            if ($classes.Count -eq 0) { throw 'No MGHP unit tests discovered' }
            $mavenArguments += @("-Dtest=$($classes -join ',')", 'test')
        }
        'Schema' { $mavenArguments += @('test-compile', 'failsafe:integration-test', 'failsafe:verify', '-Dit.test=MghpQualitySchemaIT') }
        'IntegrationCore' { $mavenArguments += @('test-compile', 'failsafe:integration-test', 'failsafe:verify', '-Dit.test=MghpQualityHttpIT') }
        'IntegrationFaults' { $mavenArguments += @('test-compile', 'failsafe:integration-test', 'failsafe:verify', '-Dit.test=MghpQualityFaultIT#faultsNeverRepeatAnUnknownSignatureOrAdvanceWithoutStoredOutput') }
        'IntegrationRecovery' { $mavenArguments += @('test-compile', 'failsafe:integration-test', 'failsafe:verify', '-Dit.test=MghpQualityRecoveryIT#completesTheRemainingFiniteWorkflowWithoutChangingPerformanceEvidence') }
        'CloudinaryReal' { $mavenArguments += @('test-compile', 'failsafe:integration-test', 'failsafe:verify', '-Dit.test=MghpQualityHttpIT#A01_realHibernateAndDatabaseTargetAreValidated+A03_A04_allNineProfilesSubmitThroughRealHttpWithoutAStudyProcess') }
        'IntegrationExternalReal' { $mavenArguments += @('test-compile', 'failsafe:integration-test', 'failsafe:verify', '-Dit.test=MghpQualityHttpIT') }
        'LoadServer' { $mavenArguments += @('test-compile', 'failsafe:integration-test', 'failsafe:verify', '-Dit.test=MghpQualityLoadIT#serveLoad') }
        default { throw "Suite $Suite is not implemented yet; no operation was started" }
    }
    # Never run unfiltered `verify`: legacy IT helpers still refer to other task DBs.
    $attempt = [DateTime]::UtcNow.ToString('yyyyMMdd-HHmmssfff')
    $log = Join-Path $RunDirectory ($Suite + '-' + $attempt + '.log')
    [ordered]@{suite=$Suite;log=$log;state='RUNNING'} | ConvertTo-Json |
        Set-Content -LiteralPath (Join-Path $RunDirectory ($Suite + '-current.json')) -Encoding utf8
    $started = [DateTime]::UtcNow
    & (Join-Path $repoRoot 'mvnw.cmd') @mavenArguments *> $log
    $result = $LASTEXITCODE
    Get-Content -LiteralPath $log -Tail 28
    $reportDirectory = if ($Suite -eq 'Unit') { 'target/surefire-reports' } else { 'target/failsafe-reports' }
    $reports = Join-Path $RunDirectory ($Suite + '-reports-' + $attempt)
    New-Item -ItemType Directory -Path $reports -Force | Out-Null
    $executed = 0; $failed = 0; $errors = 0; $skipped = 0
    if (Test-Path -LiteralPath $reportDirectory) {
        Get-ChildItem -LiteralPath $reportDirectory -File | Where-Object {$_.LastWriteTimeUtc -ge $started} | Copy-Item -Destination $reports
        $freshReports = @(Get-ChildItem -LiteralPath $reports -Filter 'TEST-*.xml' -File |
            Where-Object { $_.LastWriteTimeUtc -ge $started })
        foreach ($freshReport in $freshReports) {
            [xml]$report = Get-Content -LiteralPath $freshReport.FullName -Raw
            $executed += [int]$report.testsuite.tests
            $failed += [int]$report.testsuite.failures
            $errors += [int]$report.testsuite.errors
            $skipped += [int]$report.testsuite.skipped
            if ([int]$report.testsuite.failures -gt 0 -or [int]$report.testsuite.errors -gt 0 -or [int]$report.testsuite.skipped -gt 0) {
                $result = 1
            }
        }
    }
    if ($result -eq 0 -and $executed -eq 0) { throw 'No fresh test executions; refusing a false PASS' }
    [ordered]@{suite=$Suite;exitCode=$result;tests=$executed;failures=$failed;errors=$errors;skipped=$skipped;utc=[DateTime]::UtcNow.ToString('o');database='ctsv_mghp_quality_test';log=$log;reports=$reports} |
        ConvertTo-Json | Set-Content -LiteralPath (Join-Path $RunDirectory ($Suite + '-result.json')) -Encoding utf8
    exit $result
}
finally { Pop-Location }
