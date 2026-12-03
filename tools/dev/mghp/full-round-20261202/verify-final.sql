-- Read-only postflight for the UI-created journey; no result is seeded here.
SET NOCOUNT ON;
IF DB_NAME()<>N'ctsv_dev' OR CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))<>N'DEV2022'
 OR NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1') THROW 51990,N'Wrong DEV',1;
DECLARE @round bigint=(SELECT id FROM dbo.mghp_dot_xet WHERE ma_dot_xet=N'MGHP-HK1-2026-01');
IF @round<>50057 THROW 51990,N'Journey target differs',1;
SELECT(SELECT @round roundId,
 (SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1) flywayVersion,
 (SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE success=0) failedMigrations,
 (SELECT COUNT(*) FROM dbo.mghp_dot_xet) totalRounds,
 (SELECT trang_thai FROM dbo.mghp_dot_xet WHERE id=@round) roundStatus,
 (SELECT COUNT(*) FROM dbo.mghp_ho_so WHERE dot_xet_id=@round) applicationCount,
 (SELECT COUNT(DISTINCT sinh_vien_id) FROM dbo.mghp_ho_so WHERE dot_xet_id=@round) distinctStudents,
 (SELECT COUNT(DISTINCT chinh_sach_id) FROM dbo.mghp_ho_so WHERE dot_xet_id=@round) policyCount,
 (SELECT COUNT(*) FROM dbo.mghp_phien_ban_ho_so WHERE ho_so_id IN(SELECT id FROM dbo.mghp_ho_so WHERE dot_xet_id=@round)) submissionCount,
 (SELECT COUNT(*) FROM dbo.mghp_cong_bo p JOIN dbo.mghp_phien_ban_qd v ON v.id=p.phien_ban_qd_id JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id WHERE q.dot_xet_id=@round) publicationCount,
 (SELECT COUNT(*) FROM dbo.mghp_ket_qua_hoc_ky k JOIN dbo.mghp_dong_qd l ON l.id=k.dong_qd_id JOIN dbo.mghp_phien_ban_qd v ON v.id=l.phien_ban_qd_id JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id WHERE q.dot_xet_id=@round) resultCount,
 (SELECT COUNT(*) FROM dbo.van_ban WHERE ma_phan_he=N'MGHP') documentCount,
 (SELECT COUNT(*) FROM dbo.yeu_cau_ky q JOIN dbo.phien_ban_van_ban v ON v.id=q.phien_ban_van_ban_id JOIN dbo.van_ban b ON b.id=v.van_ban_id WHERE b.ma_phan_he=N'MGHP') signingRequests,
 (SELECT COUNT(*) FROM dbo.bien_nhan_ky r JOIN dbo.yeu_cau_ky q ON q.id=r.yeu_cau_ky_id JOIN dbo.phien_ban_van_ban v ON v.id=q.phien_ban_van_ban_id JOIN dbo.van_ban b ON b.id=v.van_ban_id WHERE b.ma_phan_he=N'MGHP') signingReceipts,
 (SELECT COUNT(*) FROM dbo.tep_ket_qua_ky o JOIN dbo.yeu_cau_ky q ON q.id=o.yeu_cau_ky_id JOIN dbo.phien_ban_van_ban v ON v.id=q.phien_ban_van_ban_id JOIN dbo.van_ban b ON b.id=v.van_ban_id WHERE b.ma_phan_he=N'MGHP') signedOutputs,
 (SELECT COUNT(*) FROM dbo.mghp_ho_so h WHERE h.dot_xet_id=@round AND EXISTS(SELECT 1 FROM dbo.mghp_ho_so b WHERE b.dot_xet_id=@round AND b.sinh_vien_id=h.sinh_vien_id AND b.id<>h.id)) duplicateStudents,
 (SELECT COUNT(*) FROM dbo.tep_dinh_kem) retainedAndNewCloudMetadata
 FOR JSON PATH,WITHOUT_ARRAY_WRAPPER);
