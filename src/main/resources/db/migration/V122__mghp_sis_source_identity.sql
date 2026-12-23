-- MGHP reads synchronized SIS facts; legacy process references remain historical.
-- No backfill from current SIS into historical application/evaluation/source data.
ALTER TABLE dbo.mghp_ho_so ADD chuong_trinh_dao_tao_id bigint NULL,
    che_do_nguon nvarchar(16) NULL,
    CONSTRAINT fk_mghp_sis_application_program FOREIGN KEY(chuong_trinh_dao_tao_id) REFERENCES dbo.chuong_trinh_dao_tao(id);
ALTER TABLE dbo.mghp_phien_ban_ho_so ADD du_lieu_dao_tao_nguon nvarchar(max) NULL;
ALTER TABLE dbo.mghp_danh_gia_dieu_kien ADD chuong_trinh_dao_tao_id bigint NULL,
    du_lieu_dao_tao_nguon nvarchar(max) NULL,xac_minh_du_lieu_dao_tao nvarchar(max) NULL,
    CONSTRAINT fk_mghp_sis_evaluation_program FOREIGN KEY(chuong_trinh_dao_tao_id) REFERENCES dbo.chuong_trinh_dao_tao(id);
ALTER TABLE dbo.mghp_quyen_huong ADD chuong_trinh_dao_tao_id bigint NULL,
    CONSTRAINT fk_mghp_sis_benefit_program FOREIGN KEY(chuong_trinh_dao_tao_id) REFERENCES dbo.chuong_trinh_dao_tao(id);
ALTER TABLE dbo.mghp_ung_vien_phien_ban_qd ADD sinh_vien_id bigint NULL,
    CONSTRAINT fk_mghp_sis_candidate_student FOREIGN KEY(sinh_vien_id) REFERENCES dbo.sinh_vien(id);
ALTER TABLE dbo.mghp_ket_qua_hoc_ky ADD chuong_trinh_dao_tao_id bigint NULL,
    CONSTRAINT fk_mghp_sis_result_program FOREIGN KEY(chuong_trinh_dao_tao_id) REFERENCES dbo.chuong_trinh_dao_tao(id);
ALTER TABLE dbo.mghp_nguon_chot_dot ADD sinh_vien_id bigint NULL,
    CONSTRAINT fk_mghp_sis_sealed_student FOREIGN KEY(sinh_vien_id) REFERENCES dbo.sinh_vien(id);
ALTER TABLE dbo.cong_sv_ket_qua_mghp ADD chuong_trinh_dao_tao_id bigint NULL,
    ten_chuong_trinh_luc_chot nvarchar(512) NULL,
    CONSTRAINT fk_mghp_sis_portal_program FOREIGN KEY(chuong_trinh_dao_tao_id) REFERENCES dbo.chuong_trinh_dao_tao(id);
GO

-- SQL Server unique NULL semantics require distinct legacy and SIS indexes.
DROP INDEX uq_mghp_ho_so_dot_xet_id_qua_trinh_hoc_id_chinh_sach_id ON dbo.mghp_ho_so;
DROP INDEX uq_mghp_dong_qd_phien_ban_qd_id_qua_trinh_hoc_id_hoc_ky_ap_dung_id_ma_pham_vi ON dbo.mghp_dong_qd;
DROP INDEX uq_mghp_quyen_huong_qua_trinh_hoc_id_chinh_sach_id_ma_pham_vi ON dbo.mghp_quyen_huong;
DROP INDEX uq_mghp_ket_qua_hoc_ky_qua_trinh_hoc_id_hoc_ky_id_ma_pham_vi_filtered ON dbo.mghp_ket_qua_hoc_ky;
DROP INDEX uq_cong_sv_ket_qua_mghp_sinh_vien_id_ma_qua_trinh_hoc_ma_hoc_ky_ma_pham_vi_filtered ON dbo.cong_sv_ket_qua_mghp;
ALTER TABLE dbo.mghp_nguon_chot_dot DROP CONSTRAINT uq_el_round_group;
ALTER TABLE dbo.mghp_ho_so ALTER COLUMN qua_trinh_hoc_id bigint NULL;
ALTER TABLE dbo.mghp_danh_gia_dieu_kien ALTER COLUMN qua_trinh_hoc_id bigint NULL;
ALTER TABLE dbo.mghp_quyen_huong ALTER COLUMN qua_trinh_hoc_id bigint NULL;
ALTER TABLE dbo.mghp_dong_qd ALTER COLUMN qua_trinh_hoc_id bigint NULL;
ALTER TABLE dbo.mghp_ung_vien_phien_ban_qd ALTER COLUMN qua_trinh_hoc_id bigint NULL;
ALTER TABLE dbo.mghp_ket_qua_hoc_ky ALTER COLUMN qua_trinh_hoc_id bigint NULL;
ALTER TABLE dbo.mghp_nguon_chot_dot ALTER COLUMN qua_trinh_hoc_id bigint NULL;
ALTER TABLE dbo.cong_sv_ket_qua_mghp ALTER COLUMN ma_qua_trinh_hoc nvarchar(128) NULL;
GO

