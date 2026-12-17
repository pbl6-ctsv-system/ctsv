#requires -Version 7.0
[CmdletBinding()]
param([ValidateSet('plan','seed','status','smoke')][string]$Action='plan')
# v1.0.0: owner-authorized synthetic inbox for CV classification. No signatures or edits to old dossiers.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$knRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $knRoot 'tools/dev/Dev.Common.ps1')
$knCfg=Read-DevConfig (Get-DevHome $knRoot)
if($knCfg.Root -cne $knRoot -or $knCfg.BackendPort -ne 8443 -or $knCfg.FrontendPort -ne 5173){throw 'Exact owned DEV checkout/ports required'}
$knPackage='ctsv.shcn.dev.recommendations-demo';$knVersion='1.0.0';$knMarker='shcn_dev_recommendations_demo_v1'
$knTitle='DEV DEMO - Tổng hợp kiến nghị - 16/12/2026 (mô phỏng)'
$knBase='https://127.0.0.1:8443';$knOrigin='https://127.0.0.1:5173';$knOut=Join-Path $knRoot 'target/shcn-kn-dev-seed'
$script:knTx=$null;$knDb=$null;$knToken=$null;$knRound=0L
$knUnits=@(
 @{Code='DEV-KN-CTSV';Name='DEMO - Phòng Công tác Sinh viên';Branch='100'},
 @{Code='DEV-KN-CSVC';Name='DEMO - Phòng Cơ sở vật chất';Branch='100'},
 @{Code='DEV-KN-DAOTAO';Name='DEMO - Phòng Đào tạo';Branch='100'},
 @{Code='DEV-KN-KHOA';Name='DEMO - Khoa phối hợp xử lý';Branch='199'}
)
$knTopics=@('Đề nghị nâng cấp Wi-Fi trong khu giảng đường.','Đề nghị sửa quạt và máy chiếu trong phòng học.','Đề nghị bổ sung đầu sách tại thư viện.','Đề nghị công bố lịch thi sớm.','Đề nghị hỗ trợ sinh viên khó khăn về học phí.','Đề nghị bổ sung chỗ để xe cho sinh viên.','Đề nghị tăng thời gian mở cửa phòng tự học.','Đề nghị hướng dẫn thủ tục miễn giảm học phí.','Đề nghị cập nhật thông tin học bổng đúng hạn.','Đề nghị cải thiện vệ sinh khu học tập.','Đề nghị kiểm tra an toàn phòng thí nghiệm.','Đề nghị bổ sung ổ cắm và ánh sáng phòng tự học.')
function Rows([string]$sql,[object[]]$values=@()){
 $c=$knDb.CreateCommand();$c.CommandText=$sql;$c.CommandTimeout=30;if($script:knTx){$c.Transaction=$script:knTx}
 for($i=0;$i -lt $values.Count;$i++){[void]$c.Parameters.AddWithValue("@p$i",$(if($null -eq $values[$i]){[DBNull]::Value}else{$values[$i]}))}
 try{$r=$c.ExecuteReader();try{while($r.Read()){$v=[ordered]@{};for($i=0;$i -lt $r.FieldCount;$i++){$v[$r.GetName($i)]=if($r.IsDBNull($i)){$null}else{$r.GetValue($i)}};[pscustomobject]$v}}finally{$r.Dispose()}}finally{$c.Dispose()}
}
function Scalar([string]$sql,[object[]]$values=@()){$r=@(Rows $sql $values);if($r.Count -ne 1){throw 'Exactly one scalar required'};($r[0].PSObject.Properties|Select-Object -First 1).Value}
function Hash([string]$value){[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($value)))}
function Ledger([string]$name){$v=Scalar 'SELECT (SELECT CONVERT(nvarchar(4000),value) FROM sys.extended_properties WHERE class=0 AND name=@p0) value' @($name);if($v){$v|ConvertFrom-Json -AsHashtable}else{$null}}
function Store-Ledger($value){$j=$value|ConvertTo-Json -Depth 7 -Compress;if([Text.Encoding]::Unicode.GetByteCount($j) -gt 7400){throw 'Ledger too large'};if(Ledger $knMarker){[void](Rows 'EXEC sys.sp_updateextendedproperty @name=@p0,@value=@p1' @($knMarker,$j))}else{[void](Rows 'EXEC sys.sp_addextendedproperty @name=@p0,@value=@p1' @($knMarker,$j))}}
function Api([string]$method,[string]$path,[string]$token,$body=$null){
 if(-not $path.StartsWith('/api/')){throw 'Only local API routes allowed'}
 $headers=@{Origin=$knOrigin;'X-CSRF-Protection'='1'};if($token){$headers.Authorization='Bearer '+$token}
 $a=@{Uri=$knBase+$path;Method=$method;Headers=$headers;TimeoutSec=30;SkipHttpErrorCheck=$true}
 if($null -ne $body){$a.ContentType='application/json';$a.Body=[Text.Encoding]::UTF8.GetBytes(($body|ConvertTo-Json -Depth 7 -Compress))}
 $r=Invoke-WebRequest @a;$value=if($r.RawContentLength -and $r.Headers['Content-Type'] -like '*json*'){ConvertFrom-DevResponse $r.Content}else{$null}
 @{Status=[int]$r.StatusCode;Body=$value;Raw=$r.Content}
}
function Expect($response,[int]$status,[string]$name){if($response.Status -ne $status){$code=if($response.Body -and $response.Body.PSObject.Properties['code']){$response.Body.code}else{'UNEXPECTED'};throw "$name HTTP $($response.Status) $code; credentials/body omitted"}}
function Login([string]$name,[string]$secret){$password=Open-DevSecret $secret;try{$r=Api POST '/api/xac-thuc/dang-nhap' '' @{username=$name;password=$password};Expect $r 200 "Login $name";[string]$r.Body.accessToken}finally{$password=$null}}
function Clone([string]$table,[long]$donor,[Collections.IDictionary]$overrides){
 if($table -cnotin @('shcn_dot_sinh_hoat','shcn_doi_tuong_ap_dung','shcn_mau_bien_ban','shcn_lich_hop_lop','shcn_bien_ban_lop','shcn_thong_bao_dot')){throw 'Clone whitelist required'}
 $cols=@(Rows "SELECT name FROM sys.columns WHERE object_id=OBJECT_ID(@p0) AND is_identity=0 AND is_computed=0 AND system_type_id<>189 ORDER BY column_id" @('shcn.'+$table))
 foreach($key in $overrides.Keys){if($key -cnotin @($cols.name)){throw "Unexpected override column $key"}}
 $values=[Collections.Generic.List[object]]::new();$select=[Collections.Generic.List[string]]::new();$names=[Collections.Generic.List[string]]::new()
 foreach($col in $cols){$name=[string]$col.name;if($name -notmatch '^[a-z_]+$'){throw 'Column whitelist failed'};$names.Add('['+$name+']');if($overrides.Contains($name)){$select.Add('@p'+$values.Count);$values.Add($overrides[$name])}else{$select.Add('['+$name+']')}}
 $donorParam='@p'+$values.Count;$values.Add($donor)
 [long](Scalar ("INSERT shcn.[$table]("+($names -join ',')+") SELECT "+($select -join ',')+" FROM shcn.[$table] WHERE id=$donorParam;SELECT CAST(SCOPE_IDENTITY() AS bigint) value") $values.ToArray())
}
function Protected {
 $map=[ordered]@{}
 foreach($table in @(Rows "SELECT t.name FROM sys.tables t JOIN sys.schemas s ON s.schema_id=t.schema_id WHERE s.name=N'shcn' ORDER BY t.name")){
  $name=[string]$table.name;if($name -notmatch '^shcn_[a-z_]+$'){throw 'SHCN table whitelist required'}
  $pk=[string](Scalar "SELECT STRING_AGG(QUOTENAME(c.name),',') WITHIN GROUP(ORDER BY k.key_ordinal) value FROM sys.indexes i JOIN sys.index_columns k ON k.object_id=i.object_id AND k.index_id=i.index_id JOIN sys.columns c ON c.object_id=k.object_id AND c.column_id=k.column_id WHERE i.is_primary_key=1 AND i.object_id=OBJECT_ID(@p0)" @('shcn.'+$name));if(-not $pk){throw 'Primary key required'}
  $where=if($name -ceq 'shcn_dot_sinh_hoat'){' WHERE id<>@p0'}elseif([int](Scalar 'SELECT COUNT(*) value FROM sys.columns WHERE object_id=OBJECT_ID(@p0) AND name=N''ma_dot''' @('shcn.'+$name)) -eq 1){' WHERE ma_dot<>@p0'}else{''}
  $map[$name]=Hash ([string](Scalar ("SELECT (SELECT * FROM shcn.[$name]"+$where+" ORDER BY $pk FOR JSON PATH,INCLUDE_NULL_VALUES) value") @($knRound)))
 }
 foreach($table in @('flyway_schema_history','yeu_cau_ky','lan_goi_dich_vu_ky','bien_nhan_ky','tep_ket_qua_ky','TaiKhoan','TaiKhoan_VaiTro','phan_quyen_nguoi_dung')){
  $pk=if($table -eq 'flyway_schema_history'){'installed_rank'}elseif($table -eq 'TaiKhoan_VaiTro'){'TaiKhoanID,VaiTroID'}else{'id'}
  $map[$table]=Hash ([string](Scalar "SELECT (SELECT * FROM dbo.[$table] ORDER BY $pk FOR JSON PATH,INCLUDE_NULL_VALUES) value"))
 }
 $map.Units=Hash ([string](Scalar "SELECT (SELECT * FROM dbo.don_vi WHERE ma NOT IN(N'DEV-KN-CTSV',N'DEV-KN-CSVC',N'DEV-KN-DAOTAO',N'DEV-KN-KHOA') ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES) value"))
 return $map
}
function Unchanged($before){$after=Protected;$changed=@($before.Keys|Where-Object {$before[$_] -cne $after[$_]});if($changed.Count){throw ('Protected data changed: '+($changed -join ','))}}
try{
 $port=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
 if($port -lt 1 -or $port -gt 65535){throw 'DEV SQL port required'}
 $knDb=[Data.SqlClient.SqlConnection]::new("Server=127.0.0.1,$port;Database=ctsv_dev;Integrated Security=true;Encrypt=true;TrustServerCertificate=true;Connect Timeout=10;Application Name=SHCN KN synthetic seed v1")
 $knDb.Open();$g=@(Rows "SELECT DB_NAME() db,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,CASE WHEN owner_sid=SUSER_SID() THEN 1 ELSE 0 END owned,compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner') marker FROM sys.databases WHERE database_id=DB_ID()")
 if($g.Count -ne 1 -or $g[0].db -cne 'ctsv_dev' -or $g[0].instance_name -cne 'DEV2022' -or $g[0].owned -ne 1 -or $g[0].marker -cne 'ctsv-local-dev-v1' -or $g[0].compatibility_level -ne 160 -or $g[0].collation_name -cne 'Vietnamese_100_CI_AS_SC'){throw 'Owned DEV2022/ctsv_dev guard failed'}
 $catalog=Ledger 'shcn_dev_catalog_v1';if(-not $catalog){throw 'Existing owned synthetic SHCN catalog required'}
 $saved=Ledger $knMarker
 if($saved -and ($saved.Package -cne $knPackage -or $saved.Version -cne $knVersion -or $saved.Source -ne $catalog.Source)){throw 'Unexpected package/version/source; no implicit upgrade'}
 if($saved){
  $knRound=[long]$saved.Round;if($saved.State -cnotin @('BASE_READY','READY') -or [int](Scalar 'SELECT COUNT(*) value FROM shcn.shcn_dot_sinh_hoat WHERE id=@p0 AND ten_dot=@p1 AND ma_nguoi_tao=@p2' @($knRound,$knTitle,[string]$saved.Actor)) -ne 1){throw 'Owned demo round/stage changed or missing; no overwrite'}
  foreach($unit in $knUnits){if([int](Scalar 'SELECT COUNT(*) value FROM dbo.don_vi WHERE id=@p0 AND ma=@p1 AND he_thong_nguon_id=@p2 AND ma_dinh_danh_ben_ngoai=@p3 AND dang_hien_dien_nguon=1' @($saved.Units[$unit.Code],$unit.Code,$catalog.Source,($knPackage+':'+$unit.Code))) -ne 1){throw 'Owned demo unit changed, removed or inactive; no takeover/reactivation'}}
 }
 $before=Protected;$created=$false;$now=[DateTimeOffset]::UtcNow
 $sourceSchedules=@(Rows 'SELECT * FROM shcn.shcn_lich_hop_lop WHERE ma_dot=68 ORDER BY ma_khoa,ma_lop')
 if($sourceSchedules.Count -ne 3 -or @($sourceSchedules.ma_khoa|Sort-Object -Unique).Count -ne 2){throw 'Three owned donor schedules / two faculties required'}
 $donorTemplate=[long](Scalar 'SELECT id value FROM shcn.shcn_mau_bien_ban WHERE ma_dot=68 AND trang_thai=N''DA_KHOA''')
 $donorNotice=[long](Scalar 'SELECT ma_thong_bao_phat_hanh value FROM shcn.shcn_dot_sinh_hoat WHERE id=68 AND trang_thai=N''DA_PHAT_HANH''')
 if($Action -eq 'seed' -and -not $saved){
  foreach($unit in $knUnits){if([int](Scalar 'SELECT COUNT(*) value FROM dbo.don_vi WHERE ma=@p0' @($unit.Code)) -ne 0){throw 'Synthetic unit code exists outside ledger; no takeover'}}
  if([int](Scalar 'SELECT COUNT(*) value FROM shcn.shcn_dot_sinh_hoat WHERE ten_dot=@p0' @($knTitle)) -ne 0){throw 'Demo round exists outside ledger; no takeover'}
  $knToken=Login 'dev.admin' $knCfg.Accounts.admin.Password;$self=Api GET '/api/xac-thuc/toi' $knToken;Expect $self 200 'Admin identity'
  $actor=[long](Scalar 'SELECT nguoi_dung_id value FROM dbo.dinh_danh_dang_nhap WHERE ma_nha_cung_cap=@p0 AND ma_chu_the_dang_nhap=@p1 AND thoi_diem_xac_minh IS NOT NULL' @($knBase,([string]$self.Body.accountId).ToLowerInvariant()));$knToken=$null
  [void](Rows "DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=N'shcn.dev.kn-demo.v1',@LockMode='Exclusive',@LockOwner='Session',@LockTimeout=5000;IF @r<0 THROW 52025,'KN demo seed lock unavailable',1;")
  $script:knTx=$knDb.BeginTransaction([Data.IsolationLevel]::Serializable)
  try{
   if(Ledger $knMarker){throw 'Seed raced; read status before retry'}
   if([int](Scalar "SELECT COUNT(*) value FROM shcn.shcn_dot_sinh_hoat WHERE ma_hoc_ky='2610' AND trang_thai IN('NHAP','BI_TRA_LAI')") -ne 0){throw 'Existing draft round in 2610; do not reset it to seed this fixture'}
   $unitIds=[ordered]@{}
   foreach($u in $knUnits){$unitIds[$u.Code]=[long](Scalar 'INSERT dbo.don_vi(ma,ten,ma_bo_phan_nguon,is_us_nguon,luu_tru_nguon,he_thong_nguon_id,ma_dinh_danh_ben_ngoai,dang_hien_dien_nguon,thoi_diem_tao) VALUES(@p0,@p1,@p2,N''1'',N''0'',@p3,@p4,1,@p5);SELECT CAST(SCOPE_IDENTITY() AS bigint) value' @($u.Code,$u.Name,$u.Branch,$catalog.Source,($knPackage+':'+$u.Code),$now))}
   $knRound=Clone 'shcn_dot_sinh_hoat' 68 ([ordered]@{ten_dot=$knTitle;trang_thai='NHAP';ma_nguoi_tao=[string]$actor;ma_nguoi_phat_hanh=$null;ngay_phat_hanh=$null;ma_thong_bao_phat_hanh=$null;ngay_tao=$now;ngay_cap_nhat=$now})
   $template=Clone 'shcn_mau_bien_ban' $donorTemplate ([ordered]@{ma_dot=$knRound;ten_mau='DEMO KN - mẫu mô phỏng, không ký CA';ma_nguoi_cap_nhat=[string]$actor;ngay_tao=$now;ngay_cap_nhat=$now})
   $audiences=[ordered]@{};$schedules=[Collections.Generic.List[long]]::new();$minutes=[Collections.Generic.List[long]]::new();$reports=[Collections.Generic.List[long]]::new()
   foreach($s in $sourceSchedules){
    $audienceKey=[string]$s.ma_doi_tuong_ap_dung
    if(-not $audiences.Contains($audienceKey)){$audiences[$audienceKey]=Clone 'shcn_doi_tuong_ap_dung' $s.ma_doi_tuong_ap_dung ([ordered]@{ma_dot=$knRound;ngay_tao=$now;ngay_cap_nhat=$now})}
    $schedule=Clone 'shcn_lich_hop_lop' $s.id ([ordered]@{ma_dot=$knRound;ma_doi_tuong_ap_dung=$audiences[$audienceKey];ma_dat_phong=$null;ngay_tao=$now;ngay_cap_nhat=$now});$schedules.Add($schedule)
    $snapshot=@{tenLop=$s.ma_lop;synthetic=$true;fixture=$knPackage}|ConvertTo-Json -Compress
    $minute=Clone 'shcn_bien_ban_lop' 12 ([ordered]@{ma_dot=$knRound;ma_khoa=$s.ma_khoa;ma_lich_hop=$schedule;ma_mau=$template;trang_thai='DANG_SOAN';noi_dung='{}';thong_tin_chot=$snapshot;ma_sinh_vien_lop_truong='DEV-KN-DEMO-LT';ma_giao_vien_ky=$null;ma_ho_so_tai_lieu=($knPackage+':minutes:'+ $schedule);ngay_tao=$now;ngay_cap_nhat=$now});$minutes.Add($minute)
   }
   $originals=[Collections.Generic.List[long]]::new()
   for($i=0;$i -lt 36;$i++){
    $class=$i%3;$topic=if($i -ge 34){$knTopics[1]}elseif($i -ge 32){$knTopics[0]}else{$knTopics[[int][Math]::Floor($i/3)%$knTopics.Count]}
    $text=('[DEMO KN-{0:D2}] {1}' -f ($i+1),$topic);$proposer=if($i%4 -eq 0){'GVCN'}else{'SINH_VIEN'}
    $id=[long](Scalar "INSERT shcn.shcn_kien_nghi(ma_dot,loai_ban_ghi,ma_bien_ban,ma_khoa,loai_nguoi_de_xuat,noi_dung,duoc_chon_gui_ctsv,trang_thai_phan_loai,ma_nguoi_cap_nhat,ngay_tao,ngay_cap_nhat) VALUES(@p0,'GOC',@p1,@p2,@p3,@p4,0,'CHUA_PHAN_LOAI',@p5,@p6,@p6);SELECT CAST(SCOPE_IDENTITY() AS bigint) value" @($knRound,$minutes[$class],$sourceSchedules[$class].ma_khoa,$proposer,$text,[string]$actor,$now));$originals.Add($id)
   }
   [void](Rows "UPDATE shcn.shcn_bien_ban_lop SET trang_thai='HOAN_TAT',ma_giao_vien_ky='DEV-KN-DEMO-GV',ngay_cap_nhat=@p1 WHERE ma_dot=@p0 AND trang_thai='DANG_SOAN'" @($knRound,$now))
   foreach($faculty in @($sourceSchedules.ma_khoa|Sort-Object -Unique)){
    $summary=@{fixture=$knPackage;synthetic=$true;signing='SIMULATED_NO_CA';tongSoLop=@($sourceSchedules|Where-Object {$_.ma_khoa -ceq $faculty}).Count}|ConvertTo-Json -Compress
    $content=@{tinhHinhThucHien='Dữ liệu DEMO phục vụ thử phân loại kiến nghị.';ketLuanChung='Mô phỏng báo cáo đã nộp; không phải hồ sơ ký số.'}|ConvertTo-Json -Compress
    $report=[long](Scalar "INSERT shcn.shcn_bao_cao_khoa(ma_dot,ma_khoa,ma_thu_ky_khoa,muc_i_tong_hop,muc_ii_noi_dung,trang_thai,ngay_tao,ngay_cap_nhat) VALUES(@p0,@p1,'DEV-KN-DEMO-TK',@p2,@p3,'DANG_SOAN',@p4,@p4);SELECT CAST(SCOPE_IDENTITY() AS bigint) value" @($knRound,$faculty,$summary,$content,$now));$reports.Add($report)
    [void](Rows "UPDATE shcn.shcn_kien_nghi SET duoc_chon_gui_ctsv=1,ngay_cap_nhat=@p2 WHERE ma_dot=@p0 AND ma_khoa=@p1 AND loai_ban_ghi='GOC'" @($knRound,$faculty,$now))
    [void](Rows "UPDATE shcn.shcn_bao_cao_khoa SET trang_thai='HOAN_TAT_DA_GUI_CTSV',ma_truong_khoa='DEV-KN-DEMO-HEAD',ma_ho_so_tai_lieu=@p1,ngay_gui_ctsv=@p2,ngay_cap_nhat=@p2 WHERE id=@p0 AND trang_thai='DANG_SOAN'" @($report,($knPackage+':report:'+ $report),$now))
   }
   $notice=Clone 'shcn_thong_bao_dot' $donorNotice ([ordered]@{ma_dot=$knRound;ma_nguoi_tao=[string]$actor;ma_nguoi_duyet_ky='DEV-KN-DEMO-APPROVER';ma_ho_so_tai_lieu=($knPackage+':notice');ngay_tao=$now;ngay_cap_nhat=$now;ngay_trinh_ky=$now;ngay_duyet_ky=$now})
   [void](Rows "UPDATE shcn.shcn_dot_sinh_hoat SET trang_thai='DA_PHAT_HANH',ma_thong_bao_phat_hanh=@p1,ma_nguoi_phat_hanh=@p2,ngay_phat_hanh=@p3,ngay_cap_nhat=@p3 WHERE id=@p0 AND trang_thai='NHAP'" @($knRound,$notice,[string]$actor,$now))
   $saved=[ordered]@{Package=$knPackage;Version=$knVersion;State='BASE_READY';Source=[long]$catalog.Source;Actor=$actor;Round=$knRound;Template=$template;Notice=$notice;Audiences=@($audiences.Values);Schedules=$schedules.ToArray();Minutes=$minutes.ToArray();Reports=$reports.ToArray();Originals=$originals.ToArray();Units=$unitIds;CreatedUtc=$now.ToString('o');Mode='SYNTHETIC_NO_CA'}
   Store-Ledger $saved
   [void](Rows "INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,ly_do,thoi_diem_tao) VALUES(@p0,N'user',@p1,N'SHCN_DEV_KN_DEMO_SEEDED',N'shcn_dot',@p2,N'Owner requested a complete synthetic classification inbox; simulated submitted reports, no CA artifacts, original dossiers preserved',@p3)" @([guid]::NewGuid().ToString(),$actor,[string]$knRound,$now))
   Unchanged $before;$script:knTx.Commit();$created=$true
  }catch{if($script:knTx.Connection){$script:knTx.Rollback()};throw}finally{$script:knTx.Dispose();$script:knTx=$null}
 }
 if($Action -eq 'seed' -and $saved -and $saved.State -cne 'READY'){
  if($saved.State -cne 'BASE_READY'){throw 'Unexpected seed stage; inspect instead of resetting'}
  $knToken=Login $knCfg.Accounts.specialist.Username $knCfg.Accounts.specialist.Password
  foreach($batch in @(@{Ids=@($saved.Originals[24..27]);Codes=@($knUnits[0].Code)},@{Ids=@($saved.Originals[28..31]);Codes=@($knUnits[0].Code,$knUnits[1].Code)})){
   $ids=@($batch.Ids|ForEach-Object {[string]$_});$expected=ConvertTo-Json -InputObject @($batch.Codes) -Compress
   $already=[int](Scalar ('SELECT COUNT(*) value FROM shcn.shcn_kien_nghi WHERE ma_dot=@p0 AND id IN('+($batch.Ids -join ',')+') AND trang_thai_phan_loai=''DA_GAN_DON_VI'' AND ds_ma_don_vi_lien_quan=@p1') @($knRound,$expected))
   if($already -eq 0){$r=Api PUT "/api/shcn/dot-sinh-hoat/$knRound/kien-nghi/gan-don-vi" $knToken @{kienNghiIds=$ids;dsMaDonVi=@($batch.Codes)};Expect $r 200 'Seed unit assignment'}elseif($already -ne $ids.Count){throw 'Assignment stage modified; no automatic overwrite'}
  }
  foreach($group in @(@{Ids=@($saved.Originals[32..33]);Text='[DEMO] Tổng hợp đề nghị nâng cấp Wi-Fi từ nhiều lớp, giữ nguyên kiến nghị gốc.';Codes=@($knUnits[1].Code)},@{Ids=@($saved.Originals[34..35]);Text='[DEMO] Tổng hợp đề nghị sửa quạt và máy chiếu; Khoa và CSVC phối hợp.';Codes=@($knUnits[1].Code,$knUnits[3].Code)})){
   $parents=@(Rows ('SELECT DISTINCT ma_kien_nghi_tong_hop parent FROM shcn.shcn_kien_nghi WHERE ma_dot=@p0 AND id IN('+($group.Ids -join ',')+')') @($knRound))
   if($parents.Count -eq 1 -and $null -eq $parents[0].parent){$r=Api POST "/api/shcn/dot-sinh-hoat/$knRound/kien-nghi/gop" $knToken @{kienNghiGocIds=@($group.Ids|ForEach-Object {[string]$_});noiDungTongHop=$group.Text;dsMaDonVi=@($group.Codes)};Expect $r 201 'Seed summary merge'}
   elseif($parents.Count -ne 1 -or [int](Scalar "SELECT COUNT(*) value FROM shcn.shcn_kien_nghi WHERE id=@p0 AND ma_dot=@p1 AND loai_ban_ghi='TONG_HOP' AND noi_dung=@p2" @($parents[0].parent,$knRound,$group.Text)) -ne 1){throw 'Merge stage modified; no automatic overwrite'}
  }
  $saved.State='READY';$saved.ReadyUtc=[DateTimeOffset]::UtcNow.ToString('o');Store-Ledger $saved;$knToken=$null
 }
 $smoke=$null
 if($Action -eq 'smoke'){
  if(-not $saved -or $saved.State -cne 'READY'){throw 'Owned READY fixture required'}
  $knToken=Login $knCfg.Accounts.specialist.Username $knCfg.Accounts.specialist.Password
  $progress=Api GET "/api/shcn/dot-sinh-hoat/$knRound/tiep-nhan-bao-cao-khoa" $knToken;Expect $progress 200 'Receipt progress'
  $list=Api GET "/api/shcn/dot-sinh-hoat/$knRound/kien-nghi?page=0&size=25" $knToken;Expect $list 200 'Inbox'
  $units=Api GET '/api/shcn/tra-cuu/don-vi-xu-ly' $knToken;Expect $units 200 'Processing units'
  if($progress.Body.soKhoaDaGui -ne 2 -or @($units.Body.items|Where-Object {$_.ma -cin @($knUnits.Code)}).Count -ne 4 -or [long]$list.Body.totalElements -lt 36){throw 'Incomplete synthetic inbox/lookup'}
  $excel=Api GET "/api/shcn/dot-sinh-hoat/$knRound/kien-nghi/xuat-excel" $knToken;Expect $excel 200 'Excel export'
  $bytes=if($excel.Raw -is [byte[]]){$excel.Raw}else{[Text.Encoding]::UTF8.GetBytes([string]$excel.Raw)}
  if($bytes.Length -lt 1000 -or $bytes[0] -ne 80 -or $bytes[1] -ne 75){throw 'Expected XLSX ZIP bytes'}
  New-Item -ItemType Directory -Path $knOut -Force|Out-Null;[IO.File]::WriteAllBytes((Join-Path $knOut 'demo-export.xlsx'),$bytes)
  $smoke=@{ReceivedFaculties=$progress.Body.soKhoaDaGui;TotalItems=$list.Body.totalElements;UnitCount=$units.Body.items.Count;ExcelBytes=$bytes.Length};$knToken=$null
  foreach($denied in @('dev.thukykhoa','dev.truongkhoa')){$knToken=Login $denied $knCfg.Accounts.admin.Password;$r=Api GET "/api/shcn/dot-sinh-hoat/$knRound/kien-nghi?page=0&size=1" $knToken;Expect $r 403 "Non-specialist $denied denied";$knToken=$null}
  $smoke.DeniedAccounts=@('dev.thukykhoa','dev.truongkhoa')
 }
 Unchanged $before
 $counts=if($saved){@(Rows 'SELECT loai_ban_ghi,trang_thai_phan_loai,COUNT(*) count FROM shcn.shcn_kien_nghi WHERE ma_dot=@p0 GROUP BY loai_ban_ghi,trang_thai_phan_loai ORDER BY loai_ban_ghi,trang_thai_phan_loai' @($knRound))}else{@()}
 $result=[ordered]@{Action=$Action;Package=$knPackage;Version=$knVersion;State=if($saved){$saved.State}else{'PLANNED'};Created=$created;Round=$knRound;Title=$knTitle;Mode='SYNTHETIC_NO_CA';OriginalCount=36;ExpectedInitialItems=38;Units=@($knUnits.Code);Counts=$counts;ProtectedGroups=$before.Count;ProtectedChanges=@();Smoke=$smoke;MigrationExecuted=$false;SigningCalls=0;OldReport8Changed=$false;Url=if($saved){$knOrigin+'/shcn/kien-nghi?dotId='+$knRound}else{$null}}
 New-Item -ItemType Directory -Path $knOut -Force|Out-Null;$result|ConvertTo-Json -Depth 7|Set-Content (Join-Path $knOut ($Action+'.json')) -Encoding utf8;$result|ConvertTo-Json -Depth 7
}finally{$knToken=$null;if($knDb){$knDb.Dispose()}}
