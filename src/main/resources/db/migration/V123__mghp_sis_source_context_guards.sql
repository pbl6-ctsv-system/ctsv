-- Complement legacy process-specific guards with canonical student/source checks.
-- Existing snapshots are never updated or reconstructed here.
CREATE TRIGGER dbo.tr_mghp_sis_candidate_context ON dbo.mghp_ung_vien_phien_ban_qd AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.mghp_danh_gia_dieu_kien e ON e.id=i.danh_gia_dieu_kien_id
    WHERE i.qua_trinh_hoc_id IS NULL AND (e.id IS NULL OR COALESCE(i.sinh_vien_id,-1)<>e.sinh_vien_id
      OR i.hoc_ky_id<>e.hoc_ky_ap_dung_id OR i.ma_pham_vi<>e.ma_pham_vi))
  THROW 51169,N'Candidate must belong to the exact student/assessment.',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id WHERE EXISTS(SELECT i.sinh_vien_id EXCEPT SELECT d.sinh_vien_id))
  THROW 51169,N'Candidate student identity is immutable.',1;
END;
GO

CREATE TRIGGER dbo.tr_mghp_sis_line_context ON dbo.mghp_dong_qd AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.mghp_danh_gia_dieu_kien e ON e.id=i.danh_gia_dieu_kien_id
    LEFT JOIN dbo.mghp_ung_vien_phien_ban_qd c ON c.id=i.ung_vien_id
    WHERE i.qua_trinh_hoc_id IS NULL AND (e.id IS NULL OR c.id IS NULL OR i.sinh_vien_id<>e.sinh_vien_id
      OR COALESCE(c.sinh_vien_id,-1)<>i.sinh_vien_id OR c.danh_gia_dieu_kien_id<>e.id
      OR i.hoc_ky_ap_dung_id<>e.hoc_ky_ap_dung_id OR i.ma_pham_vi<>e.ma_pham_vi
      OR i.phien_ban_chinh_sach_id<>e.phien_ban_chinh_sach_id OR c.phien_ban_qd_id<>i.phien_ban_qd_id))
  THROW 51170,N'Decision line must use its exact student/candidate/source.',1;
END;
GO

CREATE TRIGGER dbo.tr_mghp_sis_granted_context ON dbo.mghp_khoang_huong AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.mghp_dong_qd l ON l.id=i.dong_qd_id
    LEFT JOIN dbo.mghp_ung_vien_phien_ban_qd c ON c.id=i.ung_vien_id
    WHERE l.qua_trinh_hoc_id IS NULL AND i.ung_vien_id IS NOT NULL
      AND (c.id IS NULL OR COALESCE(c.sinh_vien_id,-1)<>l.sinh_vien_id
        OR c.hoc_ky_id<>l.hoc_ky_ap_dung_id OR c.ma_pham_vi<>l.ma_pham_vi))
  THROW 51171,N'Granted interval belongs to another student/source.',1;
 IF EXISTS(SELECT 1 FROM dbo.mghp_khoang_huong a WITH(UPDLOCK,HOLDLOCK)
    JOIN dbo.mghp_dong_qd x ON x.id=a.dong_qd_id
    JOIN dbo.mghp_khoang_huong b WITH(UPDLOCK,HOLDLOCK) ON b.id>a.id AND a.ngay_bat_dau<=b.ngay_ket_thuc AND b.ngay_bat_dau<=a.ngay_ket_thuc
    JOIN dbo.mghp_dong_qd y ON y.id=b.dong_qd_id
    WHERE x.phien_ban_qd_id=y.phien_ban_qd_id AND x.sinh_vien_id=y.sinh_vien_id
      AND x.hoc_ky_ap_dung_id=y.hoc_ky_ap_dung_id AND x.ma_pham_vi=y.ma_pham_vi
      AND (x.qua_trinh_hoc_id IS NULL OR y.qua_trinh_hoc_id IS NULL))
  THROW 51037,N'Granted intervals overlap for the same student.',1;
END;
GO

