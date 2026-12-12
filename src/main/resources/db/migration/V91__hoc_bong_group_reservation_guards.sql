-- NCTDT hardening: preserve student/semester ownership across group reassignment and completed runs.
-- No schema resets, data copies, historical rewrites, or retirement of Foundation tables.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET XACT_ABORT ON;
CREATE INDEX ix_hb_result_student_period ON dbo.kkht_ket_qua_xet(hoc_ky_id,sinh_vien_id,lan_xet_id,generation);
GO
CREATE TRIGGER dbo.tr_hb_configured_student_publish ON dbo.kkht_lan_xet AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.trang_thai='succeeded' AND
  COALESCE(APPLOCK_MODE('public',N'ctsv.hocbong.kkht.rounds','Transaction'),'NoLock')<>'Exclusive') THROW 51988,'ROUND_FENCE_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.kkht_ket_qua_xet currentResult ON currentResult.lan_xet_id=i.id AND currentResult.generation=i.generation
  JOIN dbo.kkht_ket_qua_xet otherResult ON otherResult.hoc_ky_id=currentResult.hoc_ky_id AND otherResult.sinh_vien_id=currentResult.sinh_vien_id
  JOIN dbo.kkht_lan_xet otherRun ON otherRun.id=otherResult.lan_xet_id AND otherRun.dot_xet_id<>i.dot_xet_id
  WHERE i.trang_thai='succeeded' AND otherRun.trang_thai='succeeded' AND otherRun.published_generation=otherResult.generation)
  THROW 51988,'STUDENT_SEMESTER_ALREADY_COMPLETED',1;
END;
GO
CREATE TRIGGER dbo.tr_hb_configured_root_group ON dbo.kkht_nhom_quy AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted q JOIN dbo.hb_nhom_ctdt g ON g.id=q.nhom_ctdt_id WHERE q.khoa_hoc_id<>g.khoa_hoc_id)
  THROW 51988,'FUND_GROUP_COHORT_MISMATCH',1;
END;
GO
CREATE TRIGGER dbo.tr_hb_configured_selection_scope ON dbo.kkht_lua_chon_xuat AFTER INSERT AS
BEGIN
 SET NOCOUNT ON;
 IF COALESCE(APPLOCK_MODE('public',N'hocbong:configured-groups:1','Transaction'),'NoLock') NOT IN('Shared','Exclusive') THROW 51988,'GROUP_FENCE_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.kkht_lan_xet r ON r.id=i.lan_xet_id JOIN dbo.kkht_nhom_pham_vi s ON s.pham_vi_id=r.pham_vi_id
  JOIN dbo.hb_nhom_ctdt g WITH(HOLDLOCK) ON g.id=s.nhom_ctdt_id WHERE g.da_xoa=1 OR g.phien_thanh_vien<>s.phien_thanh_vien) THROW 51988,'GROUP_MEMBERSHIP_CHANGED',1;
END;
GO
CREATE TRIGGER dbo.tr_hb_configured_export_scope ON dbo.hb_ban_xuat AFTER INSERT AS
BEGIN
 SET NOCOUNT ON;
 IF COALESCE(APPLOCK_MODE('public',N'hocbong:configured-groups:1','Transaction'),'NoLock') NOT IN('Shared','Exclusive') THROW 51988,'GROUP_FENCE_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.kkht_lan_xet r ON r.id=i.lan_xet_id JOIN dbo.kkht_nhom_pham_vi s ON s.pham_vi_id=r.pham_vi_id
  JOIN dbo.hb_nhom_ctdt g WITH(HOLDLOCK) ON g.id=s.nhom_ctdt_id WHERE g.da_xoa=1 OR g.phien_thanh_vien<>s.phien_thanh_vien) THROW 51988,'GROUP_MEMBERSHIP_CHANGED',1;
END;
GO
CREATE TRIGGER dbo.tr_hb_configured_scope_programme_type ON dbo.kkht_nhom_pham_vi AFTER INSERT AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i CROSS APPLY OPENJSON(i.ctdt_json) WITH(id bigint,programType nvarchar(2)) p
  JOIN dbo.chuong_trinh_dao_tao c WITH(HOLDLOCK) ON c.id=p.id WHERE EXISTS(
   SELECT p.programType COLLATE Latin1_General_100_BIN2 EXCEPT SELECT CASE WHEN c.loai_ctdt_nguon COLLATE Latin1_General_100_BIN2 IN('CN','KS') THEN c.loai_ctdt_nguon ELSE NULL END COLLATE Latin1_General_100_BIN2)) THROW 51988,'GROUP_SOURCE_CHANGED',1;
END;
GO
