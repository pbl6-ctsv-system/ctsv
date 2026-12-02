#requires -Version 7.0
# Functions only. SQL/Auth helpers are supplied by dev-shcn.ps1; dot-sourcing never connects.

function Get-ShcnPhase1AccountSpecs {
    @(
        [pscustomobject]@{Name='dev.truongkhoa';Role='shcn_truong_khoa';Staff='StaffHead';Scope='FACULTY'}
        [pscustomobject]@{Name='dev.giangvien';Role='shcn_giang_vien';Staff='StaffGV';Scope='FACULTY'}
        [pscustomobject]@{Name='dev.chuyenvien';Role='shcn_chuyen_vien';Staff='StaffSpecialist';Scope='GLOBAL'}
        [pscustomobject]@{Name='dev.phophong';Role='shcn_pho_phong';Staff='StaffDeputy';Scope='GLOBAL'}
        [pscustomobject]@{Name='dev.bgh';Role='shcn_pho_hieu_truong';Staff='StaffBgh';Scope='GLOBAL'}
    )
}

function Set-ShcnPhase1Ledger($c,[string]$Name,$Value) {
    $json = $Value | ConvertTo-Json -Depth 8 -Compress
    if ($json.Length -gt 3900) { throw 'Phase 1 ledger exceeds the SQL extended-property size limit.' }
    if (Ledger $c $Name) {
        Exec $c 'EXEC sys.sp_updateextendedproperty @name=@p0,@value=@p1' @($Name,$json)
    } else { Save-Ledger $c $Name $Value }
}

function Ensure-ShcnPhase1Sis($c,$base) {
    In-TaskTransaction $c {
        $owned = Ledger $c 'shcn_dev_phase1_catalog_v1'
        $codes = $taskPackage.Manifest.phase1.fixtureCodes
        if ($owned) {
            foreach ($key in @('StaffSpecialist','StaffDeputy','StaffBgh')) {
                Assert-OwnedRow $c 'HoSoCanBo' 'ID' $owned[$key] 'MaHS' $codes[$key]
            }
            return $owned
        }
        $owned = [ordered]@{}
        foreach ($key in @('StaffSpecialist','StaffDeputy','StaffBgh')) {
            Reject-Unowned $c 'HoSoCanBo' 'MaHS' $codes[$key]
            $owned[$key] = Insert $c 'INSERT dbo.HoSoCanBo(MaHS,DonViID,HoTen) VALUES(@p0,@p1,@p2)' @(
                $codes[$key],$base.FacultyA,"SYNTHETIC DEV - SHCN $key")
        }
        Save-Ledger $c 'shcn_dev_phase1_catalog_v1' $owned
        return $owned
    }
}

