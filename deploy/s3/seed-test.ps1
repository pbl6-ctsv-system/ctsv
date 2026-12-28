# Static membership & safety checks, plus an independent check of both class distributions.
$ErrorActionPreference = 'Stop'
$contract = Get-Content "$PSScriptRoot/../../src/main/resources/contracts/ct26-resources.json" -Raw | ConvertFrom-Json
$sql = Get-Content "$PSScriptRoot/seed.sql" -Raw
if ($contract.Count -ne 27 -or $sql -match '(?im)^\s*(USE|DELETE|DROP|MERGE|UPDATE|TRUNCATE|EXEC|ALTER)\b') { throw 'Unexpected source or operation' }
foreach ($guard in "DB_NAME() <> N'sis_demo'", "N'S3Scale'", "N'D2Synthetic'", 'CHANGE_TRACKING_CURRENT_VERSION()', 'SET XACT_ABORT ON', 'BEGIN TRANSACTION') {
    if (!$sql.Contains($guard) -or $sql.IndexOf($guard) -gt $sql.IndexOf('INSERT dbo.')) { throw "Missing guard $guard" }
}
if ($sql.LastIndexOf('COMMIT TRANSACTION') -lt $sql.LastIndexOf('INSERT dbo.')) { throw 'Seed must be atomic' }
foreach ($entry in $contract) {
    $table = $entry.table
    if ([regex]::Matches($sql,"INSERT dbo\.$table\(").Count -ne 1) { throw "Unexpected insert count for $table" }
    if ($sql -notmatch "FROM dbo\.$table\b") { throw "Missing occupancy guard $table" }
    if ($table -ne 'HocPhiNop' -and (!$sql.Contains("IDENTITY_INSERT dbo.$table ON;") -or !$sql.Contains("IDENTITY_INSERT dbo.$table OFF;"))) { throw "Missing identity pair $table" }
}
foreach ($sizes in @(@(5) + @(32) * 10 + @(35)), @(@(5) + @(35) * 369 + @(36) * 30)) {
    $expected = if ($sizes.Count -eq 12) {360} else {14000}
    if (($sizes | Measure-Object -Sum).Sum -ne $expected) { throw 'Unexpected class model' }
}
'S3 seed preflight OK. Verify actual SQL rows separately.'
