CREATE TABLE dbo.mghp_checklist_online (
 id bigint IDENTITY(1,1) NOT NULL CONSTRAINT PK_mghp_checklist_online PRIMARY KEY,
 ho_so_id bigint NOT NULL CONSTRAINT FK_mghp_checklist_online_ho_so REFERENCES dbo.mghp_ho_so(id),
 phien_ban_ho_so_id bigint NOT NULL CONSTRAINT FK_mghp_checklist_online_ban_nop REFERENCES dbo.mghp_phien_ban_ho_so(id),
 phien_ban_chinh_sach_id bigint NOT NULL CONSTRAINT FK_mghp_checklist_online_policy REFERENCES dbo.mghp_phien_ban_chinh_sach(id),
 ma_dien nvarchar(128) NOT NULL,
 phien_ban_dinh_nghia nvarchar(128) NOT NULL,
 noi_dung_snapshot nvarchar(max) NOT NULL CONSTRAINT CK_mghp_checklist_online_items CHECK(ISJSON(noi_dung_snapshot)=1),
 muc_da_xac_nhan nvarchar(max) NOT NULL CONSTRAINT CK_mghp_checklist_online_keys CHECK(ISJSON(muc_da_xac_nhan)=1),
 trang_thai nvarchar(128) NOT NULL CONSTRAINT CK_mghp_checklist_online_status CHECK(trang_thai IN(N'draft',N'approved')),
 nguoi_xac_nhan_id bigint NOT NULL CONSTRAINT FK_mghp_checklist_online_actor REFERENCES dbo.nguoi_dung(id),
 thoi_diem_xac_nhan datetimeoffset(7) NOT NULL
);
CREATE INDEX IX_mghp_checklist_online_source ON dbo.mghp_checklist_online(ho_so_id,phien_ban_ho_so_id,phien_ban_chinh_sach_id,id DESC);
CREATE UNIQUE INDEX UX_mghp_checklist_online_approved ON dbo.mghp_checklist_online(phien_ban_ho_so_id) WHERE trang_thai=N'approved';
ALTER TABLE dbo.mghp_danh_gia_dieu_kien ADD checklist_online_id bigint NULL;
ALTER TABLE dbo.mghp_danh_gia_dieu_kien ADD CONSTRAINT FK_mghp_evaluation_online_checklist FOREIGN KEY(checklist_online_id) REFERENCES dbo.mghp_checklist_online(id);
GO
CREATE TRIGGER dbo.tr_mghp_checklist_online_immutable ON dbo.mghp_checklist_online AFTER UPDATE,DELETE AS
BEGIN SET NOCOUNT ON; THROW 51135,N'Online checklist snapshots are append-only.',1; END;
GO
CREATE TRIGGER dbo.tr_mghp_checklist_online_source ON dbo.mghp_checklist_online AFTER INSERT AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.mghp_phien_ban_ho_so s ON s.id=i.phien_ban_ho_so_id
  JOIN dbo.mghp_phien_ban_chinh_sach v ON v.id=i.phien_ban_chinh_sach_id JOIN dbo.mghp_chinh_sach p ON p.id=v.chinh_sach_id
  WHERE s.ho_so_id<>i.ho_so_id OR s.phien_ban_chinh_sach_ke_khai_id<>i.phien_ban_chinh_sach_id OR p.ma<>i.ma_dien)
  THROW 51136,N'Online checklist source mismatch.',1;
END;
GO
CREATE TRIGGER dbo.tr_mghp_evaluation_online_checklist_source ON dbo.mghp_danh_gia_dieu_kien AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted e JOIN dbo.mghp_checklist_online c ON c.id=e.checklist_online_id
  WHERE e.ho_so_nguon_id IS NULL OR e.ho_so_nguon_id<>c.ho_so_id OR e.phien_ban_ho_so_nguon_id<>c.phien_ban_ho_so_id
  OR e.phien_ban_chinh_sach_id<>c.phien_ban_chinh_sach_id OR c.trang_thai<>N'approved')
  THROW 51137,N'Evaluation must reference its own approved V1 checklist.',1;
END;
