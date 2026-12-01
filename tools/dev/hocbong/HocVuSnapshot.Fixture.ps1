#requires -Version 7.0
[CmdletBinding()]
param([switch]$Apply)
# T04.3 synthetic academic input only; never uses import_excel.xlsx/CSV or changes accounts.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskConfig=Read-DevConfig (Get-DevHome $taskRoot)
if([IO.Path]::GetFullPath($taskConfig.Root) -ne $taskRoot){throw 'DEV checkout/config mismatch'}
$taskPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$taskConnection=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,$taskPort;Initial Catalog=ctsv_dev;Integrated Security=SSPI;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
$taskTx=$null;$taskInserted=0;$taskMarker='SYN-HB-T043-20261201';$taskScopeMarker='SYN-HB-V05-20261130'
function Read-SnapshotFixture([string]$Sql,[hashtable]$Values=@{}){
 $cmd=$taskConnection.CreateCommand();$cmd.Transaction=$script:taskTx;$cmd.CommandTimeout=30;$cmd.CommandText=$Sql
 foreach($key in $Values.Keys){[void]$cmd.Parameters.AddWithValue('@'+$key,$(if($null -eq $Values[$key]){[DBNull]::Value}else{$Values[$key]}))}
 try{$r=$cmd.ExecuteReader();try{while($r.Read()){$row=@{};for($i=0;$i -lt $r.FieldCount;$i++){$row[$r.GetName($i)]=if($r.IsDBNull($i)){$null}else{$r.GetValue($i)}};Write-Output $row}}finally{$r.Close()}}finally{$cmd.Dispose()}
}
function Ensure-SnapshotFixture([string]$Table,[hashtable]$Keys,[hashtable]$Fields){
 $where=($Keys.Keys|ForEach-Object{'['+$_+']=@'+$_}) -join ' AND ';$all=$Keys+$Fields
 $rows=@(Read-SnapshotFixture "SELECT * FROM dbo.[$Table] WITH(UPDLOCK,HOLDLOCK) WHERE $where" $Keys)
 if($rows.Count -gt 1){throw "Ambiguous SYN fixture $Table"}
 if(-not $rows.Count){
  $columns=($all.Keys|ForEach-Object{'['+$_+']'}) -join ',';$values=($all.Keys|ForEach-Object{'@'+$_}) -join ','
  $rows=@(Read-SnapshotFixture "INSERT dbo.[$Table]($columns) OUTPUT INSERTED.* VALUES($values)" $all);$script:taskInserted++
 }
 foreach($k in $all.Keys){
  $actual=$rows[0][$k];$expected=$all[$k]
  if($null -eq $expected){if($null -ne $actual){throw "Owned fixture changed: $Table/$k"}}
  elseif($expected -is [decimal]){if([decimal]$actual -ne $expected){throw "Owned fixture changed: $Table/$k"}}
  elseif([string]$actual -cne [string]$expected){throw "Owned fixture changed: $Table/$k"}
 }
 return [long]$rows[0].id
}
function Seed-SnapshotFixture{
 $terms=@(Read-SnapshotFixture "SELECT id FROM dbo.hoc_ky WHERE ma=N'8810' AND ten=N'SYN HB 0.5 · kỳ thực hành' AND he_thong_nguon_id IS NULL")
 if($terms.Count -ne 1){throw 'Expected existing owned SYN semester'};$term=[long]$terms[0].id
 $rounds=@(Read-SnapshotFixture "SELECT r.id,r.hoc_ky_id,r.ap_dung_dieu_kien_tot_nghiep FROM dbo.kkht_dot_xet r JOIN dbo.hb_anh_xa_ky_nguon m ON m.id=r.anh_xa_ky_nguon_id WHERE m.he_thong_nguon=N'CTSV' AND m.loai_ma=N'ctsv_hoc_ky_id' AND m.ma_ky_nguon=@term AND r.so_dot=1 AND r.phien_ban_dau_vao>0" @{term=[string]$term})
 if($rounds.Count -ne 1){throw 'Expected existing configured SYN first round'};$round=$rounds[0]
 $external=Ensure-SnapshotFixture 'he_thong_ngoai' @{ma=$taskMarker} @{}
 $course=Ensure-SnapshotFixture 'hoc_phan' @{he_thong_nguon_id=$external;ma_dinh_danh_ben_ngoai=$taskMarker+'-HP'} @{ma_hoc_phan_nguon=$taskMarker;ten_hoc_phan_nguon='Học phần thực hành snapshot HB'}
 $students=@{}
 foreach($key in @('A','B')){
  $owned=@(Read-SnapshotFixture "SELECT s.id,s.chuong_trinh_hien_tai_id FROM dbo.sinh_vien s JOIN dbo.chuong_trinh_dao_tao p ON p.id=s.chuong_trinh_hien_tai_id JOIN dbo.nganh_quoc_gia n ON n.id=p.nganh_quoc_gia_id WHERE s.mssv=@student AND p.ma=@program AND n.ma=@major AND s.he_thong_nguon_id IS NULL AND p.he_thong_nguon_id IS NULL AND s.dang_hien_dien_nguon=1" @{student=$taskScopeMarker+'-SV-'+$key;program=$taskScopeMarker+'-'+$key;major=$taskScopeMarker})
  if($owned.Count -ne 1){throw 'Expected exact existing owned SYN student/programme'};$student=[long]$owned[0].id;$students[$key]=$student
  $existing=@(Read-SnapshotFixture 'SELECT ma_dinh_danh_ben_ngoai FROM dbo.du_lieu_hoc_vu_dong_bo WHERE sinh_vien_id=@sv AND hoc_ky_id=@term' @{sv=$student;term=$term})
  if(@($existing|Where-Object{$_.ma_dinh_danh_ben_ngoai -cne ($taskMarker+'-'+$key)}).Count){throw 'Existing academic data is not owned; no overwrite/merge'}
  $avg=if($key -eq 'A'){[decimal]9.1}else{$null};$conduct=if($key -eq 'A'){'90'}else{$null}
  [void](Ensure-SnapshotFixture 'du_lieu_hoc_vu_dong_bo' @{sinh_vien_id=$student;hoc_ky_id=$term;ma_dinh_danh_ben_ngoai=$taskMarker+'-'+$key} @{chuong_trinh_dao_tao_id=[long]$owned[0].chuong_trinh_hien_tai_id;diem_tb_hoc_bong=$avg;diem_ren_luyen_nguon=$conduct;phien_ban_anh_xa='SYN-HB-academic-v1';he_thong_nguon_id=$null})
  [void](Ensure-SnapshotFixture 'kkht_ho_so_ky' @{sinh_vien_id=$student;hoc_ky_id=[long]$round.hoc_ky_id} @{du_dieu_kien_tot_nghiep=$(if($key -eq 'A'){$true}else{$null});nguon_tot_nghiep=$(if($key -eq 'A'){$taskMarker}else{$null})})
 }
 [void](Ensure-SnapshotFixture 'diem_ky_hoc' @{he_thong_nguon_id=$external;ma_dinh_danh_ben_ngoai=$taskMarker+'-DIEM-A'} @{sinh_vien_id=[long]$students.A;hoc_ky_id=$term;hoc_phan_id=$course;diem_nguon=[decimal]8.5;co_hoc_lai_nguon='1'})
 return @{marker=$taskMarker;database='ctsv_dev';roundId=[string]$round.id;studentA=[string]$students.A;studentB=[string]$students.B}
}
try{
 $taskConnection.Open()
 $g=@(Read-SnapshotFixture "SELECT CASE WHEN DB_NAME()=N'ctsv_dev' AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND SUSER_SNAME(owner_sid)=ORIGINAL_LOGIN() AND compatibility_level=160 AND collation_name=N'Vietnamese_100_CI_AS_SC' AND (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner')=N'ctsv-local-dev-v1' THEN 1 ELSE 0 END AS ok FROM sys.databases WHERE database_id=DB_ID()")
 if($g.Count -ne 1 -or $g[0].ok -ne 1){throw 'Wrong DEV DB/owner/marker/options'}
 $history=@(Read-SnapshotFixture 'SELECT MAX(TRY_CONVERT(int,version)) AS v FROM dbo.flyway_schema_history WHERE success=1')
 if($history[0].v -lt 57){throw 'Migrate current HB schema through daily launcher first'}
 if(-not $Apply){'PLAN ONLY: adds owned academic/grade/graduation input for existing SYN8810 A/B; no CSV/account/scope/rule changes.';return}
 $script:taskTx=$taskConnection.BeginTransaction([Data.IsolationLevel]::Serializable)
 $first=Seed-SnapshotFixture;$created=$script:taskInserted;$script:taskInserted=0;$second=Seed-SnapshotFixture
 if($script:taskInserted -ne 0 -or ($first|ConvertTo-Json -Compress) -cne ($second|ConvertTo-Json -Compress)){throw 'Fixture is not idempotent'}
 $script:taskTx.Commit();$first|ConvertTo-Json|Set-Content (Join-Path (Get-DevHome $taskRoot) 'hocbong-t043-fixture.json')
 "DEV SYN academic fixture committed: inserted=$created then0; CSV/accounts unchanged."
}catch{if($null -ne $script:taskTx){try{$script:taskTx.Rollback()}catch{}};throw}
finally{if($null -ne $script:taskTx){$script:taskTx.Dispose()};$taskConnection.Dispose()}
