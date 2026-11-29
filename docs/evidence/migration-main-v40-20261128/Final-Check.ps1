$ErrorActionPreference='Stop'
. ./tools/dev/Dev.Common.ps1
$taskRoot=(Get-Location).Path;$taskDevHome=Get-DevHome $taskRoot
$actual=Get-DevSourceHash $taskRoot;$built=(Get-Content (Join-Path $taskDevHome 'build-source.sha256') -Raw).Trim();if($actual -ne $built){throw 'Source/build mismatch'}
$jar=Get-ChildItem -LiteralPath (Join-Path $taskRoot 'target') -Filter '*.jar'|Where-Object {$_.Name -notmatch 'original'}|Select-Object -First 1
if(-not $jar){throw 'Executable JAR missing'}
$zip=[IO.Compression.ZipFile]::OpenRead($jar.FullName)
try{
 $entries=@($zip.Entries|Where-Object {$_.FullName -match '^BOOT-INF/classes/db/migration/V[0-9]+__.*\.sql$'})
 if($entries.Count -ne 40){throw "JAR must have40migration files: $($entries.Count)"}
 $versions=@{};foreach($entry in $entries){$v=[regex]::Match($entry.Name,'^V([0-9]+)__').Groups[1].Value;if($versions.ContainsKey($v)){throw 'Duplicate JAR version'};$versions[$v]=$true
  $inputStream=$entry.Open();$memory=[IO.MemoryStream]::new();try{$inputStream.CopyTo($memory);$sha=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($memory.ToArray()))}finally{$inputStream.Dispose();$memory.Dispose()}
  if($sha -ne (Get-FileHash -LiteralPath (Join-Path $taskRoot ('src/main/resources/db/migration/'+$entry.Name))).Hash){throw 'JAR/source SQL bytes differ'}
 }
}finally{$zip.Dispose()}
$config=Read-DevConfig $taskDevHome;Set-DevEnvironment $taskDevHome $config;Invoke-DevDatabase $taskRoot $taskDevHome check $config
Copy-Item -LiteralPath (Join-Path $taskDevHome 'logs/db-check.log') -Destination (Join-Path $PSScriptRoot 'launcher-final-validate.log')
$startup=Select-String -LiteralPath (Join-Path $taskDevHome 'logs/backend.log') -Pattern 'Initialized JPA EntityManagerFactory|Started CtsvApplication'
if($startup.Count -lt 2){throw 'Hibernate/backend startup evidence missing'}
$startup.Line|Set-Content -LiteralPath (Join-Path $PSScriptRoot 'hibernate-startup.txt')
@{sourceBuildMatch=$true;jarSqlByteMatches=40;distinctJarVersions=40;normalValidate=$true;hibernateStarted=$true}|ConvertTo-Json|Set-Content (Join-Path $PSScriptRoot 'final-build-db-check.json')
Write-Output 'Final PASS: source/build hash;40JAR SQL byte matches;Flyway normal validate;Hibernate/backend started.'
