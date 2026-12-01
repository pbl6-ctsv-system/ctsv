-- T04.4: additive HB storage. V56/V57 and existing source data remain unchanged.
ALTER TABLE dbo.hb_lan_dong_bo ADD snapshot_hoc_vu_id bigint NULL,
 so_hoc_phi int NOT NULL CONSTRAINT df_hb_batch_tuition_count DEFAULT(0),
 nhap_hoc_phi_json nvarchar(max) NULL,phien_ban_ky_thuat rowversion NOT NULL;
GO
ALTER TABLE dbo.hb_lan_dong_bo ADD CONSTRAINT uq_hb_batch_round UNIQUE(id,dot_xet_id),
 CONSTRAINT fk_hb_batch_academic FOREIGN KEY(snapshot_hoc_vu_id) REFERENCES dbo.hb_lan_dong_bo(id);
ALTER TABLE dbo.hb_lan_dong_bo DROP CONSTRAINT ck_hb_batch_status;
ALTER TABLE dbo.hb_lan_dong_bo WITH CHECK ADD CONSTRAINT ck_hb_batch_status CHECK(
 loai COLLATE Latin1_General_100_BIN2 IN(N'HOC_VU',N'DAU_VAO_DOT',N'HOC_PHI_HE_THONG',N'HOC_PHI_EXCEL') AND
 trang_thai COLLATE Latin1_General_100_BIN2 IN(N'PREPARING',N'READY') AND phien_ban_dau_vao>0 AND
 so_sinh_vien>=0 AND so_hoc_phan>=0 AND so_khong_xet>=0 AND so_khong_xet<=so_sinh_vien AND so_hoc_phi>=0 AND
 LEN(phien_thanh_vien)=43 AND LEN(phien_nguon)=43 AND (nhap_hoc_phi_json IS NULL OR ISJSON(nhap_hoc_phi_json)=1) AND
 (loai<>N'DAU_VAO_DOT' OR snapshot_hoc_vu_id IS NOT NULL) AND
 (trang_thai=N'PREPARING' OR (phien_chuan_bi IS NOT NULL AND LEN(phien_chuan_bi)=43 AND etag_dot_xet IS NOT NULL)));
CREATE TABLE dbo.kkht_hoc_phi_sinh_vien_ky(
 id bigint IDENTITY PRIMARY KEY,sinh_vien_id bigint NOT NULL REFERENCES dbo.sinh_vien(id),
 hoc_ky_id bigint NOT NULL REFERENCES dbo.hb_hoc_ky(id),phien int NOT NULL,
 hoc_phi_da_nop decimal(28,10) NOT NULL,ma_nguon nvarchar(128) NOT NULL,ma_profile nvarchar(128) NOT NULL,
 bam_can_cu nvarchar(43) COLLATE Latin1_General_100_BIN2 NOT NULL,nguon_json nvarchar(max) NOT NULL,
 lan_dong_bo_id bigint NOT NULL REFERENCES dbo.hb_lan_dong_bo(id),
 xac_nhan_boi bigint NOT NULL REFERENCES dbo.nguoi_dung(id),xac_nhan_luc datetimeoffset(7) NOT NULL,
 CONSTRAINT uq_kkht_tuition_version UNIQUE(sinh_vien_id,hoc_ky_id,phien),
 CONSTRAINT uq_kkht_tuition_basis UNIQUE(sinh_vien_id,hoc_ky_id,bam_can_cu),
 CONSTRAINT uq_kkht_tuition_identity UNIQUE(id,sinh_vien_id,hoc_ky_id),
 CONSTRAINT ck_kkht_tuition_data CHECK(phien>0 AND hoc_phi_da_nop>=0 AND LEN(ma_nguon)>0 AND LEN(ma_profile)>0 AND LEN(bam_can_cu)=43 AND ISJSON(nguon_json)=1)
);
ALTER TABLE dbo.kkht_snapshot_sinh_vien ADD snapshot_hoc_vu_sv_id bigint NULL,hoc_phi_phien_id bigint NULL,
 hoc_phi_da_nop decimal(28,10) NULL,nguon_hoc_phi nvarchar(128) NULL;