function Assert-ShcnPhase1Catalog($c,$base,$owned) {
    $codes = $taskPackage.Manifest.phase1.fixtureCodes
    if (-not $owned -or $owned.Source -ne $base.Source) { throw 'Owned SHCN Phase 1 catalogue/source required.' }
    foreach ($key in @('Cohort')) { Assert-OwnedRow $c 'khoa_hoc' 'id' $owned[$key] 'ma' $codes[$key] }
    Assert-OwnedRow $c 'hoc_ky' 'id' $owned.Semester 'ma' $taskPackage.Manifest.phase1.semesterCode
    foreach ($key in @('RlClassA','RlClassB')) { Assert-OwnedRow $c 'lop_sinh_hoat' 'id' $owned[$key] 'ma' $codes[$key] }
    foreach ($key in @('StaffSpecialist','StaffDeputy','StaffBgh')) { Assert-OwnedRow $c 'can_bo' 'id' $owned[$key] 'ma_cb' $codes[$key] }
    foreach ($key in @('StudentA','StudentB','LateStudentA','LateStudentB')) { Assert-OwnedRow $c 'sinh_vien' 'id' $owned[$key] 'mssv' $codes[$key] }
    foreach ($key in @('ClassA1','ClassA2','ClassB','RlClassA','RlClassB')) {
        $id = if ($key.StartsWith('Rl')) { $owned[$key] } else { $base[$key] }
        $faculty = if ($key -in @('ClassB','RlClassB')) { $base.FacultyB } else { $base.FacultyA }
        if ([int](Scalar $c 'SELECT COUNT(*) FROM dbo.lop_sinh_hoat WHERE id=@p0 AND he_thong_nguon_id=@p1 AND khoa_quan_ly_id=@p2 AND khoa_hoc_id=@p3 AND dang_hien_dien_nguon=1' @($id,$base.Source,$faculty,$owned.Cohort)) -ne 1) {
            throw "Owned class links/source/presence changed: $key; no automatic overwrite."
        }
    }
    foreach ($suffix in @('A','B')) {
        if ([int](Scalar $c 'SELECT COUNT(*) FROM dbo.phan_lop_ren_luyen WHERE id=@p0 AND he_thong_nguon_id=@p1 AND hoc_ky_id=@p2 AND sinh_vien_id=@p3 AND lop_ren_luyen_id=@p4 AND dang_hien_dien_nguon=1' @(
            $owned["Membership$suffix"],$base.Source,$owned.Semester,$owned["LateStudent$suffix"],$owned["RlClass$suffix"])) -ne 1) {
            throw 'Owned remedial membership changed; no automatic overwrite.'
        }
        if ([int](Scalar $c 'SELECT COUNT(*) FROM dbo.du_lieu_hoc_vu_dong_bo WHERE id=@p0 AND he_thong_nguon_id=@p1 AND hoc_ky_id=@p2 AND sinh_vien_id=@p3 AND dang_hien_dien_nguon=1' @(
            $owned["Academic$suffix"],$base.Source,$owned.Semester,$owned["Student$suffix"])) -ne 1) {
            throw 'Owned regular-student academic fixture changed; no automatic overwrite.'
        }
    }
}

