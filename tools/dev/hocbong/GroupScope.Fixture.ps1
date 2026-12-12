#requires -Version 7.0
[CmdletBinding()]param([switch]$Apply)
# Owned catalogue only. Does not alter CSV, users, grants, academic data or tuition.
# NCTDT07_RETIRED_TOOL: no config, source query, seed or write is allowed on the retired contract.
throw 'NCTDT07_RETIRED_TOOL: Use tools/dev/hocbong/NhomCtdt.Fixture.ps1 and NhomCtdt.Smoke.ps1 for configured groups. This historical fixture is not compatible with V93.'
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot;$taskConfig=Read-DevConfig $taskHome
if([IO.Path]::GetFullPath($taskConfig.Root) -ne $taskRoot){throw 'DEV checkout/config mismatch'}
$taskPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$taskConnection=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,$taskPort;Initial Catalog=ctsv_dev;Integrated Security=SSPI;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
$taskTx=$null;$taskInserted=0;$taskMarker='SYN-HB-GROUP-20261202'
function Read-GroupFixture([string]$Sql,[hashtable]$Values=@{}){
 $cmd=$taskConnection.CreateCommand();$cmd.Transaction=$script:taskTx;$cmd.CommandTimeout=30;$cmd.CommandText=$Sql
 foreach($key in $Values.Keys){[void]$cmd.Parameters.AddWithValue('@'+$key,$(if($null -eq $Values[$key]){[DBNull]::Value}else{$Values[$key]}))}
 try{$r=$cmd.ExecuteReader();try{while($r.Read()){$row=@{};for($i=0;$i -lt $r.FieldCount;$i++){$row[$r.GetName($i)]=if($r.IsDBNull($i)){$null}else{$r.GetValue($i)}};Write-Output $row}}finally{$r.Close()}}finally{$cmd.Dispose()}
}
function Ensure-GroupFixture([string]$Table,[hashtable]$Keys,[hashtable]$Fields){
 if($Table -notin @('hoc_ky','don_vi','nganh_quoc_gia','nganh_noi_bo','khoa_hoc','chuong_trinh_dao_tao')){throw 'Non-whitelisted fixture table'}
 $where=($Keys.Keys|ForEach-Object{'['+$_+']=@'+$_}) -join ' AND ';$all=$Keys+$Fields
 $rows=@(Read-GroupFixture "SELECT * FROM dbo.[$Table] WITH(UPDLOCK,HOLDLOCK) WHERE $where" $Keys)
 if($rows.Count -gt 1){throw "Ambiguous SYN fixture $Table"}
 if(-not $rows.Count){
  $columns=($all.Keys|ForEach-Object{'['+$_+']'}) -join ',';$values=($all.Keys|ForEach-Object{'@'+$_}) -join ','
  $rows=@(Read-GroupFixture "INSERT dbo.[$Table]($columns) OUTPUT INSERTED.* VALUES($values)" $all);$script:taskInserted++
 }
 if($rows[0].ContainsKey('he_thong_nguon_id') -and $null -ne $rows[0].he_thong_nguon_id){throw 'Fixture is source-owned'}
 foreach($k in $all.Keys){if([string]$rows[0][$k] -cne [string]$all[$k]){throw "Owned fixture changed: $Table/$k"}}
 return [long]$rows[0].id
}
function Seed-GroupFixture {
 $term=Ensure-GroupFixture 'hoc_ky' @{ma='9710'} @{ten=$taskMarker;ngay_bat_dau=[datetime]'2097-09-01'}
 $future=Ensure-GroupFixture 'hoc_ky' @{ma='9720'} @{ten=$taskMarker+' future';ngay_bat_dau=[datetime]'2098-01-01'}
 $faculty=Ensure-GroupFixture 'don_vi' @{ma=$taskMarker+'-KHOA'} @{ten='Khoa SYN nhóm HB';loai_don_vi='KHOA'}
 $national=Ensure-GroupFixture 'nganh_quoc_gia' @{ma=$taskMarker+'-QG'} @{ten='Ngành quốc gia SYN nhóm HB';don_vi_id=$faculty}
 $major=Ensure-GroupFixture 'nganh_noi_bo' @{ma=$taskMarker+'-NB'} @{ten='Ngành nội bộ SYN nhóm HB';nganh_quoc_gia_id=$national}
 $cohort=Ensure-GroupFixture 'khoa_hoc' @{ma=$taskMarker+'-KHOA97'} @{nam_tuyen_sinh_nguon='2097'}
 $ids=@();foreach($p in @(@{Suffix='A';Type='CN';Term=$term},@{Suffix='B';Type='KS';Term=$term},@{Suffix='FUTURE';Type='CN';Term=$future})){
  $ids+=Ensure-GroupFixture 'chuong_trinh_dao_tao' @{ma=$taskMarker+'-'+$p.Suffix} @{ten='CTĐT SYN nhóm '+$p.Suffix;nganh_noi_bo_id=$major;nganh_quoc_gia_id=$national;bat_dau_nguon='2097';hoc_ky_bat_dau_id=$p.Term;loai_ctdt_nguon=$p.Type}
 }
 $rules=@(Read-GroupFixture "SELECT id FROM dbo.kkht_phien_ban_quy_tac WHERE dinh_dang_quy_tac=2 AND can_cu LIKE N'SYN-HB-V05-20261130%' AND phien_ban=2")
 if($rules.Count -ne 1){throw 'Expected owned SYN rule2; do not invent/overwrite a policy'}
 return [ordered]@{marker=$taskMarker;database='ctsv_dev';semesterId=[string]$term;cohortId=[string]$cohort;facultyId=[string]$faculty;internalMajorId=[string]$major;programmeIds=@([string]$ids[0],[string]$ids[1]);futureProgrammeId=[string]$ids[2];ruleVersionId=[string]$rules[0].id;requestId='a6700000-1202-4200-8200-000000000001'}
}
try {
 $taskConnection.Open()
 $guard=@(Read-GroupFixture "SELECT CASE WHEN DB_NAME()=N'ctsv_dev' AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND SUSER_SNAME(owner_sid)=ORIGINAL_LOGIN() AND compatibility_level=160 AND collation_name=N'Vietnamese_100_CI_AS_SC' AND (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner')=N'ctsv-local-dev-v1' THEN 1 ELSE 0 END AS ok FROM sys.databases WHERE database_id=DB_ID()")
 if($guard.Count -ne 1 -or $guard[0].ok -ne 1){throw 'Wrong DEV DB/instance/owner/marker/options'}
 $history=@(Read-GroupFixture 'SELECT MAX(TRY_CONVERT(int,version)) AS v FROM dbo.flyway_schema_history WHERE success=1')
 if($history[0].v -lt 67){throw 'Upgrade through daily launcher first'}
 if(-not $Apply){'PLAN ONLY: owned SYN9710/cohort2097/faculty/national/internal major/A+B/future; no student data.';return}
 $script:taskTx=$taskConnection.BeginTransaction([Data.IsolationLevel]::Serializable)
 $first=Seed-GroupFixture;$created=$script:taskInserted;$script:taskInserted=0;$second=Seed-GroupFixture
 if($script:taskInserted -ne 0 -or ($first|ConvertTo-Json -Depth 5 -Compress) -cne ($second|ConvertTo-Json -Depth 5 -Compress)){throw 'Fixture is not idempotent'}
 $script:taskTx.Commit();$first|ConvertTo-Json -Depth 5|Set-Content (Join-Path $taskHome 'hocbong-group-fixture.json')
 "DEV SYN group catalogue committed: inserted=$created then0; existing CSV/accounts untouched."
}catch{if($null -ne $script:taskTx){try{$script:taskTx.Rollback()}catch{}};throw}
finally{if($null -ne $script:taskTx){$script:taskTx.Dispose()};$taskConnection.Dispose()}