GO
ALTER TABLE dbo.kkht_snapshot_sinh_vien ADD CONSTRAINT uq_kkht_snapshot_identity UNIQUE(id,sinh_vien_id,hoc_ky_id),
 CONSTRAINT fk_kkht_snapshot_academic_identity FOREIGN KEY(snapshot_hoc_vu_sv_id,sinh_vien_id,hoc_ky_id) REFERENCES dbo.kkht_snapshot_sinh_vien(id,sinh_vien_id,hoc_ky_id),
 CONSTRAINT fk_kkht_snapshot_tuition_identity FOREIGN KEY(hoc_phi_phien_id,sinh_vien_id,hoc_ky_id) REFERENCES dbo.kkht_hoc_phi_sinh_vien_ky(id,sinh_vien_id,hoc_ky_id);
ALTER TABLE dbo.kkht_snapshot_sinh_vien WITH CHECK ADD CONSTRAINT ck_kkht_snapshot_tuition_fields CHECK(
 (snapshot_hoc_vu_sv_id IS NULL AND hoc_phi_phien_id IS NULL AND hoc_phi_da_nop IS NULL AND nguon_hoc_phi IS NULL) OR
 (snapshot_hoc_vu_sv_id IS NOT NULL AND hoc_phi_phien_id IS NOT NULL AND hoc_phi_da_nop IS NOT NULL AND hoc_phi_da_nop>=0 AND nguon_hoc_phi IS NOT NULL));
