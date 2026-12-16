$ErrorActionPreference='Stop'
. "$PSScriptRoot/Dev.Common.ps1"
. "$PSScriptRoot/Sync.Common.ps1"
$passed=0
function Check($ok,$message){if(-not $ok){throw $message};$script:passed++}
Check ((Get-SyncJdbcUrl 56826 sis_dev) -match 'databaseName=sis_dev;') 'Dedicated SIS dev target'
Check ((Get-SyncJdbcUrl 56826 ctsv_dev) -eq (Get-DevJdbcUrl 56826)) 'Existing CTSV dev target'
foreach($db in @('sis_sync_test','ctsv_sync_test','sis_test_20261111','ctsv_test_20261111','master','other')){
    $blocked=$false;try{Get-SyncJdbcUrl 56826 $db|Out-Null}catch{$blocked=$true}
    Check $blocked "Reject non-dev database $db"
}
Check ((Get-SyncEndpoint 'https://127.0.0.1:9443' units) -eq 'https://127.0.0.1:9443/api/dao-tao/don-vi') 'Units approved path'
Check ((Get-SyncEndpoint 'https://127.0.0.1:9443' ethnicities) -eq 'https://127.0.0.1:9443/api/dao-tao/dan-toc') 'DanToc approved path'
$blocked=$false;try{Get-SyncEndpoint 'http://127.0.0.1:9443' units|Out-Null}catch{$blocked=$true}
Check $blocked 'No TLS downgrade'
$blocked=$false;try{Get-SyncEndpoint 'https://untrusted.example' units|Out-Null}catch{$blocked=$true}
Check $blocked 'Loopback-only dev origin'
$contract=(Get-Content -Raw -LiteralPath "$PSScriptRoot/../../src/main/resources/contracts/ct26-resources.json"|ConvertFrom-Json)|ForEach-Object{$_.resource}
$devResources=Get-SyncDevResources
Check ($devResources.Count -eq 26) 'DEV allow-list exposes all 26 canonical resources'
Check (@(Compare-Object -ReferenceObject ($contract|Sort-Object) -DifferenceObject ($devResources|Sort-Object)).Count -eq 0) 'DEV allow-list matches ct26-resources.json exactly'
$config=Get-Content -Raw -LiteralPath "$PSScriptRoot/Sync.Common.ps1"
Check ($config.Contains('sis.ct26.service-resources.ctsv=$allowResources')) 'One explicit CT-26 allow-list from Get-SyncDevResources'
Check ($config -notmatch 'sis\.units\.|slice-a\.enabled') 'No other exporter'
$migrationProbe=Join-Path ([IO.Path]::GetTempPath()) ('ctsv-sync-migration-'+[guid]::NewGuid().ToString('N'))
try{
    $sourceProbe=Join-Path $migrationProbe 'src/main/resources/db/migration'
    $targetProbe=Join-Path $migrationProbe 'target/classes/db/migration'
    [void](New-Item -ItemType Directory -Path $sourceProbe,$targetProbe -Force)
    [IO.File]::WriteAllText((Join-Path $sourceProbe 'V99__current.sql'),'SOURCE')
    [IO.File]::WriteAllText((Join-Path $targetProbe 'V99__current.sql'),'CURRENT BUILD')
    [IO.File]::WriteAllText((Join-Path $targetProbe 'V99__old_name.sql'),'STALE BUILD')
    [IO.File]::WriteAllText((Join-Path $targetProbe 'notes.txt'),'KEEP')
    Remove-DevStaleMigrationCopies $migrationProbe | Out-Null
    Check (-not (Test-Path -LiteralPath (Join-Path $targetProbe 'V99__old_name.sql'))) 'Remove renamed migration build copy before packaging'
    Check (([IO.File]::ReadAllText((Join-Path $sourceProbe 'V99__current.sql')) -eq 'SOURCE') -and
        ([IO.File]::ReadAllText((Join-Path $targetProbe 'V99__current.sql')) -eq 'CURRENT BUILD') -and
        (Test-Path -LiteralPath (Join-Path $targetProbe 'notes.txt'))) 'Preserve source, current build copies and non-SQL files'
    Remove-Item -LiteralPath (Join-Path $sourceProbe 'V99__current.sql')
    $blocked=$false;try{Remove-DevStaleMigrationCopies $migrationProbe}catch{$blocked=$true}
    Check ($blocked -and (Test-Path -LiteralPath (Join-Path $targetProbe 'V99__current.sql'))) 'Empty source inventory cannot delete build migrations'
}finally{
    if(Test-Path -LiteralPath $migrationProbe){
        $resolvedProbe=(Resolve-Path -LiteralPath $migrationProbe).Path
        if($resolvedProbe -ne [IO.Path]::GetFullPath($migrationProbe)){throw 'Unexpected migration probe cleanup path'}
        Remove-Item -LiteralPath $resolvedProbe -Recurse
    }
}
Write-Output "Sync tools checks: $passed PASS"
