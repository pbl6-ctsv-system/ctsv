-- DEP-025. Run with sqlcmd -b in each migrated demo database, including after restore.
SET NOCOUNT ON;
SET XACT_ABORT ON;

IF DB_NAME() NOT IN (N'ctsv_demo', N'sis_demo')
   OR ISNULL(CONVERT(nvarchar(128), SERVERPROPERTY('MachineName')), '') <> N'sqlserver'
   OR ISNULL(CONVERT(int, SERVERPROPERTY('ProductMajorVersion')), 0) <> 16
   OR ISNULL(CONVERT(nvarchar(128), SERVERPROPERTY('Edition')), '') NOT LIKE N'Developer%'
   OR NOT EXISTS (SELECT 1 FROM sys.dm_os_host_info WHERE host_platform = N'Linux')
    THROW 52025, 'Expected the D2 Linux SQL Server 2022 Developer demo target.', 1;

DECLARE @sis bit = IIF(DB_NAME() = N'sis_demo', 1, 0);
DECLARE @expected int = IIF(@sis = 1, 10, 145);
IF NOT EXISTS (
    SELECT 1 FROM sys.databases
    WHERE database_id = DB_ID() AND compatibility_level = 160
      AND collation_name = N'Vietnamese_100_CI_AS_SC'
      AND snapshot_isolation_state = @sis AND is_read_committed_snapshot_on = 0
)
    THROW 52026, 'Unexpected compatibility, collation, snapshot isolation or RCSI.', 1;

-- Also exercise a tempdb join even when the instance collation differs.
CREATE TABLE #versions (v nvarchar(50) COLLATE DATABASE_DEFAULT PRIMARY KEY);
INSERT #versions (v) SELECT CONVERT(nvarchar(50), value) FROM GENERATE_SERIES(1, @expected);
IF (SELECT COUNT(*) FROM dbo.flyway_schema_history) <> @expected
   OR EXISTS (
       SELECT 1 FROM #versions v
       WHERE NOT EXISTS (
           SELECT 1 FROM dbo.flyway_schema_history h
           WHERE h.[version] = v.v AND h.success = 1 AND h.[checksum] IS NOT NULL
       )
   )
    THROW 52027, 'Flyway version sequence, checksum presence or success flag mismatch.', 1;
DROP TABLE #versions;

IF EXISTS (SELECT 1 FROM sys.foreign_keys WHERE is_disabled = 1 OR is_not_trusted = 1)
   OR EXISTS (SELECT 1 FROM sys.check_constraints WHERE is_disabled = 1)
   OR EXISTS (SELECT 1 FROM sys.indexes WHERE is_disabled = 1)
   OR EXISTS (SELECT 1 FROM sys.triggers WHERE is_disabled = 1 AND is_ms_shipped = 0)
    THROW 52028, 'Found an untrusted FK or disabled schema object.', 1;

IF @sis = 1
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM sys.change_tracking_databases
        WHERE database_id = DB_ID() AND is_auto_cleanup_on = 1
          AND retention_period = 90 AND retention_period_units_desc = N'DAYS'
    ) OR CHANGE_TRACKING_CURRENT_VERSION() IS NULL
        THROW 52029, 'Expected SIS Change Tracking with automatic cleanup after 90 days.', 1;

    -- Active source set after V6/V8 retirements and the V7/V9/V10 additions.
    IF (SELECT COUNT(*) FROM sys.change_tracking_tables) <> 27
       OR EXISTS (
           SELECT 1 FROM (VALUES
               ('CVHT_GV'), ('DanToc'), ('DiaPhuong'), ('DiemKyHoc'), ('DonVi'),
               ('GhepLopSinhHoat'), ('HocPhan'), ('HocPhiCanNop'), ('HocPhiNop'),
               ('HocVu'), ('HoSoCanBo'), ('HoSoSV'), ('KeHoach'), ('KhoaHoc'),
               ('KhoaPhong'), ('KhoaPhongChiTiet'), ('KhungCT'), ('LichSuDungPhong'),
               ('Lop'), ('LopHocPhan'), ('Nganh'), ('NganhQG'), ('PhanCongLop'),
               ('PhanLopRenLuyen'), ('PhongHoc'), ('QuocTich'), ('TieuThuc')
           ) required(table_name)
           WHERE NOT EXISTS (
               SELECT 1 FROM sys.change_tracking_tables ct
               WHERE ct.object_id = OBJECT_ID(N'dbo.' + required.table_name, N'U')
                 AND ct.is_track_columns_updated_on = 0
                 AND CHANGE_TRACKING_MIN_VALID_VERSION(ct.object_id) <= CHANGE_TRACKING_CURRENT_VERSION()
           )
       )
        THROW 52030, 'Incorrect SIS tracked table set, column tracking or version range.', 1;

    IF OBJECT_ID(N'dbo.fk_Nganh_KhoaQLID', N'F') IS NULL
       OR NOT EXISTS (SELECT 1 FROM sys.indexes WHERE object_id = OBJECT_ID(N'dbo.LopHocPhan')
                      AND name = N'ix_LopHocPhan_KeHoach_CanBo')
        THROW 52031, 'Missing SIS faculty ownership FK or course section index.', 1;
