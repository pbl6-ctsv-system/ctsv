#requires -Version 7.0
# Build the authorized SHCN change with installed Maven cache; no migration, provisioning or CA call.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$buildRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $buildRoot 'tools/dev/Dev.Common.ps1')
$buildHome=Get-DevHome $buildRoot;$buildConfig=Read-DevConfig $buildHome
if($buildConfig.Root -cne $buildRoot -or $buildConfig.BackendPort -ne 8443){throw 'Exact DEV checkout required'}
$buildJar=Join-Path $buildRoot 'target/ctsv-0.0.1-SNAPSHOT.jar'
$buildBackup=Join-Path $buildRoot ('target/shcn-faculty-report-pair/runtime-before-'+[datetime]::UtcNow.ToString('yyyyMMddTHHmmss')+'.jar')
$buildMaven=Join-Path $env:USERPROFILE '.m2/wrapper/dists/apache-maven-3.9.16-bin/5grr65jo27hi51sujmtcldfovl/apache-maven-3.9.16/bin/mvn.cmd'
if(-not (Test-Path -LiteralPath $buildMaven) -or -not (Test-Path -LiteralPath $buildJar)){throw 'Existing installed Maven 3.9.16 and DEV JAR required'}
$buildSourceBefore=Get-DevSourceHash $buildRoot
& (Join-Path $buildRoot 'dev.ps1') stop
if(-not $?){throw 'DEV stop failed'}
Copy-Item -LiteralPath $buildJar -Destination $buildBackup
$env:JAVA_HOME='C:/Program Files/Java/jdk-21';$env:PATH=$env:JAVA_HOME+'/bin;'+$env:PATH
$null=Set-DevEnvironment $buildHome $buildConfig
Push-Location $buildRoot
try{
 & $buildMaven -o "-Dmaven.repo.local=$env:USERPROFILE/.m2/repository" -B -ntp '-Dmaven.test.skip=true' package *> (Join-Path $buildHome 'logs/build.log')
 if($LASTEXITCODE -ne 0){throw 'DEV package failed; previous JAR backed up'}
 & $buildMaven -o "-Dmaven.repo.local=$env:USERPROFILE/.m2/repository" -B -ntp dependency:build-classpath "-Dmdep.outputFile=$buildHome/classpath.txt" *> (Join-Path $buildHome 'logs/classpath.log')
 if($LASTEXITCODE -ne 0){throw 'DEV dependency classpath failed'}
 $buildClasspath=(Join-Path $buildRoot 'target/classes')+';'+(Get-Content -LiteralPath (Join-Path $buildHome 'classpath.txt') -Raw).Trim()
 $buildArgs=Join-Path $buildHome 'javac.args'
 @('-encoding','UTF-8','-cp',('"'+(ConvertTo-DevProperty $buildClasspath)+'"'),'-d',('"'+(ConvertTo-DevProperty (Join-Path $buildHome 'classes'))+'"'),('"'+(ConvertTo-DevProperty (Join-Path $buildRoot 'tools/dev/java/pbl6/ctsv/auth/DevDatabase.java'))+'"'))|Set-Content -LiteralPath $buildArgs
 & javac.exe "@$buildArgs" *> (Join-Path $buildHome 'logs/dev-tool-compile.log')
 if($LASTEXITCODE -ne 0){throw 'DEV guard helper compilation failed'}
 $buildSourceAfter=Get-DevSourceHash $buildRoot;if($buildSourceBefore -cne $buildSourceAfter){throw 'Source changed during build; inspect before starting DEV'}
 $buildSourceAfter|Set-Content -LiteralPath (Join-Path $buildHome 'build-source.sha256')
 [ordered]@{BuiltUtc=[datetime]::UtcNow.ToString('o');SourceSha256=$buildSourceAfter;JarSha256=(Get-FileHash -LiteralPath $buildJar).Hash;Backup=$buildBackup;MigrationExecuted=$false}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $buildRoot 'target/shcn-faculty-report-pair/build.json') -Encoding utf8
}finally{Pop-Location}
& (Join-Path $buildRoot 'dev.ps1') start
if(-not $?){throw 'DEV launcher start failed; inspect logs'}
