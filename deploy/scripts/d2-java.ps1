#requires -Version 7.4
param(
    [ValidateSet('small','large')][string]$S3Scale,
    [switch]$Restored,
    [Parameter(Mandatory)][ValidateSet('integration','standalone')][string]$Mode,
    [Parameter(Mandatory)][string]$Root,
    [Parameter(Mandatory)][ValidateSet('ctsv_demo','sis_demo')][string]$Database,
    [Parameter(Mandatory)][ValidateSet('migrate','validate','negative','hibernate','access','wrong-ca','wrong-name')][string]$Task
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
if ($Mode -eq 'standalone' -and ($Database -ne 'ctsv_demo' -or $Task -eq 'migrate')) { throw 'Wrong target' }
$prefix = $Database.Split('_')[0]
$repo = if ($prefix -eq 'ctsv') { 'ctsv' } else { 'daotao' }
$base = (Resolve-Path "$PSScriptRoot/../../../$repo").Path
$lib = "$base/target/d2-lib"
$probe = "$base/target/d2-probe"
$project = & "$PSScriptRoot/get-d2-project.ps1" -Mode $Mode -Root $Root -S3Scale $S3Scale -Restored:$Restored
if ($Restored) {
    if ($Task -notin 'validate','hibernate','access') { throw 'Validation only on restored D2' }
}
$network = "$($project)_data"
$docker = @('--context','desktop-linux')
$members = docker @docker network inspect --format '{{range .Containers}}{{.Name}} {{end}}' $network
if ($members.Trim() -ne "$project-sqlserver-1") { throw 'Expected dedicated SQL network' }
$role = if ($Task -in 'migrate','validate','negative') { 'migrate' } else { 'runtime' }
$runtime = (Resolve-Path "$Root/$Mode").Path
$trust = if ($Task -eq 'wrong-ca') { (Resolve-Path "$Root/standalone").Path } else { $runtime }
if ($Task -eq 'wrong-ca' -and $Mode -ne 'integration') { throw 'Run CA check in Integration' }
if (!(Test-Path $lib)) { New-Item -ItemType Directory -Path $lib | Out-Null }
$cp = (Get-Content -Raw "$base/target/d2-cp.txt").Trim().Split(';')
foreach ($jar in $cp) {
    if (![IO.Path]::IsPathFullyQualified($jar) -or !$jar.EndsWith('.jar')) { throw 'Invalid classpath' }
    $target = Join-Path $lib (Split-Path $jar -Leaf)
    if (!(Test-Path $target) -or (Get-FileHash $target).Hash -ne (Get-FileHash $jar).Hash) {
        Copy-Item -LiteralPath $jar -Destination $target
    }
}
if ((Get-ChildItem $lib -File).Count -ne $cp.Count) { throw 'Stale or duplicate runtime JARs' }
$java = 'eclipse-temurin@sha256:29a28010cbba870b62ada5c495c258393aef8476c9ba886059de4901024bbd6b'
$url = "jdbc:sqlserver://sqlserver:1433;databaseName=$Database;encrypt=true;trustServerCertificate=false;trustStore=/trust.p12;trustStoreType=PKCS12"
$opts = @('run','--rm','--pull=never','--network',$network,'--read-only','--tmpfs','/tmp:rw,nosuid,nodev,size=128m',
    '--env-file',"$runtime/$($prefix)_$role.env",'-e',"D2_URL=$url",
    '-v',"${lib}:/lib-d2:ro",'-v',"${probe}:/probe:ro",
    '-v',"$base/target/classes:/classes:ro",'-v',"$base/src/main/resources/db/migration:/migration:ro",
    '-v',"$trust/sql-trust.p12:/trust.p12:ro")
if ($Task -eq 'wrong-ca') {
    $env:D2_TRUST_PASSWORD = (Get-Content "$trust/ctsv_runtime.env" | Where-Object { $_ -match '^D2_TRUST_PASSWORD=' }).Split('=',2)[1]
    $opts += '-e','D2_TRUST_PASSWORD'
}
$opts += $java,'java','-cp','/probe:/classes:/lib-d2/*'
if ($Task -eq 'hibernate') { $opts += 'ValidateMappings',$Database }
elseif ($Restored -and $Database -eq 'sis_demo' -and $Task -eq 'access') { $opts += 'CheckAccess',$Database,'access-v6',$Mode }
elseif ($Task -in 'access','wrong-ca','wrong-name') { $opts += 'CheckAccess',$Database,$Task,$Mode }
else { $opts += 'Migrate',$Database,'/migration',$Task }
try { docker @docker @opts } finally { if ($Task -eq 'wrong-ca') { Remove-Item Env:D2_TRUST_PASSWORD } }
