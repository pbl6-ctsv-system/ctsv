#requires -Version 7.0
[CmdletBinding()]param([switch]$Backup,[string]$Compare)
# Read-only by default. -Backup adds COPY_ONLY/CHECKSUM + VERIFYONLY; never migrates or cleans.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
$taskPort=(Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$taskConnection=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,$taskPort;Initial Catalog=ctsv_dev;Integrated Security=SSPI;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
function Read-ReviewDatabase([string]$Sql,[hashtable]$Values=@{}){
 $cmd=$taskConnection.CreateCommand();$cmd.CommandTimeout=60;$cmd.CommandText=$Sql
 foreach($k in $Values.Keys){[void]$cmd.Parameters.AddWithValue('@'+$k,$Values[$k])}
 try{$r=$cmd.ExecuteReader();try{while($r.Read()){$row=[ordered]@{};for($i=0;$i -lt $r.FieldCount;$i++){$row[$r.GetName($i)]=if($r.IsDBNull($i)){$null}else{$r.GetValue($i)}};[pscustomobject]$row}}finally{$r.Close()}}finally{$cmd.Dispose()}
}
function Quote-ReviewName([string]$Name){if($Name -notmatch '^[A-Za-z0-9_]+$'){throw 'Unexpected SQL identifier'};return '['+$Name+']'}
try{
 $taskConnection.Open()
 $guard=@(Read-ReviewDatabase "SELECT CASE WHEN DB_NAME()=N'ctsv_dev' AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND SUSER_SNAME(owner_sid)=ORIGINAL_LOGIN() AND compatibility_level=160 AND collation_name=N'Vietnamese_100_CI_AS_SC' AND (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner')=N'ctsv-local-dev-v1' THEN 1 ELSE 0 END ok FROM sys.databases WHERE database_id=DB_ID()")
 if($guard.Count -ne 1 -or $guard[0].ok -ne 1){throw 'Review DEV database/owner/marker/options mismatch'}
 $before=if($Compare){Get-Content -LiteralPath $Compare -Raw|ConvertFrom-Json -AsHashtable}else{$null}
 if($before -and ($before.Task -ne 'T08.4-5' -or $before.Database -ne 'ctsv_dev')){throw 'Foreign preservation baseline'}
 $version=[int](@(Read-ReviewDatabase 'SELECT MAX(TRY_CONVERT(int,version)) version FROM dbo.flyway_schema_history WHERE success=1')[0].version)
 if($version -notin @(96,97)){throw "Unexpected DEV version $version; inspect pending main migrations first"}
 $max=if($before){[long]$before.MaxPermission}else{[long](@(Read-ReviewDatabase 'SELECT MAX(id) id FROM dbo.quyen')[0].id)}
 $catalog=[long](@(Read-ReviewDatabase 'SELECT catalog_version v FROM dbo.authz_catalog_meta WHERE id=1')[0].v)
 $projections=[ordered]@{}
 $tables=if($before){@($before.Projections.Keys)}else{@(Read-ReviewDatabase "SELECT name FROM sys.tables t WHERE schema_id=SCHEMA_ID('dbo') AND name NOT IN('flyway_schema_history','authz_catalog_meta') AND EXISTS(SELECT 1 FROM sys.indexes i WHERE i.object_id=t.object_id AND i.is_primary_key=1) ORDER BY name")|ForEach-Object{$_.name}}
 foreach($table in $tables){
  $quoted=Quote-ReviewName $table
  if($before){$columns=[string]$before.Projections[$table].Columns;$sort=[string]$before.Projections[$table].Sort}else{
   $columns=(@(Read-ReviewDatabase 'SELECT name FROM sys.columns WHERE object_id=OBJECT_ID(@table) ORDER BY column_id' @{table=('dbo.'+$table)})|ForEach-Object{Quote-ReviewName $_.name}) -join ','
   $sort=(@(Read-ReviewDatabase 'SELECT c.name FROM sys.indexes i JOIN sys.index_columns k ON k.object_id=i.object_id AND k.index_id=i.index_id JOIN sys.columns c ON c.object_id=k.object_id AND c.column_id=k.column_id WHERE i.object_id=OBJECT_ID(@table) AND i.is_primary_key=1 ORDER BY k.key_ordinal' @{table=('dbo.'+$table)})|ForEach-Object{Quote-ReviewName $_.name}) -join ','
  }
  foreach($identifiers in @($columns,$sort)){if($identifiers -notmatch '^\[[A-Za-z0-9_]+\](,\[[A-Za-z0-9_]+\])*$'){throw 'Unexpected projection SQL identifier'}}
  $where=switch($table){'quyen'{' WHERE id<=@max'} 'vai_tro_tran_quyen'{' WHERE quyen_id<=@max'} 'vai_tro_quyen'{' WHERE quyen_id<=@max'} default{''}}
  $hash=@(Read-ReviewDatabase ('SELECT CONVERT(varchar(64),HASHBYTES(''SHA2_256'',(SELECT '+$columns+' FROM dbo.'+$quoted+$where+' ORDER BY '+$sort+' FOR JSON PATH,INCLUDE_NULL_VALUES)),2) hash') @{max=$max})[0].hash
  $projections[$table]=@{Columns=$columns;Sort=$sort;Hash=$hash}
  if($before -and $hash -cne $before.Projections[$table].Hash){throw "Protected data changed: $table"}
 }
 $oldVersion=if($before){[int]$before.Version}else{$version}
 $history=@(Read-ReviewDatabase 'SELECT (SELECT * FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=@v ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES) history' @{v=$oldVersion})[0].history
 $record=[ordered]@{Task='T08.4-5';Database='ctsv_dev';Version=$version;MaxPermission=$max;Catalog=$catalog;History=$history;Projections=$projections;Utc=[DateTimeOffset]::UtcNow.ToString('o')}
 if($before){
  if($history -cne $before.History){throw 'Existing Flyway history changed'}
  $expected=[long]$before.Catalog+$(if([int]$before.Version -lt 97 -and $version -ge 97){1}else{0})
  if($catalog -ne $expected){throw 'Unexpected authz catalog change'}
  $record.Preservation='PASS'
 }
 if($Backup){
  $cmd=$taskConnection.CreateCommand();$cmd.CommandTimeout=120
  try{$cmd.CommandText="SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'))";$dir=[string]$cmd.ExecuteScalar();if(-not[IO.Path]::IsPathFullyQualified($dir)){throw 'Nonabsolute backup path'};$file=$dir.TrimEnd('\','/')+'\ctsv_dev_before_t0845_'+[guid]::NewGuid().ToString('N')+'.bak';[void]$cmd.Parameters.AddWithValue('@path',$file);$cmd.CommandText='BACKUP DATABASE [ctsv_dev] TO DISK=@path WITH COPY_ONLY,CHECKSUM';[void]$cmd.ExecuteNonQuery();$cmd.CommandText='RESTORE VERIFYONLY FROM DISK=@path WITH CHECKSUM';[void]$cmd.ExecuteNonQuery();$record.Backup=$file;$record.BackupVerify='PASS'}finally{$cmd.Dispose()}
 }
 $out=Join-Path $taskRoot ('target/t08-45-dev-'+(Get-Date -Format 'yyyyMMdd-HHmmss')+'.json');$record|ConvertTo-Json -Depth 10|Set-Content -LiteralPath $out
 "T08.4/5 ctsv_dev guard verified; version=$version; protected=$($projections.Count); report=$out"
}finally{$taskConnection.Dispose()}