CREATE TRIGGER dbo.tr_mghp_sis_result_context ON dbo.mghp_ket_qua_hoc_ky AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id WHERE EXISTS(
    SELECT i.chuong_trinh_dao_tao_id EXCEPT SELECT d.chuong_trinh_dao_tao_id))
  THROW 51172,N'Published program snapshot is immutable.',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.mghp_dong_qd l ON l.id=i.dong_qd_id
    LEFT JOIN dbo.mghp_quyen_huong b ON b.id=i.quyen_huong_id
    LEFT JOIN dbo.qua_trinh_theo_hoc p ON p.id=b.qua_trinh_hoc_id
    WHERE i.qua_trinh_hoc_id IS NULL AND (l.id IS NULL OR b.id IS NULL OR i.sinh_vien_id<>l.sinh_vien_id
      OR i.sinh_vien_id<>b.sinh_vien_id OR i.hoc_ky_id<>l.hoc_ky_ap_dung_id OR i.ma_pham_vi<>l.ma_pham_vi
      OR i.chuong_trinh_dao_tao_id IS NULL OR i.chuong_trinh_dao_tao_id<>COALESCE(b.chuong_trinh_dao_tao_id,p.chuong_trinh_dao_tao_id)))
  THROW 51172,N'Result must match its recognized program and decision line.',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.mghp_ket_qua_hoc_ky r WITH(UPDLOCK,HOLDLOCK,INDEX(ix_mghp_sis_result_student))
    ON r.sinh_vien_id=i.sinh_vien_id AND r.hoc_ky_id=i.hoc_ky_id AND r.ma_pham_vi=i.ma_pham_vi AND r.id<>i.id
    WHERE i.la_ban_hien_hanh=1 AND r.la_ban_hien_hanh=1 AND (i.qua_trinh_hoc_id IS NULL OR r.qua_trinh_hoc_id IS NULL))
  THROW 51173,N'Duplicate current student/semester/scope result.',1;
END;
GO

CREATE TRIGGER dbo.tr_mghp_sis_benefit_context ON dbo.mghp_quyen_huong AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.mghp_quyen_huong b WITH(UPDLOCK,HOLDLOCK,INDEX(ix_mghp_sis_benefit_student))
    ON b.sinh_vien_id=i.sinh_vien_id AND b.chinh_sach_id=i.chinh_sach_id AND b.ma_pham_vi=i.ma_pham_vi AND b.id<>i.id
    WHERE i.qua_trinh_hoc_id IS NULL OR b.qua_trinh_hoc_id IS NULL)
  THROW 51168,N'Duplicate student/policy/scope entitlement.',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.mghp_ho_so h ON h.id=(SELECT ho_so_id FROM dbo.mghp_phien_ban_ho_so WHERE id=i.phien_ban_ho_so_nguon_id)
    LEFT JOIN dbo.qua_trinh_theo_hoc p ON p.id=h.qua_trinh_hoc_id
    WHERE i.qua_trinh_hoc_id IS NULL AND (i.sinh_vien_id<>h.sinh_vien_id
      OR i.chuong_trinh_dao_tao_id<>COALESCE(h.chuong_trinh_dao_tao_id,p.chuong_trinh_dao_tao_id)))
  THROW 51167,N'Entitlement must use the source application program.',1;
END;
GO

CREATE TRIGGER dbo.tr_mghp_sis_sealed_group ON dbo.mghp_nguon_chot_dot AFTER INSERT AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.phien_ban_giao_thuc=3 AND
    (COALESCE(TRY_CONVERT(bigint,JSON_VALUE(i.du_lieu_nguon,'$.studentId')),-1)<>i.sinh_vien_id
      OR COALESCE(TRY_CONVERT(bigint,JSON_VALUE(i.du_lieu_nguon,'$.semesterId')),-1)<>i.hoc_ky_id
      OR COALESCE(JSON_VALUE(i.du_lieu_nguon,'$.scopeCode'),N'')<>i.ma_pham_vi))
  THROW 51174,N'Sealed SIS group identity does not match its payload.',1;
END;
GO

CREATE TRIGGER dbo.tr_mghp_sis_portal_identity ON dbo.cong_sv_ket_qua_mghp AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.cong_sv_thong_tin_sv p ON p.id=i.sinh_vien_id
    LEFT JOIN dbo.mghp_ket_qua_hoc_ky r ON r.id=i.ket_qua_hoc_ky_id
    WHERE i.ma_qua_trinh_hoc IS NULL AND (p.id IS NULL OR r.id IS NULL OR COALESCE(p.sinh_vien_nguon_id,-1)<>r.sinh_vien_id
      OR r.qua_trinh_hoc_id IS NOT NULL OR r.chuong_trinh_dao_tao_id IS NULL
      OR i.chuong_trinh_dao_tao_id IS NULL OR i.chuong_trinh_dao_tao_id<>r.chuong_trinh_dao_tao_id))
  THROW 51175,N'Portal profile must resolve the canonical result student/program.',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id WHERE d.ma_qua_trinh_hoc IS NULL AND EXISTS(
    SELECT i.chuong_trinh_dao_tao_id,CONVERT(varbinary(max),i.ten_chuong_trinh_luc_chot)
    EXCEPT SELECT d.chuong_trinh_dao_tao_id,CONVERT(varbinary(max),d.ten_chuong_trinh_luc_chot)))
  THROW 51175,N'Portal recognized program snapshot is immutable.',1;
END;
GO
