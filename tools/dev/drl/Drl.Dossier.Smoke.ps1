#requires -Version 7.0
[CmdletBinding()]
param(
    [ValidateSet('Check', 'Browser')][string]$Action = 'Check',
    [switch]$Resume
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../../..')).Path
. (Join-Path $root 'tools/dev/Dev.Common.ps1')
$devHome = Get-DevHome $root
$config = Read-DevConfig $devHome
if ($config.Root -cne $root) { throw 'DEV checkout root mismatch.' }
if ($Resume -and $Action -cne 'Browser') { throw 'Resume is only valid with Browser.' }

& (Join-Path $PSScriptRoot 'Drl.Dev.ps1') -Action CheckLauncher
& (Join-Path $PSScriptRoot 'Drl.Class.Smoke.ps1') -Action Check
if ($LASTEXITCODE -ne 0) { throw 'REAL source and school-round preflight failed.' }
$storage = Get-DevCloudinaryEnvironment $devHome
foreach ($name in @('CLOUDINARY_CLOUD_NAME', 'CLOUDINARY_API_KEY', 'CLOUDINARY_API_SECRET')) {
    if ([string]::IsNullOrWhiteSpace($storage[$name])) { throw 'Configure the real DEV private file store before the dossier smoke.' }
}
$storage.Clear()

$ledger = Get-Content -Raw -LiteralPath (Join-Path $devHome 'drl-class-smoke.json') | ConvertFrom-Json -AsHashtable
if ($ledger['version'] -ne 1 -or $ledger['root'] -cne $root -or $ledger['roundId'] -cne '10003' -or
    (@($ledger['classes'] | ForEach-Object {$_['classRoundId']} | Sort-Object) -join ',') -cne '10471,10472,10473' -or
    (@($ledger['ballots'] | ForEach-Object {$_['ballotId']} | Sort-Object) -join ',') -cne '28217,28218,28219,28220,28221') {
    throw 'The approved five-student DRL-109 fixture does not match this checkout.'
}
$personal = Get-Content -Raw -LiteralPath (Join-Path $devHome 'drl-personal-smoke.dpapi.json') | ConvertFrom-Json -AsHashtable
$advisor = Import-Clixml -LiteralPath (Join-Path $devHome 'drl105-advisor.clixml')
$personas = Import-Clixml -LiteralPath (Join-Path $devHome 'drl101-personas.clixml')
$manager = $personas['specialist']
$passwords = @{
    advisor = $advisor.GetNetworkCredential().Password
    manager = $manager.GetNetworkCredential().Password
    admin = Open-DevSecret $config.Accounts.admin.Password
    student = Open-DevSecret $config.Accounts.student.Password
}
$students = @()
foreach ($key in @('studentA', 'studentB')) {
    $record = $personal['profiles'][$key]
    $ballots = @($ledger['ballots'] | Where-Object {$_['studentId'] -ceq $record['profileId']})
    if ($ballots.Count -ne 1) { throw 'A saved leader no longer maps to one smoke ballot.' }
    $classes = @($ledger['classes'] | Where-Object {$_['evaluationClassId'] -ceq $ballots[0]['evaluationClassId']})
    if ($classes.Count -ne 1 -or $classes[0]['classRoundId'] -cnotin @('10471', '10472')) {
        throw 'A saved leader escaped the two approved closed classes.'
    }
    $students += @{key=$key;username=$record['username'];studentId=$record['profileId'];classRoundId=$classes[0]['classRoundId']}
    $passwords[$key] = Open-DevSecret $record['passwordProtected']
}
$manifest = @{
    version=1; action=$Action; resume=[bool]$Resume; root=$root
    origin=(Assert-DevLoopbackHttpsOrigin "https://127.0.0.1:$($config.FrontendPort)").GetLeftPart('Authority')
    backendOrigin=(Assert-DevLoopbackHttpsOrigin "https://127.0.0.1:$($config.BackendPort)").GetLeftPart('Authority')
    verifiedDatabase=@{instance='DEV2022';database='ctsv_dev'}
    roundId=$ledger['roundId'];roundCode='DRL-2520-M2';classes=$ledger['classes'];ballots=$ledger['ballots'];leaders=$students
    advisor=@{key='advisor';username=$advisor.UserName}; manager=@{key='manager';username=$manager.UserName}
    admin=@{key='admin';username=$config.Accounts.admin.Username};student=@{key='student';username=$config.Accounts.student.Username}
    outputDir=(Join-Path $root 'target/drl-110-dev-real')
}
$manifestPath = Join-Path $devHome 'drl-dossier-smoke-manifest.json'
[IO.File]::WriteAllText($manifestPath, (ConvertTo-Json -InputObject $manifest -Depth 12), [Text.UTF8Encoding]::new($false))
$saved = @{}
foreach ($name in @('CTSV_DRL_DOSSIER_DEV_MANIFEST', 'CTSV_DRL_DOSSIER_DEV_PASSWORDS', 'NODE_EXTRA_CA_CERTS')) {
    $saved[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
}
try {
    $env:CTSV_DRL_DOSSIER_DEV_MANIFEST = $manifestPath
    $env:CTSV_DRL_DOSSIER_DEV_PASSWORDS = ConvertTo-Json -InputObject $passwords -Compress
    $env:NODE_EXTRA_CA_CERTS = Join-Path $devHome 'https-cert.pem'
    Push-Location (Join-Path $root 'frontend')
    try { & node 'e2e/drl/dossier-dev.mjs'; $browserExit = $LASTEXITCODE } finally { Pop-Location }
    if ($browserExit -ne 0) { throw 'REAL dossier smoke failed. Inspect the sanitized report and private marker before a targeted resume.' }
} finally {
    foreach ($name in $saved.Keys) { [Environment]::SetEnvironmentVariable($name, $saved[$name], 'Process') }
    $passwords.Clear()
}
