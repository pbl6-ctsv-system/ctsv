#requires -Version 7.0
[CmdletBinding()]
param([ValidateSet('plan','seed','status','smoke','credentials')][string]$Action='plan')
# v1.0.0: direct SQL provisioning explicitly requested by the owner on 2026-12-03.
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot
$taskConfig=Read-DevConfig $taskHome
if($taskConfig.Root -cne $taskRoot){throw 'DEV checkout mismatch'}
$taskIssuer='https://127.0.0.1:'+$taskConfig.BackendPort
$taskOrigin='https://127.0.0.1:'+$taskConfig.FrontendPort
$taskMarker='shcn_dev_leader_accounts_v1'
$taskPackage='ctsv.shcn.dev.leader-accounts'
$taskSecretPath=Join-Path $taskHome 'shcn-leader-accounts.dpapi.json'
$specs=@(
 @{Name='dev.phophong';Role='shcn_pho_phong';Label='SYNTHETIC DEV - Phó phòng CTSV';Key='PP';Permission='shcn.phanCongTongHop.confirm'},
 @{Name='dev.bgh';Role='shcn_pho_hieu_truong';Label='SYNTHETIC DEV - Phó Hiệu trưởng';Key='PHT';Permission='shcn.phanCongTongHop.sign'}
)
$taskPort=[int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
if($taskPort -lt 1 -or $taskPort -gt 65535){throw 'Reviewed DEV2022 SQL port required'}
$taskDb=[Data.SqlClient.SqlConnection]::new("Server=127.0.0.1,$taskPort;Database=ctsv_dev;Integrated Security=true;Encrypt=true;TrustServerCertificate=true;Connect Timeout=5")
$script:taskTx=$null
function Rows([string]$sql,[object[]]$values=@()){
 $cmd=$taskDb.CreateCommand();$cmd.CommandText=$sql;$cmd.CommandTimeout=20
 if($script:taskTx){$cmd.Transaction=$script:taskTx}
 for($i=0;$i -lt $values.Count;$i++){[void]$cmd.Parameters.AddWithValue("@p$i",$(if($null -eq $values[$i]){[DBNull]::Value}else{$values[$i]}))}
 try{$r=$cmd.ExecuteReader();try{while($r.Read()){$row=[ordered]@{};for($i=0;$i -lt $r.FieldCount;$i++){$row[$r.GetName($i)]=if($r.IsDBNull($i)){$null}else{$r.GetValue($i)}};[pscustomobject]$row}}finally{$r.Dispose()}}finally{$cmd.Dispose()}
}
function AuthAudit([string]$account,[string]$action,$role=$null){
 [void](Rows @'
INSERT dbo.NhatKyAuth(SuKienID,MaTuongQuan,ThoiDiem,TacNhanHeThong,TaiKhoanDichID,HanhDong,LyDo,VaiTroID)
VALUES(NEWID(),NEWID(),TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),'bootstrap',@p0,@p1,N'Owner-approved direct SQL provisioning of synthetic SHCN PP/PHT DEV accounts; package v1.0.0',@p2);
'@ @($account,$action,$role))
}
function Ledger {
 $record=@(Rows 'SELECT CONVERT(nvarchar(4000),value) payload FROM sys.extended_properties WHERE class=0 AND name=@p0' @($taskMarker))
 if($record.Count){return ($record[0].payload|ConvertFrom-Json -AsHashtable)};return $null
}
function Assert-Owned($record){
 if(-not $record -or $record.Package -cne $taskPackage -or $record.Version -cne '1.0.0' -or $record.Issuer -cne $taskIssuer){throw 'Exact owned leader provisioning ledger required'}
 foreach($spec in $specs){
  $owned=$record.Accounts[$spec.Name]
  if(-not $owned -or $owned.Role -cne $spec.Role){throw 'Owned role/name changed'}
  $state=@(Rows @'
SELECT a.TrangThai,u.dang_hoat_dong,u.thoi_diem_xoa,d.thoi_diem_xac_minh,
 (SELECT COUNT(*) FROM dbo.TaiKhoan_VaiTro av JOIN dbo.VaiTro r ON r.ID=av.VaiTroID AND r.TrangThai=1 WHERE av.TaiKhoanID=a.ID AND r.MaVaiTro IN(N'CTSV_USER',@p3)) auth_roles,
 (SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung p JOIN dbo.vai_tro r ON r.id=p.vai_tro_id AND r.dang_hoat_dong=1 WHERE p.id=@p4 AND p.nguoi_dung_id=u.id AND r.ma=@p3 AND p.ma_phan_he=N'SHCN' AND p.don_vi_id IS NULL AND (p.hieu_luc_tu IS NULL OR p.hieu_luc_tu<=SYSUTCDATETIME()) AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den>SYSUTCDATETIME())) scope_count
FROM dbo.TaiKhoan a JOIN dbo.dinh_danh_dang_nhap d ON d.ma_chu_the_dang_nhap=CONVERT(varchar(36),a.ID) AND d.ma_nha_cung_cap=@p2
JOIN dbo.nguoi_dung u ON u.id=d.nguoi_dung_id
WHERE a.ID=@p0 AND a.TenDangNhapChuanHoa=@p1 AND u.id=@p5
'@ @($owned.AccountId,$spec.Name,$taskIssuer,$spec.Role,$owned.ScopeId,$owned.UserId))
  if($state.Count -ne 1 -or -not $state[0].TrangThai -or -not $state[0].dang_hoat_dong -or $null -ne $state[0].thoi_diem_xoa -or $null -eq $state[0].thoi_diem_xac_minh -or $state[0].auth_roles -ne 2 -or $state[0].scope_count -ne 1){throw 'Provisioned identity/permissions changed; no automatic reset or regrant'}
 }
}
try{
 $taskDb.Open()
 $meta=@(Rows "SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,CASE WHEN SUSER_SNAME(owner_sid)=SUSER_SNAME() THEN 1 ELSE 0 END owned,compatibility_level,collation_name FROM sys.databases WHERE database_id=DB_ID()")
 if($meta.Count -ne 1 -or $meta[0].dbname -cne 'ctsv_dev' -or $meta[0].instance_name -cne 'DEV2022' -or $meta[0].owned -ne 1 -or $meta[0].compatibility_level -ne 160 -or $meta[0].collation_name -cne 'Vietnamese_100_CI_AS_SC'){throw 'DEV database/instance/owner/options mismatch'}
 if(@(Rows "SELECT name FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1'").Count -ne 1){throw 'DEV owner marker required'}
 if(@(Rows "SELECT version FROM dbo.flyway_schema_history WHERE (version='6' AND script=N'V6__auth_module.sql' OR version='70' AND script=N'V70__shcn_phase1_rbac_catalog.sql' OR version='71' AND script=N'V71__shcn_faculty_assignment_v2.sql') AND success=1").Count -ne 3){throw 'Exact existing Auth V6 and SHCN V70/V71 migrations required; never migrates'}
 $existing=Ledger
 $found=@(Rows "SELECT CONVERT(varchar(36),ID) account,TenDangNhap name,TrangThai active FROM dbo.TaiKhoan WHERE TenDangNhapChuanHoa IN(N'dev.phophong',N'dev.bgh')")
 if($Action -eq 'plan' -or $Action -eq 'status'){
  if($existing){Assert-Owned $existing}
  @{Package=$taskPackage;Version='1.0.0';Action=$Action;Database='ctsv_dev';Existing=$found;Managed=($null -ne $existing);CreatesIfAbsent=@($specs.Name);ResetsPasswords=$false;SchemaChanges=$false}|ConvertTo-Json -Depth 5;return
 }
 if($Action -eq 'seed' -and -not $existing){
  if($found.Count){throw 'An account with the requested name exists outside this ledger; no takeover or password reset'}
  if(Test-Path -LiteralPath $taskSecretPath){$secrets=Get-Content -LiteralPath $taskSecretPath -Raw|ConvertFrom-Json -AsHashtable}
  else{
   $secrets=@{Package=$taskPackage;Version='1.0.0';Root=$taskRoot;Accounts=@{}}
   foreach($spec in $specs){$password=$spec.Key+'!'+[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(12)).Replace('/','_').Replace('+','-');$secrets.Accounts[$spec.Name]=@{AccountId=[guid]::NewGuid().ToString();Password=Protect-DevSecret $password};$password=$null}
   $secrets|ConvertTo-Json -Depth 6|Set-Content -LiteralPath $taskSecretPath -Encoding utf8
  }
  if($secrets.Package -cne $taskPackage -or $secrets.Version -cne '1.0.0' -or $secrets.Root -cne $taskRoot){throw 'Local credential intent ownership mismatch'}
  $classes=Join-Path $taskRoot 'target/shcn-leader-tools/classes';[void](New-Item -ItemType Directory -Path $classes -Force)
  $cp=(Join-Path $taskRoot 'target/classes')+';'+(Get-Content -LiteralPath (Join-Path $taskHome 'classpath.txt') -Raw).Trim()
  $jdk=Join-Path $env:ProgramFiles 'Java/jdk-21/bin'
  & (Join-Path $jdk 'javac.exe') -encoding UTF-8 -cp $cp -d $classes (Join-Path $taskRoot 'tools/dev/java/pbl6/ctsv/auth/ShcnLeaderPassword.java')
  if($LASTEXITCODE -ne 0){throw 'Compile DEV hashing helper failed'}
  $oldPP=[Environment]::GetEnvironmentVariable('SHCN_PP_PASSWORD','Process');$oldPHT=[Environment]::GetEnvironmentVariable('SHCN_PHT_PASSWORD','Process')
  try{
   $env:SHCN_PP_PASSWORD=Open-DevSecret $secrets.Accounts['dev.phophong'].Password
   $env:SHCN_PHT_PASSWORD=Open-DevSecret $secrets.Accounts['dev.bgh'].Password
   $hashes=@(& (Join-Path $jdk 'java.exe') -cp ($classes+';'+$cp) pbl6.ctsv.auth.ShcnLeaderPassword)
   if($LASTEXITCODE -ne 0 -or $hashes.Count -ne 2 -or @($hashes|Where-Object {$_ -notmatch '^\$argon2id\$v=19\$m=19456,t=2,p=1\$'}).Count){throw 'Existing Auth Argon2id hashing required'}
  }finally{[Environment]::SetEnvironmentVariable('SHCN_PP_PASSWORD',$oldPP,'Process');[Environment]::SetEnvironmentVariable('SHCN_PHT_PASSWORD',$oldPHT,'Process')}
  $script:taskTx=$taskDb.BeginTransaction([Data.IsolationLevel]::Serializable)
  try{
   [void](Rows "SET XACT_ABORT ON;SET ANSI_NULLS ON;SET QUOTED_IDENTIFIER ON;SET ANSI_PADDING ON;SET ANSI_WARNINGS ON;SET ARITHABORT ON;SET CONCAT_NULL_YIELDS_NULL ON;SET NUMERIC_ROUNDABORT OFF;DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=N'shcn.dev.leader.accounts.v1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;IF @r<0 THROW 51912,'Leader provisioning lock unavailable',1;")
   if((Ledger) -or @(Rows "SELECT ID FROM dbo.TaiKhoan WITH(UPDLOCK,HOLDLOCK) WHERE TenDangNhapChuanHoa IN(N'dev.phophong',N'dev.bgh')").Count){throw 'Provisioning state changed; read status before retry'}
   $record=@{Package=$taskPackage;Version='1.0.0';Issuer=$taskIssuer;Accounts=@{}}
   for($i=0;$i -lt $specs.Count;$i++){
    $spec=$specs[$i];$account=$secrets.Accounts[$spec.Name].AccountId
    $authRoles=@(Rows 'SELECT ID id,MaVaiTro code FROM dbo.VaiTro WITH(HOLDLOCK) WHERE MaVaiTro IN(N''CTSV_USER'',@p0) AND TrangThai=1' @($spec.Role))
    $role=@(Rows 'SELECT id FROM dbo.vai_tro WITH(HOLDLOCK) WHERE ma=@p0 AND dang_hoat_dong=1' @($spec.Role))
    if($authRoles.Count -ne 2 -or $role.Count -ne 1){throw 'Existing canonical role catalogues required'}
    $authRole=@($authRoles|Where-Object code -CEQ $spec.Role)[0].id
    if(@(Rows 'SELECT c.ID FROM dbo.VaiTro_ChucNang e JOIN dbo.ChucNang c ON c.ID=e.ChucNangID AND c.TrangThai=1 WHERE e.VaiTroID=@p0 AND c.MaChucNang IN(N''shcn.phanCongTongHop.read'',@p1)' @($authRole,$spec.Permission)).Count -ne 2){throw 'Official existing SHCN permissions required'}
    $email=$spec.Name+'.shcn@example.invalid'
    if(@(Rows 'SELECT id FROM dbo.nguoi_dung WITH(UPDLOCK,HOLDLOCK) WHERE dia_chi_email=@p0' @($email)).Count){throw 'Synthetic email exists outside this ledger; no identity takeover'}
    [void](Rows 'INSERT dbo.TaiKhoan(ID,TenDangNhap,TenDangNhapChuanHoa,MatKhauHash) VALUES(@p0,@p1,@p1,@p2)' @($account,$spec.Name,$hashes[$i]))
    AuthAudit $account 'ACCOUNT_CREATED'
    foreach($r in $authRoles){[void](Rows 'INSERT dbo.TaiKhoan_VaiTro(TaiKhoanID,VaiTroID) VALUES(@p0,@p1)' @($account,$r.id));AuthAudit $account 'ACCOUNT_ROLE_GRANTED' $r.id}
    $user=@(Rows 'INSERT dbo.nguoi_dung(dia_chi_email,ho_ten,dang_hoat_dong) VALUES(@p0,@p1,1);SELECT CAST(SCOPE_IDENTITY() AS bigint) id' @($email,$spec.Label))[0].id
    [void](Rows "INSERT dbo.dinh_danh_dang_nhap(nguoi_dung_id,ma_nha_cung_cap,ma_chu_the_dang_nhap,thoi_diem_xac_minh) VALUES(@p0,@p1,@p2,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))" @($user,$taskIssuer,$account))
    $scope=@(Rows "INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he,don_vi_id) VALUES(@p0,@p1,N'SHCN',NULL);SELECT CAST(SCOPE_IDENTITY() AS bigint) id" @($user,$role[0].id))[0].id
    [void](Rows "INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,hanh_dong,loai_doi_tuong,doi_tuong_id,ly_do,thoi_diem_tao) VALUES(NEWID(),N'dev_seed',N'SHCN_DEV_LEADER_ACCOUNT_SEEDED',N'nguoi_dung',@p0,N'Owner requested direct SQL seed for synthetic PP/PHT accounts, scoped globally to SHCN; package v1.0.0',TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))" @([string]$user))
    $record.Accounts[$spec.Name]=@{AccountId=$account;UserId=[long]$user;ScopeId=[long]$scope;Role=$spec.Role}
   }
   [void](Rows 'EXEC sys.sp_addextendedproperty @name=@p0,@value=@p1' @($taskMarker,($record|ConvertTo-Json -Depth 6 -Compress)))
   Assert-Owned $record
   $script:taskTx.Commit();$existing=$record
  }catch{try{$script:taskTx.Rollback()}catch{};throw}finally{$script:taskTx.Dispose();$script:taskTx=$null;$hashes=$null}
 }
 Assert-Owned $existing
 if($Action -eq 'seed'){@{Package=$taskPackage;Version='1.0.0';Database='ctsv_dev';Accounts=$existing.Accounts;PasswordsReset=$false;SchemaChanges=$false}|ConvertTo-Json -Depth 6;return}
 $secrets=Get-Content -LiteralPath $taskSecretPath -Raw|ConvertFrom-Json -AsHashtable
 if($secrets.Package -cne $taskPackage -or $secrets.Root -cne $taskRoot){throw 'Credential store mismatch'}
 foreach($spec in $specs){if($secrets.Accounts[$spec.Name].AccountId -cne $existing.Accounts[$spec.Name].AccountId){throw 'Credential account identity mismatch'}}
 if($Action -eq 'credentials'){
  # Explicitly invoked only for the owner's requested credential handoff; never save this output to logs/Git.
  foreach($spec in $specs){[pscustomobject]@{Username=$spec.Name;Password=Open-DevSecret $secrets.Accounts[$spec.Name].Password}};return
 }
 if($Action -eq 'smoke'){
  $checks=@(foreach($spec in $specs){
   $password=Open-DevSecret $secrets.Accounts[$spec.Name].Password
   try{$login=Invoke-WebRequest -Uri ($taskIssuer+'/api/xac-thuc/dang-nhap') -Method POST -Headers @{Origin=$taskOrigin;'X-CSRF-Protection'='1'} -ContentType 'application/json' -Body ([Text.Encoding]::UTF8.GetBytes((@{username=$spec.Name;password=$password}|ConvertTo-Json -Compress))) -SkipHttpErrorCheck -TimeoutSec 20}finally{$password=$null}
   if([int]$login.StatusCode -ne 200){throw "Login failed for $($spec.Name), HTTP $([int]$login.StatusCode); no reset or retry"}
   $token=($login.Content|ConvertFrom-Json).accessToken
   try{
    $reply=Invoke-WebRequest -Uri ($taskIssuer+'/api/shcn/phan-cong-tong-hop?page=0&size=1') -Headers @{Authorization='Bearer '+$token} -SkipHttpErrorCheck -TimeoutSec 20
    if([int]$reply.StatusCode -ne 200){throw 'SHCN read capability failed'}
    $caps=($reply.Content|ConvertFrom-Json).capabilities;$isDeputy=$spec.Key -ceq 'PP'
    if(-not $caps.canRead -or $caps.canPrepare -or $caps.canSubmit -or $caps.canConfirm -ne $isDeputy -or $caps.canSign -ne (-not $isDeputy)){throw 'Unexpected SHCN capabilities'}
    [ordered]@{Username=$spec.Name;Login=200;ShcnRead=200;Capabilities=$caps}
   }finally{$token=$null;$login=$null}
  })
  @{Package=$taskPackage;Action='smoke';Database='ctsv_dev';BusinessWrites=$false;Checks=$checks;Status='PASS'}|ConvertTo-Json -Depth 6
 }
}finally{$taskDb.Dispose()}
