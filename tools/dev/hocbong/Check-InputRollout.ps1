#requires -Version 7.0
[CmdletBinding()]param([ValidateSet('Test','Dev')][string]$Target='Test',[ValidateSet('Inspect','Capture','Verify')][string]$Mode='Inspect')
# SQL is read-only in all modes. Capture/Verify use only an owned local target report; never reset its baseline.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot
$taskBaseline=Join-Path $taskRoot ('target/hsi10-'+$Target.ToLowerInvariant()+'-baseline-v3.json')
if($Mode -eq 'Capture' -and (Test-Path -LiteralPath $taskBaseline)){throw 'Do not overwrite an existing preservation baseline'}
if($Mode -eq 'Verify' -and -not(Test-Path -LiteralPath $taskBaseline)){throw 'Missing captured baseline'}
$taskPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$taskOutput=Join-Path $taskRoot 'target/hsi10-read-tool';[void][IO.Directory]::CreateDirectory($taskOutput)
$taskCp=(Join-Path $taskRoot 'target/classes')+';'+(Get-Content (Join-Path $taskHome 'classpath.txt') -Raw).Trim()
$taskJdk='C:/Users/ADMIN/.jdks/ms-21.0.12.1/bin';$taskOldPath=$env:Path
Push-Location $taskRoot
try{
 & (Join-Path $taskJdk 'javac.exe') -encoding UTF-8 -cp $taskCp -d $taskOutput (Join-Path $PSScriptRoot 'java/Hsi10RolloutCheck.java')
 if($LASTEXITCODE -ne 0){throw 'Read guard compilation failed'}
 $env:Path=(Join-Path $env:USERPROFILE '.m2/repository/com/microsoft/sqlserver/mssql-jdbc_auth/12.10.2.x64')+';'+$env:Path
 $lines=@(& (Join-Path $taskJdk 'java.exe') -Xmx256m -cp ($taskOutput+';'+$taskCp) Hsi10RolloutCheck $Target ([string]$taskPort));$result=$LASTEXITCODE
 if($result -ne 0){throw 'Read-only rollout check failed; no DB changes requested'}
 $payload=@($lines|Where-Object{[string]$_ -like 'HSI10_RESULT_JSON:*'})
 if($payload.Count -ne 1){throw 'Missing/ambiguous rollout result'}
 $report=([string]$payload[0]).Substring('HSI10_RESULT_JSON:'.Length)|ConvertFrom-Json -AsHashtable
 if($report.task -cne 'HSI-10' -or $report.database -cne $(if($Target -eq 'Test'){'ctsv_hocbong_test'}else{'ctsv_dev'})){throw 'Unexpected report target'}
 if($Mode -eq 'Capture'){$report|ConvertTo-Json -Depth 15|Set-Content -LiteralPath $taskBaseline -Encoding utf8}
 if($Mode -eq 'Verify'){
  $before=Get-Content -LiteralPath $taskBaseline -Raw|ConvertFrom-Json -AsHashtable
  if(($before|ConvertTo-Json -Depth 15 -Compress) -cne ($report|ConvertTo-Json -Depth 15 -Compress)){throw 'Source/JAR/history/protected data/FK/trigger inventory changed; inspect before any write'}
 }
 $report|ConvertTo-Json -Depth 15|Set-Content (Join-Path $taskRoot ('target/hsi10-'+$Target.ToLowerInvariant()+'-latest-v3.json')) -Encoding utf8
 [pscustomobject]@{Target=$report.database;Mode=$Mode;Guard='PASS';Migrations=$report.historyCount;Flyway=$report.flyway;JarSqlBytes=$report.jarSqlBytes;ProtectedTables=$report.protectedProjections.Count;StableAuthTables=$report.stableAuth.Count;Fingerprint=$report.fingerprintFormat;LegacyFKs=$report.legacyForeignKeys.Count;LegacyTriggers=$report.legacyTriggers.Count}|ConvertTo-Json -Compress
}finally{Pop-Location;$env:Path=$taskOldPath}
