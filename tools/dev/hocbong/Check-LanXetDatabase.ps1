#requires -Version 7.0
[CmdletBinding()]param([ValidateSet('Test','Dev')][string]$Target='Test',[ValidateSet('Guard','Main','Capture','Verify')][string]$Mode='Guard',[switch]$Backup)
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot
$taskPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$taskOutput=Join-Path $taskRoot 'target/t051-read-tool';[void][IO.Directory]::CreateDirectory($taskOutput)
$taskCp=(Join-Path $taskRoot 'target/classes')+';'+(Get-Content (Join-Path $taskHome 'classpath.txt') -Raw).Trim()
$taskJdk='C:/Users/ADMIN/.jdks/ms-21.0.12.1/bin';$taskOldPath=$env:Path
Push-Location $taskRoot
try{
 & (Join-Path $taskJdk 'javac.exe') -encoding UTF-8 -cp $taskCp -d $taskOutput (Join-Path $PSScriptRoot 'java/Hsi10RolloutCheck.java') (Join-Path $PSScriptRoot 'java/QuyDatabaseCheck.java') (Join-Path $PSScriptRoot 'java/LanXetDatabaseCheck.java')
 if($LASTEXITCODE -ne 0){throw 'Read guard compilation failed'}
 $env:Path=(Join-Path $env:USERPROFILE '.m2/repository/com/microsoft/sqlserver/mssql-jdbc_auth/12.10.2.x64')+';'+$env:Path
 & (Join-Path $taskJdk 'java.exe') -Xmx256m -cp ($taskOutput+';'+$taskCp) LanXetDatabaseCheck $Target $Mode ([string]$taskPort)
 if($LASTEXITCODE -ne 0){throw 'Guard/checkpoint failed; no backup requested'}
 if($Backup){
  if($Mode -ne 'Guard'){throw 'Backup only follows Guard mode'}
  $taskDb=if($Target -eq 'Test'){'ctsv_hocbong_test'}else{'ctsv_dev'}
  $connection=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,$taskPort;Initial Catalog=$taskDb;Integrated Security=SSPI;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
  try{
   $connection.Open();$cmd=$connection.CreateCommand();$cmd.CommandTimeout=120;$cmd.CommandText="SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'))";$directory=[string]$cmd.ExecuteScalar()
   if(-not [IO.Path]::IsPathFullyQualified($directory)){throw 'Nonabsolute backup directory'}
   $backupPath=Join-Path $directory ($taskDb+'_before_t051_'+[guid]::NewGuid().ToString('N')+'.bak')
   $cmd.CommandText='BACKUP DATABASE ['+$taskDb+'] TO DISK=@path WITH COPY_ONLY,CHECKSUM';[void]$cmd.Parameters.AddWithValue('@path',$backupPath);[void]$cmd.ExecuteNonQuery()
   $cmd.CommandText='RESTORE VERIFYONLY FROM DISK=@path WITH CHECKSUM';[void]$cmd.ExecuteNonQuery()
   @{Task='T05.1';Database=$taskDb;Backup=$backupPath;Verify='PASS';Utc=[DateTimeOffset]::UtcNow.ToString('O')}|ConvertTo-Json|Set-Content (Join-Path $taskRoot ('target/t051-'+$Target.ToLowerInvariant()+'-backup.json'))
   "T05.1 $taskDb COPY_ONLY/CHECKSUM backup + VERIFYONLY PASS"
  }finally{$connection.Dispose()}
 }
}finally{Pop-Location;$env:Path=$taskOldPath}
