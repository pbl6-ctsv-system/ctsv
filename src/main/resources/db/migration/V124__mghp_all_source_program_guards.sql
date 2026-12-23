-- New commands must honor the one-program invariant even when their sealed source is v1/v2.
-- Historical rows, rowversions, source protocols and hashes are not rewritten.
CREATE OR ALTER TRIGGER dbo.tr_mghp_sis_benefit_program ON dbo.mghp_quyen_huong AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id WHERE EXISTS(
    SELECT i.chuong_trinh_dao_tao_id EXCEPT SELECT d.chuong_trinh_dao_tao_id))
  THROW 51166,N'Recognized program cannot be replaced.',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.qua_trinh_theo_hoc p ON p.id=i.qua_trinh_hoc_id
    WHERE COALESCE(i.chuong_trinh_dao_tao_id,p.chuong_trinh_dao_tao_id) IS NULL
      OR (i.qua_trinh_hoc_id IS NOT NULL AND (p.sinh_vien_id<>i.sinh_vien_id
        OR (i.chuong_trinh_dao_tao_id IS NOT NULL AND i.chuong_trinh_dao_tao_id<>p.chuong_trinh_dao_tao_id))))
  THROW 51167,N'Entitlement must identify its student and recognized program.',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.qua_trinh_theo_hoc ip ON ip.id=i.qua_trinh_hoc_id
    JOIN dbo.mghp_quyen_huong r WITH(UPDLOCK,HOLDLOCK,INDEX(ix_mghp_sis_benefit_student))
      ON r.sinh_vien_id=i.sinh_vien_id AND r.id<>i.id
    LEFT JOIN dbo.qua_trinh_theo_hoc rp ON rp.id=r.qua_trinh_hoc_id
    WHERE COALESCE(r.chuong_trinh_dao_tao_id,rp.chuong_trinh_dao_tao_id) IS NULL
      OR COALESCE(i.chuong_trinh_dao_tao_id,ip.chuong_trinh_dao_tao_id)<>COALESCE(r.chuong_trinh_dao_tao_id,rp.chuong_trinh_dao_tao_id))
  THROW 51167,N'Only one recognized program is allowed per student across every source protocol.',1;
END;
GO

CREATE TRIGGER dbo.tr_mghp_sis_evaluation_benefit ON dbo.mghp_danh_gia_dieu_kien AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i
    LEFT JOIN dbo.mghp_quyen_huong b ON b.id=i.quyen_huong_nguon_id
    LEFT JOIN dbo.qua_trinh_theo_hoc p ON p.id=b.qua_trinh_hoc_id
    LEFT JOIN dbo.mghp_phien_ban_chinh_sach v ON v.id=i.phien_ban_chinh_sach_id
    WHERE i.du_lieu_dao_tao_nguon IS NOT NULL AND i.quyen_huong_nguon_id IS NOT NULL
      AND (b.id IS NULL OR i.sinh_vien_id<>b.sinh_vien_id OR i.ma_pham_vi<>b.ma_pham_vi
        OR b.chinh_sach_id<>v.chinh_sach_id
        OR COALESCE(i.chuong_trinh_dao_tao_id,-1)<>COALESCE(b.chuong_trinh_dao_tao_id,p.chuong_trinh_dao_tao_id,-1)))
  THROW 51162,N'Assessment must keep its source entitlement student/program/policy/scope.',1;
END;
GO

CREATE TRIGGER dbo.tr_mghp_student_current_result ON dbo.mghp_ket_qua_hoc_ky AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.mghp_ket_qua_hoc_ky r WITH(UPDLOCK,HOLDLOCK,INDEX(ix_mghp_sis_result_student))
    ON r.sinh_vien_id=i.sinh_vien_id AND r.hoc_ky_id=i.hoc_ky_id AND r.ma_pham_vi=i.ma_pham_vi AND r.id<>i.id
    WHERE i.la_ban_hien_hanh=1 AND r.la_ban_hien_hanh=1)
  THROW 51173,N'Duplicate current student/semester/scope result across source protocols.',1;
END;
GO
