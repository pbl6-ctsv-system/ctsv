#requires -Version 7.0
[CmdletBinding()]param([ValidateSet('Test','Dev')][string]$Target='Test',[switch]$Apply)
# Only main3fa3ff0's exact V60/61; default plan only. Never changes checksums or application flags.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot
if($Apply -and $Target -eq 'Dev'){
 $stateFile=Join-Path $taskHome 'processes.json'
 if(Test-Path -LiteralPath $stateFile){$state=Get-Content $stateFile -Raw|ConvertFrom-Json;foreach($p in @($state.Backend,$state.Frontend)){if($null -ne $p -and (Test-DevProcessIdentity $p (Get-DevProcess $p.Pid))){throw 'Stop owned DEV before applying main migrations'}}}
}
$taskDatabase=if($Target -eq 'Test'){'ctsv_hocbong_test'}else{'ctsv_dev'}
$taskProperty=if($Target -eq 'Test'){'hoc_bong_test_owner'}else{'ctsv_dev_owner'}
$taskMarker=if($Target -eq 'Test'){'ctsv-hoc-bong-t01-20261119'}else{'ctsv-local-dev-v1'}
$taskPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$taskConnection=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,$taskPort;Initial Catalog=$taskDatabase;Integrated Security=SSPI;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
$taskConnection.Open()
try{
 $cmd=$taskConnection.CreateCommand();$cmd.CommandTimeout=60
 $cmd.CommandText="SELECT CASE WHEN DB_NAME()=@db AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND SUSER_SNAME(owner_sid)=ORIGINAL_LOGIN() AND compatibility_level=160 AND collation_name=N'Vietnamese_100_CI_AS_SC' AND (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=@property)=@marker THEN 1 ELSE 0 END FROM sys.databases WHERE database_id=DB_ID()"
 foreach($v in @{db=$taskDatabase;property=$taskProperty;marker=$taskMarker}.GetEnumerator()){[void]$cmd.Parameters.AddWithValue('@'+$v.Key,$v.Value)}
 if([int]$cmd.ExecuteScalar() -ne 1){throw 'Wrong DB/owner/marker/options'};$cmd.Parameters.Clear()
 # Application of main is permitted only after the separately audited version reconciliation.
 $cmd.CommandText="SELECT COUNT(*) FROM sys.extended_properties WHERE class=0 AND name=N'hocbong_hsi_migration_renumber_20261202'"
 if([int]$cmd.ExecuteScalar() -ne 1){throw 'Missing HSI history reconciliation audit'}
 $cp=(Join-Path $taskRoot 'target/classes')+';'+(Get-Content (Join-Path $taskHome 'classpath.txt') -Raw).Trim()
 $output=Join-Path $taskRoot 'target/hsi-main-tool';[void][IO.Directory]::CreateDirectory($output)
 $javac=(Get-Command javac.exe -ErrorAction Stop).Source;$java=(Get-Command java.exe -ErrorAction Stop).Source
 & $javac -encoding UTF-8 -cp $cp -d $output (Join-Path $PSScriptRoot 'java/HsiMainMigrations.java')
 if($LASTEXITCODE -ne 0){throw 'Compile failed'}
 $oldPath=$env:Path
 try{
  $env:Path=(Join-Path $env:USERPROFILE '.m2/repository/com/microsoft/sqlserver/mssql-jdbc_auth/12.10.2.x64')+';'+$env:Path
  $planOutput=@(& $java -Xmx256m -cp ($output+';'+$cp) HsiMainMigrations $Target plan ([string]$taskPort))
  $planExit=$LASTEXITCODE;$planOutput|ForEach-Object{Write-Output $_}
  if($planExit -ne 0){throw 'Main migration plan guard failed'}
  if(@($planOutput|Where-Object{[string]$_ -like 'HSI MAIN ALREADY_APPLIED:*'}).Count){return}
  if(-not $Apply){return}
  $cmd.CommandText="SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'))";$backupDirectory=[string]$cmd.ExecuteScalar()
  if(-not[IO.Path]::IsPathFullyQualified($backupDirectory)){throw 'Nonabsolute backup path'}
  $backup=Join-Path $backupDirectory ($taskDatabase+'_before_main_60_61_'+[guid]::NewGuid().ToString('N')+'.bak')
  $cmd.CommandText='BACKUP DATABASE ['+$taskDatabase+'] TO DISK=@path WITH COPY_ONLY,CHECKSUM';[void]$cmd.Parameters.AddWithValue('@path',$backup);[void]$cmd.ExecuteNonQuery()
  $cmd.CommandText='RESTORE VERIFYONLY FROM DISK=@path WITH CHECKSUM';[void]$cmd.ExecuteNonQuery();$cmd.Parameters.Clear()
  & $java -Xmx256m -cp ($output+';'+$cp) HsiMainMigrations $Target apply ([string]$taskPort)
  if($LASTEXITCODE -ne 0){throw 'Main upgrade failed; inspect applied state before retry'}
  @{Database=$taskDatabase;Backup=$backup;Versions=@('60','61');SourceMain='3fa3ff0';Utc=[DateTimeOffset]::UtcNow.ToString('O');PreservedPriorHistoryRows=62;OutOfOrderScope='this invocation only'}|ConvertTo-Json|Set-Content (Join-Path $taskRoot ('target/hsi-main-upgrade-'+$taskDatabase+'.json'))
 }finally{$env:Path=$oldPath}
}finally{$taskConnection.Dispose()}
