#requires -Version 7.0
[CmdletBinding()]
param([ValidateSet('plan','seed','status','smoke','credentials')][string]$Action='plan')
# Owner 14/12/2026: complete recipients of the owned synthetic notice-preview round.
# Auth uses existing public APIs; Foundation legacy linking follows Phase2.Package.ps1.
$ErrorActionPreference='Stop';Set-StrictMode -Version Latest
$pubRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $pubRoot 'tools/dev/Dev.Common.ps1')
$pubHome=Get-DevHome $pubRoot;$pubConfig=Read-DevConfig $pubHome
if($pubConfig.Root -cne $pubRoot -or $pubConfig.BackendPort -ne 8443){throw 'Exact DEV checkout required'}
$pubIssuer='https://127.0.0.1:'+$pubConfig.BackendPort;$pubOrigin='https://127.0.0.1:'+$pubConfig.FrontendPort
$pubPackage='ctsv.shcn.dev.publish-accounts';$pubVersion='1.0.0';$pubOperation=[guid]'312a5ad1-a47c-423c-b8a0-4d557f349bd7'
$pubSecretPath=Join-Path $pubHome 'shcn-publish-accounts.dpapi.json';$pubEvidence=Join-Path $pubRoot 'target/shcn-publish-accounts-20261214'
$pubPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
if($pubPort -lt 1 -or $pubPort -gt 65535){throw 'DEV2022 port unavailable'}
$pubDb=[Data.SqlClient.SqlConnection]::new("Server=127.0.0.1,$pubPort;Database=ctsv_dev;Integrated Security=true;Encrypt=true;TrustServerCertificate=true;Connect Timeout=5;Application Name=SHCN publish accounts v1")
$script:pubTx=$null;$pubAdminToken=$null;$pubAdminUser=0L
$pubSpecs=@(
 @{Name='dev.shcn.s03';Code='DEV-CV03-S03';Class='DEV-SHCN-LOP-A1';Role=$null},
 @{Name='dev.shcn.s04';Code='DEV-CV03-S04';Class='DEV-SHCN-LOP-A1';Role=$null},
 @{Name='dev.loptruong.b';Code='DEV-CV03-S05';Class='DEV-SHCN-LOP-B';Role='shcn_lop_truong'},
 @{Name='dev.shcn.s06';Code='DEV-CV03-S06';Class='DEV-SHCN-LOP-B';Role=$null},
 @{Name='dev.shcn.s07';Code='DEV-CV03-S07';Class='DEV-SHCN-LOP-B';Role=$null},
 @{Name='dev.loptruong.a2';Code='DEV-CV03-S08';Class='DEV-SHCN-LOP-A2';Role='shcn_lop_truong'},
 @{Name='dev.shcn.s09';Code='DEV-CV03-S09';Class='DEV-SHCN-LOP-A2';Role=$null}
)
function Rows([string]$sql,[object[]]$values=@()){
 $q=$pubDb.CreateCommand();$q.CommandText=$sql;$q.CommandTimeout=30;if($script:pubTx){$q.Transaction=$script:pubTx}
 for($i=0;$i -lt $values.Count;$i++){[void]$q.Parameters.AddWithValue("@p$i",$(if($null -eq $values[$i]){[DBNull]::Value}else{$values[$i]}))}
 try{$r=$q.ExecuteReader();try{while($r.Read()){$row=[ordered]@{};for($i=0;$i -lt $r.FieldCount;$i++){$row[$r.GetName($i)]=if($r.IsDBNull($i)){$null}else{$r.GetValue($i)}};[pscustomobject]$row}}finally{$r.Dispose()}}finally{$q.Dispose()}
}
function Scalar([string]$sql,[object[]]$values=@()){$rows=@(Rows $sql $values);if($rows.Count -ne 1){throw 'One scalar required'};($rows[0].PSObject.Properties|Select-Object -First 1).Value}
function Ledger([string]$name){$value=Scalar 'SELECT (SELECT CONVERT(nvarchar(4000),value) FROM sys.extended_properties WHERE class=0 AND name=@p0) value' @($name);if($value){$value|ConvertFrom-Json -AsHashtable}else{$null}}
function Store-Ledger([string]$name,$record){$encoded=$record|ConvertTo-Json -Depth 8 -Compress;if([Text.Encoding]::Unicode.GetByteCount($encoded) -gt 7400){throw 'Ledger too large'};if(Ledger $name){[void](Rows 'EXEC sys.sp_updateextendedproperty @name=@p0,@value=@p1' @($name,$encoded))}else{[void](Rows 'EXEC sys.sp_addextendedproperty @name=@p0,@value=@p1' @($name,$encoded))}}
function In-Tx([scriptblock]$run){$script:pubTx=$pubDb.BeginTransaction([Data.IsolationLevel]::Serializable);try{[void](Rows "SET XACT_ABORT ON;DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=N'shcn.dev.publish-accounts.v1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;IF @r<0 THROW 52024,'DEV seed lock unavailable',1");& $run;$script:pubTx.Commit()}catch{if($script:pubTx.Connection){$script:pubTx.Rollback()};throw}finally{$script:pubTx.Dispose();$script:pubTx=$null}}
function Api([string]$method,[string]$path,[string]$token,$body=$null,[hashtable]$extra=@{}){
 if(-not $path.StartsWith('/api/')){throw 'Only local API paths'};$headers=@{Origin=$pubOrigin;'X-CSRF-Protection'='1'};if($token){$headers.Authorization='Bearer '+$token};foreach($key in $extra.Keys){$headers[$key]=$extra[$key]}
 $args=@{Uri=$pubIssuer+$path;Method=$method;Headers=$headers;SkipHttpErrorCheck=$true;TimeoutSec=30};if($null -ne $body){$args.ContentType='application/json';$args.Body=[Text.Encoding]::UTF8.GetBytes(($body|ConvertTo-Json -Depth 10 -Compress))}
 $response=Invoke-WebRequest @args;@{Status=[int]$response.StatusCode;Body=if($response.RawContentLength){ConvertFrom-DevResponse $response.Content}else{$null};ETag=([string]$response.Headers['ETag'])}
}
function Expect($response,[int]$expected,[string]$label){if($response.Status -ne $expected){$code='UNEXPECTED';foreach($key in @('code','errorCode')){if($response.Body -and $response.Body.PSObject.Properties[$key]){$code=$response.Body.$key}};throw "$label failed HTTP $($response.Status) $code; request/credentials omitted"}}
function Login([string]$name,[string]$password){$response=Api POST '/api/xac-thuc/dang-nhap' '' @{username=$name;password=$password};Expect $response 200 "Login $name";return [string]$response.Body.accessToken}
function Hash([string]$value){[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($value)))}
function Protected-Snapshot {
 $result=[ordered]@{}
 foreach($row in @(Rows "SELECT t.name FROM sys.tables t JOIN sys.schemas s ON s.schema_id=t.schema_id WHERE s.name=N'shcn' ORDER BY t.name")){$name=[string]$row.name;if($name -notmatch '^shcn_[a-z_]+$'){throw 'Unexpected table name'};$sort=[string](Scalar "SELECT STRING_AGG(QUOTENAME(c.name),',') WITHIN GROUP(ORDER BY ic.key_ordinal) value FROM sys.indexes i JOIN sys.index_columns ic ON ic.object_id=i.object_id AND ic.index_id=i.index_id JOIN sys.columns c ON c.object_id=ic.object_id AND c.column_id=ic.column_id WHERE i.is_primary_key=1 AND i.object_id=OBJECT_ID(@p0)" @('shcn.'+$name));if(-not $sort){throw 'Protected table primary key required'};$result[$name]=Hash ([string](Scalar ("SELECT (SELECT * FROM shcn.[$name] ORDER BY $sort FOR JSON PATH,INCLUDE_NULL_VALUES) value")))}
 $result.Flyway=Hash ([string](Scalar 'SELECT (SELECT * FROM dbo.flyway_schema_history ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES) value'))
 $names=ConvertTo-Json -InputObject @($pubSpecs.Name) -Compress
 $result.ExistingPasswords=Hash ([string](Scalar 'SELECT (SELECT ID,MatKhauHash FROM dbo.TaiKhoan WHERE NOT EXISTS(SELECT 1 FROM OPENJSON(@p0) n WHERE n.[value]=TenDangNhapChuanHoa) ORDER BY ID FOR JSON PATH,INCLUDE_NULL_VALUES) value' @($names)))
 return $result
}
function Profile($spec){
 $rows=@(Rows @'
SELECT sv.id,sv.mssv,sv.ma_dinh_danh_ben_ngoai source_id,sv.nguoi_dung_id,l.ma class_code
FROM dbo.sinh_vien sv LEFT JOIN dbo.phan_lop_ren_luyen pl ON pl.sinh_vien_id=sv.id AND pl.he_thong_nguon_id=@p1 AND pl.hoc_ky_id=@p2 AND pl.dang_hien_dien_nguon=1
JOIN dbo.lop_sinh_hoat l ON l.id=CASE WHEN pl.sinh_vien_id IS NULL THEN sv.lop_hien_tai_id ELSE pl.lop_ren_luyen_id END AND l.he_thong_nguon_id=@p1 AND l.dang_hien_dien_nguon=1
WHERE sv.mssv=@p0 AND sv.he_thong_nguon_id=@p1 AND sv.dang_hien_dien_nguon=1 AND sv.phien_ban_anh_xa=N'SHCN-CV03-SYNTHETIC-20261124-v1'
'@ @($spec.Code,$pubSource,$pubSemester))
 if($rows.Count -ne 1 -or $rows[0].class_code -cne $spec.Class -or $rows[0].source_id -cnotlike 'SHCN-CV03-SYNTHETIC-20261124/student/*'){throw 'Owned source profile/class changed'};return $rows[0]
}
function Assert-Record($spec,$profile,$record){
 if($record.Package -cne $pubPackage -or $record.Version -cne $pubVersion -or $record.Name -cne $spec.Name -or $record.Profile -ne $profile.id -or $record.Source -ne $pubSource -or $record.SourceId -cne $profile.source_id -or $record.Role -cne $spec.Role -or $record.Class -cne $spec.Class){throw 'Foreign/changed account ledger; no takeover'}
}
function Assert-Linked($record,[string]$table,[long]$profileId){
 if($table -cnotin @('sinh_vien','can_bo')){throw 'Unexpected profile table'}
 if([int](Scalar @"
SELECT COUNT(*) value FROM dbo.$table p JOIN dbo.nguoi_dung u ON u.id=p.nguoi_dung_id AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
JOIN dbo.dinh_danh_dang_nhap d ON d.nguoi_dung_id=u.id AND d.ma_nha_cung_cap=@p2 AND d.thoi_diem_xac_minh IS NOT NULL
JOIN dbo.TaiKhoan a ON CONVERT(varchar(36),a.ID)=d.ma_chu_the_dang_nhap AND a.TrangThai=1
WHERE p.id=@p0 AND u.id=@p1 AND a.ID=@p3 AND a.TenDangNhap=@p4
"@ @($profileId,$record.User,$pubIssuer,$record.Account,$record.Name)) -ne 1){throw 'Account/profile inactive or changed; no repair/reset'}
}
function Grant-Scope($record,[string]$role,$scope){
 $roleId=Scalar 'SELECT id FROM dbo.vai_tro WHERE ma COLLATE Latin1_General_100_BIN2=@p0 AND dang_hoat_dong=1' @($role)
 if(-not $roleId){throw 'Existing SHCN role required; no catalogue changes'}
 if($record.Grant){if([int](Scalar 'SELECT COUNT(*) value FROM dbo.phan_quyen_nguoi_dung WHERE id=@p0 AND nguoi_dung_id=@p1 AND vai_tro_id=@p2 AND ma_phan_he=N''SHCN'' AND la_grant_chuan=0 AND ((don_vi_id IS NULL AND @p3 IS NULL) OR don_vi_id=@p3) AND (hieu_luc_den IS NULL OR hieu_luc_den>SYSUTCDATETIME())' @($record.Grant,$record.User,$roleId,$scope)) -ne 1){throw 'Owned grant revoked or changed; no regrant'};return}
 if([int](Scalar 'SELECT COUNT(*) value FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id=@p0 AND vai_tro_id=@p1 AND ma_phan_he=N''SHCN''' @($record.User,$roleId)) -ne 0){throw 'Existing role outside this ledger; inspect instead of overwriting/regranting'}
 $record.Grant=[long](Scalar "INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he,don_vi_id,bao_gom_don_vi_con,hieu_luc_tu,nguoi_cap_quyen_id,la_grant_chuan) VALUES(@p0,@p1,N'SHCN',@p2,0,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),@p3,0);SELECT CAST(SCOPE_IDENTITY() AS bigint) value" @($record.User,$roleId,$scope,$pubAdminUser))
}
function Audit([string]$action,[string]$id){[void](Rows "INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,ma_lien_ket_yeu_cau,ly_do,thoi_diem_tao) VALUES(NEWID(),N'dev_maintenance',@p0,@p1,N'nguoi_dung',@p2,@p3,N'Owner 14/12/2026: complete synthetic accounts for SHCN round 68 publication; preserve existing passwords, grants, round, schedule, PDF and migrations.',TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))" @($pubAdminUser,$action,$id,$pubOperation))}
function Ensure-AuthRoles($record,[string]$marker,[string[]]$roles){
 foreach($role in $roles){$current=Api GET ('/api/xac-thuc/tai-khoan/'+$record.Account) $pubAdminToken;Expect $current 200 'Read owned account';$assigned=@($current.Body.roles|Where-Object code -CEQ $role).Count -eq 1
  if(-not $assigned){if($record.State -ceq 'READY' -or $record.AuthAttempts.ContainsKey($role)){throw 'Role revoked or prior outcome uncertain; no automatic regrant'};$catalog=@($pubRoleCatalogue|Where-Object code -CEQ $role);if($catalog.Count -ne 1){throw 'Existing active IAM role required'};$record.AuthAttempts[$role]=$true;In-Tx {Store-Ledger $marker $record};$response=Api PUT ('/api/xac-thuc/tai-khoan/'+$record.Account+'/vai-tro/'+$catalog[0].id) $pubAdminToken $null @{'If-Match'=$current.ETag};Expect $response 200 'Assign owned participant role'}
 }
}
function Plan {
 foreach($spec in $pubSpecs){$profile=Profile $spec;$marker='shcn_dev_publish_'+$spec.Name.Replace('.','_');$record=Ledger $marker
  if($record){Assert-Record $spec $profile $record;if($record.User){Assert-Linked $record 'sinh_vien' $profile.id}else{if($profile.nguoi_dung_id){throw 'Profile linked by another workflow'}};if($record.CreateAttempted -and -not $record.Account){throw 'Uncertain account creation; inspect before retry'}}
  else{if($profile.nguoi_dung_id -or [int](Scalar 'SELECT COUNT(*) value FROM dbo.TaiKhoan WHERE TenDangNhapChuanHoa=@p0' @($spec.Name)) -ne 0 -or [int](Scalar "SELECT COUNT(*) value FROM dbo.LienKetHoSo WHERE HeThongNguon=N'SIS_MOCK' AND LoaiHoSo=N'student' AND DinhDanhNguon=@p0 AND KetThucLuc IS NULL" @($profile.source_id)) -ne 0){throw 'Existing account/source link outside ownership; no takeover'}}
  [pscustomobject]@{Name=$spec.Name;ProfileId=[string]$profile.id;StudentCode=$spec.Code;Class=$spec.Class;Role=$spec.Role;AlreadyReady=($record -and $record.State -ceq 'READY')}
 }
}
try{
 $pubDb.Open();$meta=@(Rows "SELECT DB_NAME() db,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance,CASE WHEN SUSER_SNAME(owner_sid)=SUSER_SNAME() THEN 1 ELSE 0 END owned,compatibility_level,collation_name FROM sys.databases WHERE database_id=DB_ID()")
 if($meta.Count -ne 1 -or $meta[0].db -cne 'ctsv_dev' -or $meta[0].instance -cne 'DEV2022' -or $meta[0].owned -ne 1 -or $meta[0].compatibility_level -ne 160 -or $meta[0].collation_name -cne 'Vietnamese_100_CI_AS_SC'){throw 'Wrong DEV target/owner/options'}
 if([int](Scalar "SELECT COUNT(*) value FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1'") -ne 1 -or [int](Scalar "SELECT COUNT(*) value FROM dbo.flyway_schema_history WHERE version='81' AND script=N'V81__shcn_phase2_rbac_catalog.sql' AND success=1") -ne 1){throw 'Owned DEV with V81 required; no migration'}
 $pubCatalog=Ledger 'shcn_dev_catalog_v1';$pubSource=[long]$pubCatalog.Source;$preview=Ledger 'shcn_dev_notice_preview_20261212_v1';$audiences=Ledger 'shcn_dev_round_audiences_2610_v1'
 if($preview.Package -cne 'ctsv.shcn.dev.notice-preview' -or $audiences.Package -cne 'ctsv.shcn.dev.round-audiences' -or $audiences.Source -ne $pubSource){throw 'Owned preview/audience fixture required'}
 $pubRoundId=[long]$preview.RoundId;$pubRound=@(Rows 'SELECT id,ma_hoc_ky,trang_thai,ten_dot FROM shcn.shcn_dot_sinh_hoat WHERE id=@p0' @($pubRoundId))
 if($pubRound.Count -ne 1 -or $pubRound[0].ten_dot -cne 'DEV - Chưa ký - Xem giao diện ghép Phụ lục - 12/12/2026' -or $pubRound[0].ma_hoc_ky -cne '2610' -or $pubRound[0].trang_thai -cnotin @('DA_DUYET_KY','DA_PHAT_HANH')){throw 'Exact preview round at approved/published state required'}
 $pubSemester=[long](Scalar "SELECT id FROM dbo.hoc_ky WHERE ma=N'2610' AND he_thong_nguon_id=@p0 AND dang_hien_dien_nguon=1" @($pubSource))
 if([int](Scalar "SELECT COUNT(*) value FROM dbo.he_thong_ngoai WHERE id=@p0 AND ma=N'DEV-SIS-SYNC' AND dang_hoat_dong=1" @($pubSource)) -ne 1){throw 'Exact active source required'}
 $plan=@(Plan)
 if($Action -in @('plan','status')){[ordered]@{Package=$pubPackage;Version=$pubVersion;Database='DEV2022/ctsv_dev';Round=$pubRoundId;State=$pubRound[0].trang_thai;Accounts=$plan;AdditionalTeacherRole='dev.thukykhoa → shcn_giang_vien / FacultyB';Resets=$false;Publishes=$false;Migration=$false}|ConvertTo-Json -Depth 6;return}
 if($Action -eq 'credentials'){$saved=Get-Content -LiteralPath $pubSecretPath -Raw|ConvertFrom-Json -AsHashtable;if($saved.Package -cne $pubPackage -or $saved.Root -cne $pubRoot){throw 'Credential store ownership mismatch'};[pscustomobject]@{Accounts=@($pubSpecs.Name);Password=(Open-DevSecret $saved.Password)}|ConvertTo-Json -Depth 4;return}
 $pubAdminToken=Login $pubConfig.Accounts.admin.Username (Open-DevSecret $pubConfig.Accounts.admin.Password)
 $pubSelf=Api GET '/api/xac-thuc/toi' $pubAdminToken;Expect $pubSelf 200 'Read Auth actor';$pubAdminUser=[long](Scalar 'SELECT nguoi_dung_id FROM dbo.dinh_danh_dang_nhap WHERE ma_nha_cung_cap=@p0 AND ma_chu_the_dang_nhap=@p1 AND thoi_diem_xac_minh IS NOT NULL' @($pubIssuer,[string]$pubSelf.Body.accountId))
 if($pubAdminUser -lt 1){throw 'Verified seed actor required'}
 $catalogue=Api GET '/api/xac-thuc/phan-quyen' $pubAdminToken;Expect $catalogue 200 'Read existing IAM roles';$pubRoleCatalogue=@($catalogue.Body.roles)
 [void](New-Item -ItemType Directory -Force -Path $pubEvidence)
 $before=Protected-Snapshot
 if($Action -eq 'seed'){
  if(Test-Path -LiteralPath $pubSecretPath){$saved=Get-Content -LiteralPath $pubSecretPath -Raw|ConvertFrom-Json -AsHashtable;if($saved.Package -cne $pubPackage -or $saved.Root -cne $pubRoot){throw 'Foreign credential store'}}
  else{$newPassword='Shcn!'+[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(12)).Replace('/','_').Replace('+','-');$saved=@{Package=$pubPackage;Version=$pubVersion;Root=$pubRoot;Password=(Protect-DevSecret $newPassword)};$newPassword=$null;$saved|ConvertTo-Json|Set-Content -LiteralPath $pubSecretPath -Encoding utf8}
  foreach($spec in $pubSpecs){$profile=Profile $spec;$marker='shcn_dev_publish_'+$spec.Name.Replace('.','_');$record=Ledger $marker
   if(-not $record){$record=@{Package=$pubPackage;Version=$pubVersion;Name=$spec.Name;Role=$spec.Role;Class=$spec.Class;Profile=[long]$profile.id;Source=$pubSource;SourceId=[string]$profile.source_id;Account=$null;User=$null;Grant=$null;AuthAttempts=@{};CreateAttempted=$false;State='INTENT'};In-Tx {Store-Ledger $marker $record}}
   Assert-Record $spec $profile $record
   if(-not $record.Account){if($record.CreateAttempted){throw 'Creation outcome uncertain; stop'};$record.CreateAttempted=$true;In-Tx {Store-Ledger $marker $record};$created=Api POST '/api/xac-thuc/tai-khoan' $pubAdminToken @{username=$spec.Name;password=(Open-DevSecret $saved.Password);profileLinks=@(@{sourceSystem='SIS_MOCK';profileType='student';sourceId=$profile.source_id})};Expect $created 201 'Create synthetic participant';$record.Account=([string]$created.Body.accountId).ToLowerInvariant();In-Tx {Store-Ledger $marker $record}}
   if(-not $record.User){In-Tx {
    if([int](Scalar "SELECT COUNT(*) value FROM dbo.LienKetHoSo WHERE TaiKhoanID=@p0 AND HeThongNguon=N'SIS_MOCK' AND LoaiHoSo=N'student' AND DinhDanhNguon=@p1 AND KetThucLuc IS NULL" @($record.Account,$profile.source_id)) -ne 1){throw 'Owned Auth source profile changed before linking'}
    if([int](Scalar 'SELECT COUNT(*) value FROM dbo.sinh_vien WITH(UPDLOCK,HOLDLOCK) WHERE id=@p0 AND nguoi_dung_id IS NULL AND he_thong_nguon_id=@p1' @($profile.id,$pubSource)) -ne 1){throw 'Concurrent profile change'}
    if([int](Scalar 'SELECT COUNT(*) value FROM dbo.dinh_danh_dang_nhap WHERE ma_nha_cung_cap=@p0 AND ma_chu_the_dang_nhap=@p1' @($pubIssuer,$record.Account)) -ne 0){throw 'Identity linked elsewhere'}
    $record.User=[long](Scalar 'INSERT dbo.nguoi_dung(dia_chi_email,ho_ten,dang_hoat_dong) VALUES(@p0,@p1,1);SELECT CAST(SCOPE_IDENTITY() AS bigint) value' @(($spec.Name+'.shcn@example.invalid'),('SYNTHETIC DEV - '+$spec.Name)))
    [void](Rows "INSERT dbo.dinh_danh_dang_nhap(nguoi_dung_id,ma_nha_cung_cap,ma_chu_the_dang_nhap,thoi_diem_xac_minh) VALUES(@p0,@p1,@p2,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))" @($record.User,$pubIssuer,$record.Account))
    [void](Rows "UPDATE dbo.sinh_vien SET nguoi_dung_id=@p0 WHERE id=@p1 AND nguoi_dung_id IS NULL;IF @@ROWCOUNT<>1 THROW 52025,'Profile changed',1" @($record.User,$profile.id))
    if($spec.Role){Grant-Scope $record $spec.Role $null};Audit 'SHCN_DEV_PUBLISH_ACCOUNT_LINKED' ([string]$record.User);Store-Ledger $marker $record
   }}
   Assert-Linked $record 'sinh_vien' $profile.id
   if($record.State -ceq 'READY' -and $spec.Role){In-Tx {Grant-Scope $record $spec.Role $null}}
   $wanted=@('CTSV_USER');if($spec.Role){$wanted+=$spec.Role};Ensure-AuthRoles $record $marker $wanted
   if($record.State -cne 'READY'){$record.State='READY';In-Tx {Store-Ledger $marker $record}}
  }
  # The pinned teacher of class B already has a secretary account. Add only GVCN,
  # retaining its profile, password and secretary permissions.
  $teacherOwned=Ledger 'shcn_dev_phase2_account_dev_thukykhoa';$teacherMarker='shcn_dev_publish_teacher_b_v1';$teacher=Ledger $teacherMarker
  if($teacherOwned.Name -cne 'dev.thukykhoa' -or $teacherOwned.ProfileId -ne $pubCatalog.StaffOther -or $teacherOwned.ScopeId -ne $pubCatalog.FacultyB){throw 'Exact owned teacher B identity required'}
  if(-not $teacher){$teacher=@{Package=$pubPackage;Version=$pubVersion;Name='dev.thukykhoa';Account=$teacherOwned.Account;User=$teacherOwned.User;Grant=$null;AuthAttempts=@{};State='INTENT'};In-Tx {Store-Ledger $teacherMarker $teacher}}
  if($teacher.Package -cne $pubPackage -or $teacher.Account -cne $teacherOwned.Account -or $teacher.User -ne $teacherOwned.User){throw 'Teacher ledger changed'};Assert-Linked $teacher 'can_bo' $pubCatalog.StaffOther
  In-Tx {Grant-Scope $teacher 'shcn_giang_vien' ([long]$pubCatalog.FacultyB);Store-Ledger $teacherMarker $teacher}
  Ensure-AuthRoles $teacher $teacherMarker @('shcn_giang_vien')
  if($teacher.State -cne 'READY'){$teacher.State='READY';In-Tx {Audit 'SHCN_DEV_PUBLISH_GVCN_LINKED' ([string]$teacher.User);Store-Ledger $teacherMarker $teacher}}
 }
 $saved=Get-Content -LiteralPath $pubSecretPath -Raw|ConvertFrom-Json -AsHashtable
 $checks=@();foreach($spec in $pubSpecs){$token=Login $spec.Name (Open-DevSecret $saved.Password);$rights=Api GET '/api/shcn/lich-cua-toi/quyen' $token;Expect $rights 200 'Participant schedule permission';if(-not $rights.Body.xemLich -or ($spec.Role -and $rights.Body.vaiTro -cne 'LOP_TRUONG')){throw 'Participant role/identity mismatch'};$checks+=@{Name=$spec.Name;ScheduleRead=$rights.Body.xemLich;Role=$rights.Body.vaiTro};$token=$null}
 $teacherToken=Login 'dev.thukykhoa' (Open-DevSecret $pubConfig.Accounts.admin.Password);$teacherRights=Api GET '/api/shcn/lich-cua-toi/quyen' $teacherToken;Expect $teacherRights 200 'Teacher B schedule permission';if(-not $teacherRights.Body.xemLich -or $teacherRights.Body.vaiTro -cne 'GVCN'){throw 'Teacher B cannot read schedules'};$teacherToken=$null
 $cvToken=Login $pubConfig.Accounts.specialist.Username (Open-DevSecret $pubConfig.Accounts.specialist.Password);$readiness=Api GET ('/api/shcn/dot-sinh-hoat/'+$pubRoundId+'/kiem-tra-phat-hanh') $cvToken;Expect $readiness 200 'Publication readiness'
 if($readiness.Body.soSinhVienChuaCoTaiKhoan -ne 0 -or @($readiness.Body.lopLoi).Count -ne 0){throw 'Recipient accounts remain incomplete'}
 if($readiness.Body.trangThai -ceq 'DA_DUYET_KY' -and -not $readiness.Body.duocPhatHanh){throw 'Another publication prerequisite remains unmet'}
 $after=Protected-Snapshot;$changed=@($before.Keys|Where-Object{$before[$_] -cne $after[$_]});if($changed.Count){throw ('Protected SHCN/migration data changed: '+($changed -join ','))}
 $result=[ordered]@{Status='READY';Package=$pubPackage;Version=$pubVersion;Database='DEV2022/ctsv_dev';Round=$pubRoundId;State=$readiness.Body.trangThai;CanPublish=$readiness.Body.duocPhatHanh;MissingStudents=$readiness.Body.soSinhVienChuaCoTaiKhoan;ClassErrors=@($readiness.Body.lopLoi);Accounts=$checks;TeacherB=$teacherRights.Body;ProtectedGroups=$before.Count;ProtectedChanges=$changed;PublishedByTool=$false;MigrationExecuted=$false;Url=($pubOrigin+'/shcn/dot-sinh-hoat?dotId='+$pubRoundId)}
 $result|ConvertTo-Json -Depth 8|Set-Content -LiteralPath (Join-Path $pubEvidence 'result.json') -Encoding utf8
 [ordered]@{Before=$before;After=$after}|ConvertTo-Json -Depth 5|Set-Content -LiteralPath (Join-Path $pubEvidence 'protected.json') -Encoding utf8
 $result|ConvertTo-Json -Depth 8
}finally{$pubAdminToken=$null;$pubDb.Dispose()}