function Ensure-ShcnPhase1Catalog($c,$sisDb,$sis,$base) {
    $sisPhase1 = Ensure-ShcnPhase1Sis $sisDb $sis
    In-TaskTransaction $c {
        $owned = Ledger $c 'shcn_dev_phase1_catalog_v1'
        if ($owned) { Assert-ShcnPhase1Catalog $c $base $owned; return $owned }
        $codes = $taskPackage.Manifest.phase1.fixtureCodes
        $phase = $taskPackage.Manifest.phase1
        $owned = [ordered]@{Source=$base.Source}
        Assert-OwnedRow $c 'he_thong_ngoai' 'id' $base.Source 'ma' $taskSource
        foreach ($key in @('FacultyA','FacultyB')) {
            Assert-OwnedRow $c 'don_vi' 'id' $base[$key] 'ma' $taskCodes[$key]
            if ([int](Scalar $c 'SELECT COUNT(*) FROM dbo.don_vi WHERE id=@p0 AND he_thong_nguon_id=@p1 AND dang_hoat_dong=1' @($base[$key],$base.Source)) -ne 1) { throw 'Owned active faculty/source required.' }
        }
        Reject-Unowned $c 'khoa_hoc' 'ma' $codes.Cohort
        $owned.Cohort = Insert $c 'INSERT dbo.khoa_hoc(ma,nam_tuyen_sinh_nguon,he_thong_nguon_id,ma_dinh_danh_ben_ngoai,dang_hien_dien_nguon) VALUES(@p0,@p1,@p2,@p0,1)' @($codes.Cohort,'2098',$base.Source)
        Reject-Unowned $c 'hoc_ky' 'ma' $phase.semesterCode
        $owned.Semester = Insert $c 'INSERT dbo.hoc_ky(ma,ten,nam_hoc_nguon,he_thong_nguon_id,ma_dinh_danh_ben_ngoai,dang_hien_dien_nguon) VALUES(@p0,@p1,@p2,@p3,@p4,1)' @(
            $phase.semesterCode,'SYNTHETIC DEV - SHCN Phase 1',$phase.academicYear,$base.Source,$codes.Semester)
        foreach ($key in @('ClassA1','ClassA2','ClassB')) {
            Assert-OwnedRow $c 'lop_sinh_hoat' 'id' $base[$key] 'ma' $taskCodes[$key]
            $faculty = if ($key -eq 'ClassB') { $base.FacultyB } else { $base.FacultyA }
            $current = @(Rows $c 'SELECT khoa_quan_ly_id,khoa_hoc_id,he_thong_nguon_id,dang_hien_dien_nguon FROM dbo.lop_sinh_hoat WHERE id=@p0' @($base[$key]))
            if ($current.Count -ne 1 -or $current[0].he_thong_nguon_id -ne $base.Source -or -not $current[0].dang_hien_dien_nguon -or
                ($null -ne $current[0].khoa_quan_ly_id -and $current[0].khoa_quan_ly_id -ne $faculty) -or
                ($null -ne $current[0].khoa_hoc_id -and $current[0].khoa_hoc_id -ne $owned.Cohort)) { throw 'Owned class was edited; do not replace its faculty/cohort.' }
            Exec $c 'UPDATE dbo.lop_sinh_hoat SET khoa_quan_ly_id=@p0,khoa_hoc_id=@p1 WHERE id=@p2 AND he_thong_nguon_id=@p3' @($faculty,$owned.Cohort,$base[$key],$base.Source)
        }
        foreach ($suffix in @('A','B')) {
            $faculty = $base["Faculty$suffix"]; $program = $base["Program$suffix"]; $key = "RlClass$suffix"
            Reject-Unowned $c 'lop_sinh_hoat' 'ma' $codes[$key]
            $owned[$key] = Insert $c 'INSERT dbo.lop_sinh_hoat(ma,ten,khoa_quan_ly_id,khoa_hoc_id,chuong_trinh_dao_tao_id,he_thong_nguon_id,ma_dinh_danh_ben_ngoai,dang_hien_dien_nguon) VALUES(@p0,@p1,@p2,@p3,@p4,@p5,@p0,1)' @(
                $codes[$key],"SYNTHETIC DEV - SHCN lớp rèn luyện $suffix",$faculty,$owned.Cohort,$program,$base.Source)
        }
        foreach ($key in @('StaffSpecialist','StaffDeputy','StaffBgh')) {
            Assert-OwnedRow $sisDb 'HoSoCanBo' 'ID' $sisPhase1[$key] 'MaHS' $codes[$key]
            Reject-Unowned $c 'can_bo' 'ma_cb' $codes[$key]
            $owned[$key] = Insert $c 'INSERT dbo.can_bo(ma_cb,ho_ten,la_giang_vien,he_thong_nguon_id,can_bo_ben_ngoai_id,don_vi_nguon_id) VALUES(@p0,@p1,1,@p2,@p3,@p4)' @(
                $codes[$key],"SYNTHETIC DEV - SHCN $key",$base.Source,[string]$sisPhase1[$key],[string]$sis.FacultyA)
        }
        foreach ($suffix in @('A','B')) {
            $regularClass = if ($suffix -eq 'A') { $base.ClassA1 } else { $base.ClassB }
            foreach ($key in @("Student$suffix","LateStudent$suffix")) {
                Reject-Unowned $c 'sinh_vien' 'mssv' $codes[$key]
                $owned[$key] = Insert $c 'INSERT dbo.sinh_vien(mssv,ho_ten,lop_hien_tai_id,khoa_quan_ly_hien_tai_id,khoa_hoc_hien_tai_id,chuong_trinh_hien_tai_id,he_thong_nguon_id,ma_dinh_danh_ben_ngoai,dang_hien_dien_nguon) VALUES(@p0,@p1,@p2,@p3,@p4,@p5,@p6,@p0,1)' @(
                    $codes[$key],"SYNTHETIC DEV - SHCN $key",$regularClass,$base["Faculty$suffix"],$owned.Cohort,$base["Program$suffix"],$base.Source)
            }
            $academicCode = $codes["Student$suffix"] + '-HV'
            Reject-Unowned $c 'du_lieu_hoc_vu_dong_bo' 'ma_dinh_danh_ben_ngoai' $academicCode
            $owned["Academic$suffix"] = Insert $c 'INSERT dbo.du_lieu_hoc_vu_dong_bo(sinh_vien_id,hoc_ky_id,chuong_trinh_dao_tao_id,nam_hoc_nguon,he_thong_nguon_id,ma_dinh_danh_ben_ngoai,dang_hien_dien_nguon) VALUES(@p0,@p1,@p2,@p3,@p4,@p5,1)' @(
                $owned["Student$suffix"],$owned.Semester,$base["Program$suffix"],$phase.academicYear,$base.Source,$academicCode)
            # Remedial students intentionally have no academic row: R5 uses independent membership.
            $membershipCode = $codes["LateStudent$suffix"] + '-RL'
            Reject-Unowned $c 'phan_lop_ren_luyen' 'ma_dinh_danh_ben_ngoai' $membershipCode
            $owned["Membership$suffix"] = Insert $c 'INSERT dbo.phan_lop_ren_luyen(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,dang_hien_dien_nguon,hoc_ky_id,sinh_vien_id,lop_ren_luyen_id) VALUES(@p0,@p1,1,@p2,@p3,@p4)' @(
                $base.Source,$membershipCode,$owned.Semester,$owned["LateStudent$suffix"],$owned["RlClass$suffix"])
        }
        Assert-ShcnPhase1Catalog $c $base $owned
        Save-Ledger $c 'shcn_dev_phase1_catalog_v1' $owned
        return $owned
    }
}

