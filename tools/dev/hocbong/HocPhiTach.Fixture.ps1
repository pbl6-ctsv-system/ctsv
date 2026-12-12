#requires -Version 7.0
[CmdletBinding()]param([switch]$Apply)
# Own SYN9710 input catalogue, three students/fees and explicit synthetic opening balance. No existing row updates.
# NCTDT07_RETIRED_TOOL: no config, source query, seed or write is allowed on the retired contract.
throw 'NCTDT07_RETIRED_TOOL: Use tools/dev/hocbong/NhomCtdt.Fixture.ps1 and NhomCtdt.Smoke.ps1 for configured groups. This historical fixture is not compatible with V93.'
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot;$config=Read-DevConfig $taskHome
if([IO.Path]::GetFullPath($config.Root) -cne $taskRoot){throw 'DEV checkout mismatch'}
$taskPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$taskConnection=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,$taskPort;Initial Catalog=ctsv_dev;Integrated Security=SSPI;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
$taskTx=$null;$taskMarker='SYN-HB-HPTS-20261212';$taskInserted=0
function Read-ExportFixture([string]$Sql,[hashtable]$Values=@{}){
 $cmd=$taskConnection.CreateCommand();$cmd.Transaction=$script:taskTx;$cmd.CommandTimeout=30;$cmd.CommandText=$Sql
 foreach($k in $Values.Keys){[void]$cmd.Parameters.AddWithValue('@'+$k,$(if($null -eq $Values[$k]){[DBNull]::Value}else{$Values[$k]}))}
 try{$r=$cmd.ExecuteReader();try{while($r.Read()){$row=@{};for($i=0;$i -lt $r.FieldCount;$i++){$row[$r.GetName($i)]=if($r.IsDBNull($i)){$null}else{$r.GetValue($i)}};Write-Output $row}}finally{$r.Close()}}finally{$cmd.Dispose()}
}
function Ensure-ExportFixture([string]$Table,[hashtable]$Keys,[hashtable]$Fields){
 if($Table -notin @('hoc_ky','don_vi','nganh_quoc_gia','nganh_noi_bo','khoa_hoc','chuong_trinh_dao_tao','sinh_vien','he_thong_ngoai','hoc_phan','du_lieu_hoc_vu_dong_bo','diem_ky_hoc','hoc_phi_sinh_vien_ky','kkht_nhom_quy')){throw 'Nonwhitelisted fixture table'}
 $where=($Keys.Keys|ForEach-Object{'['+$_+']=@'+$_}) -join ' AND ';$all=$Keys+$Fields
 $rows=@(Read-ExportFixture "SELECT * FROM dbo.[$Table] WITH(UPDLOCK,HOLDLOCK) WHERE $where" $Keys)
 if($rows.Count -gt 1){throw "Ambiguous fixture $Table"}
 if(-not $rows.Count){$columns=($all.Keys|ForEach-Object{'['+$_+']'}) -join ',';$values=($all.Keys|ForEach-Object{'@'+$_}) -join ',';$rows=@(Read-ExportFixture "INSERT dbo.[$Table]($columns) OUTPUT INSERTED.* VALUES($values)" $all);$script:taskInserted++}
 if($Table -in @('hoc_ky','don_vi','nganh_quoc_gia','nganh_noi_bo','khoa_hoc','chuong_trinh_dao_tao','sinh_vien') -and $rows[0].ContainsKey('he_thong_nguon_id') -and $null -ne $rows[0].he_thong_nguon_id){throw 'Catalogue/student belongs to another source'}
 foreach($k in $all.Keys){$a=$rows[0][$k];$b=$all[$k];$same=if($b -is [decimal]){[decimal]$a -eq $b}elseif($b -is [DateTimeOffset]){[DateTimeOffset]$a -eq $b}else{[string]$a -ceq [string]$b};if(-not $same){throw "Owned fixture changed $Table/$k; never overwrite"}}
 return [long]$rows[0].id
}
function Seed-ExportFixture {
 $term=Ensure-ExportFixture 'hoc_ky' @{ma='9710'} @{ten=$taskMarker;ngay_bat_dau=[datetime]'2097-09-01'}
 $faculty=Ensure-ExportFixture 'don_vi' @{ma=$taskMarker+'-KHOA'} @{ten='Khoa SYN xuất học bổng';loai_don_vi='KHOA'}
 $national=Ensure-ExportFixture 'nganh_quoc_gia' @{ma=$taskMarker+'-QG'} @{ten='Ngành QG SYN xuất';don_vi_id=$faculty}
 $major=Ensure-ExportFixture 'nganh_noi_bo' @{ma=$taskMarker+'-NB'} @{ten='Ngành SYN xuất học bổng';nganh_quoc_gia_id=$national}
 $cohort=Ensure-ExportFixture 'khoa_hoc' @{ma=$taskMarker+'-K97'} @{nam_tuyen_sinh_nguon='2097'}
 $programmes=@();foreach($type in @('CN','KS')){$programmes+=Ensure-ExportFixture 'chuong_trinh_dao_tao' @{ma=$taskMarker+'-'+$type} @{ten='CTĐT SYN xuất '+$type;nganh_noi_bo_id=$major;nganh_quoc_gia_id=$national;bat_dau_nguon='2097';hoc_ky_bat_dau_id=$term;loai_ctdt_nguon=$type}}
 $external=Ensure-ExportFixture 'he_thong_ngoai' @{ma=$taskMarker} @{}
 $course=Ensure-ExportFixture 'hoc_phan' @{he_thong_nguon_id=$external;ma_dinh_danh_ben_ngoai=$taskMarker+'-HP'} @{ma_hoc_phan_nguon='SYN091A'}
 $when=[DateTimeOffset]'2026-12-12T00:00:00Z';$students=@()
 foreach($p in @(@{Suffix='A';Programme=$programmes[0];Average=[decimal]::Parse('9.2',[Globalization.CultureInfo]::InvariantCulture);Conduct='95';Fee=[decimal]::Parse('6000000',[Globalization.CultureInfo]::InvariantCulture);Due=[decimal]::Parse('10000000',[Globalization.CultureInfo]::InvariantCulture)},@{Suffix='B';Programme=$programmes[1];Average=[decimal]::Parse('8.2',[Globalization.CultureInfo]::InvariantCulture);Conduct='85';Fee=[decimal]::Parse('4000000',[Globalization.CultureInfo]::InvariantCulture);Due=[decimal]::Parse('10000000',[Globalization.CultureInfo]::InvariantCulture)},@{Suffix='C';Programme=$programmes[0];Average=$null;Conduct=$null;Fee=[decimal]::Parse('3000000',[Globalization.CultureInfo]::InvariantCulture);Due=$null})){
  $student=Ensure-ExportFixture 'sinh_vien' @{mssv=$taskMarker+'-'+$p.Suffix} @{ho_ten='Sinh viên SYN xuất '+$p.Suffix;chuong_trinh_hien_tai_id=$p.Programme};$students+=[string]$student
  [void](Ensure-ExportFixture 'du_lieu_hoc_vu_dong_bo' @{sinh_vien_id=$student;hoc_ky_id=$term;chuong_trinh_dao_tao_id=$p.Programme} @{diem_tb_hoc_bong=$p.Average;diem_ren_luyen_nguon=$p.Conduct;du_dieu_kien_tot_nghiep=$null})
  if($p.Suffix -ne 'C'){[void](Ensure-ExportFixture 'diem_ky_hoc' @{he_thong_nguon_id=$external;ma_dinh_danh_ben_ngoai=$taskMarker+'-DIEM-'+$p.Suffix} @{hoc_ky_id=$term;sinh_vien_id=$student;hoc_phan_id=$course;diem_nguon=[decimal]::Parse('8',[Globalization.CultureInfo]::InvariantCulture);co_hoc_lai_nguon='0'})}
  [void](Ensure-ExportFixture 'hoc_phi_sinh_vien_ky' @{he_thong_nguon_id=$external;ma_dinh_danh_ben_ngoai=$taskMarker+'-FEE-'+$p.Suffix} @{sinh_vien_id=$student;hoc_ky_id=$term;hoc_phi_da_nop=$p.Fee;hoc_phi=$p.Due;hoc_ky_ma_goc_nguon='9710';ma_ho_so_goc_nguon=$taskMarker+'-'+$p.Suffix;thoi_diem_tao=$when;thoi_diem_cap_nhat=$when;sha256_ban_ghi_nguon=('a'*64);phien_ban_anh_xa='SYN-HPTS-v1';trang_thai_chuan_hoa='VALID'})
 }
 [void](Ensure-ExportFixture 'kkht_nhom_quy' @{hoc_ky_id=$term;khoa_hoc_id=$cohort;nganh_noi_bo_id=$major} @{so_du_ky_truoc=[decimal]::Parse('30000000',[Globalization.CultureInfo]::InvariantCulture);can_cu_so_du=$taskMarker+' GIẢ LẬP, không là quyết toán thực tế'})
 $rules=@(Read-ExportFixture "SELECT id FROM dbo.kkht_phien_ban_quy_tac WHERE so_quyet_dinh=N'1414/QĐ-ĐHBK' AND phien_ban=1 AND dinh_dang_quy_tac=2")
 if($rules.Count -ne 1){throw 'Approved 1414 version1 missing/ambiguous; never invent a policy'}
 return @{Task='HPTS';Marker=$taskMarker;Database='ctsv_dev';SemesterId=[string]$term;CohortId=[string]$cohort;FacultyId=[string]$faculty;InternalMajorId=[string]$major;ProgrammeIds=@($programmes|ForEach-Object{[string]$_});StudentIds=$students;RuleVersionId=[string]$rules[0].id;RoundRequestId='a0880000-1212-4000-8000-000000000001';ExpectedTuition='13000000';ExpectedBudget='31040000';ExpectedSelectedCount=2;ExpectedAmount='27000000';ExpectedRemaining='4040000'}
}
try{
 $taskConnection.Open();$guard=@(Read-ExportFixture "SELECT CASE WHEN DB_NAME()=N'ctsv_dev' AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))=N'DEV2022' AND SUSER_SNAME(owner_sid)=ORIGINAL_LOGIN() AND compatibility_level=160 AND collation_name=N'Vietnamese_100_CI_AS_SC' AND (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner')=N'ctsv-local-dev-v1' THEN 1 ELSE 0 END AS ok FROM sys.databases WHERE database_id=DB_ID()")
 if($guard.Count -ne 1 -or $guard[0].ok -ne 1){throw 'DEV owner/marker mismatch'}
 if(-not $Apply){'PLAN ONLY: new owned SYN9710/3SV/2eligible, no source/CSV/user updates';return}
 $script:taskTx=$taskConnection.BeginTransaction([Data.IsolationLevel]::Serializable)
 $first=Seed-ExportFixture;$created=$script:taskInserted;$script:taskInserted=0;$second=Seed-ExportFixture
 if($script:taskInserted -ne 0 -or ($first|ConvertTo-Json -Depth 7 -Compress) -cne ($second|ConvertTo-Json -Depth 7 -Compress)){throw 'Fixture idempotency failure'}
 $taskTx.Commit();$first|ConvertTo-Json -Depth 7|Set-Content (Join-Path $taskHome 'hocbong-hpts-fixture.json')
 "HPTS SYN9710 committed: inserted=$created then0; no existing row updates"
}catch{if($null -ne $taskTx){try{$taskTx.Rollback()}catch{}};throw}finally{if($null -ne $taskTx){$taskTx.Dispose()};$taskConnection.Dispose()}