END
ELSE
BEGIN
    IF EXISTS (SELECT 1 FROM sys.change_tracking_databases WHERE database_id = DB_ID())
        THROW 52032, 'CTSV must not act as a tracked SIS source.', 1;
    IF OBJECT_ID(N'dbo.quyen', N'U') IS NULL OR OBJECT_ID(N'dbo.dong_bo_goi', N'U') IS NULL
       OR OBJECT_ID(N'dbo.mghp_dot_xet', N'U') IS NULL OR OBJECT_ID(N'shcn.shcn_lich_hop_lop', N'U') IS NULL
       OR OBJECT_ID(N'dbo.RLPhieu', N'U') IS NULL OR OBJECT_ID(N'dbo.lop_hoc_phan', N'U') IS NULL
       OR OBJECT_ID(N'dbo.RL_TaoBieuMau', N'P') IS NULL OR OBJECT_ID(N'dbo.RL_TouchAggregateVersions', N'P') IS NOT NULL
        THROW 52033, 'Unexpected CTSV schema, module tables or procedure versions.', 1;
    IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE object_id = OBJECT_ID(N'dbo.kkht_ket_qua_xet')
                   AND name = N'ux_kkht_result_position' AND is_unique = 1 AND has_filter = 1)
       OR NOT EXISTS (SELECT 1 FROM sys.indexes WHERE object_id = OBJECT_ID(N'dbo.hbtt_hoc_bong_da_nhan')
                      AND name = N'ix_hbtt_ledger_confirmed_time' AND has_filter = 1)
       OR (SELECT COUNT(*) FROM sys.indexes WHERE object_id=OBJECT_ID(N'shcn.shcn_phan_cong_thu_ky_khoa')
           AND name IN ('ux_shcn_thu_ky_khoa','ux_shcn_thu_ky_cb','ux_shcn_thu_ky_user')
           AND is_unique=1 AND has_filter=1 AND is_disabled=0)<>3
        THROW 52034, 'Missing CTSV filtered indexes.', 1;
    IF (SELECT COUNT(*) FROM sys.triggers WHERE parent_id=OBJECT_ID(N'dbo.buoc_ky') AND is_disabled=0
           AND name IN ('tr_hb_shared_signing_step','tr_hb_awards_signing_step',
                        'tr_hbtt_minutes_signing_step','tr_hbtt_awards_signing_step'))<>4
        THROW 52035, 'Missing scholarship signing triggers.', 1;
END;

SELECT DB_NAME() AS db_name, @expected AS migrations, d.compatibility_level,
       d.collation_name, CONVERT(nvarchar(128), DATABASEPROPERTYEX('tempdb','Collation')) AS tempdb_collation,
       d.snapshot_isolation_state_desc AS snapshot_state, d.is_read_committed_snapshot_on AS rcsi,
       (SELECT COUNT(*) FROM sys.tables WHERE is_ms_shipped = 0) AS user_tables,
       (SELECT COUNT(*) FROM sys.foreign_keys) AS foreign_keys,
       (SELECT COUNT(*) FROM sys.procedures WHERE is_ms_shipped = 0) AS procedures,
       (SELECT COUNT(*) FROM sys.change_tracking_tables) AS tracked_tables,
       CHANGE_TRACKING_CURRENT_VERSION() AS ct_version, d.recovery_model_desc
FROM sys.databases d WHERE d.database_id = DB_ID();