CREATE UNIQUE INDEX uq_mghp_ho_so_dot_xet_id_qua_trinh_hoc_id_chinh_sach_id ON dbo.mghp_ho_so(dot_xet_id,qua_trinh_hoc_id,chinh_sach_id) WHERE qua_trinh_hoc_id IS NOT NULL;
CREATE UNIQUE INDEX uq_mghp_sis_application ON dbo.mghp_ho_so(dot_xet_id,sinh_vien_id,chinh_sach_id) WHERE qua_trinh_hoc_id IS NULL;
CREATE INDEX ix_mghp_sis_application_identity ON dbo.mghp_ho_so(sinh_vien_id,dot_xet_id,chinh_sach_id);
CREATE UNIQUE INDEX uq_mghp_dong_qd_phien_ban_qd_id_qua_trinh_hoc_id_hoc_ky_ap_dung_id_ma_pham_vi ON dbo.mghp_dong_qd(phien_ban_qd_id,qua_trinh_hoc_id,hoc_ky_ap_dung_id,ma_pham_vi) WHERE qua_trinh_hoc_id IS NOT NULL;
CREATE UNIQUE INDEX uq_mghp_sis_decision_line ON dbo.mghp_dong_qd(phien_ban_qd_id,sinh_vien_id,hoc_ky_ap_dung_id,ma_pham_vi) WHERE qua_trinh_hoc_id IS NULL;
CREATE UNIQUE INDEX uq_mghp_quyen_huong_qua_trinh_hoc_id_chinh_sach_id_ma_pham_vi ON dbo.mghp_quyen_huong(qua_trinh_hoc_id,chinh_sach_id,ma_pham_vi) WHERE qua_trinh_hoc_id IS NOT NULL;
CREATE UNIQUE INDEX uq_mghp_sis_benefit ON dbo.mghp_quyen_huong(sinh_vien_id,chinh_sach_id,ma_pham_vi) WHERE qua_trinh_hoc_id IS NULL;
CREATE INDEX ix_mghp_sis_benefit_student ON dbo.mghp_quyen_huong(sinh_vien_id) INCLUDE(chuong_trinh_dao_tao_id,qua_trinh_hoc_id,chinh_sach_id,ma_pham_vi);
CREATE UNIQUE INDEX uq_mghp_ket_qua_hoc_ky_qua_trinh_hoc_id_hoc_ky_id_ma_pham_vi_filtered ON dbo.mghp_ket_qua_hoc_ky(qua_trinh_hoc_id,hoc_ky_id,ma_pham_vi) WHERE la_ban_hien_hanh=1 AND qua_trinh_hoc_id IS NOT NULL;
CREATE UNIQUE INDEX uq_mghp_sis_current_result ON dbo.mghp_ket_qua_hoc_ky(sinh_vien_id,hoc_ky_id,ma_pham_vi) WHERE la_ban_hien_hanh=1 AND qua_trinh_hoc_id IS NULL;
CREATE INDEX ix_mghp_sis_result_student ON dbo.mghp_ket_qua_hoc_ky(sinh_vien_id,hoc_ky_id,ma_pham_vi) INCLUDE(la_ban_hien_hanh,chuong_trinh_dao_tao_id);
CREATE UNIQUE INDEX uq_cong_sv_ket_qua_mghp_sinh_vien_id_ma_qua_trinh_hoc_ma_hoc_ky_ma_pham_vi_filtered ON dbo.cong_sv_ket_qua_mghp(sinh_vien_id,ma_qua_trinh_hoc,ma_hoc_ky,ma_pham_vi) WHERE la_ban_hien_hanh=1 AND ma_qua_trinh_hoc IS NOT NULL;
CREATE UNIQUE INDEX uq_mghp_sis_portal_current ON dbo.cong_sv_ket_qua_mghp(sinh_vien_id,ma_hoc_ky,ma_pham_vi) WHERE la_ban_hien_hanh=1 AND ma_qua_trinh_hoc IS NULL;
CREATE UNIQUE INDEX uq_el_round_group ON dbo.mghp_nguon_chot_dot(dot_xet_id,qua_trinh_hoc_id,hoc_ky_id,ma_pham_vi) WHERE qua_trinh_hoc_id IS NOT NULL;
CREATE UNIQUE INDEX uq_mghp_sis_sealed_group ON dbo.mghp_nguon_chot_dot(dot_xet_id,sinh_vien_id,hoc_ky_id,ma_pham_vi) WHERE qua_trinh_hoc_id IS NULL;
GO

