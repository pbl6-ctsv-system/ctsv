#requires -Version 7
param([ValidateSet('97','98','99')][string]$Target='97',[ValidateSet('migrate','schema','catalog','ownership')][string]$Action='migrate')
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../../..'))
Set-Location -LiteralPath $root
. ./tools/dev/Dev.Common.ps1
$devHome=Get-DevHome $root
$config=Read-DevConfig $devHome
Set-DevEnvironment $devHome $config @{}
$out=Join-Path $root 'docs/mghp/main-authz-sync-20261214'
$tools=Join-Path $root 'target/authz-sync-tools'
[void][IO.Directory]::CreateDirectory($tools)
& ./mvnw.cmd -q dependency:build-classpath "-Dmdep.outputFile=$tools/classpath.txt" *> "$out/classpath.log"
if($LASTEXITCODE -ne 0){throw "Classpath failed; inspect $out/classpath.log"}
$classpath=(Join-Path $root 'target/classes')+';'+(Get-Content -LiteralPath "$tools/classpath.txt" -Raw).Trim()
& javac.exe -encoding UTF-8 -cp $classpath -d $tools (Join-Path $PSScriptRoot 'UpgradeAuthz.java') (Join-Path $PSScriptRoot 'SchemaProbe.java') (Join-Path $PSScriptRoot 'CatalogProbe.java') (Join-Path $PSScriptRoot 'OwnershipProbe.java')
if($LASTEXITCODE -ne 0){throw 'Upgrade helper compile failed'}
$log=if($Action -eq 'schema'){"$out/clone-schema.log"}elseif($Action -eq 'catalog'){"$out/clone-catalog.log"}elseif($Action -eq 'ownership'){"$out/clone-ownership.log"}else{"$out/clone-migrate-v$Target.log"}
if($Action -eq 'schema'){& java.exe -cp ($tools+';'+$classpath) SchemaProbe *> $log}
elseif($Action -eq 'catalog'){& java.exe -cp ($tools+';'+$classpath) CatalogProbe *> $log}
elseif($Action -eq 'ownership'){& java.exe -cp ($tools+';'+$classpath) OwnershipProbe *> $log}
else{& java.exe -cp ($tools+';'+$classpath) UpgradeAuthz $Target *> $log}
$result=$LASTEXITCODE
Get-Content -LiteralPath $log -Tail 28
if($result -ne 0){throw 'Clone validation/migration failed; DEV untouched'}