function Assert-ShcnPhase1AccountRecord($Spec,$Record,[long]$SourceId) {
    if ($SourceId -lt 1 -or -not $Record -or $Record.Name -cne $Spec.Name -or $Record.Role -cne $Spec.Role -or
        $Record.Staff -cne $Spec.Staff -or $Record.SourceId -ne $SourceId -or $Record.Scope -cne 'GLOBAL') {
        throw 'Owned Phase 1 account intent does not match its name/role/source/scope.'
    }
}

function Assert-ShcnPhase1GrantAttempt($Record,[string]$Role,[bool]$Assigned) {
    if (-not $Assigned -and $Record.AuthAttempts.ContainsKey($Role)) {
        throw 'Previously attempted/provisioned Auth permission is missing; no automatic regrant after revocation or unknown outcome.'
    }
}

function Ensure-ShcnPhase1Accounts($c,$sisPhase1,$base,$phase1) {
    Assert-ShcnPhase1Catalog $c $base $phase1
    $password = Open-DevSecret $taskConfig.Accounts.admin.Password
    $adminToken = Login 'dev.admin' $password
    try {
        $self = Request 'GET' '/api/xac-thuc/toi' $adminToken; Expect $self 200 'Read DEV admin identity'
        $adminUser = Scalar $c 'SELECT nguoi_dung_id FROM dbo.dinh_danh_dang_nhap WHERE ma_nha_cung_cap=@p0 AND ma_chu_the_dang_nhap=@p1 AND thoi_diem_xac_minh IS NOT NULL' @($taskIssuer,[string]$self.Body.accountId)
        if (-not $adminUser) { throw 'Verified DEV admin Foundation identity required.' }
        $roleInfo = Request 'GET' '/api/xac-thuc/phan-quyen' $adminToken; Expect $roleInfo 200 'Read Auth role catalogue'
        $result = [ordered]@{}
        foreach ($spec in @(Get-ShcnPhase1AccountSpecs | Where-Object Scope -ceq 'GLOBAL')) {
            $marker = 'shcn_dev_phase1_account_' + $spec.Name.Replace('.','_')
            $record = In-TaskTransaction $c {
                $record = Ledger $c $marker
                if (-not $record) {
                    if ([int](Scalar $c 'SELECT COUNT(*) FROM dbo.TaiKhoan WHERE TenDangNhap=@p0' @($spec.Name)) -ne 0) {
                        throw "Account exists outside the Phase 1 ledger; no takeover: $($spec.Name)"
                    }
                    $record = [ordered]@{Name=$spec.Name;Role=$spec.Role;Staff=$spec.Staff;Scope='GLOBAL';SourceId=[long]$sisPhase1[$spec.Staff];Account=$null;User=$null;Grant=$null;AuthAttempts=@{};State='INTENT'}
                    Save-Ledger $c $marker $record
                }
                Assert-ShcnPhase1AccountRecord $spec $record $sisPhase1[$spec.Staff]
                return $record
            }
            $existing = @(Rows $c 'SELECT LOWER(CONVERT(varchar(36),ID)) id,TrangThai active FROM dbo.TaiKhoan WHERE TenDangNhap=@p0' @($spec.Name))
            if ($existing.Count -gt 1) { throw 'Ambiguous owned account.' }
            if ($existing.Count -eq 1 -and -not $existing[0].active) { throw 'Owned account was disabled; no automatic reactivation.' }
            if ($existing.Count -eq 0) {
                if ($record.Account) { throw 'Previously owned account disappeared; no automatic recreation.' }
                $created = Request 'POST' '/api/xac-thuc/tai-khoan' $adminToken @{
                    username=$spec.Name;password=$password;profileLinks=@(@{sourceSystem='SIS_MOCK';profileType='staff';sourceId=[string]$record.SourceId})}
                Expect $created 201 "Create owned $($spec.Name)"
                $account = ([string]$created.Body.accountId).ToLowerInvariant()
            } else { $account = [string]$existing[0].id }
            if ($record.Account -and $record.Account -cne $account) { throw 'Owned account UUID changed; no adoption.' }
            $current = Request 'GET' "/api/xac-thuc/tai-khoan/$account" $adminToken; Expect $current 200 'Verify owned Auth account'
            $links = @($current.Body.profileLinks)
            if ($links.Count -ne 1 -or $links[0].sourceSystem -cne 'SIS_MOCK' -or $links[0].profileType -cne 'staff' -or $links[0].sourceId -cne [string]$record.SourceId) {
                throw 'Owned Auth profile link changed; no takeover.'
            }
            $record.Account = $account
            In-TaskTransaction $c { Set-ShcnPhase1Ledger $c $marker $record }
            In-TaskTransaction $c {
                if ($record.User) {
                    if ([int](Scalar $c "SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung p JOIN dbo.vai_tro r ON r.id=p.vai_tro_id JOIN dbo.nguoi_dung u ON u.id=p.nguoi_dung_id JOIN dbo.dinh_danh_dang_nhap d ON d.nguoi_dung_id=p.nguoi_dung_id WHERE p.id=@p0 AND p.nguoi_dung_id=@p1 AND r.ma COLLATE Latin1_General_100_BIN2=@p2 AND r.dang_hoat_dong=1 AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL AND d.ma_nha_cung_cap=@p3 AND d.ma_chu_the_dang_nhap=@p4 AND d.thoi_diem_xac_minh IS NOT NULL AND p.ma_phan_he=N'SHCN' AND p.don_vi_id IS NULL AND p.la_grant_chuan=0 AND (p.hieu_luc_tu IS NULL OR p.hieu_luc_tu<=SYSUTCDATETIME()) AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den>SYSUTCDATETIME())" @(
                        $record.Grant,$record.User,$spec.Role,$taskIssuer,$account)) -ne 1) { throw 'Owned global scope was changed or revoked; no automatic regrant.' }
                    if ([int](Scalar $c 'SELECT COUNT(*) FROM dbo.can_bo WHERE id=@p0 AND nguoi_dung_id=@p1' @($phase1[$spec.Staff],$record.User)) -ne 1) { throw 'Owned staff/identity link changed.' }
                } else {
                    $email = "$($spec.Name).shcn@example.invalid"
                    Reject-Unowned $c 'nguoi_dung' 'dia_chi_email' $email
                    if ([int](Scalar $c 'SELECT COUNT(*) FROM dbo.dinh_danh_dang_nhap WHERE ma_nha_cung_cap=@p0 AND ma_chu_the_dang_nhap=@p1' @($taskIssuer,$account)) -ne 0) { throw 'Unknown Foundation identity; no adoption.' }
                    $record.User = Insert $c 'INSERT dbo.nguoi_dung(dia_chi_email,ho_ten,dang_hoat_dong) VALUES(@p0,@p1,1)' @($email,"SYNTHETIC DEV - $($spec.Name)")
                    Exec $c "INSERT dbo.dinh_danh_dang_nhap(nguoi_dung_id,ma_nha_cung_cap,ma_chu_the_dang_nhap,thoi_diem_xac_minh) VALUES(@p0,@p1,@p2,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))" @($record.User,$taskIssuer,$account)
                    if ([int](Scalar $c 'SELECT COUNT(*) FROM dbo.can_bo WHERE id=@p0 AND nguoi_dung_id IS NULL' @($phase1[$spec.Staff])) -ne 1) { throw 'Phase 1 staff identity is already linked.' }
                    Exec $c 'UPDATE dbo.can_bo SET nguoi_dung_id=@p0 WHERE id=@p1 AND nguoi_dung_id IS NULL' @($record.User,$phase1[$spec.Staff])
                    $role = Scalar $c 'SELECT id FROM dbo.vai_tro WHERE ma COLLATE Latin1_General_100_BIN2=@p0 AND dang_hoat_dong=1' @($spec.Role)
                    if (-not $role) { throw 'Apply V70 role catalogue explicitly before provisioning.' }
                    $record.Grant = Insert $c "INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he,don_vi_id,bao_gom_don_vi_con,hieu_luc_tu,nguoi_cap_quyen_id,la_grant_chuan) VALUES(@p0,@p1,N'SHCN',NULL,0,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),@p2,0)" @($record.User,$role,$adminUser)
                    Exec $c "INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,ly_do,thoi_diem_tao) VALUES(@p0,N'user',@p1,N'SHCN_DEV_PHASE1_GRANTED',N'phan_quyen_nguoi_dung',@p2,N'Explicit synthetic SHCN Phase 1 global role provisioning',TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))" @([guid]::NewGuid().ToString(),$adminUser,[string]$record.Grant)
                    Set-ShcnPhase1Ledger $c $marker $record
                }
            }
            foreach ($roleCode in @('CTSV_USER',$spec.Role)) {
                $roles = @($roleInfo.Body.roles | Where-Object code -CEQ $roleCode)
                if ($roles.Count -ne 1) { throw "Canonical Auth role unavailable: $roleCode" }
                $current = Request 'GET' "/api/xac-thuc/tai-khoan/$account" $adminToken; Expect $current 200 'Read role state'
                $assigned = @($current.Body.roles | Where-Object code -CEQ $roleCode).Count -eq 1
                Assert-ShcnPhase1GrantAttempt $record $roleCode $assigned
                if (-not $assigned) {
                    # Persist intent before HTTP. An unknown outcome requires review, never a blind regrant.
                    $record.AuthAttempts[$roleCode] = $true
                    In-TaskTransaction $c { Set-ShcnPhase1Ledger $c $marker $record }
                    $grant = Request 'PUT' "/api/xac-thuc/tai-khoan/$account/vai-tro/$($roles[0].id)" $adminToken $null @{'If-Match'=$current.ETag}
                    Expect $grant 200 "Grant owned role $roleCode"
                } else {
                    # Remember pre-assigned roles too, so a later revocation cannot be restored.
                    $record.AuthAttempts[$roleCode] = $true
                }
            }
            $record.State = 'READY'
            In-TaskTransaction $c { Set-ShcnPhase1Ledger $c $marker $record }
            $result[$spec.Name] = $record
        }
        return $result
    } finally { $adminToken=$null; $password=$null }
}