-- V47's anonymous protocol check must be replaced without changing any sealed row.
DECLARE @checks nvarchar(max)=N'';
SELECT @checks=@checks+N'ALTER TABLE dbo.mghp_nguon_chot_dot DROP CONSTRAINT '+QUOTENAME(name)+N';'
FROM sys.check_constraints WHERE parent_object_id=OBJECT_ID(N'dbo.mghp_nguon_chot_dot') AND definition LIKE N'%phien_ban_giao_thuc%';
IF @checks=N'' THROW 51160,N'Expected legacy sealed-source protocol constraint.',1;
EXEC sys.sp_executesql @checks;
ALTER TABLE dbo.mghp_nguon_chot_dot ADD CONSTRAINT ck_mghp_sis_source_protocol CHECK(
    (phien_ban_giao_thuc=2 AND qua_trinh_hoc_id IS NOT NULL)
    OR (phien_ban_giao_thuc=3 AND qua_trinh_hoc_id IS NULL AND sinh_vien_id IS NOT NULL));
ALTER TABLE dbo.mghp_dot_xet DROP CONSTRAINT ck_el_source_protocol;
ALTER TABLE dbo.mghp_dot_xet ADD CONSTRAINT ck_el_source_protocol CHECK(giao_thuc_nguon IS NULL OR giao_thuc_nguon IN(1,2,3));
ALTER TABLE dbo.mghp_ho_so ADD CONSTRAINT ck_mghp_sis_application_source CHECK(
    (qua_trinh_hoc_id IS NOT NULL AND che_do_nguon IS NULL)
    OR (qua_trinh_hoc_id IS NULL AND COALESCE(che_do_nguon,N'')=N'sis' AND chuong_trinh_dao_tao_id IS NOT NULL));
ALTER TABLE dbo.mghp_phien_ban_ho_so ADD CONSTRAINT ck_mghp_sis_submission_json CHECK(du_lieu_dao_tao_nguon IS NULL OR ISJSON(du_lieu_dao_tao_nguon)=1);
ALTER TABLE dbo.mghp_danh_gia_dieu_kien ADD CONSTRAINT ck_mghp_sis_evaluation_source CHECK(
    (qua_trinh_hoc_id IS NOT NULL OR (chuong_trinh_dao_tao_id IS NOT NULL AND du_lieu_dao_tao_nguon IS NOT NULL))
    AND (du_lieu_dao_tao_nguon IS NULL OR ISJSON(du_lieu_dao_tao_nguon)=1)
    AND (xac_minh_du_lieu_dao_tao IS NULL OR ISJSON(xac_minh_du_lieu_dao_tao)=1));
