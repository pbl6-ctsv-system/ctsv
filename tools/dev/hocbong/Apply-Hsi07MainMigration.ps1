#requires -Version 7.0
[CmdletBinding()]param([ValidateSet('Test','Dev')][string]$Target='Test',[switch]$Apply)
# Exact main V66 gap only. Default read-only; never reset, repair, renumber or enable global outOfOrder.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot
if($Apply){
 $stateFile=Join-Path $taskHome 'processes.json'
 if(Test-Path -LiteralPath $stateFile){$state=Get-Content $stateFile -Raw|ConvertFrom-Json;foreach($p in @($state.Backend,$state.Frontend)){if($null -ne $p -and (Test-DevProcessIdentity $p (Get-DevProcess $p.Pid))){throw 'Stop owned DEV before applying the migration'}}}
}
$taskPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$taskDb=if($Target -eq 'Test'){'ctsv_hocbong_test'}else{'ctsv_dev'}
$taskOutput=Join-Path $taskRoot 'target/hsi07-main-tool';[void][IO.Directory]::CreateDirectory($taskOutput)
$taskCp=(Join-Path $taskRoot 'target/classes')+';'+(Get-Content (Join-Path $taskHome 'classpath.txt') -Raw).Trim()
$taskJdk='C:/Users/ADMIN/.jdks/ms-21.0.12.1/bin'
& (Join-Path $taskJdk 'javac.exe') -encoding UTF-8 -cp $taskCp -d $taskOutput (Join-Path $PSScriptRoot 'java/Hsi07MainMigration.java')
if($LASTEXITCODE -ne 0){throw 'Migration guard compilation failed'}
$taskOldPath=$env:Path
Push-Location $taskRoot
try{
 $env:Path=(Join-Path $env:USERPROFILE '.m2/repository/com/microsoft/sqlserver/mssql-jdbc_auth/12.10.2.x64')+';'+$env:Path
 $plan=@(& (Join-Path $taskJdk 'java.exe') -Xmx256m -cp ($taskOutput+';'+$taskCp) Hsi07MainMigration $Target plan ([string]$taskPort));$planExit=$LASTEXITCODE;$plan|ForEach-Object{Write-Output $_}
 if($planExit -ne 0){throw 'Migration plan guard failed'}
 if(-not $Apply -or @($plan|Where-Object{[string]$_ -like '*ALREADY_APPLIED:*'}).Count){return}
 # Java guard has verified ownership before backup or migration. Backup names are unique.
 $connection=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,$taskPort;Initial Catalog=$taskDb;Integrated Security=SSPI;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
 $connection.Open()
 try{
  $cmd=$connection.CreateCommand();$cmd.CommandTimeout=120;$cmd.CommandText="SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'))";$directory=[string]$cmd.ExecuteScalar()
  if(-not [IO.Path]::IsPathFullyQualified($directory)){throw 'Nonabsolute backup directory'}
  $backup=Join-Path $directory ($taskDb+'_before_hsi07_main66_'+[guid]::NewGuid().ToString('N')+'.bak')
  $cmd.CommandText='BACKUP DATABASE ['+$taskDb+'] TO DISK=@path WITH COPY_ONLY,CHECKSUM';[void]$cmd.Parameters.AddWithValue('@path',$backup);[void]$cmd.ExecuteNonQuery()
  $cmd.CommandText='RESTORE VERIFYONLY FROM DISK=@path WITH CHECKSUM';[void]$cmd.ExecuteNonQuery()
 }finally{$connection.Dispose()}
 & (Join-Path $taskJdk 'java.exe') -Xmx256m -cp ($taskOutput+';'+$taskCp) Hsi07MainMigration $Target apply ([string]$taskPort)
 if($LASTEXITCODE -ne 0){throw 'Migration failed; read actual state before any retry'}
 @{Task='HSI-07';Database=$taskDb;Version='66';Backup=$backup;BackupVerify='PASS';SourceMain='6245c07';Utc=[DateTimeOffset]::UtcNow.ToString('O');OutOfOrder='one invocation only';HistoryRewrite=$false}|ConvertTo-Json|Set-Content (Join-Path $taskRoot ('target/hsi07-main66-'+$taskDb+'.json'))
}finally{Pop-Location;$env:Path=$taskOldPath}
