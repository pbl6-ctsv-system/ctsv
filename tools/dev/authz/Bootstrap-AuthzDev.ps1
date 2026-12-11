#requires -Version 7.0
[CmdletBinding()]
param(
    [ValidateSet('plan', 'bootstrap', 'status')]
    [string]$Action = 'plan',
    [string]$ProjectRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
)

# Shared DEV bootstrap tool for CTSV unified authorization (AUTHZ / SYNC / 4 subsystems).
# Grants the canonical indefinite `admin_ctsv / CTSV` role to existing `dev.admin` on `ctsv_dev`.
# Does NOT run Flyway migrations, reset passwords, touch legacy grants, modify profile fields, or create catalog rows.

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repoRoot = [IO.Path]::GetFullPath($ProjectRoot)
. (Join-Path $repoRoot 'tools/dev/Dev.Common.ps1')

$devHome = Get-DevHome $repoRoot
$devConfig = Read-DevConfig $devHome
if ($devConfig.Root -ne $repoRoot) {
    throw 'DEV checkout root mismatch.'
}

$issuer = "https://127.0.0.1:$($devConfig.BackendPort)"
$sqlPort = [int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Microsoft SQL Server\MSSQL16.DEV2022\MSSQLServer\SuperSocketNetLib\Tcp\IPAll').TcpDynamicPorts
if ($sqlPort -lt 1 -or $sqlPort -gt 65535) {
    throw 'Verified DEV2022 SQL TCP port is required.'
}

$connection = [Data.SqlClient.SqlConnection]::new(
    "Server=127.0.0.1,$sqlPort;Database=ctsv_dev;Integrated Security=true;Encrypt=true;TrustServerCertificate=true;Connect Timeout=10"
)
$script:tx = $null

function New-SqlCmd([string]$sql, [object[]]$values = @()) {
    $cmd = $connection.CreateCommand()
    $cmd.CommandText = $sql
    $cmd.CommandTimeout = 20
    if ($null -ne $script:tx) {
        $cmd.Transaction = $script:tx
    }
    for ($i = 0; $i -lt $values.Count; $i++) {
        $val = if ($null -eq $values[$i]) { [DBNull]::Value } else { $values[$i] }
        [void]$cmd.Parameters.AddWithValue("@p$i", $val)
    }
    return $cmd
}

function Invoke-Rows([string]$sql, [object[]]$values = @()) {
    $cmd = New-SqlCmd $sql $values
    try {
        $reader = $cmd.ExecuteReader()
        try {
            while ($reader.Read()) {
                $row = [ordered]@{}
                for ($i = 0; $i -lt $reader.FieldCount; $i++) {
                    $row[$reader.GetName($i)] = if ($reader.IsDBNull($i)) { $null } else { $reader.GetValue($i) }
                }
                [pscustomobject]$row
            }
        } finally {
            $reader.Dispose()
        }
    } finally {
        $cmd.Dispose()
    }
}

function Invoke-Scalar([string]$sql, [object[]]$values = @()) {
    $cmd = New-SqlCmd $sql $values
    try {
        return $cmd.ExecuteScalar()
    } finally {
        $cmd.Dispose()
    }
}

function Invoke-NonQuery([string]$sql, [object[]]$values = @()) {
    $cmd = New-SqlCmd $sql $values
    try {
        [void]$cmd.ExecuteNonQuery()
    } finally {
        $cmd.Dispose()
    }
}

function Assert-DevTarget {
    $meta = @(Invoke-Rows @"
SELECT DB_NAME() AS dbname,
       CONVERT(nvarchar(128), SERVERPROPERTY('InstanceName')) AS instance_name,
       CASE WHEN SUSER_SNAME(owner_sid) = SUSER_SNAME() THEN 1 ELSE 0 END AS is_owner,
       compatibility_level,
       collation_name
FROM sys.databases
WHERE database_id = DB_ID()
"@)
    if ($meta.Count -ne 1 -or $meta[0].dbname -cne 'ctsv_dev' -or $meta[0].instance_name -cne 'DEV2022' `
        -or $meta[0].is_owner -ne 1 -or $meta[0].compatibility_level -ne 160 -or $meta[0].collation_name -cne 'Vietnamese_100_CI_AS_SC') {
        throw 'Target database must be owned ctsv_dev on DEV2022 (compat 160, Vietnamese_100_CI_AS_SC).'
    }

    $marker = [string](Invoke-Scalar "SELECT CONVERT(nvarchar(128), value) FROM sys.extended_properties WHERE class = 0 AND name = N'ctsv_dev_owner'")
    if ($marker -cne 'ctsv-local-dev-v1') {
        throw 'Missing ctsv_dev_owner=ctsv-local-dev-v1 marker; run .\dev.ps1 setup first.'
    }

    $failedFlyway = [int](Invoke-Scalar 'SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE success = 0')
    $appliedAuthz = [int](Invoke-Scalar "SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE success = 1 AND version IN (N'60', N'61', N'66', N'79')")
    if ($failedFlyway -ne 0 -or $appliedAuthz -ne 4) {
        throw 'Expected applied Flyway migrations V60/V61/V66/V79 with zero failures. This tool never runs migrations.'
    }
}

function Resolve-DevAdminUserId {
    $rows = @(Invoke-Rows @"
SELECT u.id AS user_id
FROM dbo.TaiKhoan a
JOIN dbo.dinh_danh_dang_nhap d
  ON d.ma_chu_the_dang_nhap COLLATE Latin1_General_100_BIN2 = LOWER(CONVERT(varchar(36), a.ID)) COLLATE Latin1_General_100_BIN2
 AND d.ma_nha_cung_cap COLLATE Latin1_General_100_BIN2 = @p0 COLLATE Latin1_General_100_BIN2
 AND d.thoi_diem_xac_minh IS NOT NULL
JOIN dbo.nguoi_dung u ON u.id = d.nguoi_dung_id
WHERE a.TenDangNhapChuanHoa = N'dev.admin'
"@ @($issuer))
    if ($rows.Count -ne 1) {
        throw 'Expected exactly one verified dev.admin identity; run .\dev.ps1 setup first.'
    }
    return [long]$rows[0].user_id
}

function Get-AdminBootstrapState {
    $identities = @(Invoke-Rows @"
SELECT LOWER(CONVERT(varchar(36), a.ID)) AS account_id,
       a.TenDangNhap AS username,
       a.TrangThai AS account_active,
       u.id AS user_id,
       u.dia_chi_email AS email,
       u.dang_hoat_dong AS user_active,
       u.thoi_diem_xoa AS deleted_at,
       u.authz_version,
       (SELECT COUNT(*)
        FROM dbo.TaiKhoan_VaiTro tv
        JOIN dbo.VaiTro r ON r.ID = tv.VaiTroID AND r.TrangThai = 1
        WHERE tv.TaiKhoanID = a.ID AND r.MaVaiTro = N'AUTH_ADMIN') AS has_auth_admin,
       (SELECT COUNT(*)
        FROM dbo.TaiKhoan_VaiTro tv
        JOIN dbo.VaiTro r ON r.ID = tv.VaiTroID AND r.TrangThai = 1
        JOIN dbo.VaiTro_ChucNang vc ON vc.VaiTroID = r.ID
        JOIN dbo.ChucNang cn ON cn.ID = vc.ChucNangID AND cn.MaChucNang = N'ctsv.access' AND cn.TrangThai = 1
        WHERE tv.TaiKhoanID = a.ID) AS has_ctsv_access
FROM dbo.TaiKhoan a
JOIN dbo.dinh_danh_dang_nhap d
  ON d.ma_chu_the_dang_nhap COLLATE Latin1_General_100_BIN2 = LOWER(CONVERT(varchar(36), a.ID)) COLLATE Latin1_General_100_BIN2
 AND d.ma_nha_cung_cap COLLATE Latin1_General_100_BIN2 = @p0 COLLATE Latin1_General_100_BIN2
 AND d.thoi_diem_xac_minh IS NOT NULL
JOIN dbo.nguoi_dung u ON u.id = d.nguoi_dung_id
WHERE a.TenDangNhapChuanHoa = N'dev.admin'
"@ @($issuer))

    if ($identities.Count -ne 1) {
        throw 'Expected exactly one verified dev.admin identity; run .\dev.ps1 setup first.'
    }
    $id = $identities[0]
    if (-not $id.account_active -or -not $id.user_active -or $null -ne $id.deleted_at -or $id.has_auth_admin -lt 1 -or $id.has_ctsv_access -lt 1) {
        throw 'dev.admin must be active across L0 (AUTH_ADMIN + active ctsv.access) and L1A before bootstrap.'
    }

    $roles = @(Invoke-Rows "SELECT id FROM dbo.vai_tro WHERE ma = N'admin_ctsv' AND cach_gan = N'GAN_TRUC_TIEP' AND dang_hoat_dong = 1")
    if ($roles.Count -ne 1) {
        throw 'Active canonical role admin_ctsv is required.'
    }
    $adminRoleId = [long]$roles[0].id

    $grants = @(Invoke-Rows @"
DECLARE @now datetimeoffset(7) = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00');
SELECT id,
       hieu_luc_tu,
       hieu_luc_den,
       CASE WHEN hieu_luc_den IS NULL AND hieu_luc_tu <= @now THEN 1 ELSE 0 END AS active_indefinite,
       CASE WHEN hieu_luc_den IS NULL OR (hieu_luc_den > hieu_luc_tu AND hieu_luc_den > @now) THEN 1 ELSE 0 END AS non_ended
FROM dbo.phan_quyen_nguoi_dung
WHERE nguoi_dung_id = @p0
  AND vai_tro_id = @p1
  AND ma_phan_he = N'CTSV'
  AND la_grant_chuan = 1
ORDER BY id
"@ @([long]$id.user_id, $adminRoleId))

    $activeIndefinite = @($grants | Where-Object { $_.active_indefinite -eq 1 })
    $nonEnded = @($grants | Where-Object { $_.non_ended -eq 1 })
    $conflictingNonEnded = @($nonEnded | Where-Object { $_.active_indefinite -ne 1 })

    return [ordered]@{
        AccountId = [string]$id.account_id
        Username = [string]$id.username
        UserId = [long]$id.user_id
        Email = [string]$id.email
        AuthzVersion = [long]$id.authz_version
        AdminRoleId = $adminRoleId
        ActiveIndefiniteGrants = $activeIndefinite
        NonEndedGrants = $nonEnded
        ConflictingNonEndedGrantCount = $conflictingNonEnded.Count
    }
}

function Assert-PostInvariants {
    $validAdmins = [int](Invoke-Scalar @"
DECLARE @now datetimeoffset(7) = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00');
SELECT COUNT(DISTINCT u.id)
FROM dbo.phan_quyen_nguoi_dung p
JOIN dbo.vai_tro v ON v.id = p.vai_tro_id AND v.ma = N'admin_ctsv' AND v.dang_hoat_dong = 1
JOIN dbo.nguoi_dung u ON u.id = p.nguoi_dung_id AND u.dang_hoat_dong = 1 AND u.thoi_diem_xoa IS NULL
JOIN dbo.dinh_danh_dang_nhap d
  ON d.nguoi_dung_id = u.id
 AND d.ma_nha_cung_cap COLLATE Latin1_General_100_BIN2 = @p0 COLLATE Latin1_General_100_BIN2
 AND d.thoi_diem_xac_minh IS NOT NULL
JOIN dbo.TaiKhoan a
  ON d.ma_chu_the_dang_nhap COLLATE Latin1_General_100_BIN2 = LOWER(CONVERT(varchar(36), a.ID)) COLLATE Latin1_General_100_BIN2
 AND a.TrangThai = 1
JOIN dbo.TaiKhoan_VaiTro tv ON tv.TaiKhoanID = a.ID
JOIN dbo.VaiTro ar ON ar.ID = tv.VaiTroID AND ar.TrangThai = 1
JOIN dbo.VaiTro_ChucNang vc ON vc.VaiTroID = ar.ID
JOIN dbo.ChucNang cn ON cn.ID = vc.ChucNangID AND cn.MaChucNang = N'ctsv.access' AND cn.TrangThai = 1
WHERE p.la_grant_chuan = 1
  AND p.ma_phan_he = N'CTSV'
  AND p.hieu_luc_tu <= @now
  AND p.hieu_luc_den IS NULL
"@ @($issuer))

    $validAuthAdmins = [int](Invoke-Scalar @"
SELECT COUNT(DISTINCT a.ID)
FROM dbo.TaiKhoan a
JOIN dbo.TaiKhoan_VaiTro tv ON tv.TaiKhoanID = a.ID
JOIN dbo.VaiTro r ON r.ID = tv.VaiTroID
WHERE a.TrangThai = 1 AND r.MaVaiTro = N'AUTH_ADMIN' AND r.TrangThai = 1
"@)

    $enabledTriggers = [int](Invoke-Scalar @"
SELECT COUNT(*)
FROM sys.triggers
WHERE is_disabled = 0
  AND ((name = N'TR_nkpq_append_only' AND parent_id = OBJECT_ID(N'dbo.nhat_ky_phan_quyen'))
    OR (name = N'TR_pqnd_authz_guard' AND parent_id = OBJECT_ID(N'dbo.phan_quyen_nguoi_dung'))
    OR (name = N'TR_vttq_authz_guard' AND parent_id = OBJECT_ID(N'dbo.vai_tro_tran_quyen'))
    OR (name = N'TR_quyen_authz_guard' AND parent_id = OBJECT_ID(N'dbo.quyen'))
    OR (name = N'TR_vai_tro_authz_guard' AND parent_id = OBJECT_ID(N'dbo.vai_tro'))
    OR (name = N'TR_vtq_mandatory_guard' AND parent_id = OBJECT_ID(N'dbo.vai_tro_quyen'))
    OR (name = N'TR_pqndtc_authz_guard' AND parent_id = OBJECT_ID(N'dbo.phan_quyen_nguoi_dung_tu_choi'))
    OR (name = N'TR_authz_meta_preserve' AND parent_id = OBJECT_ID(N'dbo.authz_catalog_meta')))
"@)

    if ($validAdmins -lt 1 -or $validAuthAdmins -lt 1 -or $enabledTriggers -ne 8) {
        throw "Post-bootstrap invariant failed (validAdminCtsv=$validAdmins, validAuthAdmin=$validAuthAdmins, triggers=$enabledTriggers/8)."
    }
}

try {
    $connection.Open()
    Assert-DevTarget

    if ($Action -eq 'plan' -or $Action -eq 'status') {
        $state = Get-AdminBootstrapState
        $alreadyBootstrapped = $state.ActiveIndefiniteGrants.Count -eq 1
        [ordered]@{
            Tool = 'ctsv.authz.dev.bootstrap'
            Action = $Action
            Database = 'ctsv_dev'
            Username = $state.Username
            UserId = $state.UserId
            HasCanonicalAdminCtsvGrant = $alreadyBootstrapped
            GrantId = if ($alreadyBootstrapped) { [long]$state.ActiveIndefiniteGrants[0].id } else { $null }
            ConflictingNonEndedGrantCount = $state.ConflictingNonEndedGrantCount
            AuthzVersion = $state.AuthzVersion
            TouchesCatalogTables = $false
            ChangesPasswords = $false
            RunsMigrations = $false
        } | ConvertTo-Json -Depth 5
        return
    }

    $created = $false
    $grantId = $null
    $finalVersion = $null
    $script:tx = $connection.BeginTransaction([Data.IsolationLevel]::ReadCommitted)
    try {
        Invoke-NonQuery @"
SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET NUMERIC_ROUNDABORT OFF;
DECLARE @r int;
EXEC @r = sys.sp_getapplock
    @Resource = N'ctsv:authz:admin-ctsv-guard',
    @LockMode = 'Exclusive',
    @LockOwner = 'Transaction',
    @LockTimeout = 5000;
IF @r < 0 OR @r IS NULL THROW 56901, N'Could not acquire AUTHZ administration lock.', 1;
"@

        $targetUserId = Resolve-DevAdminUserId
        [void](Invoke-Scalar 'SELECT id FROM dbo.nguoi_dung WITH (UPDLOCK, HOLDLOCK) WHERE id = @p0' @($targetUserId))
        $state = Get-AdminBootstrapState

        if ($state.ActiveIndefiniteGrants.Count -eq 1) {
            $grantId = [long]$state.ActiveIndefiniteGrants[0].id
            $finalVersion = $state.AuthzVersion
        } elseif ($state.ConflictingNonEndedGrantCount -gt 0) {
            throw 'dev.admin already has an active/scheduled finite admin_ctsv grant; review manually instead of overwriting.'
        } else {
            $inserted = @(Invoke-Rows @"
SET NOCOUNT ON;
DECLARE @now datetimeoffset(7) = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00');
INSERT dbo.phan_quyen_nguoi_dung(
    nguoi_dung_id, vai_tro_id, ma_phan_he, don_vi_id, bao_gom_don_vi_con,
    hieu_luc_tu, hieu_luc_den, nguoi_cap_quyen_id, thoi_diem_tao, la_grant_chuan)
VALUES (@p0, @p1, N'CTSV', NULL, 0, @now, NULL, @p0, @now, 1);
SELECT CAST(SCOPE_IDENTITY() AS bigint) AS grant_id,
       CONVERT(varchar(40), @now, 127) AS effective_from_iso;
"@ @($state.UserId, $state.AdminRoleId))[0]

            $grantId = [long]$inserted.grant_id
            $effectiveFromIso = [string]$inserted.effective_from_iso

            $finalVersion = [long](Invoke-Scalar @"
SET NOCOUNT ON;
DECLARE @now datetimeoffset(7) = CAST(@p1 AS datetimeoffset(7));
UPDATE dbo.nguoi_dung
SET authz_version = authz_version + 1, thoi_diem_cap_nhat = @now
WHERE id = @p0;
SELECT authz_version FROM dbo.nguoi_dung WHERE id = @p0;
"@ @($state.UserId, $effectiveFromIso))

            $afterSnapshot = [ordered]@{
                grantId = [string]$grantId
                userId = [string]$state.UserId
                roleCode = 'admin_ctsv'
                moduleCode = 'CTSV'
                effectiveFrom = $effectiveFromIso
                effectiveTo = $null
                deniedPermissionCodes = @()
            } | ConvertTo-Json -Compress

            Invoke-NonQuery @"
DECLARE @now datetimeoffset(7) = CAST(@p3 AS datetimeoffset(7));
INSERT dbo.nhat_ky_phan_quyen(
    actor_user_id, target_type, target_id, action,
    before_snapshot, after_snapshot, reason, correlation_id, created_at)
VALUES (
    @p0, N'GRANT', @p1, N'GRANT_CREATE',
    NULL, @p2,
    N'Bootstrap DEV: cap quyen admin_ctsv chuan (CTSV) vo thoi han cho dev.admin',
    NEWID(), @now);
"@ @($state.UserId, [string]$grantId, $afterSnapshot, $effectiveFromIso)

            $created = $true
        }

        Assert-PostInvariants
        $script:tx.Commit()
    } catch {
        try {
            $script:tx.Rollback()
        } catch {
            Write-Warning "Rollback warning: $($_.Exception.Message)"
        }
        throw
    } finally {
        $script:tx.Dispose()
        $script:tx = $null
    }

    [ordered]@{
        Tool = 'ctsv.authz.dev.bootstrap'
        Action = 'bootstrap'
        Database = 'ctsv_dev'
        Username = 'dev.admin'
        UserId = $state.UserId
        GrantId = $grantId
        Created = $created
        AuthzVersion = $finalVersion
        TouchesCatalogTables = $false
        ChangesPasswords = $false
        RunsMigrations = $false
    } | ConvertTo-Json -Depth 5
} finally {
    $connection.Dispose()
}
