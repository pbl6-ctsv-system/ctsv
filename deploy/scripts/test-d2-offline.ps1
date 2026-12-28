#requires -Version 7.0
# No daemon, database, application profile or credentials required.
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
$sql = (Resolve-Path "$PSScriptRoot/../sql").Path
$ctsv = (Resolve-Path "$PSScriptRoot/../..").Path
$sis = (Resolve-Path "$ctsv/../daotao").Path
foreach ($name in 'D2_USER','D2_PASSWORD','D2_TRUST_PASSWORD','D2_URL') {
    if (Test-Path "Env:$name") { throw "Use a clean shell without $name" }
}
foreach ($root in $ctsv,$sis) {
    $db = if ($root -eq $ctsv) { 'ctsv_demo' } else { 'sis_demo' }
    $other = if ($root -eq $ctsv) { $sis } else { $ctsv }
    $output = Join-Path $root 'target/d2-probe'
    $cp = (Get-Content -Raw -LiteralPath "$root/target/d2-cp.txt").Trim()
    $sources = Get-ChildItem -LiteralPath $sql -Filter '*.java' | ForEach-Object FullName
    javac --release 21 -proc:none -cp $cp -d $output @sources
    if ($LASTEXITCODE) { throw "Compilation failed for $db" }
    $path = $output, "$root/target/classes", $cp -join [IO.Path]::PathSeparator
    $dir = "$root/src/main/resources/db/migration"
    java -cp $path Migrate $db $dir manifest
    if ($LASTEXITCODE) { throw "Manifest rejected for $db" }
    java -cp $path Migrate $db "$other/src/main/resources/db/migration" manifest *> $null
    if ($LASTEXITCODE -ne 1) { throw 'Accepted crossed migrations' }
    java -cp $path Migrate wrong_db $dir manifest *> $null
    if ($LASTEXITCODE -ne 1) { throw 'Accepted wrong database' }
    java -cp $path Migrate $db $dir migrate *> $null
    if ($LASTEXITCODE -ne 1) { throw 'Expected rejection without a login' }
    java -cp $path ValidateMappings wrong_db *> $null
    if ($LASTEXITCODE -ne 2) { throw 'Expected rejection of unknown schema' }
    Write-Output "$db offline checks passed (5 cases)"
}