ALTER TABLE dbo.kkht_dot_xet ADD bo_du_lieu_hien_tai_id bigint NULL;
GO
ALTER TABLE dbo.kkht_dot_xet WITH CHECK ADD CONSTRAINT fk_kkht_round_prepared_input FOREIGN KEY(bo_du_lieu_hien_tai_id,id) REFERENCES dbo.hb_lan_dong_bo(id,dot_xet_id);
GO
CREATE OR ALTER TRIGGER dbo.tr_hb_batch_immutable ON dbo.hb_lan_dong_bo AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted WHERE trang_thai=N'READY')
  THROW 51960,N'Ready input content and receipts are immutable.',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.kkht_pham_vi_dot s ON s.id=i.pham_vi_id WHERE s.dot_xet_id<>i.dot_xet_id)
  THROW 51960,N'Input scope must belong to its round.',1;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.trang_thai=N'READY' AND
   (i.so_sinh_vien<>(SELECT COUNT_BIG(*) FROM dbo.kkht_snapshot_sinh_vien s WHERE s.lan_dong_bo_id=i.id) OR
    i.so_khong_xet<>(SELECT COUNT_BIG(*) FROM dbo.kkht_snapshot_sinh_vien s WHERE s.lan_dong_bo_id=i.id AND s.diem_tb_hb IS NULL)))
  THROW 51960,N'Complete student counts are required before publication.',1;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.trang_thai=N'READY' AND i.loai=N'HOC_VU' AND
   (i.snapshot_hoc_vu_id IS NOT NULL OR i.so_hoc_phi<>0 OR EXISTS(SELECT 1 FROM dbo.kkht_hoc_phi_sinh_vien_ky f WHERE f.lan_dong_bo_id=i.id) OR
    i.so_hoc_phan<>(SELECT COUNT_BIG(*) FROM dbo.kkht_snapshot_hoc_phan h JOIN dbo.kkht_snapshot_sinh_vien s ON s.id=h.snapshot_id WHERE s.lan_dong_bo_id=i.id)))
  THROW 51960,N'Academic component structure is invalid.',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.hb_lan_dong_bo a ON a.id=i.snapshot_hoc_vu_id
  WHERE i.trang_thai=N'READY' AND i.loai=N'DAU_VAO_DOT' AND
  (a.id IS NULL OR a.loai<>N'HOC_VU' OR a.trang_thai<>N'READY' OR a.dot_xet_id<>i.dot_xet_id OR a.hoc_ky_id<>i.hoc_ky_id OR
   a.hoc_ky_nguon_id<>i.hoc_ky_nguon_id OR a.pham_vi_id<>i.pham_vi_id OR a.quy_tac_id<>i.quy_tac_id OR a.phien_ban_dau_vao<>i.phien_ban_dau_vao OR
   CONVERT(varbinary(max),a.quy_tac_json)<>CONVERT(varbinary(max),i.quy_tac_json) OR a.phien_thanh_vien COLLATE Latin1_General_100_BIN2<>i.phien_thanh_vien OR a.phien_nguon COLLATE Latin1_General_100_BIN2<>i.phien_nguon OR
   a.so_sinh_vien<>i.so_sinh_vien OR a.so_hoc_phan<>i.so_hoc_phan OR a.so_khong_xet<>i.so_khong_xet OR i.so_hoc_phi<>i.so_sinh_vien OR
   i.so_hoc_phi<>(SELECT COUNT_BIG(*) FROM dbo.kkht_snapshot_sinh_vien s WHERE s.lan_dong_bo_id=i.id AND s.hoc_phi_phien_id IS NOT NULL)))
  THROW 51960,N'Prepared input requires exact academic and tuition components.',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.kkht_snapshot_sinh_vien s ON s.lan_dong_bo_id=i.id
  LEFT JOIN dbo.kkht_snapshot_sinh_vien a ON a.id=s.snapshot_hoc_vu_sv_id
  LEFT JOIN dbo.kkht_hoc_phi_sinh_vien_ky f ON f.id=s.hoc_phi_phien_id
  LEFT JOIN dbo.hb_lan_dong_bo fb ON fb.id=f.lan_dong_bo_id
  WHERE i.trang_thai=N'READY' AND i.loai=N'DAU_VAO_DOT' AND
  (a.id IS NULL OR a.lan_dong_bo_id<>i.snapshot_hoc_vu_id OR f.id IS NULL OR fb.id IS NULL OR
   (fb.id<>i.id AND fb.trang_thai<>N'READY') OR fb.loai NOT IN(N'DAU_VAO_DOT',N'HOC_PHI_HE_THONG',N'HOC_PHI_EXCEL') OR s.hoc_phi_da_nop<>f.hoc_phi_da_nop OR
   CONVERT(varbinary(max),s.nguon_hoc_phi)<>CONVERT(varbinary(max),f.ma_nguon) OR EXISTS(
    SELECT s.ho_so_ky_id,s.chuong_trinh_dao_tao_id,s.nganh_quoc_gia_id,s.diem_tb_hb,s.drl,s.du_dieu_kien_tot_nghiep,
      CONVERT(varbinary(max),s.mssv),CONVERT(varbinary(max),s.ho_ten),CONVERT(varbinary(max),s.loai_ctdt),CONVERT(varbinary(max),s.ly_do_khong_xet),CONVERT(varbinary(max),s.nguon_json)
    EXCEPT SELECT a.ho_so_ky_id,a.chuong_trinh_dao_tao_id,a.nganh_quoc_gia_id,a.diem_tb_hb,a.drl,a.du_dieu_kien_tot_nghiep,
      CONVERT(varbinary(max),a.mssv),CONVERT(varbinary(max),a.ho_ten),CONVERT(varbinary(max),a.loai_ctdt),CONVERT(varbinary(max),a.ly_do_khong_xet),CONVERT(varbinary(max),a.nguon_json))))
  THROW 51960,N'Prepared student content must copy its exact academic and tuition versions.',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.kkht_hoc_phi_sinh_vien_ky f ON f.lan_dong_bo_id=i.id
   WHERE i.trang_thai=N'READY' AND i.loai=N'DAU_VAO_DOT' AND NOT EXISTS(
    SELECT 1 FROM dbo.kkht_snapshot_sinh_vien s WHERE s.lan_dong_bo_id=i.id AND s.hoc_phi_phien_id=f.id))
  THROW 51960,N'New tuition versions must belong to the complete prepared student set.',1;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.trang_thai=N'READY' AND i.loai IN(N'HOC_PHI_HE_THONG',N'HOC_PHI_EXCEL') AND
  (i.so_sinh_vien<>0 OR i.so_hoc_phan<>0 OR i.so_khong_xet<>0 OR i.so_hoc_phi<>(SELECT COUNT_BIG(*) FROM dbo.kkht_hoc_phi_sinh_vien_ky f WHERE f.lan_dong_bo_id=i.id)))
  THROW 51960,N'Tuition component counts are invalid.',1;
