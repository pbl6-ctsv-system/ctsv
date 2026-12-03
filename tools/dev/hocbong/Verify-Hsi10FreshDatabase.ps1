#requires -Version 7.0
[CmdletBinding()]param([switch]$ApplyMigrations)
# Exact fresh target only. No CREATE DATABASE here; prepare requires explicit owner authorization.
# Default verifies existing initialized target. -ApplyMigrations refuses any nonempty target.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot
$taskPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$taskOutput=Join-Path $taskRoot 'target/hsi10-fresh-tool';[void][IO.Directory]::CreateDirectory($taskOutput)
$taskCp=(Join-Path $taskRoot 'target/classes')+';'+(Get-Content (Join-Path $taskHome 'classpath.txt') -Raw).Trim()
$taskJdk='C:/Users/ADMIN/.jdks/ms-21.0.12.1/bin';$taskOldPath=$env:Path
$taskMode=if($ApplyMigrations){'fresh'}else{'verify'}
$taskReport=Join-Path $taskRoot ('target/hsi10-fresh-'+$taskMode+'.json')
if($ApplyMigrations -and (Test-Path -LiteralPath $taskReport)){throw 'Do not overwrite original fresh execution report; default verification does not rerun migrations'}
Push-Location $taskRoot
try{
 & (Join-Path $taskJdk 'javac.exe') -encoding UTF-8 -cp $taskCp -d $taskOutput (Join-Path $PSScriptRoot 'java/Hsi10FreshVerification.java')
 if($LASTEXITCODE -ne 0){throw 'Fresh verifier compilation failed'}
 $env:Path=(Join-Path $env:USERPROFILE '.m2/repository/com/microsoft/sqlserver/mssql-jdbc_auth/12.10.2.x64')+';'+$env:Path
 $lines=@(& (Join-Path $taskJdk 'java.exe') -Xmx384m -cp ($taskOutput+';'+$taskCp) Hsi10FreshVerification $taskMode ([string]$taskPort));$result=$LASTEXITCODE
 foreach($line in $lines){if([string]$line -notlike 'HSI10_FRESH_JSON:*'){Write-Output $line}}
 if($result -ne 0){throw 'Fresh verification failed; inspect actual state, never reset/repair/retry migrations blindly'}
 $payload=@($lines|Where-Object{[string]$_ -like 'HSI10_FRESH_JSON:*'});if($payload.Count -ne 1){throw 'Missing/ambiguous fresh result'}
 $report=([string]$payload[0]).Substring('HSI10_FRESH_JSON:'.Length)|ConvertFrom-Json
 if($report.database -cne 'ctsv_hocbong_hsi10_fresh_test' -or $report.task -cne 'HSI-10' -or $report.mode -cne $taskMode){throw 'Unexpected fresh result'}
 $report|ConvertTo-Json -Depth 8|Set-Content -LiteralPath $taskReport -Encoding utf8
 "HSI10 $taskMode PASS: initialTables=$($report.checks.initialUserTables), executed=$($report.checks.migrationsExecuted), history67, Foundation/HB Hibernate validate; schema/domain/group/legacy guards verified."
}finally{Pop-Location;$env:Path=$taskOldPath}
