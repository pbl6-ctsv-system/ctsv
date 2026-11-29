param([ValidateSet('ctsv_v40_clone_20261128','ctsv_dev')][string]$Database='ctsv_v40_clone_20261128',[ValidateSet('check','apply','verify')][string]$Action='check',[switch]$Compile)
$ErrorActionPreference='Stop'
. ./tools/dev/Dev.Common.ps1
$taskRoot=(Get-Location).Path;$taskDevHome=Get-DevHome $taskRoot
$env:P00_SQL_PORT=[string](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$env:PATH=(Join-Path $env:USERPROFILE '.m2/repository/com/microsoft/sqlserver/mssql-jdbc_auth/12.10.2.x64')+';'+$env:PATH
$taskClassPath=(Get-Content (Join-Path $taskDevHome 'classpath.txt') -Raw).Trim()
if($Compile){& javac.exe -encoding UTF-8 -cp $taskClassPath -d $PSScriptRoot (Join-Path $PSScriptRoot 'V40Reconcile.java');if($LASTEXITCODE -ne 0){throw 'Helper compile failed'}}
& java.exe -cp ($PSScriptRoot+';'+$taskClassPath) V40Reconcile $Database $Action
if($LASTEXITCODE -ne 0){throw 'Reconciliation failed; inspect evidence before any retry. No fallback/repair.'}