END;
GO
CREATE OR ALTER TRIGGER dbo.tr_kkht_snapshot_sv_immutable ON dbo.kkht_snapshot_sinh_vien AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted) OR EXISTS(SELECT 1 FROM inserted i JOIN dbo.hb_lan_dong_bo b WITH(UPDLOCK,HOLDLOCK) ON b.id=i.lan_dong_bo_id
  WHERE b.trang_thai<>N'PREPARING' OR b.loai NOT IN(N'HOC_VU',N'DAU_VAO_DOT') OR
   (b.loai=N'HOC_VU' AND i.snapshot_hoc_vu_sv_id IS NOT NULL) OR (b.loai=N'DAU_VAO_DOT' AND i.snapshot_hoc_vu_sv_id IS NULL))
  THROW 51960,N'Student snapshots are append-only and sealed with their batch.',1;
END;
GO
CREATE OR ALTER TRIGGER dbo.tr_kkht_snapshot_hp_immutable ON dbo.kkht_snapshot_hoc_phan AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted) OR EXISTS(SELECT 1 FROM inserted i JOIN dbo.kkht_snapshot_sinh_vien s ON s.id=i.snapshot_id
  JOIN dbo.hb_lan_dong_bo b WITH(UPDLOCK,HOLDLOCK) ON b.id=s.lan_dong_bo_id WHERE b.trang_thai<>N'PREPARING' OR b.loai<>N'HOC_VU')
  THROW 51960,N'Course content belongs only to an unsealed academic component.',1;
END;
GO
CREATE TRIGGER dbo.tr_kkht_tuition_immutable ON dbo.kkht_hoc_phi_sinh_vien_ky AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted) OR EXISTS(SELECT 1 FROM inserted i JOIN dbo.hb_lan_dong_bo b WITH(UPDLOCK,HOLDLOCK) ON b.id=i.lan_dong_bo_id
  WHERE b.trang_thai<>N'PREPARING' OR b.loai NOT IN(N'DAU_VAO_DOT',N'HOC_PHI_HE_THONG',N'HOC_PHI_EXCEL') OR b.hoc_ky_id<>i.hoc_ky_id)
  THROW 51960,N'Confirmed tuition versions are append-only and require a matching unsealed batch.',1;
END;
GO
CREATE TRIGGER dbo.tr_kkht_round_prepared_input ON dbo.kkht_dot_xet AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hb_lan_dong_bo b ON b.id=i.bo_du_lieu_hien_tai_id
  WHERE b.loai<>N'DAU_VAO_DOT' OR b.trang_thai<>N'READY' OR b.dot_xet_id<>i.id OR b.hoc_ky_id<>i.hoc_ky_id OR
    b.pham_vi_id<>i.pham_vi_hien_tai_id OR b.quy_tac_id<>i.quy_tac_id OR b.phien_ban_dau_vao<>i.phien_ban_dau_vao OR
    i.ap_dung_dieu_kien_tot_nghiep IS NULL OR i.loc_loai_ctdt IS NULL OR
    JSON_VALUE(b.ngu_canh_json,'$.round.applyGraduationEligibility') IS NULL OR JSON_VALUE(b.ngu_canh_json,'$.round.programTypeFilter') IS NULL OR
    JSON_VALUE(b.ngu_canh_json,'$.round.applyGraduationEligibility') COLLATE Latin1_General_100_BIN2<>CASE WHEN i.ap_dung_dieu_kien_tot_nghiep=1 THEN N'true' ELSE N'false' END OR
    JSON_VALUE(b.ngu_canh_json,'$.round.programTypeFilter') COLLATE Latin1_General_100_BIN2<>i.loc_loai_ctdt)
  THROW 51960,N'Current input pointer requires a ready matching full manifest.',1;
END;
GO
