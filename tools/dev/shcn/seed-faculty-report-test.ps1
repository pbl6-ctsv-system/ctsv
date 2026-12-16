#requires -Version 7.0
[CmdletBinding()]
param([ValidateSet('plan','seed','single-faculty','status','smoke')][string]$Action='plan',[long]$RoundId=68)
# Owner correction 16/12/2026: one head account is responsible for one faculty, B. Retire A without deleting history.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$pairRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $pairRoot 'tools/dev/Dev.Common.ps1')
$pairHome=Get-DevHome $pairRoot;$pairConfig=Read-DevConfig $pairHome
if($pairConfig.Root -cne $pairRoot -or $pairConfig.BackendPort -ne 8443 -or $pairConfig.FrontendPort -ne 5173 -or $RoundId -le 0){throw 'Exact owned DEV checkout/ports and positive round required.'}
$pairBase='https://127.0.0.1:8443';$pairOrigin='https://127.0.0.1:5173';$pairFaculty='DEV-SHCN-KHOA-B'
$pairMarker='shcn_dev_faculty_report_pair_v1';$pairPackage='ctsv.shcn.dev.faculty-report-pair';$pairVersion='1.1.0'
$pairOut=Join-Path $pairRoot 'target/shcn-faculty-report-pair';$script:pairTx=$null;$pairDb=$null;$pairToken=$null
function Rows([string]$sql,[object[]]$values=@()){
 $cmd=$pairDb.CreateCommand();$cmd.CommandText=$sql;$cmd.CommandTimeout=30;if($script:pairTx){$cmd.Transaction=$script:pairTx}
 for($i=0;$i -lt $values.Count;$i++){[void]$cmd.Parameters.AddWithValue("@p$i",$(if($null -eq $values[$i]){[DBNull]::Value}else{$values[$i]}))}
 try{$reader=$cmd.ExecuteReader();try{while($reader.Read()){$r=[ordered]@{};for($i=0;$i -lt $reader.FieldCount;$i++){$r[$reader.GetName($i)]=if($reader.IsDBNull($i)){$null}else{$reader.GetValue($i)}};[pscustomobject]$r}}finally{$reader.Dispose()}}finally{$cmd.Dispose()}
}
function Scalar([string]$sql,[object[]]$values=@()){$r=@(Rows $sql $values);if($r.Count -ne 1){throw 'Exactly one scalar required.'};($r[0].PSObject.Properties|Select-Object -First 1).Value}
function Ledger([string]$name){$value=Scalar 'SELECT (SELECT CONVERT(nvarchar(4000),value) FROM sys.extended_properties WHERE class=0 AND name=@p0) value' @($name);if($value){$value|ConvertFrom-Json -AsHashtable}else{$null}}
function Store-Ledger($record){$encoded=$record|ConvertTo-Json -Depth 6 -Compress;if([Text.Encoding]::Unicode.GetByteCount($encoded) -gt 7400){throw 'Ledger too large'};if(Ledger $pairMarker){[void](Rows 'EXEC sys.sp_updateextendedproperty @name=@p0,@value=@p1' @($pairMarker,$encoded))}else{[void](Rows 'EXEC sys.sp_addextendedproperty @name=@p0,@value=@p1' @($pairMarker,$encoded))}}
function Api([string]$method,[string]$path,[string]$token,$body=$null){
 if(-not $path.StartsWith('/api/')){throw 'Only local API paths allowed'}
 $headers=@{Origin=$pairOrigin;'X-CSRF-Protection'='1'};if($token){$headers.Authorization='Bearer '+$token}
 $args=@{Uri=$pairBase+$path;Method=$method;Headers=$headers;SkipHttpErrorCheck=$true;TimeoutSec=30}
 if($null -ne $body){$args.ContentType='application/json';$args.Body=[Text.Encoding]::UTF8.GetBytes(($body|ConvertTo-Json -Depth 8 -Compress))}
 $response=Invoke-WebRequest @args;$data=if($response.RawContentLength){ConvertFrom-DevResponse $response.Content}else{$null}
 @{Status=[int]$response.StatusCode;Body=$data}
}
function Expect($response,[int]$status,[string]$label){if($response.Status -ne $status){$code=if($response.Body -and $response.Body.PSObject.Properties['code']){$response.Body.code}else{'UNEXPECTED'};throw "$label HTTP $($response.Status) $code; credentials and response body omitted."}}
function Login([string]$username,[string]$encryptedPassword){$password=Open-DevSecret $encryptedPassword;try{$r=Api POST '/api/xac-thuc/dang-nhap' '' @{username=$username;password=$password};Expect $r 200 "Login $username";return [string]$r.Body.accessToken}finally{$password=$null}}
function Hash([string]$s){[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($s)))}
function Protected {
 $result=[ordered]@{}
 foreach($r in @(Rows "SELECT t.name FROM sys.tables t JOIN sys.schemas s ON s.schema_id=t.schema_id WHERE s.name=N'shcn' ORDER BY t.name")){
  $name=[string]$r.name;if($name -notmatch '^shcn_[a-z_]+$'){throw 'Unexpected SHCN table name'}
  $sort=[string](Scalar "SELECT STRING_AGG(QUOTENAME(c.name),',') WITHIN GROUP(ORDER BY x.key_ordinal) value FROM sys.indexes i JOIN sys.index_columns x ON x.object_id=i.object_id AND x.index_id=i.index_id JOIN sys.columns c ON c.object_id=x.object_id AND c.column_id=x.column_id WHERE i.is_primary_key=1 AND i.object_id=OBJECT_ID(@p0)" @('shcn.'+$name))
  if(-not $sort){throw 'Primary key required'};$result[$name]=Hash ([string](Scalar "SELECT (SELECT * FROM shcn.[$name] ORDER BY $sort FOR JSON PATH,INCLUDE_NULL_VALUES) value"))
 }
 $result.Flyway=Hash ([string](Scalar 'SELECT (SELECT * FROM dbo.flyway_schema_history ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES) value'))
 $result.AccountPasswords=Hash ([string](Scalar 'SELECT (SELECT ID,MatKhauHash FROM dbo.TaiKhoan ORDER BY ID FOR JSON PATH,INCLUDE_NULL_VALUES) value'))
 return $result
}
function Account([string]$name,[long]$user,[string]$account,[long]$staff){
 $rows=@(Rows @'
SELECT a.TenDangNhap,u.id user_id,c.ma_cb
FROM dbo.TaiKhoan a JOIN dbo.dinh_danh_dang_nhap d
 ON d.ma_chu_the_dang_nhap=LOWER(CONVERT(varchar(36),a.ID)) AND d.ma_nha_cung_cap=@p0 AND d.thoi_diem_xac_minh IS NOT NULL
JOIN dbo.nguoi_dung u ON u.id=d.nguoi_dung_id AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
JOIN dbo.can_bo c ON c.nguoi_dung_id=u.id AND c.id=@p4 AND c.he_thong_nguon_id=@p5
WHERE a.ID=@p1 AND a.TenDangNhap=@p2 AND a.TrangThai=1 AND u.id=@p3
'@ @($pairBase,$account,$name,$user,$staff,$pairCatalog.Source))
 if($rows.Count -ne 1){throw "Owned active identity/profile required: $name; no reset or relink."};return $rows[0]
}
try{
 $port=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
 if($port -lt 1 -or $port -gt 65535){throw 'DEV2022 SQL TCP port required'}
 $pairDb=[Data.SqlClient.SqlConnection]::new("Server=127.0.0.1,$port;Database=ctsv_dev;Integrated Security=true;Encrypt=true;TrustServerCertificate=true;Connect Timeout=10;Application Name=SHCN faculty report pair v1")
 $pairDb.Open();$meta=@(Rows @'
SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,
 CASE WHEN owner_sid=SUSER_SID() THEN 1 ELSE 0 END owned,compatibility_level,collation_name,
 (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner') marker
FROM sys.databases WHERE database_id=DB_ID()
'@)
 if($meta.Count -ne 1 -or $meta[0].dbname -cne 'ctsv_dev' -or $meta[0].instance_name -cne 'DEV2022' -or $meta[0].owned -ne 1 -or $meta[0].compatibility_level -ne 160 -or $meta[0].collation_name -cne 'Vietnamese_100_CI_AS_SC' -or $meta[0].marker -cne 'ctsv-local-dev-v1'){throw 'Owned DEV target guard failed'}
 $pairCatalog=Ledger 'shcn_dev_catalog_v1';$identities=Ledger 'shcn_dev_identities_v1';$secretary=Ledger 'shcn_dev_phase2_account_dev_thukykhoa'
 if(-not $pairCatalog -or -not $identities -or -not $secretary -or $secretary.State -cne 'READY'){throw 'Existing owned SHCN catalog/head/secretary ledgers required'}
 $head=$identities['dev.truongkhoa'];$headIdentity=Account 'dev.truongkhoa' $head.User $head.Account $pairCatalog.StaffHead
 $secretaryIdentity=Account 'dev.thukykhoa' $secretary.User $secretary.Account $secretary.ProfileId
 if($head.User -eq $secretary.User -or $secretary.ScopeId -ne $pairCatalog.FacultyB){throw 'Two distinct identities and the existing secretary FacultyB scope required'}
 if([int](Scalar 'SELECT COUNT(*) value FROM dbo.don_vi WHERE id=@p0 AND ma=@p1 AND he_thong_nguon_id=@p2' @($pairCatalog.FacultyB,$pairFaculty,$pairCatalog.Source)) -ne 1){throw 'Owned FacultyB required'}
 foreach($who in @(@{Account=$head.Account;Role='shcn_truong_khoa'},@{Account=$secretary.Account;Role='shcn_thu_ky_khoa'})){
  if([int](Scalar 'SELECT COUNT(*) value FROM dbo.TaiKhoan_VaiTro av JOIN dbo.VaiTro r ON r.ID=av.VaiTroID AND r.TrangThai=1 WHERE av.TaiKhoanID=@p0 AND r.MaVaiTro=@p1 COLLATE Latin1_General_100_BIN2' @($who.Account,$who.Role)) -ne 1){throw 'Existing Auth role revoked or missing; no automatic regrant'}
 }
 $headRole=[long](Scalar "SELECT id value FROM dbo.vai_tro WHERE ma=N'shcn_truong_khoa' COLLATE Latin1_General_100_BIN2 AND dang_hoat_dong=1")
 $existing=@(Rows 'SELECT id,hieu_luc_tu,hieu_luc_den FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id=@p0 AND vai_tro_id=@p1 AND ma_phan_he=N''SHCN'' AND don_vi_id=@p2' @($head.User,$headRole,$pairCatalog.FacultyB))
 $saved=Ledger $pairMarker
 if($saved -and $saved.Version -cnotin @('1.0.0',$pairVersion)){throw 'Unexpected pair ledger version; no implicit upgrade'}
 if($existing.Count -gt 1 -or ($existing.Count -eq 1 -and ($existing[0].hieu_luc_den -or ($existing[0].hieu_luc_tu -and $existing[0].hieu_luc_tu -gt [datetimeoffset]::UtcNow)))){throw 'Ambiguous/expired/future Head FacultyB grant; do not reactivate'}
 if($saved -and ($saved.Package -cne $pairPackage -or $saved.HeadAccount -cne $head.Account -or $saved.HeadUser -ne $head.User -or $saved.FacultyB -ne $pairCatalog.FacultyB -or $existing.Count -ne 1 -or $saved.Grant -ne $existing[0].id)){throw 'Owned pair grant changed or revoked; no automatic regrant'}
 $activeHead=@(Rows "SELECT id,don_vi_id FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id=@p0 AND vai_tro_id=@p1 AND ma_phan_he=N'SHCN' AND (hieu_luc_tu IS NULL OR hieu_luc_tu<=SYSDATETIMEOFFSET()) AND (hieu_luc_den IS NULL OR hieu_luc_den>SYSDATETIMEOFFSET())" @($head.User,$headRole))
 if($saved -and $saved.Version -ceq $pairVersion -and ($activeHead.Count -ne 1 -or $activeHead[0].don_vi_id -ne $pairCatalog.FacultyB)){throw 'Single-faculty head grant changed; do not restore or guess a faculty'}
 $fixture=@(Rows @'
SELECT d.id dot_id,d.ten_dot,d.trang_thai round_state,l.id schedule_id,l.ma_lop,b.id minutes_id,b.trang_thai minutes_state,
 r.id report_id,r.trang_thai report_state
FROM shcn.shcn_dot_sinh_hoat d JOIN shcn.shcn_lich_hop_lop l ON l.ma_dot=d.id AND l.ma_khoa=@p1
LEFT JOIN shcn.shcn_bien_ban_lop b ON b.ma_lich_hop=l.id AND b.ma_dot=d.id AND b.ma_khoa=l.ma_khoa
LEFT JOIN shcn.shcn_bao_cao_khoa r ON r.ma_dot=d.id AND r.ma_khoa=l.ma_khoa
WHERE d.id=@p0
'@ @($RoundId,$pairFaculty))
 if($fixture.Count -ne 1 -or $fixture[0].ma_lop -cne 'DEV-SHCN-LOP-B' -or $fixture[0].round_state -cne 'DA_PHAT_HANH' -or $fixture[0].minutes_state -cne 'HOAN_TAT'){throw 'Existing published ClassB and completed minutes required; no business data will be invented'}
 $before=Protected;$inserted=$false
 if($Action -eq 'single-faculty'){
  if(-not $saved){throw 'Existing owned pair required; no new identity/grant provisioning'}
  if($saved.Version -ceq '1.0.0'){
   $retire=@($activeHead|Where-Object {$_.don_vi_id -eq $pairCatalog.FacultyA})
   if($activeHead.Count -ne 2 -or $retire.Count -ne 1){throw 'Expected exactly the owned A+B legacy scopes before explicit correction'}
   $pairToken=Login 'dev.admin' $pairConfig.Accounts.admin.Password;$self=Api GET '/api/xac-thuc/toi' $pairToken;Expect $self 200 'Admin identity'
   $adminUser=[long](Scalar 'SELECT nguoi_dung_id value FROM dbo.dinh_danh_dang_nhap WHERE ma_nha_cung_cap=@p0 AND ma_chu_the_dang_nhap=@p1 AND thoi_diem_xac_minh IS NOT NULL' @($pairBase,([string]$self.Body.accountId).ToLowerInvariant()))
   $script:pairTx=$pairDb.BeginTransaction([Data.IsolationLevel]::Serializable)
   try{
    [void](Rows "SET XACT_ABORT ON;DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=N'shcn.dev.faculty-report-pair.v1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;IF @r<0 THROW 52024,'DEV pair lock unavailable',1;")
    $current=Ledger $pairMarker;if($current.Version -cne '1.0.0' -or $current.Grant -ne $saved.Grant){throw 'Pair ledger changed concurrently'}
    $rows=Rows "UPDATE dbo.phan_quyen_nguoi_dung SET hieu_luc_den=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00') WHERE id=@p0 AND nguoi_dung_id=@p1 AND vai_tro_id=@p2 AND ma_phan_he=N'SHCN' AND don_vi_id=@p3 AND (hieu_luc_den IS NULL OR hieu_luc_den>SYSDATETIMEOFFSET());SELECT @@ROWCOUNT value" @($retire[0].id,$head.User,$headRole,$pairCatalog.FacultyA)
    if(@($rows).Count -ne 1 -or $rows.value -ne 1){throw 'Exact owned A grant required'}
    [void](Rows "INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,ly_do,thoi_diem_tao) VALUES(@p0,N'user',@p1,N'SHCN_DEV_HEAD_SINGLE_FACULTY',N'phan_quyen_nguoi_dung',@p2,N'Owner correction: one faculty per head account; retire owned FacultyA grant, keep FacultyB and all signed documents',TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))" @([guid]::NewGuid().ToString(),$adminUser,[string]$retire[0].id))
    $saved.Version=$pairVersion;$saved.RetiredFacultyAGrant=[long]$retire[0].id;$saved.CorrectedUtc=[datetime]::UtcNow.ToString('o');Store-Ledger $saved
    $after=Protected;if(@($before.Keys|Where-Object {$before[$_] -cne $after[$_]}).Count){throw 'Protected data changed'}
    $script:pairTx.Commit()
   }catch{if($script:pairTx.Connection){$script:pairTx.Rollback()};throw}finally{$script:pairTx.Dispose();$script:pairTx=$null;$pairToken=$null}
  }
 }
 if($Action -eq 'seed' -and (-not $saved -or $saved.Version -cne $pairVersion)){throw 'Use explicit single-faculty upgrade for the existing owned pair; legacy seed must not add multiple faculties'}
 $checks=@()
 if($Action -eq 'smoke'){
  if(-not $saved){throw 'Seed or existing owned pair required before smoke'}
  foreach($actor in @(@{Name='dev.thukykhoa';Prepare=$true},@{Name='dev.truongkhoa';Prepare=$false})){
   $pairToken=Login $actor.Name $pairConfig.Accounts.admin.Password
   $who=Api GET '/api/xac-thuc/toi' $pairToken;Expect $who 200 'Self'
   $contexts=Api GET '/api/shcn/bao-cao-khoa/ngu-canh' $pairToken;Expect $contexts 200 'Report contexts'
   if(@($contexts.Body.items|Where-Object {$_.dotId -eq [string]$RoundId -and $_.maKhoa -ceq $pairFaculty}).Count -ne 1){throw 'Same FacultyB report context unavailable'}
   if($actor.Name -ceq 'dev.truongkhoa'){
    if(@($contexts.Body.items|Where-Object {$_.maKhoa -cne $pairFaculty}).Count){throw 'Head must have exactly one faculty, B'}
    $outside=Api GET "/api/shcn/dot-sinh-hoat/$RoundId/bao-cao-khoa?maKhoa=DEV-SHCN-KHOA-A" $pairToken;Expect $outside 404 'Head FacultyA access retired'
   }
   if($actor.Prepare){$progress=Api GET "/api/shcn/dot-sinh-hoat/$RoundId/bao-cao-khoa/tien-do?maKhoa=$pairFaculty" $pairToken;Expect $progress 200 'Secretary progress';if(-not $progress.Body.duDieuKienLapBaoCao){throw 'Secretary fixture not 100 percent'}}
   $checks+=@{Account=$actor.Name;FacultyBContext=$true;ReportPrepare=(@($who.Body.functions|Where-Object {$_.active -and $_.code -ceq 'shcn.baoCaoKhoa.prepare'}).Count -gt 0);HeadSign=(@($who.Body.functions|Where-Object {$_.active -and $_.code -ceq 'shcn.baoCaoKhoa.signTruongKhoa'}).Count -gt 0)};$pairToken=$null
  }
  $pairToken=Login $pairConfig.Accounts.specialist.Username $pairConfig.Accounts.specialist.Password
  $list=Api GET '/api/shcn/bien-ban-lop?page=0&size=1' $pairToken;Expect $list 403 'Specialist minutes denied'
  $detail=Api GET ('/api/shcn/bien-ban-lop/theo-lich/'+$fixture[0].schedule_id) $pairToken;Expect $detail 403 'Specialist minutes detail denied'
  $dossier=Api GET ('/api/shcn/bien-ban-lop/'+$fixture[0].minutes_id+'/ho-so-ky') $pairToken;Expect $dossier 403 'Specialist signing dossier denied'
  $flags=Api GET '/api/shcn/lich-cua-toi/quyen' $pairToken;Expect $flags 200 'Specialist capability probe';if($flags.Body.bienBanLop){throw 'Specialist minutes menu still allowed'}
  $units=Api GET '/api/shcn/tra-cuu/don-vi-xu-ly' $pairToken;Expect $units 200 'Specialist processing units lookup'
  $checks+=@{Account=$pairConfig.Accounts.specialist.Username;MinutesList=403;MinutesDetail=403;MinutesDossier=403;MinutesMenu=$false};$pairToken=$null
 }
 $after=Protected;$changed=@($before.Keys|Where-Object {$before[$_] -cne $after[$_]});if($changed.Count){throw 'Protected data changed'}
 $result=[ordered]@{Action=$Action;Package=$pairPackage;Version=if($saved){$saved.Version}else{$null};Database='DEV2022/ctsv_dev';Secretary='dev.thukykhoa';Head='dev.truongkhoa';Faculty=$pairFaculty;HeadFacultyARetired=($saved -and $saved.Version -ceq $pairVersion);FacultyBGrantReady=($null -ne $saved);InsertedGrant=$inserted;Fixture=$fixture[0];ProtectedGroups=$before.Count;ProtectedChanges=$changed;Smoke=$checks;MigrationExecuted=$false;BusinessDataWritten=$false;SignedByTool=$false;Url=($pairOrigin+'/shcn/bao-cao-khoa?dotId='+$RoundId+'&maKhoa='+$pairFaculty)}
 New-Item -ItemType Directory -Path $pairOut -Force|Out-Null;$result|ConvertTo-Json -Depth 7|Set-Content -LiteralPath (Join-Path $pairOut ($Action+'.json')) -Encoding utf8
 $result|ConvertTo-Json -Depth 7
}finally{$pairToken=$null;if($pairDb){$pairDb.Dispose()}}
