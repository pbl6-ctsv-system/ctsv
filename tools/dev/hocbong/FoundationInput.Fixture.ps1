#requires -Version 7.0
[CmdletBinding()]param([switch]$Apply)
# HSI-04: draft metadata only. No student/academic/tuition data or CSV/account changes.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot;$taskConfig=Read-DevConfig $taskHome
if([IO.Path]::GetFullPath($taskConfig.Root) -ne $taskRoot){throw 'DEV checkout/config mismatch'}
$taskPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$taskConnection=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,$taskPort;Initial Catalog=ctsv_dev;Integrated Security=SSPI;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
$taskTx=$null;$taskInserted=0;$taskMarker='SYN-HB-HSI-20261202'
function Read-HsiFixture([string]$Sql,[hashtable]$Values=@{}){
 $cmd=$taskConnection.CreateCommand();$cmd.Transaction=$script:taskTx;$cmd.CommandTimeout=30;$cmd.CommandText=$Sql
 foreach($key in $Values.Keys){[void]$cmd.Parameters.AddWithValue('@'+$key,$(if($null -eq $Values[$key]){[DBNull]::Value}else{$Values[$key]}))}
 try{$r=$cmd.ExecuteReader();try{while($r.Read()){$row=@{};for($i=0;$i -lt $r.FieldCount;$i++){$row[$r.GetName($i)]=if($r.IsDBNull($i)){$null}else{$r.GetValue($i)}};Write-Output $row}}finally{$r.Close()}}finally{$cmd.Dispose()}
}
function Ensure-HsiFixture([string]$Table,[hashtable]$Keys,[hashtable]$Fields){
 if($Table -notin @('hoc_ky','nganh_quoc_gia','chuong_trinh_dao_tao')){throw 'Non-whitelisted fixture table'}
 $where=($Keys.Keys|ForEach-Object{'['+$_+']=@'+$_}) -join ' AND ';$all=$Keys+$Fields
 $rows=@(Read-HsiFixture "SELECT * FROM dbo.[$Table] WITH(UPDLOCK,HOLDLOCK) WHERE $where" $Keys)
 if($rows.Count -gt 1){throw "Ambiguous SYN fixture $Table"}
 if(-not $rows.Count){
  $columns=($all.Keys|ForEach-Object{'['+$_+']'}) -join ',';$values=($all.Keys|ForEach-Object{'@'+$_}) -join ','
  $rows=@(Read-HsiFixture "INSERT dbo.[$Table]($columns) OUTPUT INSERTED.* VALUES($values)" $all);$script:taskInserted++
 }
 foreach($k in $all.Keys){
  $actual=$rows[0][$k];$expected=$all[$k]
  if($null -eq $expected){if($null -ne $actual){throw "Owned fixture changed: $Table/$k"}}
  elseif($expected -is [decimal]){if([decimal]$actual -ne $expected){throw "Owned fixture changed: $Table/$k"}}
  elseif([string]$actual -cne [string]$expected){throw "Owned fixture changed: $Table/$k"}
 }
 return [long]$rows[0].id
}
function Seed-HsiFixture {
 $term=Ensure-HsiFixture 'hoc_ky' @{ma='9810'} @{ten=$taskMarker;ngay_bat_dau=[datetime]'2098-09-01'}
 $major=Ensure-HsiFixture 'nganh_quoc_gia' @{ma=$taskMarker} @{ten='Ngành SYN HSI'}
 $program=Ensure-HsiFixture 'chuong_trinh_dao_tao' @{ma=$taskMarker+'-CTDT'} @{ten='CTĐT SYN HSI';nganh_quoc_gia_id=$major;hoc_ky_bat_dau_id=$term;loai_ctdt_nguon='CN'}
 $rules=@(Read-HsiFixture "SELECT id FROM dbo.kkht_phien_ban_quy_tac WHERE dinh_dang_quy_tac=2 AND can_cu LIKE N'SYN-HB-V05-20261130%' AND phien_ban=2")
 if($rules.Count -ne 1){throw 'Expected existing owned SYN rule version2; do not create/overwrite another policy'}
 return @{marker=$taskMarker;database='ctsv_dev';semesterId=[string]$term;programId=[string]$program;ruleVersionId=[string]$rules[0].id;requestId='a5100000-1202-4200-8200-000000000004'}
}
try {
 $taskConnection.Open()
 $guard=@(Read-HsiFixture "SELECT CASE WHEN DB_NAME()=N'ctsv_dev' AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND SUSER_SNAME(owner_sid)=ORIGINAL_LOGIN() AND compatibility_level=160 AND collation_name=N'Vietnamese_100_CI_AS_SC' AND (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner')=N'ctsv-local-dev-v1' THEN 1 ELSE 0 END AS ok FROM sys.databases WHERE database_id=DB_ID()")
 if($guard.Count -ne 1 -or $guard[0].ok -ne 1){throw 'Wrong DEV database/instance/owner/marker/options'}
 $history=@(Read-HsiFixture 'SELECT MAX(TRY_CONVERT(int,version)) AS v FROM dbo.flyway_schema_history WHERE success=1')
 if($history[0].v -lt 64){throw 'Upgrade through the daily launcher first'}
 if(-not $Apply){'PLAN ONLY: ensures owned SYN9810/major/program; reuses SYN1414 v2; no roster/points/tuition data.';return}
 $script:taskTx=$taskConnection.BeginTransaction([Data.IsolationLevel]::Serializable)
 $first=Seed-HsiFixture;$created=$script:taskInserted;$script:taskInserted=0;$second=Seed-HsiFixture
 if($script:taskInserted -ne 0 -or ($first|ConvertTo-Json -Compress) -cne ($second|ConvertTo-Json -Compress)){throw 'Fixture is not idempotent'}
 $script:taskTx.Commit();$first|ConvertTo-Json|Set-Content (Join-Path $taskHome 'hocbong-hsi-fixture.json')
 "DEV SYN HSI draft metadata committed: inserted=$created then0; CSV/accounts unchanged."
}catch{if($null -ne $script:taskTx){try{$script:taskTx.Rollback()}catch{}};throw}
finally{if($null -ne $script:taskTx){$script:taskTx.Dispose()};$taskConnection.Dispose()}
