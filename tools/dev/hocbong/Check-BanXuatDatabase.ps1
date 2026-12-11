#requires -Version 7.0
[CmdletBinding()]param([ValidateSet('Test','Dev','Pipeline')][string]$Target='Test',[ValidateSet('Guard','Capture','Verify')][string]$Mode='Guard',[switch]$Backup)
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot
$taskPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$taskOutput=Join-Path $taskRoot 'target/t091a-read-tool';[void][IO.Directory]::CreateDirectory($taskOutput)
$taskCp=(Join-Path $taskRoot 'target/classes')+';'+(Get-Content (Join-Path $taskHome 'classpath.txt') -Raw).Trim()
$taskJdk='C:/Users/ADMIN/.jdks/ms-21.0.12.1/bin';$taskOldPath=$env:Path
Push-Location $taskRoot
try{
 & (Join-Path $taskJdk 'javac.exe') -encoding UTF-8 -cp $taskCp -d $taskOutput (Join-Path $PSScriptRoot 'java/Hsi10RolloutCheck.java') (Join-Path $PSScriptRoot 'java/QuyDatabaseCheck.java') (Join-Path $PSScriptRoot 'java/BanXuatDatabaseCheck.java')
 if($LASTEXITCODE -ne 0){throw 'Read guard compilation failed'}
 $env:Path=(Join-Path $env:USERPROFILE '.m2/repository/com/microsoft/sqlserver/mssql-jdbc_auth/12.10.2.x64')+';'+$env:Path
 & (Join-Path $taskJdk 'java.exe') -Xmx256m -cp ($taskOutput+';'+$taskCp) BanXuatDatabaseCheck $Target $Mode ([string]$taskPort)
 if($LASTEXITCODE -ne 0){throw 'Guard/preservation check failed'}
 if($Backup){
  if($Mode -ne 'Guard'){throw 'Backup only follows Guard mode'}
  $taskDb=switch($Target){'Test'{'ctsv_hocbong_test'}'Dev'{'ctsv_dev'}'Pipeline'{'ctsv_hocbong_pipeline_test'}}
  $taskConnection=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,$taskPort;Initial Catalog=$taskDb;Integrated Security=SSPI;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
  try{
   $taskConnection.Open();$taskCommand=$taskConnection.CreateCommand();$taskCommand.CommandTimeout=120;$taskCommand.CommandText="SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'))";$taskDirectory=[string]$taskCommand.ExecuteScalar()
   if(-not [IO.Path]::IsPathFullyQualified($taskDirectory)){throw 'Nonabsolute backup directory'}
   $taskBackup=Join-Path $taskDirectory ($taskDb+'_before_t091a_'+[guid]::NewGuid().ToString('N')+'.bak')
   $taskCommand.CommandText='BACKUP DATABASE ['+$taskDb+'] TO DISK=@path WITH COPY_ONLY,CHECKSUM';[void]$taskCommand.Parameters.AddWithValue('@path',$taskBackup);[void]$taskCommand.ExecuteNonQuery()
   $taskCommand.CommandText='RESTORE VERIFYONLY FROM DISK=@path WITH CHECKSUM';[void]$taskCommand.ExecuteNonQuery()
   @{Task='T09.1a';Database=$taskDb;Backup=$taskBackup;Verify='PASS';Utc=[DateTimeOffset]::UtcNow.ToString('O')}|ConvertTo-Json|Set-Content (Join-Path $taskRoot ('target/t091a-'+$Target.ToLowerInvariant()+'-backup.json'))
   "T09.1a $taskDb COPY_ONLY/CHECKSUM backup + VERIFYONLY PASS"
  }finally{$taskConnection.Dispose()}
 }
}finally{Pop-Location;$env:Path=$taskOldPath}
