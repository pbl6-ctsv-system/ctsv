#requires -Version 7.0
[CmdletBinding()]param()
# Expression SELECTs on the guarded existing test target; no fixture rows or data changes.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot
$taskPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$taskOutput=Join-Path $taskRoot 'target/hsi10-read-tool';[void][IO.Directory]::CreateDirectory($taskOutput)
$taskCp=(Join-Path $taskRoot 'target/classes')+';'+(Get-Content (Join-Path $taskHome 'classpath.txt') -Raw).Trim()
$taskJdk='C:/Users/ADMIN/.jdks/ms-21.0.12.1/bin';$taskOldPath=$env:Path
Push-Location $taskRoot
try{
 & (Join-Path $taskJdk 'javac.exe') -encoding UTF-8 -cp $taskCp -d $taskOutput (Join-Path $PSScriptRoot 'java/Hsi10RolloutCheck.java') (Join-Path $PSScriptRoot 'java/Hsi10FingerprintVerification.java')
 if($LASTEXITCODE -ne 0){throw 'Fingerprint verifier compilation failed'}
 $env:Path=(Join-Path $env:USERPROFILE '.m2/repository/com/microsoft/sqlserver/mssql-jdbc_auth/12.10.2.x64')+';'+$env:Path
 $lines=@(& (Join-Path $taskJdk 'java.exe') -Xmx256m -cp ($taskOutput+';'+$taskCp) Hsi10FingerprintVerification ([string]$taskPort));$result=$LASTEXITCODE
 if($result -ne 0){throw 'Fingerprint verification failed'}
 $payload=@($lines|Where-Object{[string]$_ -like 'HSI10_FINGERPRINT_JSON:*'});if($payload.Count -ne 1){throw 'Missing fingerprint test result'}
 $report=([string]$payload[0]).Substring('HSI10_FINGERPRINT_JSON:'.Length)|ConvertFrom-Json
 if($report.task -cne 'HSI-10' -or $report.database -cne 'ctsv_hocbong_test' -or $report.writes -ne 0 -or $report.passed.Count -ne 12){throw 'Unexpected fingerprint verification result'}
 $report|ConvertTo-Json -Depth 6|Set-Content (Join-Path $taskRoot 'target/hsi10-fingerprint-tests.json') -Encoding utf8
 "HSI10 fingerprint verification PASS: $($report.passed.Count) adversarial checks, SQL Server expression reads, writes0."
}finally{Pop-Location;$env:Path=$taskOldPath}
