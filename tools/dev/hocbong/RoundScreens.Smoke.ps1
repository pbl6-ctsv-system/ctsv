#requires -Version 7.0
# Read-only desktop smoke through the owned daily launcher. No seed, DB connection or run/fund write.
[CmdletBinding()]param()
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot;$config=Read-DevConfig $taskHome
if([IO.Path]::GetFullPath($config.Root) -cne $taskRoot){throw 'Daily DEV checkout/database mismatch'}
$taskPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$jdbc=Get-DevJdbcUrl $taskPort
$configured=@(Get-Content (Join-Path $taskHome 'application-dev.properties')|Where-Object{$_ -like 'spring.datasource.url=*'})
if($configured.Count -ne 1 -or $configured[0] -cne ('spring.datasource.url='+$jdbc)){throw 'Daily DEV database mismatch'}
$state=Get-Content (Join-Path $taskHome 'processes.json') -Raw|ConvertFrom-Json
if(-not $state.Backend.Command.Contains('--spring.datasource.url='+$jdbc)){throw 'Running backend database mismatch'}
foreach($p in @($state.Backend,$state.Frontend)){if(-not(Test-DevProcessIdentity $p (Get-DevProcess $p.Pid))){throw 'Owned daily launcher required'}}
if((Get-Content (Join-Path $taskHome 'build-source.sha256') -Raw).Trim() -cne (Get-DevSourceHash $taskRoot)){throw 'Source/JAR mismatch'}
$names=@('CTSV_HB_DEV_ACCOUNTS','CTSV_FRONTEND_ORIGIN','NODE_EXTRA_CA_CERTS','NODE_TLS_REJECT_UNAUTHORIZED','DEBUG','NODE_DEBUG','PWDEBUG');$previous=@{};$accounts=@{}
foreach($n in $names){$previous[$n]=[Environment]::GetEnvironmentVariable($n,'Process')}
try{
 foreach($role in @('specialist','student')){$a=$config.Accounts.$role;$accounts[$role]=@{username=$a.Username;password=(Open-DevSecret $a.Password)}}
 $env:CTSV_HB_DEV_ACCOUNTS=$accounts|ConvertTo-Json -Compress;$env:CTSV_FRONTEND_ORIGIN='https://127.0.0.1:'+$config.FrontendPort
 $env:NODE_EXTRA_CA_CERTS=Join-Path $taskHome 'https-cert.pem';$env:NODE_TLS_REJECT_UNAUTHORIZED='1';$env:DEBUG=$null;$env:NODE_DEBUG=$null;$env:PWDEBUG=$null
 Push-Location (Join-Path $taskRoot 'frontend/e2e');try{& node hocbong-round-screens-dev.mjs;if($LASTEXITCODE -ne 0){throw 'Round screens DEV browser did not pass'}}finally{Pop-Location}
}finally{foreach($n in $names){[Environment]::SetEnvironmentVariable($n,$previous[$n],'Process')};$accounts.Clear()}
