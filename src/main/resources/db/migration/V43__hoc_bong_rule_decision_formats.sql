-- T03.3e. Preserve every legacy row and first-use metadata; no rule1-to-rule2 conversion.
ALTER TABLE dbo.kkht_phien_ban_quy_tac DROP CONSTRAINT ck_kkht_rule_conditions,ck_kkht_rule_tie,ck_kkht_rule_last_slot;
ALTER TABLE dbo.kkht_phien_ban_quy_tac ADD
    dinh_dang_quy_tac tinyint NOT NULL CONSTRAINT df_kkht_rule_format DEFAULT(1),
    so_quyet_dinh nvarchar(128) NULL,
    ke_thua_tu_id bigint NULL;
ALTER TABLE dbo.kkht_phien_ban_quy_tac ALTER COLUMN quy_tac_bang_diem_json nvarchar(max) NULL;
ALTER TABLE dbo.kkht_phien_ban_quy_tac ALTER COLUMN ty_le_suat_cuoi decimal(19,10) NULL;
ALTER TABLE dbo.kkht_phien_ban_quy_tac ALTER COLUMN cach_cap_suat_cuoi nvarchar(32) NULL;
GO
ALTER TABLE dbo.kkht_phien_ban_quy_tac WITH CHECK ADD
    CONSTRAINT ck_kkht_rule_format CHECK(dinh_dang_quy_tac IN(1,2)),
    CONSTRAINT ck_kkht_rule_decision CHECK(
      (dinh_dang_quy_tac=1 AND so_quyet_dinh IS NULL AND ke_thua_tu_id IS NULL) OR
      (dinh_dang_quy_tac=2 AND so_quyet_dinh IS NOT NULL AND LEN(LTRIM(RTRIM(so_quyet_dinh)))>0
       AND (ke_thua_tu_id IS NOT NULL OR so_quyet_dinh COLLATE Latin1_General_100_BIN2=N'1414/QĐ-ĐHBK'))),
    CONSTRAINT ck_kkht_rule_conditions CHECK(ISJSON(dieu_kien_json)=1 AND
      ((dinh_dang_quy_tac=1 AND LEFT(LTRIM(dieu_kien_json),1)=N'{') OR
       (dinh_dang_quy_tac=2 AND LEFT(LTRIM(dieu_kien_json),1)=N'['))),
    CONSTRAINT ck_kkht_rule_tie CHECK(
      (dinh_dang_quy_tac=1 AND quy_tac_bang_diem_json IS NOT NULL AND ISJSON(quy_tac_bang_diem_json)=1 AND LEFT(LTRIM(quy_tac_bang_diem_json),1)=N'{') OR
      (dinh_dang_quy_tac=2 AND quy_tac_bang_diem_json IS NULL)),
    CONSTRAINT ck_kkht_rule_last_slot CHECK(
      (dinh_dang_quy_tac=1 AND ty_le_suat_cuoi IS NOT NULL AND cach_cap_suat_cuoi IS NOT NULL
        AND ty_le_suat_cuoi=0.5000000000 AND cach_cap_suat_cuoi COLLATE Latin1_General_100_BIN2=N'REMAINING_FUND') OR
      (dinh_dang_quy_tac=2 AND ty_le_suat_cuoi IS NULL AND cach_cap_suat_cuoi IS NULL)),
    CONSTRAINT fk_kkht_rule_parent FOREIGN KEY(ke_thua_tu_id) REFERENCES dbo.kkht_phien_ban_quy_tac(id);
CREATE INDEX ix_kkht_rule_parent ON dbo.kkht_phien_ban_quy_tac(ke_thua_tu_id) WHERE ke_thua_tu_id IS NOT NULL;
CREATE UNIQUE INDEX uq_kkht_rule_bootstrap ON dbo.kkht_phien_ban_quy_tac(dinh_dang_quy_tac) INCLUDE(ke_thua_tu_id)
    WHERE dinh_dang_quy_tac=2 AND ke_thua_tu_id IS NULL;
GO
CREATE TRIGGER dbo.tr_kkht_rule_inheritance ON dbo.kkht_phien_ban_quy_tac
AFTER INSERT,UPDATE AS
BEGIN
    SET NOCOUNT ON;
    -- Lock parent before accepting a child; strict version order also rules out cycles.
    IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.kkht_phien_ban_quy_tac p WITH(UPDLOCK,HOLDLOCK) ON p.id=i.ke_thua_tu_id
       WHERE i.dinh_dang_quy_tac<>2 OR p.dinh_dang_quy_tac<>2 OR p.phien_ban>=i.phien_ban OR p.id=i.id)
       THROW 51951,N'Invalid rule inheritance.',1;
    IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id
       WHERE i.dinh_dang_quy_tac<>d.dinh_dang_quy_tac OR EXISTS(
         SELECT CONVERT(varbinary(max),i.so_quyet_dinh),i.ke_thua_tu_id
         EXCEPT SELECT CONVERT(varbinary(max),d.so_quyet_dinh),d.ke_thua_tu_id))
       THROW 51951,N'Rule format, decision and parent identity are immutable.',1;
    -- V34 continues to protect all old fields after first use. Include new identity fields,
    -- and freeze the parent's content once a child exists, even while unused.
    IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id
       WHERE (d.da_su_dung_luc IS NOT NULL OR EXISTS(
         SELECT 1 FROM dbo.kkht_phien_ban_quy_tac c WITH(UPDLOCK,HOLDLOCK) WHERE c.ke_thua_tu_id=d.id))
       AND EXISTS(
         SELECT CONVERT(varbinary(max),i.can_cu),i.hieu_luc_tu,i.hieu_luc_den,
           CONVERT(varbinary(max),i.dieu_kien_json),CONVERT(varbinary(max),i.muc_abc_json),
           CONVERT(varbinary(max),i.thu_tu_uu_tien_json),CONVERT(varbinary(max),i.can_cu_hoc_phi_json),
           CONVERT(varbinary(max),i.quy_tac_bang_diem_json),i.ty_le_suat_cuoi,CONVERT(varbinary(max),i.cach_cap_suat_cuoi)
         EXCEPT
         SELECT CONVERT(varbinary(max),d.can_cu),d.hieu_luc_tu,d.hieu_luc_den,
           CONVERT(varbinary(max),d.dieu_kien_json),CONVERT(varbinary(max),d.muc_abc_json),
           CONVERT(varbinary(max),d.thu_tu_uu_tien_json),CONVERT(varbinary(max),d.can_cu_hoc_phi_json),
           CONVERT(varbinary(max),d.quy_tac_bang_diem_json),d.ty_le_suat_cuoi,CONVERT(varbinary(max),d.cach_cap_suat_cuoi)))
       THROW 51952,N'Used rule or parent content is immutable.',1;
END;
GO
