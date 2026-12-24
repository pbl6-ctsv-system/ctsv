#requires -Version 7.0
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

# Load only the artifact reader. Never invoke the runner, Maven or SQL Server.
$runner = Join-Path $PSScriptRoot 'Drl.Benchmark.ps1'
$tokens = $parseErrors = $null
$ast = [System.Management.Automation.Language.Parser]::ParseFile($runner, [ref]$tokens, [ref]$parseErrors)
if ($parseErrors.Count) { throw "Cannot parse benchmark runner: $parseErrors" }
$reader = $ast.EndBlock.Statements | Where-Object {
    $_ -is [System.Management.Automation.Language.FunctionDefinitionAst] -and $_.Name -eq 'Assert-DrlBenchmarkEvidence'
}
if (-not $reader) { throw 'Benchmark runner has no evidence check.' }
. ([scriptblock]::Create($reader.Extent.Text))

$log = New-TemporaryFile
$json = New-TemporaryFile
$since = [datetime]::UtcNow.AddMinutes(-1)
$passed = 0
function Test-Evidence([string]$Name, [string]$Class, [string]$Text, [bool]$Expected) {
    [IO.File]::WriteAllText($log.FullName, $Text)
    $failure = $null
    try { Assert-DrlBenchmarkEvidence $Class $log.FullName $since $json.FullName }
    catch { $failure = $_.Exception.Message }
    if ($Expected -ne ($null -eq $failure)) { throw "FAIL $Name. $failure" }
    $script:passed++
    Write-Output "PASS $Name"
}

try {
    $validation = 'DrlScoringBenchmarkValidation'
    $summary = '[INFO] Tests run: 1, Failures: 0, Errors: 0, Skipped: 0'
    $valid = "$summary, Time elapsed: 1 s -- in pbl6.ctsv.drl.classroom.$validation`n$summary"
    Test-Evidence 'validation ran' $validation $valid $true
    Test-Evidence 'no summary' $validation '[INFO] BUILD SUCCESS' $false
    Test-Evidence 'zero tests' $validation ($valid.Replace('run: 1', 'run: 0')) $false
    foreach ($counter in 'Failures', 'Errors', 'Skipped') {
        Test-Evidence $counter $validation ($valid.Replace("${counter}: 0", "${counter}: 1")) $false
    }
    Test-Evidence 'wrong class' $validation ($valid.Replace($validation, 'SomeOtherTest')) $false
    Test-Evidence 'failed aggregate' $validation ($valid + "`n" + $summary.Replace('Errors: 0', 'Errors: 1')) $false
    Test-Evidence 'missing final summary' $validation ($valid.Split("`n")[0]) $false
    $since = [datetime]::UtcNow.AddMinutes(1)
    Test-Evidence 'stale log' $validation $valid $false
    $since = [datetime]::UtcNow.AddMinutes(-1)

    $roster = 'DrlRosterScaleBenchmark'
    $rosterLog = $valid.Replace("classroom.$validation", "roster.$roster").Replace('run: 1', 'run: 3')
    $round = @'
DRL-SCALE commit students=15000 classes=396 faculties=9 previewMs=1 compactMs=2 compactBytes=3 checkMs=1 saveMs=8 summaryMs=2 summaryBytes=3 assignmentsMs=1 assignmentsBytes=3 cohortMs=1 pageMs=1 lookupMs=1
DRL-EDIT added=0 removed=20 previewMs=1 commitMs=2
DRL-EDIT added=0 removed=50 previewMs=1 commitMs=2
DRL-EDIT added=50 removed=0 previewMs=1 commitMs=2
DRL-SCALE commit smallMs=1 nearMs=2 openMs=3
'@
    $rosterData = ("$round`n" * 3) + $rosterLog
    Test-Evidence 'three roster rounds, no JSON' $roster $rosterData $true
    Test-Evidence 'missing roster round' $roster ("$round`n$round`n$rosterLog") $false
    Test-Evidence 'missing open timing' $roster ($rosterData.Replace('openMs=3', '')) $false
    Test-Evidence 'missing edit timing' $roster ($rosterData.Replace('commitMs=2', '')) $false

    $scoring = 'DrlScoringScaleBenchmark'
    $scoringLog = $valid.Replace($validation, $scoring).Replace('run: 1', 'run: 2')
    [IO.File]::WriteAllText($json.FullName, '{"results":[]}')
    Test-Evidence 'empty scoring report' $scoring $scoringLog $false
    $rows = foreach ($workers in 1,10,50) {
        foreach ($topology in 'SAME_CLASS','DIFFERENT_CLASSES') {
            foreach ($operation in 'SELF_FIRST_DRAFT','SELF_REPLACE_DRAFT','SELF_TWO_TAB_REPLACE','SELF_CONFIRM_SAVED',
                'SELF_FIRST_DIRECT_CONFIRM','SELF_TWO_TAB_CONFIRM','CLASS_FIRST_SAVE','CLASS_REPLACE_SAVE',
                'CLASS_CLOSE','SELF_WAIT_PAST_DEADLINE') {
                if ($operation -eq 'CLASS_CLOSE' -and $workers -gt 1 -and $topology -eq 'SAME_CLASS') {
                    $operation = 'CLASS_CLOSE_SAME_CLASS_CONTENTION'
                }
                @{workers=$workers; topology=$topology; operation=$operation; samples=20; unexpectedRejectedRequests=0; wallMs=10}
            }
        }
    }
    [IO.File]::WriteAllText($json.FullName, (ConvertTo-Json @{results=$rows}))
    Test-Evidence 'scoring matrix' $scoring $scoringLog $true
    $rows[0].operation = 'UNKNOWN'
    [IO.File]::WriteAllText($json.FullName, (ConvertTo-Json @{results=$rows}))
    Test-Evidence 'missing scoring operation' $scoring $scoringLog $false
    $rows[0].operation = 'SELF_FIRST_DRAFT'
    [IO.File]::WriteAllText($json.FullName, (ConvertTo-Json @{results=$rows}))
    Test-Evidence 'partial scoring suite' $scoring ($scoringLog.Replace('run: 2', 'run: 1')) $false
    [IO.File]::WriteAllText($json.FullName, (ConvertTo-Json @{results=$rows[0..58]}))
    Test-Evidence 'partial scoring report' $scoring $scoringLog $false

    $results = 'DrlResultScaleBenchmark'
    $resultsLog = $valid.Replace($validation, $results)
    Test-Evidence 'wrong scenario JSON' $results $resultsLog $false
    $reads = foreach ($operation in 'personal','progress','class','semester') {
        @{operation=$operation; readers=20; samples=100; p95Nanos=1000; maxNanos=2000}
    }
    [IO.File]::WriteAllText($json.FullName, (ConvertTo-Json $reads))
    Test-Evidence 'four result measurements' $results $resultsLog $true
    [IO.File]::SetLastWriteTimeUtc($json.FullName, $since.AddMinutes(-1))
    Test-Evidence 'stale report' $results $resultsLog $false
    $reads[3].operation = 'personal'
    [IO.File]::WriteAllText($json.FullName, (ConvertTo-Json $reads))
    Test-Evidence 'duplicate instead of semester' $results $resultsLog $false
    [IO.File]::WriteAllText($json.FullName, '[')
    Test-Evidence 'truncated JSON' $results $resultsLog $false
    [IO.File]::Delete($json.FullName)
    Test-Evidence 'missing report' $results $resultsLog $false
} finally {
    [IO.File]::Delete($log.FullName)
    [IO.File]::Delete($json.FullName)
}
Write-Output "PASS $passed offline benchmark evidence checks"
