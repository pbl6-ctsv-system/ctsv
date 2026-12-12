#requires -Version 7.0
[CmdletBinding()]
param([switch]$Apply,[switch]$TestRollback)
# Task-owned synthetic sources/history only. No accounts/passwords/grants, CSV updates or engine proof.
# NCTDT07_RETIRED_TOOL: no config, source query, seed or write is allowed on the retired contract.
throw 'NCTDT07_RETIRED_TOOL: Use tools/dev/hocbong/NhomCtdt.Fixture.ps1 and NhomCtdt.Smoke.ps1 for configured groups. This historical fixture is not compatible with V93.'
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskMarker='SYN-HB-V05-20261130'
function Assert-HbFixtureRow($Row,[hashtable]$Expected){
 foreach($key in $Expected.Keys){
  if(-not $Row.ContainsKey($key)){throw "Fixture missing field $key"}
  $actual=$Row[$key];$wanted=$Expected[$key]
  if($actual -is [datetime]){$actual=$actual.ToString('yyyy-MM-dd')}
  if($wanted -is [decimal]){if([decimal]$actual -ne $wanted){throw "Fixture collision at $key"}}
  elseif($null -eq $wanted){if($null -ne $actual){throw "Fixture collision at $key"}}
  elseif([string]$actual -cne [string]$wanted){throw "Fixture collision at $key"}
 }
 if($Row.ContainsKey('he_thong_nguon_id') -and $null -ne $Row.he_thong_nguon_id){throw 'Fixture belongs to SIS'}
 if($Row.ContainsKey('thoi_diem_xoa') -and $null -ne $Row.thoi_diem_xoa){throw 'Fixture is deleted; no resurrection'}
}
function New-HbFixtureCommand([string]$Sql,[hashtable]$Values=@{}){
 $cmd=$script:taskConnection.CreateCommand();$cmd.CommandTimeout=30;$cmd.Transaction=$script:taskTransaction;$cmd.CommandText=$Sql
 foreach($key in $Values.Keys){[void]$cmd.Parameters.AddWithValue('@'+$key, $(if($null -eq $Values[$key]){[DBNull]::Value}else{$Values[$key]}))}
 return $cmd
}
function Read-HbFixtureRows([string]$Sql,[hashtable]$Values=@{}){
 $cmd=New-HbFixtureCommand $Sql $Values
 try{$reader=$cmd.ExecuteReader();try{while($reader.Read()){$row=@{};for($i=0;$i -lt $reader.FieldCount;$i++){$row[$reader.GetName($i)]=if($reader.IsDBNull($i)){$null}else{$reader.GetValue($i)}};Write-Output $row}}finally{$reader.Close()}}finally{$cmd.Dispose()}
}
function Write-HbFixture([string]$Sql,[hashtable]$Values=@{}){$cmd=New-HbFixtureCommand $Sql $Values;try{[void]$cmd.ExecuteNonQuery()}finally{$cmd.Dispose()}}
function Ensure-HbFixture([string]$Table,[hashtable]$Key,[hashtable]$Fields){
 $where=($Key.Keys|ForEach-Object {'['+$_+']=@'+$_}) -join ' AND '
 $rows=@(Read-HbFixtureRows "SELECT * FROM dbo.[$Table] WITH(UPDLOCK,HOLDLOCK) WHERE $where" $Key)
 if($rows.Count -gt 1){throw "Ambiguous owned fixture $Table"}
 $values=@{};foreach($k in $Key.Keys){$values[$k]=$Key[$k]};foreach($k in $Fields.Keys){$values[$k]=$Fields[$k]}
 if($rows.Count){Assert-HbFixtureRow $rows[0] $values;return [long]$rows[0].id}
 $names=@($values.Keys);$columns=($names|ForEach-Object {'['+$_+']'}) -join ',';$parameters=($names|ForEach-Object {'@'+$_}) -join ','
 if($Table -eq 'hb_anh_xa_ky_nguon'){$columns+=',[xac_nhan_luc]';$parameters+=",TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')"}
 # Table/column names come only from the fixed plan below, never external input.
 Write-HbFixture "INSERT dbo.[$Table]($columns) VALUES($parameters)" $values
 $rows=@(Read-HbFixtureRows "SELECT * FROM dbo.[$Table] WITH(UPDLOCK,HOLDLOCK) WHERE $where" $Key);if($rows.Count -ne 1){throw 'Fixture insert not confirmed'}
 Assert-HbFixtureRow $rows[0] $values;$script:taskInserted++;$script:taskNewIds.Add($Table+':'+$rows[0].id)|Out-Null
 return [long]$rows[0].id
}
function Seed-HbV05Fixture{
 if($TestRollback){$actor=Ensure-HbFixture 'nguoi_dung' @{dia_chi_email=$taskMarker+'-test@example.invalid'} @{dang_hoat_dong=$true}}
 else{$users=@(Read-HbFixtureRows "SELECT * FROM dbo.nguoi_dung WHERE dia_chi_email=N'dev.specialist@example.invalid' AND dang_hoat_dong=1");if($users.Count -ne 1){throw 'Expected existing DEV specialist identity; no account creation'};$actor=[long]$users[0].id}
 $source=@{}
 foreach($term in @(@{code='8720';date='2088-01-01';name='SYN HB 0.5 · kỳ trước'},@{code='8810';date='2088-09-01';name='SYN HB 0.5 · kỳ thực hành'},@{code='8820';date='2089-01-01';name='SYN HB 0.5 · kỳ sau'})){
  $source[$term.code]=Ensure-HbFixture 'hoc_ky' @{ma=$term.code} @{ten=$term.name;ngay_bat_dau=$term.date;he_thong_nguon_id=$null}
 }
 $major=Ensure-HbFixture 'nganh_quoc_gia' @{ma=$taskMarker} @{ten='Ngành thực hành HB 0.5';he_thong_nguon_id=$null}
 $programs=@{}
 foreach($program in @(@{key='A';start='8720';type='CN'},@{key='B';start='8810';type='KS'},@{key='F';start='8820';type='CN'})){
  $name=if($program.key -eq 'F'){'CTĐT kỳ sau HB 0.5'}else{'CTĐT thực hành '+$program.key+' HB 0.5'}
  $id=Ensure-HbFixture 'chuong_trinh_dao_tao' @{ma=$taskMarker+'-'+$program.key} @{ten=$name;nganh_quoc_gia_id=$major;hoc_ky_bat_dau_id=$source[$program.start];loai_ctdt_nguon=$program.type;he_thong_nguon_id=$null}
  $programs[$program.key]=$id
  [void](Ensure-HbFixture 'sinh_vien' @{mssv=$taskMarker+'-SV-'+$program.key} @{chuong_trinh_hien_tai_id=$id;he_thong_nguon_id=$null})
 }
 # Only legacy snapshots need cohort/internal major; the modern programme fixture above does not.
 $cohort=Ensure-HbFixture 'khoa_hoc' @{ma=$taskMarker+'-LEGACY'} @{he_thong_nguon_id=$null}
 $oldMajor=Ensure-HbFixture 'nganh_noi_bo' @{ma=$taskMarker+'-LEGACY'} @{ten='Ngành nội bộ lịch sử SYN HB';he_thong_nguon_id=$null}
 $legacy=Get-Content (Join-Path $taskRoot 'src/test/resources/fixtures/hocbong/rules/valid-rule.json') -Raw -Encoding utf8|ConvertFrom-Json
 $basis=$taskMarker+' · quy tắc lịch sử định dạng1'
 $ruleRows=@(Read-HbFixtureRows 'SELECT * FROM dbo.kkht_phien_ban_quy_tac WITH(UPDLOCK,HOLDLOCK) WHERE can_cu=@basis' @{basis=$basis})
 $ruleFields=@{can_cu=$basis;dinh_dang_quy_tac=1;hieu_luc_tu='2094-01-01';hieu_luc_den=$null;dieu_kien_json=($legacy.conditions|ConvertTo-Json -Depth 20 -Compress);muc_abc_json=($legacy.levels|ConvertTo-Json -Depth 20 -Compress);thu_tu_uu_tien_json=($legacy.priority|ConvertTo-Json -Depth 20 -Compress);can_cu_hoc_phi_json=($legacy.tuitionBasis|ConvertTo-Json -Depth 20 -Compress);quy_tac_bang_diem_json=($legacy.tiePolicy|ConvertTo-Json -Depth 20 -Compress);ty_le_suat_cuoi=[decimal]0.5;cach_cap_suat_cuoi='REMAINING_FUND'}
 if($ruleRows.Count -gt 1){throw 'Ambiguous legacy rule fixture'}
 if(-not $ruleRows.Count){Write-HbFixture 'INSERT dbo.kkht_phien_ban_quy_tac(phien_ban,can_cu,hieu_luc_tu,hieu_luc_den,dieu_kien_json,muc_abc_json,thu_tu_uu_tien_json,can_cu_hoc_phi_json,quy_tac_bang_diem_json,ty_le_suat_cuoi,cach_cap_suat_cuoi,trang_thai) SELECT COALESCE(MAX(phien_ban),0)+1,@can_cu,@hieu_luc_tu,@hieu_luc_den,@dieu_kien_json,@muc_abc_json,@thu_tu_uu_tien_json,@can_cu_hoc_phi_json,@quy_tac_bang_diem_json,@ty_le_suat_cuoi,@cach_cap_suat_cuoi,N''draft'' FROM dbo.kkht_phien_ban_quy_tac' $ruleFields;$script:taskInserted++}
 $ruleRows=@(Read-HbFixtureRows 'SELECT * FROM dbo.kkht_phien_ban_quy_tac WHERE can_cu=@basis' @{basis=$basis});Assert-HbFixtureRow $ruleRows[0] $ruleFields;$legacyRule=[long]$ruleRows[0].id
 $roots=@{}
 foreach($format in @(1,2)){
  $code=if($format -eq 1){'8720'}else{'8820'};$year=if($format -eq 1){'2087-2088'}else{'2088-2089'}
  $period=Ensure-HbFixture 'hb_hoc_ky' @{nam_hoc=$year;thu_tu_ky=[int16]2} @{ngay_bat_dau=$(if($format -eq 1){'2088-01-01'}else{'2089-01-01'});ngay_ket_thuc=$null;trang_thai='draft'}
  $mapping=Ensure-HbFixture 'hb_anh_xa_ky_nguon' @{he_thong_nguon='CTSV';loai_ma='ctsv_hoc_ky_id';ma_ky_nguon=[string]$source[$code]} @{hoc_ky_id=$period;xac_nhan_boi=$actor}
  # Mapping confirmation time is supplied by the helper only on insert, using SQL UTC.
  $rootRows=@(Read-HbFixtureRows 'SELECT * FROM dbo.kkht_dot_xet WHERE hoc_ky_id=@period AND so_dot=1' @{period=$period})
  $rootFields=@{hoc_ky_id=$period;anh_xa_ky_nguon_id=$mapping;so_dot=1;ten_dot=$taskMarker+' · Đợt lịch sử định dạng '+$format;nguoi_tao_id=$actor}
  if(-not $rootRows.Count){Write-HbFixture 'INSERT dbo.kkht_dot_xet(hoc_ky_id,anh_xa_ky_nguon_id,so_dot,ten_dot,quy_tac_id,trang_thai,nguoi_tao_id) VALUES(@hoc_ky_id,@anh_xa_ky_nguon_id,@so_dot,@ten_dot,@rule,N''draft'',@nguoi_tao_id)' ($rootFields+@{rule=$legacyRule});$script:taskInserted++;$isNew=$true}else{$isNew=$false}
  $rootRows=@(Read-HbFixtureRows 'SELECT * FROM dbo.kkht_dot_xet WHERE hoc_ky_id=@period AND so_dot=1' @{period=$period});if($rootRows.Count -ne 1){throw 'Ambiguous legacy root'};Assert-HbFixtureRow $rootRows[0] $rootFields;$root=[long]$rootRows[0].id;$roots[[string]$format]=$root
  $scopes=@(Read-HbFixtureRows 'SELECT * FROM dbo.kkht_pham_vi_dot WHERE dot_xet_id=@root AND phien_ban=1' @{root=$root})
  if(-not $isNew -and -not $scopes.Count){throw 'Owned legacy history is missing; no reconstruction or root reset'}
  if(-not $scopes.Count){Write-HbFixture 'INSERT dbo.kkht_pham_vi_dot(dot_xet_id,phien_ban,cach_chon,phien_nguon,tao_boi,tao_luc,dinh_dang_pham_vi) VALUES(@root,1,N''groups'',@revision,@actor,TODATETIMEOFFSET(SYSUTCDATETIME(),''+00:00''),@format)' @{root=$root;revision=('A'*43);actor=$actor;format=[byte]$format};$script:taskInserted++}
  $scopes=@(Read-HbFixtureRows 'SELECT * FROM dbo.kkht_pham_vi_dot WHERE dot_xet_id=@root AND phien_ban=1' @{root=$root});Assert-HbFixtureRow $scopes[0] @{dinh_dang_pham_vi=$format;phien_nguon=('A'*43);cach_chon='groups';tao_boi=$actor};$scope=[long]$scopes[0].id
  $group=@{khoa_hoc_id=$cohort;ma_khoa_snapshot='Khóa lịch sử SYN';so_sv_nguon=$(if($format -eq 1){7}else{8});dinh_dang_pham_vi=[byte]$format;nganh_noi_bo_id=$(if($format -eq 1){$oldMajor}else{$null});nganh_quoc_gia_id=$(if($format -eq 2){$major}else{$null});chuong_trinh_dao_tao_id=$(if($format -eq 2){$programs.A}else{$null});ma_nganh_snapshot=$(if($format -eq 1){$taskMarker+'-LEGACY'}else{$taskMarker});ten_nganh_snapshot=$(if($format -eq 1){'Ngành nội bộ lịch sử SYN HB'}else{'Ngành thực hành HB 0.5'});ma_ctdt_snapshot=$(if($format -eq 2){$taskMarker+'-A'}else{$null});ten_ctdt_snapshot=$(if($format -eq 2){'CTĐT thực hành A HB 0.5'}else{$null})}
  [void](Ensure-HbFixture 'kkht_nhom_pham_vi' @{pham_vi_id=$scope} $group)
  if($isNew){Write-HbFixture 'UPDATE dbo.kkht_dot_xet SET pham_vi_hien_tai_id=@scope WHERE id=@root AND pham_vi_hien_tai_id IS NULL AND phien_ban_dau_vao=0' @{scope=$scope;root=$root}}
 }
 return @{marker=$taskMarker;database=$script:taskDatabase;sourceSemesterId=[string]$source['8810'];priorSemesterId=[string]$source['8720'];futureSemesterId=[string]$source['8820'];nationalMajorId=[string]$major;programA=[string]$programs.A;programB=[string]$programs.B;programFuture=[string]$programs.F;legacyRuleId=[string]$legacyRule;legacyRound1=[string]$roots['1'];legacyRound2=[string]$roots['2']}
}
$script:taskDatabase=if($TestRollback){'ctsv_hocbong_test'}else{'ctsv_dev'}
if(-not $TestRollback){$taskConfig=Read-DevConfig (Get-DevHome $taskRoot);if([IO.Path]::GetFullPath($taskConfig.Root) -ne $taskRoot){throw 'DEV checkout/config mismatch'}}
$taskPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
$script:taskConnection=[Data.SqlClient.SqlConnection]::new("Server=tcp:localhost,$taskPort;Initial Catalog=$script:taskDatabase;Integrated Security=SSPI;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
$script:taskTransaction=$null;$script:taskInserted=0;$script:taskNewIds=[Collections.Generic.HashSet[string]]::new()
try{
 $script:taskConnection.Open();$property=if($TestRollback){'hoc_bong_test_owner'}else{'ctsv_dev_owner'};$marker=if($TestRollback){'ctsv-hoc-bong-t01-20261119'}else{'ctsv-local-dev-v1'}
 $guard=@(Read-HbFixtureRows "SELECT DB_NAME() AS db,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) AS instance,SUSER_SNAME(owner_sid) AS owner,ORIGINAL_LOGIN() AS login,compatibility_level AS compat,collation_name AS collation,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=@property) AS marker FROM sys.databases WHERE database_id=DB_ID()" @{property=$property})
 Assert-HbFixtureRow $guard[0] @{db=$script:taskDatabase;instance='DEV2022';owner=$guard[0].login;compat=160;collation='Vietnamese_100_CI_AS_SC';marker=$marker}
 if(-not $Apply -and -not $TestRollback){Write-Output "PLAN ONLY: $script:taskDatabase guard verified. Use -Apply to add owned SYN sources/legacy history; no CSV/account/grant updates.";return}
 $script:taskTransaction=$script:taskConnection.BeginTransaction([Data.IsolationLevel]::Serializable)
 $before=@(Read-HbFixtureRows 'SELECT COUNT_BIG(*) AS n FROM dbo.hb_to_hop_dao_tao')[0].n
 $first=Seed-HbV05Fixture;$created=$script:taskInserted;$script:taskInserted=0;$second=Seed-HbV05Fixture
 if($script:taskInserted -ne 0){throw 'Fixture not idempotent'};Assert-HbFixtureRow $second $first
 if(@(Read-HbFixtureRows 'SELECT COUNT_BIG(*) AS n FROM dbo.hb_to_hop_dao_tao')[0].n -ne $before){throw 'Retired table was modified'}
 if($TestRollback){$script:taskTransaction.Rollback();Write-Output "TEST ROLLBACK PASS: inserted=$created then0; IDs stable; retired table unchanged; no DEV access."}
 else{$script:taskTransaction.Commit();$first|ConvertTo-Json|Set-Content (Join-Path (Get-DevHome $taskRoot) 'hocbong-v05-fixture.json') -Encoding utf8;Write-Output "DEV fixture committed: inserted=$created then0; IDs stable; no CSV/account/grant updates."}
}catch{if($null -ne $script:taskTransaction){try{$script:taskTransaction.Rollback()}catch{}};throw}
finally{if($null -ne $script:taskTransaction){$script:taskTransaction.Dispose()};$script:taskConnection.Dispose()}
