# Offline checks only. Runtime proof requires the D2 Integration SQL Server.
$ErrorActionPreference = 'Stop'
$schema = Get-Content "$PSScriptRoot/../../../daotao/src/main/resources/contracts/ct26-resources.json" -Raw | ConvertFrom-Json
$seed = Get-Content "$PSScriptRoot/seed.sql" -Raw
$delta = Get-Content "$PSScriptRoot/seed-delta.sql" -Raw
if ($schema.Count -ne 27) { throw 'Unexpected source contract' }
foreach ($sql in $seed, $delta) {
    foreach ($required in "DB_NAME() <> N'sis_demo'", "N'D2Synthetic'", "N'sis_migrate'", 'CHANGE_TRACKING_CURRENT_VERSION()', 'SET XACT_ABORT ON', 'BEGIN TRANSACTION', 'COMMIT TRANSACTION') {
        if (!$sql.Contains($required)) { throw "Missing $required" }
    }
    if ($sql -match '(?im)^\s*(USE|TRUNCATE|DELETE|MERGE|DROP|ALTER|EXEC)\b') { throw 'Unexpected write' }
}
foreach ($item in $schema) {
    $table = [regex]::Escape($item.table)
    if ($seed -notmatch "FROM dbo\.$table\b") { throw "Missing audit: $table" }
    $inserts = [regex]::Matches($seed,"INSERT dbo\.$table\(").Count
    if ($inserts -ne [int]($item.table -ne 'DanToc')) { throw "Unexpected writes: $table" }
    if ($item.table -notin 'DanToc','HocPhiNop') {
        if (!$seed.Contains("SET IDENTITY_INSERT dbo.$table ON;") -or !$seed.Contains("SET IDENTITY_INSERT dbo.$table OFF;")) { throw "Identity mismatch: $table" }
    }
}
if ($seed -match '(?im)^\s*UPDATE\b' -or [regex]::Matches($delta,'(?im)^\s*UPDATE dbo\.QuocTich\b').Count -ne 1) { throw 'Unexpected delta' }
'Seed contract checked for 27 resources and one delta'