ALTER TABLE dbo.mghp_quyen_huong ADD CONSTRAINT ck_mghp_sis_benefit_program CHECK(qua_trinh_hoc_id IS NOT NULL OR chuong_trinh_dao_tao_id IS NOT NULL);
ALTER TABLE dbo.mghp_ung_vien_phien_ban_qd ADD CONSTRAINT ck_mghp_sis_candidate_student CHECK(qua_trinh_hoc_id IS NOT NULL OR sinh_vien_id IS NOT NULL);
GO

CREATE TRIGGER dbo.tr_mghp_sis_submission_snapshot ON dbo.mghp_phien_ban_ho_so AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE d.du_lieu_dao_tao_nguon IS NOT NULL
    AND (i.id IS NULL OR EXISTS(SELECT CONVERT(varbinary(max),i.du_lieu_dao_tao_nguon) EXCEPT SELECT CONVERT(varbinary(max),d.du_lieu_dao_tao_nguon))))
  THROW 51161,N'Immutable training source of a submission.',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.mghp_ho_so h ON h.id=i.ho_so_id WHERE h.che_do_nguon=N'sis' AND
    (i.du_lieu_dao_tao_nguon IS NULL OR COALESCE(JSON_VALUE(i.du_lieu_dao_tao_nguon,'$.version'),N'')<>N'1'
     OR COALESCE(TRY_CONVERT(bigint,JSON_VALUE(i.du_lieu_dao_tao_nguon,'$.studentId')),-1)<>h.sinh_vien_id
     OR COALESCE(TRY_CONVERT(bigint,JSON_VALUE(i.du_lieu_dao_tao_nguon,'$.program.id')),-1)<>h.chuong_trinh_dao_tao_id))
  THROW 51162,N'Training source does not belong to this student/program.',1;
END;
GO

CREATE TRIGGER dbo.tr_mghp_sis_application_identity ON dbo.mghp_ho_so AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id WHERE EXISTS(
    SELECT i.sinh_vien_id,i.dot_xet_id,i.chinh_sach_id,i.phien_ban_chinh_sach_id,i.qua_trinh_hoc_id,i.chuong_trinh_dao_tao_id,i.che_do_nguon
    EXCEPT SELECT d.sinh_vien_id,d.dot_xet_id,d.chinh_sach_id,d.phien_ban_chinh_sach_id,d.qua_trinh_hoc_id,d.chuong_trinh_dao_tao_id,d.che_do_nguon))
  THROW 51163,N'Application training identity is immutable.',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.mghp_ho_so h WITH(UPDLOCK,HOLDLOCK,INDEX(ix_mghp_sis_application_identity))
    ON h.sinh_vien_id=i.sinh_vien_id AND h.dot_xet_id=i.dot_xet_id AND h.chinh_sach_id=i.chinh_sach_id AND h.id<>i.id
    WHERE i.qua_trinh_hoc_id IS NULL OR h.qua_trinh_hoc_id IS NULL)
  THROW 51164,N'Application already exists for student/round/policy.',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.mghp_phien_ban_chinh_sach p ON p.id=i.phien_ban_chinh_sach_id
    WHERE p.chinh_sach_id<>i.chinh_sach_id)
  THROW 51030,N'Application policy identity mismatch.',1;
END;
GO

