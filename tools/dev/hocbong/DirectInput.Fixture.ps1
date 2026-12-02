#requires -Version 7.0
[CmdletBinding()]param([switch]$Apply)
# Owned synthetic Foundation facts only. Never updates existing CSV/user/source rows or writes HB input tables.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot;$taskConfig=Read-DevConfig $taskHome
if([IO.Path]::GetFullPath($taskConfig.Root) -ne $taskRoot){throw 'DEV checkout/config mismatch'}
$taskPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$taskConnection=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,$taskPort;Initial Catalog=ctsv_dev;Integrated Security=SSPI;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
$taskTx=$null;$taskInserted=0;$taskMarker='SYN-HB-HSI56-20261202'
function Read-DirectFixture([string]$Sql,[hashtable]$Values=@{}){
 $cmd=$taskConnection.CreateCommand();$cmd.Transaction=$script:taskTx;$cmd.CommandTimeout=30;$cmd.CommandText=$Sql
 foreach($key in $Values.Keys){[void]$cmd.Parameters.AddWithValue('@'+$key,$(if($null -eq $Values[$key]){[DBNull]::Value}else{$Values[$key]}))}
 try{$r=$cmd.ExecuteReader();try{while($r.Read()){$row=@{};for($i=0;$i -lt $r.FieldCount;$i++){$row[$r.GetName($i)]=if($r.IsDBNull($i)){$null}else{$r.GetValue($i)}};Write-Output $row}}finally{$r.Close()}}finally{$cmd.Dispose()}
}
function Ensure-DirectFixture([string]$Table,[hashtable]$Keys,[hashtable]$Fields){
 if($Table -notin @('he_thong_ngoai','sinh_vien','du_lieu_hoc_vu_dong_bo','hoc_phan','diem_ky_hoc','hoc_phi_sinh_vien_ky')){throw 'Non-whitelisted fixture table'}
 $where=($Keys.Keys|ForEach-Object{'['+$_+']=@'+$_}) -join ' AND ';$all=$Keys+$Fields
 $rows=@(Read-DirectFixture "SELECT * FROM dbo.[$Table] WITH(UPDLOCK,HOLDLOCK) WHERE $where" $Keys)
 if($rows.Count -gt 1){throw "Ambiguous SYN fixture $Table"}
 if(-not $rows.Count){
  $columns=($all.Keys|ForEach-Object{'['+$_+']'}) -join ',';$values=($all.Keys|ForEach-Object{'@'+$_}) -join ','
  $rows=@(Read-DirectFixture "INSERT dbo.[$Table]($columns) OUTPUT INSERTED.* VALUES($values)" $all);$script:taskInserted++
 }
 foreach($k in $all.Keys){if($(if($all[$k] -is [decimal]){[decimal]$rows[0][$k] -ne $all[$k]}else{[string]$rows[0][$k] -cne [string]$all[$k]})){throw "Owned fixture changed: $Table/$k"}}
 return [long]$rows[0].id
}
function Seed-DirectFixture {
 $source=Ensure-DirectFixture 'he_thong_ngoai' @{ma=$taskMarker} @{}
 $students=@();foreach($key in @('A','B')){
  $idx=if($key -eq 'A'){0}else{1}
  $student=Ensure-DirectFixture 'sinh_vien' @{mssv=$taskMarker+'-'+$key} @{ho_ten='Sinh viên SYN '+$key;he_thong_nguon_id=$source;ma_dinh_danh_ben_ngoai=$taskMarker+'-SV-'+$key;ma_ho_so_nguon=$taskMarker+'-'+$key;chuong_trinh_hien_tai_id=[long]$group.programmeIds[1]}
  $students+=[string]$student
  [void](Ensure-DirectFixture 'du_lieu_hoc_vu_dong_bo' @{he_thong_nguon_id=$source;ma_dinh_danh_ben_ngoai=$taskMarker+'-HV-'+$key} @{sinh_vien_id=$student;hoc_ky_id=[long]$group.semesterId;chuong_trinh_dao_tao_id=[long]$group.programmeIds[$idx];diem_tb_hoc_bong=$(if($key -eq 'A'){[decimal]::Parse('9.1234567890',[Globalization.CultureInfo]::InvariantCulture)}else{$null});diem_ren_luyen_nguon=$(if($key -eq 'A'){'90'}else{$null});du_dieu_kien_tot_nghiep=$(if($key -eq 'A'){$true}else{$null})})
  [void](Ensure-DirectFixture 'hoc_phi_sinh_vien_ky' @{he_thong_nguon_id=$source;ma_dinh_danh_ben_ngoai=$taskMarker+'-PHI-'+$key} @{sinh_vien_id=$student;hoc_ky_id=[long]$group.semesterId;hoc_phi_da_nop=$(if($key -eq 'A'){[decimal]::Parse('10000000.1234567890',[Globalization.CultureInfo]::InvariantCulture)}else{[decimal]::Parse('20000000',[Globalization.CultureInfo]::InvariantCulture)});hoc_ky_ma_goc_nguon='9710';ma_ho_so_goc_nguon=$taskMarker+'-'+$key;thoi_diem_tao=[datetimeoffset]'2026-12-02T00:00:00+00:00';thoi_diem_cap_nhat=[datetimeoffset]'2026-12-02T00:00:00+00:00';sha256_ban_ghi_nguon=('a'*64);phien_ban_anh_xa='SYN-HSI56-v1';trang_thai_chuan_hoa='VALID'})
 }
 $course=Ensure-DirectFixture 'hoc_phan' @{he_thong_nguon_id=$source;ma_dinh_danh_ben_ngoai=$taskMarker+'-HP'} @{ma_hoc_phan_nguon=$taskMarker;ten_hoc_phan_nguon='Học phần SYN HSI56'}
 foreach($entry in @(@{Key='LAN1';Grade=[decimal]::Parse('4.5',[Globalization.CultureInfo]::InvariantCulture)},@{Key='LAN2';Grade=[decimal]::Parse('8.5',[Globalization.CultureInfo]::InvariantCulture)})){
  [void](Ensure-DirectFixture 'diem_ky_hoc' @{he_thong_nguon_id=$source;ma_dinh_danh_ben_ngoai=$taskMarker+'-'+$entry.Key} @{sinh_vien_id=[long]$students[0];hoc_ky_id=[long]$group.semesterId;hoc_phan_id=$course;diem_nguon=$entry.Grade;co_hoc_lai_nguon='1'})
 }
 return [ordered]@{marker=$taskMarker;database='ctsv_dev';semesterId=$group.semesterId;studentIds=$students;programmeIds=$group.programmeIds;groupRequestId=$group.requestId;expectedTuition='30000000.123456789'}
}
try {
 $groupFile=Join-Path $taskHome 'hocbong-group-fixture.json'
 if(-not(Test-Path -LiteralPath $groupFile)){throw 'Run GroupScope fixture/smoke first; no arbitrary round selection'}
 $group=Get-Content $groupFile -Raw|ConvertFrom-Json
 if($group.marker -cne 'SYN-HB-GROUP-20261202' -or $group.database -cne 'ctsv_dev' -or @($group.programmeIds).Count -ne 2){throw 'Non-owned group fixture receipt'}
 $taskConnection.Open()
 $guard=@(Read-DirectFixture "SELECT CASE WHEN DB_NAME()=N'ctsv_dev' AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND SUSER_SNAME(owner_sid)=ORIGINAL_LOGIN() AND compatibility_level=160 AND collation_name=N'Vietnamese_100_CI_AS_SC' AND (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner')=N'ctsv-local-dev-v1' THEN 1 ELSE 0 END AS ok FROM sys.databases WHERE database_id=DB_ID()")
 if($guard.Count -ne 1 -or $guard[0].ok -ne 1){throw 'Wrong DEV database/instance/owner/marker/options'}
 $owned=@(Read-DirectFixture "SELECT c.id FROM dbo.chuong_trinh_dao_tao c JOIN dbo.hoc_ky h ON h.id=c.hoc_ky_bat_dau_id WHERE h.id=@term AND h.ma=N'9710' AND h.ten=N'SYN-HB-GROUP-20261202' AND c.he_thong_nguon_id IS NULL AND ((c.id=@a AND c.ma=N'SYN-HB-GROUP-20261202-A') OR (c.id=@b AND c.ma=N'SYN-HB-GROUP-20261202-B'))" @{term=[long]$group.semesterId;a=[long]$group.programmeIds[0];b=[long]$group.programmeIds[1]})
 if($owned.Count -ne 2){throw 'Group receipt does not identify the owned current SYN catalogue'}
 if(-not $Apply){'PLAN ONLY: synthetic Foundation facts for owned group9710; no HB profile/batch/snapshot/fee or CSV/account writes.';return}
 $script:taskTx=$taskConnection.BeginTransaction([Data.IsolationLevel]::Serializable)
 $first=Seed-DirectFixture;$created=$script:taskInserted;$script:taskInserted=0;$second=Seed-DirectFixture
 if($script:taskInserted -ne 0 -or ($first|ConvertTo-Json -Depth 5 -Compress) -cne ($second|ConvertTo-Json -Depth 5 -Compress)){throw 'Fixture is not idempotent'}
 $script:taskTx.Commit();$first|ConvertTo-Json -Depth 5|Set-Content (Join-Path $taskHome 'hocbong-hsi56-fixture.json')
 "DEV synthetic Foundation facts committed: inserted=$created then0; existing data preserved."
}catch{if($null -ne $script:taskTx){try{$script:taskTx.Rollback()}catch{}};throw}
finally{if($null -ne $script:taskTx){$script:taskTx.Dispose()};$taskConnection.Dispose()}
