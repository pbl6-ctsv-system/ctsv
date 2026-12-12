#requires -Version 7.0
[CmdletBinding()]param([ValidateSet('Dev','Test')][string]$Target='Dev',[switch]$Backup)
# Read-only guard/fingerprints by default. Backup creates COPY_ONLY/CHECKSUM + VERIFYONLY only.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
$taskDb=if($Target -eq 'Dev'){'ctsv_dev'}else{'ctsv_hocbong_hsi10_fresh_test'}
$taskProperty=if($Target -eq 'Dev'){'ctsv_dev_owner'}else{'hoc_bong_hsi10_fresh_owner'}
$taskMarker=if($Target -eq 'Dev'){'ctsv-local-dev-v1'}else{'ctsv-hocbong-hsi10-fresh-20261202'}
$taskPort=(Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$taskConnection=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,$taskPort;Initial Catalog=$taskDb;Integrated Security=SSPI;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
function Read-NhomDatabase([string]$Sql,[hashtable]$Values=@{}){
 $cmd=$taskConnection.CreateCommand();$cmd.CommandTimeout=120;$cmd.CommandText=$Sql
 foreach($k in $Values.Keys){[void]$cmd.Parameters.AddWithValue('@'+$k,$Values[$k])}
 try{$r=$cmd.ExecuteReader();try{while($r.Read()){$row=[ordered]@{};for($i=0;$i -lt $r.FieldCount;$i++){$row[$r.GetName($i)]=if($r.IsDBNull($i)){$null}else{$r.GetValue($i)}};[pscustomobject]$row}}finally{$r.Close()}}finally{$cmd.Dispose()}
}
try{
 $taskConnection.Open()
 $guard=@(Read-NhomDatabase "SELECT CASE WHEN DB_NAME()=@db AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND SUSER_SNAME(owner_sid)=ORIGINAL_LOGIN() AND compatibility_level=160 AND collation_name=N'Vietnamese_100_CI_AS_SC' AND (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=@property)=@marker THEN 1 ELSE 0 END ok FROM sys.databases WHERE database_id=DB_ID()" @{db=$taskDb;property=$taskProperty;marker=$taskMarker})
 if($guard.Count -ne 1 -or $guard[0].ok -ne 1){throw 'NCTDT DB/owner/marker/options mismatch'}
 $tables=@(Read-NhomDatabase "SELECT t.name,STRING_AGG(CONVERT(nvarchar(max),QUOTENAME(c.name)),',') WITHIN GROUP(ORDER BY ic.key_ordinal) sort_columns FROM sys.tables t JOIN sys.indexes i ON i.object_id=t.object_id AND i.is_primary_key=1 JOIN sys.index_columns ic ON ic.object_id=i.object_id AND ic.index_id=i.index_id JOIN sys.columns c ON c.object_id=ic.object_id AND c.column_id=ic.column_id WHERE t.schema_id=SCHEMA_ID('dbo') AND t.name NOT LIKE 'hb[_]%' AND t.name NOT LIKE 'kkht[_]%' AND t.name<>'flyway_schema_history' GROUP BY t.name UNION ALL SELECT name,'id' FROM sys.tables WHERE schema_id=SCHEMA_ID('dbo') AND name IN('kkht_phien_ban_quy_tac','kkht_dieu_kien_quy_tac','kkht_nguong_phan_loai') ORDER BY name")
 $hashes=[ordered]@{}
 foreach($t in $tables){if($t.name -notmatch '^[a-zA-Z0-9_]+$' -or $t.sort_columns -notmatch '^\[[a-zA-Z0-9_]+\](,\[[a-zA-Z0-9_]+\])*$|^id$'){throw 'Unexpected SQL identifier'};$result=@(Read-NhomDatabase ("SELECT COUNT_BIG(*) row_count,CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT * FROM dbo.["+$t.name+"] ORDER BY "+$t.sort_columns+" FOR JSON PATH,INCLUDE_NULL_VALUES)),2) hash FROM dbo.["+$t.name+"]"));$hashes[$t.name]=$result[0]}
 $hashes['opening_roots']=@(Read-NhomDatabase "SELECT COUNT_BIG(*) row_count,CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT id,hoc_ky_id,khoa_hoc_id,nganh_noi_bo_id,so_du_ky_truoc,can_cu_so_du FROM dbo.kkht_nhom_quy ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES)),2) hash FROM dbo.kkht_nhom_quy")[0]
 $history=@(Read-NhomDatabase 'SELECT installed_rank,version,description,script,checksum,success FROM dbo.flyway_schema_history ORDER BY installed_rank')
 $operations=@(Read-NhomDatabase 'SELECT (SELECT COUNT_BIG(*) FROM dbo.kkht_dot_xet) rounds,(SELECT COUNT_BIG(*) FROM dbo.kkht_lan_xet) runs,(SELECT COUNT_BIG(*) FROM dbo.kkht_phien_quy) fund_versions')
 $record=[ordered]@{Task='NCTDT';Database=$taskDb;Utc=[DateTimeOffset]::UtcNow.ToString('O');History=$history;Fingerprints=$hashes;Operations=$operations}
 if($Backup){
  $cmd=$taskConnection.CreateCommand();$cmd.CommandTimeout=120
  try{$cmd.CommandText="SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'))";$directory=[string]$cmd.ExecuteScalar();if(-not[IO.Path]::IsPathFullyQualified($directory)){throw 'Nonabsolute backup path'};$file=$directory.TrimEnd('\','/')+'\'+$taskDb+'_before_nctdt_'+[guid]::NewGuid().ToString('N')+'.bak';[void]$cmd.Parameters.AddWithValue('@path',$file);$cmd.CommandText='BACKUP DATABASE ['+$taskDb+'] TO DISK=@path WITH COPY_ONLY,CHECKSUM';[void]$cmd.ExecuteNonQuery();$cmd.CommandText='RESTORE VERIFYONLY FROM DISK=@path WITH CHECKSUM';[void]$cmd.ExecuteNonQuery();$record.Backup=$file;$record.BackupVerify='PASS'}finally{$cmd.Dispose()}
 }
 $out=Join-Path $taskRoot ('target/nctdt-'+$Target.ToLowerInvariant()+'-'+(Get-Date -Format 'yyyyMMdd-HHmmss')+'.json');$record|ConvertTo-Json -Depth 10|Set-Content $out
 "NCTDT $taskDb owner/marker verified; history=$($history.Count), protected fingerprints=$($hashes.Count); report=$out"
}finally{$taskConnection.Dispose()}
