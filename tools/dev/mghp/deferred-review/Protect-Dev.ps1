param([ValidateSet('backup','verify')][string]$Action='verify')
$ErrorActionPreference='Stop'
$taskEvidence=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../../../docs/mghp/deferred-review-dev'))
[void](New-Item -ItemType Directory -Force -Path $taskEvidence)
$baseline=Join-Path $taskEvidence 'before.json'
$db=[Data.SqlClient.SqlConnection]::new('Server=tcp:localhost,56826;Database=ctsv_dev;Integrated Security=True;Encrypt=True;TrustServerCertificate=True;Connect Timeout=8')
$db.Open()
function Scalar([string]$Sql){$command=$db.CreateCommand();$command.CommandTimeout=240;$command.CommandText=$Sql;try{$command.ExecuteScalar()}finally{$command.Dispose()}}
function Execute([string]$Sql){$command=$db.CreateCommand();$command.CommandTimeout=240;$command.CommandText=$Sql;try{[void]$command.ExecuteNonQuery()}finally{$command.Dispose()}}
try{
 if((Scalar "SELECT IIF(DB_NAME()=N'ctsv_dev' AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND owner_sid=SUSER_SID() AND EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1'),1,0) FROM sys.databases WHERE database_id=DB_ID()") -ne 1){throw 'DEV target/owner/marker mismatch'}
 $facts=[ordered]@{database='ctsv_dev';instance='DEV2022';version=[int](Scalar 'SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1')}
 $tables=@('mghp_ho_so','mghp_phien_ban_ho_so','mghp_giay_to_ho_so','mghp_ket_qua_kiem_tra_giay_to','mghp_danh_gia_dieu_kien','mghp_phien_ban_qd','mghp_dong_qd','mghp_cong_bo','mghp_ket_qua_hoc_ky','bien_nhan_ky','tep_ket_qua_ky','mghp_ung_vien_phien_ban_qd','mghp_ngu_canh_cap_nhat_minh_chung','mghp_nghia_vu_minh_chung','mghp_phien_ban_noi_dung_bo_sung','mghp_muc_phien_ban_bo_sung','mghp_xac_nhan_minh_chung','mghp_can_cu_xac_nhan_minh_chung','mghp_nguon_chot_dot','mghp_thanh_phan_nguon_chot')
 if($Action -eq 'backup'){
  if(Test-Path -LiteralPath $baseline){throw 'DR baseline exists; inspect instead of overwriting'}
  if($facts.version -ne 52){throw 'Expected DEV V52 before DR migration'}
  foreach($table in $tables){
   $facts[$table]=[ordered]@{maxId=[long](Scalar "SELECT COALESCE(MAX(id),0) FROM dbo.[$table]");count=[long](Scalar "SELECT COUNT_BIG(*) FROM dbo.[$table]");hash=[string](Scalar "SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT * FROM dbo.[$table] ORDER BY id FOR JSON PATH)),2)")}
  }
  $folder=[string](Scalar "SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'))")
  if(-not [IO.Path]::IsPathRooted($folder)){throw 'Invalid SQL backup folder'}
  $backupFile=Join-Path $folder ('ctsv_dev_before_DR_'+(Get-Date -Format yyyyMMdd_HHmmss)+'.bak');$safe=$backupFile.Replace("'","''")
  Execute "BACKUP DATABASE [ctsv_dev] TO DISK=N'$safe' WITH COPY_ONLY,CHECKSUM,INIT"
  Execute "RESTORE VERIFYONLY FROM DISK=N'$safe' WITH CHECKSUM"
  $facts.backup=$backupFile;$facts.backupVerified=$true
  $facts|ConvertTo-Json -Depth 5|Set-Content -LiteralPath $baseline -Encoding utf8
 }else{
  if(-not(Test-Path -LiteralPath $baseline)){throw 'Missing EL backup baseline'}
  $before=Get-Content -LiteralPath $baseline -Raw|ConvertFrom-Json
  foreach($table in $tables){
   $max=[long]$before.$table.maxId
   $count=[long](Scalar "SELECT COUNT_BIG(*) FROM dbo.[$table] WHERE id<=$max")
   $hash=[string](Scalar "SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT * FROM dbo.[$table] WHERE id<=$max ORDER BY id FOR JSON PATH)),2)")
   if($count -ne $before.$table.count -or $hash -ne $before.$table.hash){throw "Original data changed: $table"}
  }
  $facts.originalRowsPreserved=$true
  $facts|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $taskEvidence 'after.json') -Encoding utf8
 }
 $facts|ConvertTo-Json -Depth 5
}finally{$db.Dispose()}
