#requires -Version 7.4
param([Parameter(Mandatory)][string]$BackupDirectory)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$docker = @('--context','desktop-linux')
$from = 'ctsv-d2-integration-sqlserver-1'
$to = 'ctsv-d2-standalone-sqlserver-1'
$dir = '/var/opt/mssql/backup'
if (![IO.Path]::IsPathFullyQualified($BackupDirectory) -or (Test-Path $BackupDirectory)) {
    throw 'Use a fresh absolute backup directory outside Git.'
}
& "$PSScriptRoot/check-d2-path.ps1" $BackupDirectory
foreach ($hostName in $from,$to) {
    $project = $hostName -replace '-sqlserver-1$',''
    $state = docker @docker inspect --format '{{index .Config.Labels "com.docker.compose.project"}} {{.State.Health.Status}} {{len .HostConfig.PortBindings}}' $hostName
    if ($state -ne "$project healthy 0") { throw 'Unexpected source or destination' }
}
$null = New-Item -ItemType Directory $BackupDirectory
foreach ($db in 'sis_demo','ctsv_demo') {
    $name = "$db.bak"
    $file = Join-Path $BackupDirectory $name
    docker @docker cp "${from}:$dir/$name" $file
    $hash = (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash
    $original = docker @docker exec $from sha256sum "$dir/$name"
    if ($original.Split(' ')[0] -ne $hash) { throw 'Backup copy mismatch' }
    "$hash  $name" | Add-Content -LiteralPath "$BackupDirectory/SHA256SUMS"
    if ($db -eq 'ctsv_demo') { $ctsvHash = $hash }
    Write-Output "$name bytes=$((Get-Item $file).Length) sha256=$hash"
}
docker @docker exec $to mkdir -p $dir
docker @docker exec $to test ! -e "$dir/ctsv_demo.bak"
docker @docker cp "$BackupDirectory/ctsv_demo.bak" "${to}:$dir/ctsv_demo.bak"
$restored = docker @docker exec $to sha256sum "$dir/ctsv_demo.bak"
if ($restored.Split(' ')[0] -ne $ctsvHash) { throw 'Staged CTSV checksum mismatch' }