CREATE TRIGGER dbo.tr_mghp_sis_evaluation_source ON dbo.mghp_danh_gia_dieu_kien AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE d.trang_thai_xu_ly=N'confirmed' AND
    (i.id IS NULL OR EXISTS(SELECT i.chuong_trinh_dao_tao_id,CONVERT(varbinary(max),i.du_lieu_dao_tao_nguon),CONVERT(varbinary(max),i.xac_minh_du_lieu_dao_tao)
      EXCEPT SELECT d.chuong_trinh_dao_tao_id,CONVERT(varbinary(max),d.du_lieu_dao_tao_nguon),CONVERT(varbinary(max),d.xac_minh_du_lieu_dao_tao))))
  THROW 51165,N'Confirmed training findings cannot change.',1;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.du_lieu_dao_tao_nguon IS NOT NULL AND
    (i.chuong_trinh_dao_tao_id IS NULL OR COALESCE(JSON_VALUE(i.du_lieu_dao_tao_nguon,'$.version'),N'')<>N'1'
     OR COALESCE(TRY_CONVERT(bigint,JSON_VALUE(i.du_lieu_dao_tao_nguon,'$.studentId')),-1)<>i.sinh_vien_id
     OR COALESCE(TRY_CONVERT(bigint,JSON_VALUE(i.du_lieu_dao_tao_nguon,'$.program.id')),-1)<>i.chuong_trinh_dao_tao_id
     OR COALESCE(TRY_CONVERT(bigint,JSON_VALUE(i.du_lieu_dao_tao_nguon,'$.semesterId')),-1)<>i.hoc_ky_ap_dung_id))
  THROW 51162,N'Assessment source must match student/program/semester.',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.mghp_ho_so h ON h.id=i.ho_so_nguon_id
    LEFT JOIN dbo.qua_trinh_theo_hoc p ON p.id=h.qua_trinh_hoc_id
    WHERE i.du_lieu_dao_tao_nguon IS NOT NULL AND (i.sinh_vien_id<>h.sinh_vien_id
      OR i.chuong_trinh_dao_tao_id<>COALESCE(h.chuong_trinh_dao_tao_id,p.chuong_trinh_dao_tao_id)))
  THROW 51162,N'Assessment changed its original program.',1;
END;
GO

CREATE TRIGGER dbo.tr_mghp_sis_benefit_program ON dbo.mghp_quyen_huong AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id WHERE EXISTS(SELECT i.chuong_trinh_dao_tao_id EXCEPT SELECT d.chuong_trinh_dao_tao_id))
  THROW 51166,N'Recognized program cannot be replaced.',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.qua_trinh_theo_hoc ip ON ip.id=i.qua_trinh_hoc_id
    JOIN dbo.mghp_quyen_huong r WITH(UPDLOCK,HOLDLOCK,INDEX(ix_mghp_sis_benefit_student)) ON r.sinh_vien_id=i.sinh_vien_id AND r.id<>i.id
    LEFT JOIN dbo.qua_trinh_theo_hoc rp ON rp.id=r.qua_trinh_hoc_id
    WHERE (i.qua_trinh_hoc_id IS NULL OR r.qua_trinh_hoc_id IS NULL)
      AND (COALESCE(i.chuong_trinh_dao_tao_id,ip.chuong_trinh_dao_tao_id) IS NULL
        OR COALESCE(r.chuong_trinh_dao_tao_id,rp.chuong_trinh_dao_tao_id) IS NULL
        OR COALESCE(i.chuong_trinh_dao_tao_id,ip.chuong_trinh_dao_tao_id)<>COALESCE(r.chuong_trinh_dao_tao_id,rp.chuong_trinh_dao_tao_id)))
  THROW 51167,N'Only one recognized program is allowed per student.',1;
END;
GO

CREATE TRIGGER dbo.tr_mghp_sis_sealed_member ON dbo.mghp_thanh_phan_nguon_chot AFTER INSERT AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.mghp_nguon_chot_dot s ON s.id=i.nguon_chot_id
    LEFT JOIN dbo.mghp_danh_gia_dieu_kien e ON e.id=i.danh_gia_id WHERE s.phien_ban_giao_thuc=3 AND
    (e.id IS NULL OR e.sinh_vien_id<>s.sinh_vien_id OR e.hoc_ky_ap_dung_id<>s.hoc_ky_id OR e.ma_pham_vi<>s.ma_pham_vi OR e.dot_xet_id<>s.dot_xet_id))
  THROW 51152,N'Sealed member must match student and the exact source group.',1;
END;
GO
