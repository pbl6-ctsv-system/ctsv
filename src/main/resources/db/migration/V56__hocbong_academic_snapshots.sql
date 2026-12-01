-- T04.3: new HB component storage only. Existing sources/history stay unchanged.
CREATE TABLE dbo.hb_lan_dong_bo(
 id bigint IDENTITY PRIMARY KEY,
 dot_xet_id bigint NOT NULL REFERENCES dbo.kkht_dot_xet(id),
 hoc_ky_id bigint NOT NULL REFERENCES dbo.hb_hoc_ky(id),
 hoc_ky_nguon_id bigint NOT NULL REFERENCES dbo.hoc_ky(id),
 pham_vi_id bigint NOT NULL REFERENCES dbo.kkht_pham_vi_dot(id),
 quy_tac_id bigint NOT NULL REFERENCES dbo.kkht_phien_ban_quy_tac(id),
 phien_ban_dau_vao int NOT NULL,
 loai nvarchar(32) NOT NULL,
 trang_thai nvarchar(32) NOT NULL,
 phien_thanh_vien nvarchar(43) NOT NULL,phien_nguon nvarchar(43) NOT NULL,
 phien_chuan_bi nvarchar(43) NULL,
 ngu_canh_json nvarchar(max) NOT NULL,quy_tac_json nvarchar(max) NOT NULL,
 etag_dot_xet nvarchar(128) NULL,
 nguoi_tao_id bigint NOT NULL REFERENCES dbo.nguoi_dung(id),
 ma_yeu_cau uniqueidentifier NOT NULL,bam_yeu_cau binary(32) NOT NULL,
 so_sinh_vien int NOT NULL,so_hoc_phan int NOT NULL,so_khong_xet int NOT NULL,
 tao_luc datetimeoffset(7) NOT NULL,
 CONSTRAINT uq_hb_batch_receipt UNIQUE(nguoi_tao_id,ma_yeu_cau),
 CONSTRAINT uq_hb_batch_semester UNIQUE(id,hoc_ky_id),
 CONSTRAINT ck_hb_batch_json CHECK(ISJSON(ngu_canh_json)=1 AND ISJSON(quy_tac_json)=1),
 CONSTRAINT ck_hb_batch_status CHECK(loai COLLATE Latin1_General_100_BIN2=N'HOC_VU' AND
   trang_thai COLLATE Latin1_General_100_BIN2 IN(N'PREPARING',N'READY') AND phien_ban_dau_vao>0 AND
   so_sinh_vien>=0 AND so_hoc_phan>=0 AND so_khong_xet>=0 AND so_khong_xet<=so_sinh_vien AND
   LEN(phien_thanh_vien)=43 AND LEN(phien_nguon)=43 AND
   (trang_thai=N'PREPARING' OR (phien_chuan_bi IS NOT NULL AND LEN(phien_chuan_bi)=43 AND etag_dot_xet IS NOT NULL)))
);
CREATE INDEX ix_hb_batch_round ON dbo.hb_lan_dong_bo(dot_xet_id,id);
CREATE TABLE dbo.kkht_ho_so_ky(
 id bigint IDENTITY PRIMARY KEY,
 sinh_vien_id bigint NOT NULL REFERENCES dbo.sinh_vien(id),
 hoc_ky_id bigint NOT NULL REFERENCES dbo.hb_hoc_ky(id),
 du_dieu_kien_tot_nghiep bit NULL,nguon_tot_nghiep nvarchar(512) NULL,moc_tot_nghiep datetimeoffset(7) NULL,
 CONSTRAINT uq_kkht_ho_so_sv_ky UNIQUE(sinh_vien_id,hoc_ky_id),
 CONSTRAINT uq_kkht_ho_so_identity UNIQUE(id,sinh_vien_id,hoc_ky_id)
);
CREATE TABLE dbo.kkht_snapshot_sinh_vien(
 id bigint IDENTITY PRIMARY KEY,lan_dong_bo_id bigint NOT NULL,ho_so_ky_id bigint NOT NULL,
 sinh_vien_id bigint NOT NULL,hoc_ky_id bigint NOT NULL,
 chuong_trinh_dao_tao_id bigint NOT NULL REFERENCES dbo.chuong_trinh_dao_tao(id),
 nganh_quoc_gia_id bigint NOT NULL REFERENCES dbo.nganh_quoc_gia(id),
 mssv nvarchar(128) NULL,ho_ten nvarchar(512) NULL,loai_ctdt nvarchar(128) NULL,
 diem_tb_hb decimal(20,10) NULL,drl decimal(20,10) NULL,du_dieu_kien_tot_nghiep bit NULL,
 ly_do_khong_xet nvarchar(128) NULL,nguon_json nvarchar(max) NOT NULL,
 CONSTRAINT fk_kkht_snapshot_batch FOREIGN KEY(lan_dong_bo_id,hoc_ky_id) REFERENCES dbo.hb_lan_dong_bo(id,hoc_ky_id),
 CONSTRAINT fk_kkht_snapshot_ho_so FOREIGN KEY(ho_so_ky_id,sinh_vien_id,hoc_ky_id) REFERENCES dbo.kkht_ho_so_ky(id,sinh_vien_id,hoc_ky_id),
 CONSTRAINT uq_kkht_snapshot_batch_sv UNIQUE(lan_dong_bo_id,sinh_vien_id),
 CONSTRAINT ck_kkht_snapshot_json CHECK(ISJSON(nguon_json)=1),
 CONSTRAINT ck_kkht_snapshot_no_average CHECK(
   (diem_tb_hb IS NULL AND ly_do_khong_xet IS NOT NULL AND ly_do_khong_xet COLLATE Latin1_General_100_BIN2=N'Không xét: chưa có điểm trung bình học bổng') OR
   (diem_tb_hb IS NOT NULL AND diem_tb_hb BETWEEN 0 AND 10 AND drl IS NOT NULL AND drl BETWEEN 0 AND 100 AND ly_do_khong_xet IS NULL))
);
CREATE TABLE dbo.kkht_snapshot_hoc_phan(
 id bigint IDENTITY PRIMARY KEY,snapshot_id bigint NOT NULL REFERENCES dbo.kkht_snapshot_sinh_vien(id),
 diem_ky_hoc_nguon_id bigint NOT NULL REFERENCES dbo.diem_ky_hoc(id),
 hoc_phan_id bigint NOT NULL REFERENCES dbo.hoc_phan(id),hoc_phan_tuong_duong_id bigint NULL REFERENCES dbo.hoc_phan(id),
 ma_hp nvarchar(128) NULL,ten_hp nvarchar(512) NULL,diem decimal(20,10) NULL,hoc_lai_nguon nvarchar(128) NULL,
 nguon_json nvarchar(max) NOT NULL,
 CONSTRAINT uq_kkht_snapshot_grade UNIQUE(snapshot_id,diem_ky_hoc_nguon_id),
 CONSTRAINT ck_kkht_snapshot_grade_json CHECK(ISJSON(nguon_json)=1)
);
GO
CREATE TRIGGER dbo.tr_hb_batch_immutable ON dbo.hb_lan_dong_bo AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted WHERE trang_thai=N'READY')
  THROW 51960,N'Ready academic components are immutable.',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.kkht_pham_vi_dot s ON s.id=i.pham_vi_id
   WHERE s.dot_xet_id<>i.dot_xet_id)
  THROW 51960,N'Academic scope must belong to its round.',1;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.trang_thai=N'READY' AND
  (i.so_sinh_vien<>(SELECT COUNT_BIG(*) FROM dbo.kkht_snapshot_sinh_vien s WHERE s.lan_dong_bo_id=i.id) OR
   i.so_khong_xet<>(SELECT COUNT_BIG(*) FROM dbo.kkht_snapshot_sinh_vien s WHERE s.lan_dong_bo_id=i.id AND s.diem_tb_hb IS NULL) OR
   i.so_hoc_phan<>(SELECT COUNT_BIG(*) FROM dbo.kkht_snapshot_hoc_phan h JOIN dbo.kkht_snapshot_sinh_vien s ON s.id=h.snapshot_id WHERE s.lan_dong_bo_id=i.id)))
  THROW 51960,N'Academic component counts must be complete before publication.',1;
END;
GO
CREATE TRIGGER dbo.tr_kkht_snapshot_sv_immutable ON dbo.kkht_snapshot_sinh_vien AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted) OR EXISTS(SELECT 1 FROM inserted i JOIN dbo.hb_lan_dong_bo b WITH(UPDLOCK,HOLDLOCK) ON b.id=i.lan_dong_bo_id WHERE b.trang_thai<>N'PREPARING')
  THROW 51960,N'Academic student snapshots are append-only and sealed with their batch.',1;
END;
GO
CREATE TRIGGER dbo.tr_kkht_snapshot_hp_immutable ON dbo.kkht_snapshot_hoc_phan AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted) OR EXISTS(SELECT 1 FROM inserted i JOIN dbo.kkht_snapshot_sinh_vien s ON s.id=i.snapshot_id
   JOIN dbo.hb_lan_dong_bo b WITH(UPDLOCK,HOLDLOCK) ON b.id=s.lan_dong_bo_id WHERE b.trang_thai<>N'PREPARING')
  THROW 51960,N'Academic course snapshots are append-only and sealed with their batch.',1;
END;
GO
