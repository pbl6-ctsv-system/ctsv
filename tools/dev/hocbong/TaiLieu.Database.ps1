#requires -Version 7.0
[CmdletBinding()]param([switch]$Backup,[string]$Compare)
# Read-only DEV guard/preservation snapshot; -Backup only adds COPY_ONLY/CHECKSUM + VERIFYONLY.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
$taskPort=(Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$taskConnection=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,$taskPort;Initial Catalog=ctsv_dev;Integrated Security=SSPI;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
function Read-TaiLieuDatabase([string]$Sql,[hashtable]$Values=@{}){
 $cmd=$taskConnection.CreateCommand();$cmd.CommandTimeout=60;$cmd.CommandText=$Sql
 foreach($k in $Values.Keys){[void]$cmd.Parameters.AddWithValue('@'+$k,$Values[$k])}
 try{$r=$cmd.ExecuteReader();try{while($r.Read()){$row=[ordered]@{};for($i=0;$i -lt $r.FieldCount;$i++){$row[$r.GetName($i)]=if($r.IsDBNull($i)){$null}else{$r.GetValue($i)}};[pscustomobject]$row}}finally{$r.Close()}}finally{$cmd.Dispose()}
}
try{
 $taskConnection.Open()
 $guard=@(Read-TaiLieuDatabase "SELECT CASE WHEN DB_NAME()=N'ctsv_dev' AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND SUSER_SNAME(owner_sid)=ORIGINAL_LOGIN() AND compatibility_level=160 AND collation_name=N'Vietnamese_100_CI_AS_SC' AND (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner')=N'ctsv-local-dev-v1' THEN 1 ELSE 0 END ok FROM sys.databases WHERE database_id=DB_ID()")
 if($guard.Count -ne 1 -or $guard[0].ok -ne 1){throw 'T08.1 DEV owner/instance/marker/options mismatch'}
 $before=if($Compare){Get-Content -LiteralPath $Compare -Raw|ConvertFrom-Json -AsHashtable}else{$null}
 if($before -and ($before.Task -ne 'T08.1' -or $before.Database -ne 'ctsv_dev')){throw 'Foreign preservation baseline'}
 $version=[int](@(Read-TaiLieuDatabase 'SELECT MAX(TRY_CONVERT(int,version)) version FROM dbo.flyway_schema_history WHERE success=1')[0].version)
 $maxPermission=if($before){[long]$before.MaxPermission}else{[long](@(Read-TaiLieuDatabase 'SELECT MAX(id) id FROM dbo.quyen')[0].id)}
 $catalog=[long](@(Read-TaiLieuDatabase 'SELECT catalog_version v FROM dbo.authz_catalog_meta WHERE id=1')[0].v)
 $tables=@(Read-TaiLieuDatabase "SELECT t.name,STRING_AGG(CONVERT(nvarchar(max),QUOTENAME(c.name)),',') WITHIN GROUP(ORDER BY k.key_ordinal) sort_columns FROM sys.tables t JOIN sys.indexes i ON i.object_id=t.object_id AND i.is_primary_key=1 JOIN sys.index_columns k ON k.object_id=i.object_id AND k.index_id=i.index_id JOIN sys.columns c ON c.object_id=k.object_id AND c.column_id=k.column_id WHERE t.schema_id=SCHEMA_ID('dbo') AND t.name NOT IN('flyway_schema_history','nganh_noi_bo','kkht_hoc_phi_sinh_vien_ky','authz_catalog_meta') GROUP BY t.name ORDER BY t.name")
 $hashes=[ordered]@{}
 foreach($t in $tables){
  if($before -and -not $before.Hashes.Contains($t.name)){continue}
  if($t.name -notmatch '^[a-zA-Z0-9_]+$' -or $t.sort_columns -notmatch '^\[[a-zA-Z0-9_]+\](,\[[a-zA-Z0-9_]+\])*$'){throw 'Unexpected SQL identifier'}
  $exclude=switch($t.name){
   'chuong_trinh_dao_tao'{@('nganh_noi_bo_id','nganh_noi_bo_id_goc_nguon')}
   'kkht_nhom_pham_vi'{@('dinh_dang_pham_vi','nganh_noi_bo_id','chuong_trinh_dao_tao_id','ma_nganh_snapshot','ten_nganh_snapshot','ma_ctdt_snapshot','ten_ctdt_snapshot','loai_ctdt_snapshot','hoc_ky_bat_dau_ctdt_id','ma_ky_bat_dau_ctdt_snapshot','so_sv_nguon')}
   'kkht_pham_vi_dot'{@('dinh_dang_pham_vi')}
   'kkht_ket_qua_xet'{@('nganh_noi_bo_id')}
   default{@()}
  }
  $cols=@(Read-TaiLieuDatabase 'SELECT name FROM sys.columns WHERE object_id=OBJECT_ID(@table) ORDER BY column_id' @{table=('dbo.'+$t.name)})|Where-Object{$_.name -notin $exclude}|ForEach-Object{'['+$_.name.Replace(']',']]')+']'}
  $where=switch($t.name){'quyen'{' WHERE id<=@max'} 'vai_tro_tran_quyen'{' WHERE quyen_id<=@max'} 'vai_tro_quyen'{' WHERE quyen_id<=@max'} default{''}}
  $sql='SELECT CONVERT(varchar(64),HASHBYTES(''SHA2_256'',(SELECT '+($cols -join ',')+' FROM dbo.['+$t.name+']'+$where+' ORDER BY '+$t.sort_columns+' FOR JSON PATH,INCLUDE_NULL_VALUES)),2) hash'
  $hashes[$t.name]=@(Read-TaiLieuDatabase $sql @{max=$maxPermission})[0].hash
 }
 $oldVersion=if($before){[int]$before.Version}else{$version}
 $history=@(Read-TaiLieuDatabase 'SELECT (SELECT * FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=@v ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES) history' @{v=$oldVersion})[0].history
 $record=[ordered]@{Task='T08.1';Database='ctsv_dev';Version=$version;MaxPermission=$maxPermission;Catalog=$catalog;History=$history;Hashes=$hashes;Utc=[DateTimeOffset]::UtcNow.ToString('o')}
 if($before){
  foreach($key in $before.Hashes.Keys){if(-not $hashes.Contains($key) -or $hashes[$key] -cne $before.Hashes[$key]){throw "Protected table changed: $key"}}
  if($history -cne $before.History){throw 'Existing Flyway history changed'}
  $expectedCatalog=[long]$before.Catalog+$(if([int]$before.Version -lt 94 -and $version -ge 94){1}else{0})
  if($catalog -ne $expectedCatalog){throw 'Unexpected authorization catalog revision change'}
  $record.Preservation='PASS'
 }
 if($Backup){
  $cmd=$taskConnection.CreateCommand();$cmd.CommandTimeout=120
  try{$cmd.CommandText="SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'))";$directory=[string]$cmd.ExecuteScalar();if(-not[IO.Path]::IsPathFullyQualified($directory)){throw 'Nonabsolute backup path'};$file=$directory.TrimEnd('\','/')+'\ctsv_dev_before_t081_'+[guid]::NewGuid().ToString('N')+'.bak';[void]$cmd.Parameters.AddWithValue('@path',$file);$cmd.CommandText='BACKUP DATABASE [ctsv_dev] TO DISK=@path WITH COPY_ONLY,CHECKSUM';[void]$cmd.ExecuteNonQuery();$cmd.CommandText='RESTORE VERIFYONLY FROM DISK=@path WITH CHECKSUM';[void]$cmd.ExecuteNonQuery();$record.Backup=$file;$record.BackupVerify='PASS'}finally{$cmd.Dispose()}
 }
 $out=Join-Path $taskRoot ('target/t08-1-dev-'+(Get-Date -Format 'yyyyMMdd-HHmmss')+'.json');$record|ConvertTo-Json -Depth 10|Set-Content -LiteralPath $out
 "T08.1 ctsv_dev guard verified; version=$version; protected=$($hashes.Count); report=$out"
}finally{$taskConnection.Dispose()}
