#requires -Version 7
param([ValidateSet('start','stop','status')][string]$Action='status')
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../../..'))
Set-Location -LiteralPath $root
. ./tools/dev/Dev.Common.ps1
$devHome=Get-DevHome $root
$homeTask=Join-Path $devHome 'authz-clone-20261214'
[void][IO.Directory]::CreateDirectory($homeTask)
$stateFile=Join-Path $homeTask 'process.json'
$out=Join-Path $root 'docs/mghp/main-authz-sync-20261214'
if($Action -ne 'start'){
 if(!(Test-Path -LiteralPath $stateFile)){Write-Output 'Clone backend is not running.';exit}
 $saved=Get-Content -LiteralPath $stateFile -Raw|ConvertFrom-Json -AsHashtable
 $actual=Get-DevProcess $saved.Pid
 if(!(Test-DevProcessIdentity $saved $actual)){throw 'Clone process identity mismatch; refusing to stop an unrelated process'}
 if($Action -eq 'stop'){Stop-Process -Id $saved.Pid;Remove-Item -LiteralPath $stateFile;Write-Output 'Owned clone backend stopped.'}else{Write-Output "Clone backend PID $($saved.Pid), HTTPS 8445, database ctsv_authz_upgrade_test_20261214"}
 exit
}
if(Test-Path -LiteralPath $stateFile){throw 'Clone backend state exists; inspect status first'}
$config=Read-DevConfig $devHome
$cloud=Get-DevCloudinaryEnvironment $devHome
$ca=Get-DevCaEnvironment (Join-Path $env:LOCALAPPDATA 'CTSV/ca-dut')
Set-DevEnvironment $devHome $config $cloud
foreach($name in $cloud.Keys){[Environment]::SetEnvironmentVariable($name,$cloud[$name],'Process')}
foreach($name in $ca.Keys){[Environment]::SetEnvironmentVariable($name,$ca[$name],'Process')}
$source=[Data.SqlClient.SqlConnection]::new('Server=127.0.0.1,56826;Database=ctsv_authz_upgrade_test_20261214;Integrated Security=true;Encrypt=true;TrustServerCertificate=true;Connect Timeout=5')
$source.Open()
try{$q=$source.CreateCommand();$q.CommandText="SELECT IIF(DB_NAME()='ctsv_authz_upgrade_test_20261214' AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))='DEV2022' AND SUSER_SNAME(owner_sid)=ORIGINAL_LOGIN() AND (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name='ctsv_authz_upgrade_owner')='ctsv-authz-upgrade-20261214' AND (SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1)=99,1,0) FROM sys.databases WHERE database_id=DB_ID()";if($q.ExecuteScalar() -ne 1){throw 'Clone marker/owner/history mismatch'}}finally{$source.Dispose()}
if(Get-NetTCPConnection -LocalPort 8445 -State Listen -ErrorAction SilentlyContinue){throw 'Port 8445 already in use'}
$classpath=(Join-Path $root 'target/classes')+';'+(Get-Content -LiteralPath "$root/target/authz-sync-tools/classpath.txt" -Raw).Trim()
$argsPath=Join-Path $homeTask 'java.args'
$properties=[Uri]::new((Join-Path $devHome 'application-dev.properties')).AbsoluteUri
@('-Dspring.config.additional-location='+$properties,'-cp','"'+(ConvertTo-DevProperty $classpath)+'"','pbl6.ctsv.CtsvApplication','--spring.profiles.active=dev','--server.port=8445','--spring.datasource.url=jdbc:sqlserver://localhost:56826;databaseName=ctsv_authz_upgrade_test_20261214;integratedSecurity=true;encrypt=true;trustServerCertificate=true;loginTimeout=5;connectRetryCount=0','--spring.flyway.enabled=false','--spring.jpa.hibernate.ddl-auto=validate','--ctsv.mghp.signing.worker.enabled=false','--ctsv.mghp.signing.support.monitor.enabled=false','--ctsv.mghp.publication.worker.enabled=false','--ctsv.files.reconciliation.enabled=false')|Set-Content -LiteralPath $argsPath -Encoding utf8NoBOM
$process=Start-Process java.exe -ArgumentList "@$argsPath" -WorkingDirectory $root -WindowStyle Hidden -RedirectStandardOutput "$out/clone-backend.log" -RedirectStandardError "$out/clone-backend.err.log" -PassThru
Get-DevProcess $process.Id|ConvertTo-Json -Depth 5|Set-Content -LiteralPath $stateFile -Encoding utf8
Write-Output "Started owned clone backend PID $($process.Id), port 8445. Workers disabled; no migration/seed."
