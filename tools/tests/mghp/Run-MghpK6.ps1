#requires -Version 7.0
[CmdletBinding()]
param([Parameter(Mandatory)][ValidateSet('baseline','smoke','stress','spike')][string]$Mode,[Parameter(Mandatory)][string]$RunDirectory)
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$RunDirectory=[IO.Path]::GetFullPath($RunDirectory)
if(-not $RunDirectory.StartsWith('D:\ctsv-test-artifacts\mghp\',[StringComparison]::OrdinalIgnoreCase)){throw 'Invalid k6 run root'}
$run=Get-Content -Raw -LiteralPath (Join-Path $RunDirectory 'run.json')|ConvertFrom-Json
if($run.database -ne 'ctsv_mghp_quality_test'){throw 'Unapproved k6 database'}
$repoRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
$pwsh=(Get-Command pwsh).Source
$k6=(Get-Command k6).Source
$modes=if($Mode -eq 'baseline'){@('baseline-students','baseline-staff')}else{@($Mode)}
$results=@()
foreach($currentMode in $modes){
    if($currentMode -in @('stress','spike') -and -not (Test-Path -LiteralPath (Join-Path $RunDirectory 'k6/locked-targets.json'))){throw 'Run and analyze role baselines, then lock RPS targets before the official load'}
    & $pwsh -NoProfile -File (Join-Path $PSScriptRoot 'Initialize-QualityDatabase.ps1') -Action RestoreBaseline -RunDirectory $RunDirectory
    if($LASTEXITCODE -ne 0){throw 'Cannot restore the guarded quality baseline'}
    $directory=Join-Path $RunDirectory ('k6/'+$currentMode+'-'+[DateTime]::UtcNow.ToString('yyyyMMdd-HHmmssfff'))
    New-Item -ItemType Directory -Path $directory -Force|Out-Null
    $env:MGHP_QUALITY_LOAD_DIR=$directory
    $env:MGHP_QUALITY_LOAD_MODE=$currentMode
    $env:MGHP_QUALITY_PASSWORD='Quality!'+[Guid]::NewGuid().ToString('N')
    $env:MGHP_QUALITY_PDF=Join-Path $RunDirectory 'data/mau-hoc-phi.pdf'
    if(-not (Test-Path -LiteralPath $env:MGHP_QUALITY_PDF)){
        New-Item -ItemType Directory -Path (Split-Path $env:MGHP_QUALITY_PDF) -Force|Out-Null
        Copy-Item -LiteralPath 'C:\Users\USER\Downloads\hoc phi hoc ky I nam hoc 2026 - 2027 cho sinh vien he dao tao chinh quy (2).pdf' -Destination $env:MGHP_QUALITY_PDF
    }
    $backend=Start-Process -FilePath $pwsh -WindowStyle Hidden -PassThru -WorkingDirectory $repoRoot -ArgumentList @('-NoProfile','-File',(Join-Path $PSScriptRoot 'Run-MghpTests.ps1'),'-Suite','LoadServer','-RunDirectory',$RunDirectory) -RedirectStandardOutput (Join-Path $directory 'server-wrapper.stdout.log') -RedirectStandardError (Join-Path $directory 'server-wrapper.stderr.log')
    $readyPath=Join-Path $directory 'ready.json'
    $ready=$null;$load=$null;$monitor=$null;$exitCode=1
    try {
        $deadline=[DateTime]::UtcNow.AddMinutes(8)
        while(-not (Test-Path -LiteralPath $readyPath)){
            if($backend.HasExited){throw 'The isolated backend failed before readiness; inspect its task log'}
            if([DateTime]::UtcNow -gt $deadline){throw 'The isolated backend readiness timed out'}
            Start-Sleep -Seconds 2
        }
        $ready=Get-Content -Raw -LiteralPath $readyPath|ConvertFrom-Json
        if($ready.database -ne 'ctsv_mghp_quality_test' -or $ready.cloudinary -ne 'REAL' -or $ready.mode -ne $currentMode){throw 'Readiness did not match the requested REAL quality workload'}
        $start=[DateTime]::UtcNow
        $load=Start-Process -FilePath $k6 -WindowStyle Hidden -PassThru -WorkingDirectory $repoRoot -ArgumentList @('run','--out',('csv='+(Join-Path $directory 'metrics.csv')),'--log-format','raw',(Join-Path $PSScriptRoot 'k6/workflow.js')) -RedirectStandardOutput (Join-Path $directory 'k6.stdout.log') -RedirectStandardError (Join-Path $directory 'k6.stderr.log')
        $monitor=Start-Process -FilePath $pwsh -WindowStyle Hidden -PassThru -ArgumentList @('-NoProfile','-File',(Join-Path $PSScriptRoot 'Watch-MghpResources.ps1'),'-Directory',$directory,'-BackendPid',$ready.backendPid,'-K6Pid',$load.Id) -RedirectStandardOutput (Join-Path $directory 'monitor.stdout.log') -RedirectStandardError (Join-Path $directory 'monitor.stderr.log')
        @{utc=$start.ToString('o');mode=$currentMode;k6Pid=$load.Id;backendPid=$ready.backendPid;database=$ready.database;loadWindowSeconds=(@{stress=900;spike=600;'baseline-students'=90;'baseline-staff'=120;smoke=90}[$currentMode]);services=@{cloudinary='REAL';ca='NOT_USED'}}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $directory 'execution.json')
        Write-Output "Running k6 $currentMode on ctsv_mghp_quality_test. Artifacts: $directory"
        $deadline=[DateTime]::UtcNow.AddMinutes(43)
        while(-not $load.HasExited){
            if($backend.HasExited){Stop-Process -Id $load.Id -ErrorAction SilentlyContinue;throw 'The task backend exited during k6'}
            if([DateTime]::UtcNow -gt $deadline){Stop-Process -Id $load.Id -ErrorAction SilentlyContinue;throw 'Bounded load timeout'}
            Start-Sleep -Seconds 3
        }
        $load.WaitForExit();$exitCode=$load.ExitCode
    }
    finally {
        if($ready){@{profile=$ready.profile;k6Exit=$exitCode}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $directory 'finished.json')}
        New-Item -ItemType File -Path (Join-Path $directory 'stop-monitor') -Force|Out-Null
        if($monitor){$monitor.WaitForExit(15000)|Out-Null}
        if($ready){$backend.WaitForExit(90000)|Out-Null}
        Remove-Item Env:MGHP_QUALITY_PASSWORD -ErrorAction SilentlyContinue
    }
    if(-not $backend.HasExited){throw 'The isolated backend did not stop after its completion signal; do not restore the DB'}
    $entry=@{mode=$currentMode;k6Exit=$exitCode;backendExit=$backend.ExitCode;directory=$directory;utc=[DateTime]::UtcNow.ToString('o')}
    $results+=$entry
    $entry|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $directory 'result.json')
    Write-Output ($entry|ConvertTo-Json -Compress)
    if($exitCode -ne 0 -or $backend.ExitCode -ne 0){throw 'k6 or persisted business invariants failed; see the preserved artifact directory'}
}
$results|ConvertTo-Json -Depth 5|Set-Content -LiteralPath (Join-Path $RunDirectory ('k6/'+$Mode+'-result.json'))
