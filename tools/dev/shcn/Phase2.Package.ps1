#requires -Version 7.0
# Functions only. Supplied SQL/Auth helpers own target guards and transactions.
function Get-ShcnPhase2AccountSpecs {
 @(
  [pscustomobject]@{Name='dev.shcn.sinhvien';Role=$null;Profile='student';Key='Student';Scope='OWN_CLASS'}
  [pscustomobject]@{Name='dev.loptruong';Role='shcn_lop_truong';Profile='student';Key='ClassPresident';Scope='GLOBAL'}
  [pscustomobject]@{Name='dev.thukykhoa';Role='shcn_thu_ky_khoa';Profile='staff';Key='Secretary';Scope='FACULTY'}
 )
}
function Assert-ShcnPhase2AccountRecord($Spec,$Record,$Profile) {
 if($Profile.Id -lt 1 -or $Profile.Source -lt 1 -or [string]::IsNullOrWhiteSpace($Profile.SourceId) -or
    -not $Record -or $Record.Name -cne $Spec.Name -or $Record.Role -cne $Spec.Role -or
    $Record.Profile -cne $Spec.Profile -or $Record.ProfileId -ne $Profile.Id -or
    $Record.SourceId -cne $Profile.SourceId -or $Record.Source -ne $Profile.Source -or
    $Record.ScopeId -ne $Profile.ScopeId){throw 'Owned Phase 2 name/role/profile/source/scope changed; no adoption.'}
}
function Get-ShcnPhase2Profiles($c,$base) {
 if(-not $base -or $base.Source -lt 1){throw 'Owned SHCN source/catalogue ledger required.'}
 if([int](Scalar $c 'SELECT COUNT(*) FROM dbo.he_thong_ngoai WHERE id=@p0 AND ma=@p1 AND loai_he_thong=N''SIS'' AND dang_hoat_dong=1' @($base.Source,$taskSource)) -ne 1){throw 'Exact active SIS registry source required; no fallback.'}
 $phase1=Ledger $c 'shcn_dev_phase1_catalog_v1'
 $audiences=Ledger $c 'shcn_dev_round_audiences_2610_v1'
 $profiles=@{}
 foreach($key in @('Student','ClassPresident')){
  if($audiences){
   if($audiences.Package -cne 'ctsv.shcn.dev.round-audiences' -or $audiences.Version -cne '1.0.0' -or $audiences.Source -ne $base.Source){throw 'Unknown round audience fixture ledger.'}
   $code=if($key -ceq 'Student'){'DEV-CV03-S02'}else{'DEV-CV03-S01'}
   $rows=@(Rows $c @'
SELECT sv.id,sv.mssv,sv.ma_dinh_danh_ben_ngoai source_id,sv.nguoi_dung_id,l.khoa_quan_ly_id
FROM dbo.sinh_vien sv JOIN dbo.lop_sinh_hoat l ON l.id=sv.lop_hien_tai_id
WHERE sv.mssv=@p0 AND sv.he_thong_nguon_id=@p1 AND sv.dang_hien_dien_nguon=1
 AND sv.phien_ban_anh_xa=N'SHCN-CV03-SYNTHETIC-20261124-v1'
 AND l.he_thong_nguon_id=@p1 AND l.dang_hien_dien_nguon=1
'@ @($code,$base.Source))
  }elseif($phase1){
   $id=if($key -ceq 'Student'){$phase1.StudentB}else{$phase1.StudentA}
   $rows=@(Rows $c 'SELECT id,mssv,ma_dinh_danh_ben_ngoai source_id,nguoi_dung_id FROM dbo.sinh_vien WHERE id=@p0 AND he_thong_nguon_id=@p1 AND dang_hien_dien_nguon=1' @($id,$base.Source))
  }else{throw 'Owned Phase 1 or round-audience student fixtures required; no source data is invented.'}
  if($rows.Count -ne 1 -or [string]::IsNullOrWhiteSpace($rows[0].source_id)){throw 'Exact owned student source profile required.'}
  $profiles[$key]=@{Id=[long]$rows[0].id;Code=[string]$rows[0].mssv;Source=[long]$base.Source;SourceId=[string]$rows[0].source_id;ScopeId=$null;Table='sinh_vien'}
 }
 if($profiles.Student.Id -eq $profiles.ClassPresident.Id){throw 'Student and class president fixtures must be different people.'}
 $staff=@(Rows $c 'SELECT id,ma_cb,ma_dinh_danh_ben_ngoai source_id FROM dbo.can_bo WHERE id=@p0 AND ma_cb=@p1 AND he_thong_nguon_id=@p2' @($base.StaffOther,$taskPackage.Manifest.fixtureCodes.StaffOther,$base.Source))
 if($staff.Count -ne 1 -or [string]::IsNullOrWhiteSpace($staff[0].source_id)){throw 'Owned secretary staff source profile required.'}
 if([int](Scalar $c 'SELECT COUNT(*) FROM dbo.don_vi WHERE id=@p0 AND he_thong_nguon_id=@p1 AND dang_hien_dien_nguon=1' @($base.FacultyB,$base.Source)) -ne 1){throw 'Owned active faculty scope required.'}
 $profiles.Secretary=@{Id=[long]$staff[0].id;Code=[string]$staff[0].ma_cb;Source=[long]$base.Source;SourceId=[string]$staff[0].source_id;ScopeId=[long]$base.FacultyB;Table='can_bo'}
 return $profiles
}
function Assert-ShcnPhase2Ready($c,$Spec,$Record,$Profile) {
 Assert-ShcnPhase2AccountRecord $Spec $Record $Profile
 if(-not $Record.Account -or -not $Record.User){throw 'Phase 2 identity is not ready.'}
 $valid=[int](Scalar $c @'
SELECT COUNT(*) FROM dbo.TaiKhoan a JOIN dbo.dinh_danh_dang_nhap d
 ON d.ma_chu_the_dang_nhap=CONVERT(varchar(36),a.ID) AND d.ma_nha_cung_cap=@p2 AND d.thoi_diem_xac_minh IS NOT NULL
JOIN dbo.nguoi_dung u ON u.id=d.nguoi_dung_id AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
WHERE a.ID=@p0 AND a.TenDangNhap=@p1 AND a.TrangThai=1 AND u.id=@p3
'@ @($Record.Account,$Spec.Name,$taskIssuer,$Record.User))
 if($valid -ne 1){throw 'Owned Phase 2 account or verified identity was changed/disabled; no reactivation.'}
 $table=$Profile.Table
 if($table -cnotin @('sinh_vien','can_bo')){throw 'Unexpected profile table.'}
 if([int](Scalar $c "SELECT COUNT(*) FROM dbo.$table WHERE id=@p0 AND nguoi_dung_id=@p1 AND he_thong_nguon_id=@p2" @($Profile.Id,$Record.User,$Profile.Source)) -ne 1){throw 'Owned Phase 2 profile link changed; no relinking.'}
 if($Spec.Role){
  $count=[int](Scalar $c @'
SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung p JOIN dbo.vai_tro r ON r.id=p.vai_tro_id AND r.dang_hoat_dong=1
WHERE p.id=@p0 AND p.nguoi_dung_id=@p1 AND r.ma COLLATE Latin1_General_100_BIN2=@p2
 AND p.ma_phan_he=N'SHCN' AND p.la_grant_chuan=0 AND p.bao_gom_don_vi_con=0
 AND ((p.don_vi_id IS NULL AND @p3 IS NULL) OR p.don_vi_id=@p3)
 AND (p.hieu_luc_tu IS NULL OR p.hieu_luc_tu<=SYSUTCDATETIME()) AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den>SYSUTCDATETIME())
'@ @($Record.Grant,$Record.User,$Spec.Role,$Profile.ScopeId))
  if($count -ne 1){throw 'Owned Phase 2 scope was revoked or changed; no automatic regrant.'}
 }
 if($Record.State -ceq 'READY'){
  $wanted=@('CTSV_USER');if($Spec.Role){$wanted+=$Spec.Role}
  foreach($roleCode in $wanted){
   if([int](Scalar $c 'SELECT COUNT(*) FROM dbo.TaiKhoan_VaiTro av JOIN dbo.VaiTro r ON r.ID=av.VaiTroID AND r.TrangThai=1 WHERE av.TaiKhoanID=@p0 AND r.MaVaiTro=@p1 COLLATE Latin1_General_100_BIN2' @($Record.Account,$roleCode)) -ne 1){throw 'Owned Auth role was revoked; no automatic regrant.'}
  }
 }
}
function Get-ShcnPhase2Plan($c,$base) {
 $profiles=Get-ShcnPhase2Profiles $c $base
 foreach($spec in @(Get-ShcnPhase2AccountSpecs)){
  $profile=$profiles[$spec.Key];$record=Ledger $c ('shcn_dev_phase2_account_'+$spec.Name.Replace('.','_'))
  $links=@(Rows $c 'SELECT LOWER(CONVERT(varchar(36),TaiKhoanID)) account_id FROM dbo.LienKetHoSo WHERE HeThongNguon=N''SIS_MOCK'' AND LoaiHoSo=@p0 COLLATE Latin1_General_100_BIN2 AND DinhDanhNguon=@p1 COLLATE Latin1_General_100_BIN2 AND KetThucLuc IS NULL' @($spec.Profile,$profile.SourceId))
  if($record -and $record.Account){
   if($links.Count -ne 1 -or $links[0].account_id -cne $record.Account){throw 'Owned Auth source profile changed; no takeover.'}
  }elseif($links.Count -ne 0){throw 'Source profile already belongs to an Auth account; no takeover.'}
  if($record){
   Assert-ShcnPhase2AccountRecord $spec $record $profile
   if($record.User){Assert-ShcnPhase2Ready $c $spec $record $profile}
   elseif([int](Scalar $c "SELECT COUNT(*) FROM dbo.$($profile.Table) WHERE id=@p0 AND nguoi_dung_id IS NULL" @($profile.Id)) -ne 1){throw 'Pending owned profile was linked elsewhere.'}
   if(-not $record.Account -and ($record.CreateAttempted -or [int](Scalar $c 'SELECT COUNT(*) FROM dbo.TaiKhoan WHERE TenDangNhap=@p0' @($spec.Name)) -ne 0)){throw 'Unknown account creation outcome; inspect before retry.'}
  }else{
   if([int](Scalar $c 'SELECT COUNT(*) FROM dbo.TaiKhoan WHERE TenDangNhap=@p0' @($spec.Name)) -ne 0){throw "Account exists outside Phase 2 ledger; no takeover: $($spec.Name)"}
   if([int](Scalar $c "SELECT COUNT(*) FROM dbo.$($profile.Table) WHERE id=@p0 AND nguoi_dung_id IS NULL" @($profile.Id)) -ne 1){throw 'Profile is already linked outside Phase 2 ownership.'}
  }
  [pscustomobject]@{Name=$spec.Name;Role=$spec.Role;Profile=$spec.Profile;ProfileCode=$profile.Code;ProfileId=$profile.Id;ScopeId=$profile.ScopeId;AlreadyReady=($record -and $record.State -ceq 'READY')}
 }
}
function Ensure-ShcnPhase2Accounts($c,$base) {
 [void]@(Get-ShcnPhase2Plan $c $base)
 $profiles=Get-ShcnPhase2Profiles $c $base
 $password=Open-DevSecret $taskConfig.Accounts.admin.Password
 $adminToken=Login 'dev.admin' $password
 try{
  $self=Request 'GET' '/api/xac-thuc/toi' $adminToken;Expect $self 200 'Verify DEV admin'
  $adminUser=Scalar $c 'SELECT nguoi_dung_id FROM dbo.dinh_danh_dang_nhap WHERE ma_nha_cung_cap=@p0 AND ma_chu_the_dang_nhap=@p1 AND thoi_diem_xac_minh IS NOT NULL' @($taskIssuer,[string]$self.Body.accountId)
  if(-not $adminUser){throw 'Verified DEV admin Foundation identity required.'}
  $roleInfo=Request 'GET' '/api/xac-thuc/phan-quyen' $adminToken;Expect $roleInfo 200 'Read canonical role catalogue'
  $result=[ordered]@{}
  foreach($spec in @(Get-ShcnPhase2AccountSpecs)){
   $profile=$profiles[$spec.Key];$marker='shcn_dev_phase2_account_'+$spec.Name.Replace('.','_')
   $record=In-TaskTransaction $c {
    $owned=Ledger $c $marker
    if(-not $owned){
     if([int](Scalar $c 'SELECT COUNT(*) FROM dbo.TaiKhoan WHERE TenDangNhap=@p0' @($spec.Name)) -ne 0){throw 'Existing username cannot be adopted.'}
     $owned=[ordered]@{Name=$spec.Name;Role=$spec.Role;Profile=$spec.Profile;ProfileId=$profile.Id;SourceId=$profile.SourceId;Source=$profile.Source;ScopeId=$profile.ScopeId;Account=$null;User=$null;Grant=$null;AuthAttempts=@{};CreateAttempted=$false;State='INTENT'}
     Save-Ledger $c $marker $owned
    }
    Assert-ShcnPhase2AccountRecord $spec $owned $profile;return $owned
   }
   $wasReady=$record.State -ceq 'READY'
   if(-not $record.Account){
    if($record.CreateAttempted){throw 'Account creation outcome is unknown; inspect before retry, no adoption.'}
    $record.CreateAttempted=$true;In-TaskTransaction $c {Set-ShcnPhase1Ledger $c $marker $record}
    $created=Request 'POST' '/api/xac-thuc/tai-khoan' $adminToken @{username=$spec.Name;password=$password;profileLinks=@(@{sourceSystem='SIS_MOCK';profileType=$spec.Profile;sourceId=$profile.SourceId})}
    Expect $created 201 "Create owned $($spec.Name)"
    $record.Account=([string]$created.Body.accountId).ToLowerInvariant()
    In-TaskTransaction $c {Set-ShcnPhase1Ledger $c $marker $record}
   }
   $account=$record.Account
   $current=Request 'GET' "/api/xac-thuc/tai-khoan/$account" $adminToken;Expect $current 200 'Verify owned profile link'
   $links=@($current.Body.profileLinks)
   if($links.Count -ne 1 -or $links[0].sourceSystem -cne 'SIS_MOCK' -or $links[0].profileType -cne $spec.Profile -or $links[0].sourceId -cne $profile.SourceId -or -not $current.Body.active){throw 'Owned Auth account/profile changed or disabled; no takeover.'}
   if(-not $record.User){
    In-TaskTransaction $c {
     $table=$profile.Table
     if($table -cnotin @('sinh_vien','can_bo')){throw 'Unexpected profile table.'}
     if([int](Scalar $c "SELECT COUNT(*) FROM dbo.$table WITH(UPDLOCK,HOLDLOCK) WHERE id=@p0 AND nguoi_dung_id IS NULL AND he_thong_nguon_id=@p1" @($profile.Id,$profile.Source)) -ne 1){throw 'Source profile linked concurrently; no overwrite.'}
     $email=$spec.Name+'.shcn@example.invalid';Reject-Unowned $c 'nguoi_dung' 'dia_chi_email' $email
     if([int](Scalar $c 'SELECT COUNT(*) FROM dbo.dinh_danh_dang_nhap WHERE ma_nha_cung_cap=@p0 AND ma_chu_the_dang_nhap=@p1' @($taskIssuer,$account)) -ne 0){throw 'Unknown Foundation identity; no adoption.'}
     $record.User=Insert $c 'INSERT dbo.nguoi_dung(dia_chi_email,ho_ten,dang_hoat_dong) VALUES(@p0,@p1,1)' @($email,"SYNTHETIC DEV - $($spec.Name)")
     Exec $c 'INSERT dbo.dinh_danh_dang_nhap(nguoi_dung_id,ma_nha_cung_cap,ma_chu_the_dang_nhap,thoi_diem_xac_minh) VALUES(@p0,@p1,@p2,TODATETIMEOFFSET(SYSUTCDATETIME(),''+00:00''))' @($record.User,$taskIssuer,$account)
     Exec $c "UPDATE dbo.$table SET nguoi_dung_id=@p0 WHERE id=@p1 AND nguoi_dung_id IS NULL;IF @@ROWCOUNT<>1 THROW 52022,'Profile changed; no overwrite',1" @($record.User,$profile.Id)
     if($spec.Role){
      $role=Scalar $c 'SELECT id FROM dbo.vai_tro WHERE ma COLLATE Latin1_General_100_BIN2=@p0 AND dang_hoat_dong=1' @($spec.Role)
      if(-not $role){throw 'Apply V81 explicitly before Phase 2 provisioning.'}
      $record.Grant=Insert $c "INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he,don_vi_id,bao_gom_don_vi_con,hieu_luc_tu,nguoi_cap_quyen_id,la_grant_chuan) VALUES(@p0,@p1,N'SHCN',@p2,0,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),@p3,0)" @($record.User,$role,$profile.ScopeId,$adminUser)
     }
     Exec $c "INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,ly_do,thoi_diem_tao) VALUES(NEWID(),N'user',@p0,N'SHCN_DEV_PHASE2_LINKED',N'nguoi_dung',@p1,N'Owner-requested SHCN-P2-02 synthetic account/profile linking',TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))" @($adminUser,[string]$record.User)
     Set-ShcnPhase1Ledger $c $marker $record
    }
   }
   Assert-ShcnPhase2Ready $c $spec $record $profile
   $wanted=@('CTSV_USER');if($spec.Role){$wanted+=$spec.Role}
   foreach($roleCode in $wanted){
    $roles=@($roleInfo.Body.roles|Where-Object code -CEQ $roleCode);if($roles.Count -ne 1){throw 'Canonical Auth role required.'}
    $current=Request 'GET' "/api/xac-thuc/tai-khoan/$account" $adminToken;Expect $current 200 'Read existing Auth roles'
    $assigned=@($current.Body.roles|Where-Object code -CEQ $roleCode).Count -eq 1
    Assert-ShcnPhase1GrantAttempt $record $roleCode $assigned
    if(-not $assigned){
     $record.AuthAttempts[$roleCode]=$true;In-TaskTransaction $c {Set-ShcnPhase1Ledger $c $marker $record}
     $grant=Request 'PUT' "/api/xac-thuc/tai-khoan/$account/vai-tro/$($roles[0].id)" $adminToken $null @{'If-Match'=$current.ETag};Expect $grant 200 'Grant owned Phase 2 Auth role'
    }
    $record.AuthAttempts[$roleCode]=$true
   }
   $record.State='READY';if(-not $wasReady){In-TaskTransaction $c {Set-ShcnPhase1Ledger $c $marker $record}};$result[$spec.Name]=$record
  }
  return $result
 }finally{$adminToken=$null;$password=$null}
}
