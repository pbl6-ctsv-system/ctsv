-- One fund per Foundation semester/cohort/internal major. Opening balances are owner-loaded data.
-- No default opening balance and no student/grade/tuition copy is introduced.
CREATE TABLE dbo.kkht_nhom_quy (
    id bigint IDENTITY(1,1) NOT NULL CONSTRAINT PK_kkht_nhom_quy PRIMARY KEY,
    hoc_ky_id bigint NOT NULL CONSTRAINT FK_hb_quy_ky REFERENCES dbo.hoc_ky(id),
    khoa_hoc_id bigint NOT NULL CONSTRAINT FK_hb_quy_khoa REFERENCES dbo.khoa_hoc(id),
    nganh_noi_bo_id bigint NOT NULL CONSTRAINT FK_hb_quy_nganh REFERENCES dbo.nganh_noi_bo(id),
    so_du_ky_truoc decimal(37,12) NULL,
    can_cu_so_du nvarchar(max) NULL,
    phien_quy_hien_tai_id bigint NULL,
    phien_ban_ky_thuat rowversion NOT NULL,
    CONSTRAINT UQ_hb_quy_nhom_ky UNIQUE(hoc_ky_id,khoa_hoc_id,nganh_noi_bo_id)
);
CREATE TABLE dbo.kkht_phien_quy (
    id bigint IDENTITY(1,1) NOT NULL CONSTRAINT PK_kkht_phien_quy PRIMARY KEY,
    nhom_quy_id bigint NOT NULL CONSTRAINT FK_hb_phien_quy_nhom REFERENCES dbo.kkht_nhom_quy(id),
    phien_ban int NOT NULL,
    phien_truoc_id bigint NULL,
    so_sinh_vien int NOT NULL,
    tong_hoc_phi decimal(35,10) NOT NULL,
    so_du_ky_truoc decimal(37,12) NOT NULL,
    quy_phat_sinh decimal(37,12) NOT NULL,
    quy_su_dung decimal(38,12) NOT NULL,
    phien_nguon varchar(43) NOT NULL,
    can_cu_json nvarchar(max) NOT NULL,
    nguoi_tao_id bigint NOT NULL CONSTRAINT FK_hb_phien_quy_actor REFERENCES dbo.nguoi_dung(id),
    tao_luc datetimeoffset(7) NOT NULL,
    correlation_id uniqueidentifier NOT NULL,
    phien_ban_goc binary(8) NOT NULL,
    CONSTRAINT UQ_hb_phien_quy_so UNIQUE(nhom_quy_id,phien_ban),
    CONSTRAINT UQ_hb_phien_quy_nhom UNIQUE(id,nhom_quy_id),
    CONSTRAINT FK_hb_phien_quy_truoc FOREIGN KEY(phien_truoc_id,nhom_quy_id) REFERENCES dbo.kkht_phien_quy(id,nhom_quy_id),
    CONSTRAINT CK_hb_phien_quy_version CHECK(phien_ban>=1 AND ((phien_ban=1 AND phien_truoc_id IS NULL) OR (phien_ban>1 AND phien_truoc_id IS NOT NULL))),
    CONSTRAINT CK_hb_phien_quy_money CHECK(so_sinh_vien>=0 AND tong_hoc_phi>=0
        AND quy_phat_sinh=tong_hoc_phi*CAST(0.08 AS decimal(2,2))
        AND quy_su_dung=so_du_ky_truoc+quy_phat_sinh),
    CONSTRAINT CK_hb_phien_quy_basis CHECK(ISJSON(can_cu_json)=1 AND LEN(phien_nguon)=43
        AND phien_nguon COLLATE Latin1_General_100_BIN2 NOT LIKE '%[^A-Za-z0-9_-]%')
);
ALTER TABLE dbo.kkht_nhom_quy ADD CONSTRAINT FK_hb_quy_current
    FOREIGN KEY(phien_quy_hien_tai_id,id) REFERENCES dbo.kkht_phien_quy(id,nhom_quy_id);
GO
CREATE TRIGGER dbo.tr_hb_phien_quy_immutable ON dbo.kkht_phien_quy AFTER UPDATE,DELETE AS
BEGIN
    SET NOCOUNT ON;
    THROW 51960,'FUND_VERSION_IMMUTABLE',1;
END;
GO
CREATE TRIGGER dbo.tr_hb_quy_identity_pointer ON dbo.kkht_nhom_quy AFTER UPDATE AS
BEGIN
    SET NOCOUNT ON;
    IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id
        WHERE i.hoc_ky_id<>d.hoc_ky_id OR i.khoa_hoc_id<>d.khoa_hoc_id OR i.nganh_noi_bo_id<>d.nganh_noi_bo_id)
        THROW 51961,'FUND_IDENTITY_IMMUTABLE',1;
    IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id
        LEFT JOIN dbo.kkht_phien_quy v ON v.id=i.phien_quy_hien_tai_id AND v.nhom_quy_id=i.id
        WHERE ISNULL(i.phien_quy_hien_tai_id,0)<>ISNULL(d.phien_quy_hien_tai_id,0)
        AND (v.id IS NULL OR ISNULL(v.phien_truoc_id,0)<>ISNULL(d.phien_quy_hien_tai_id,0)
             OR v.so_du_ky_truoc<>i.so_du_ky_truoc OR i.so_du_ky_truoc IS NULL))
        THROW 51961,'FUND_POINTER_INVALID',1;
END;
GO
CREATE TRIGGER dbo.tr_hb_phien_quy_publish ON dbo.kkht_phien_quy AFTER INSERT AS
BEGIN
    SET NOCOUNT ON;
    IF (SELECT COUNT_BIG(*) FROM inserted)<>1 THROW 51961,'FUND_SINGLE_APPEND_REQUIRED',1;
    DECLARE @id bigint,@root bigint,@previous bigint,@number int,@version binary(8),@opening decimal(37,12),@resource nvarchar(255);
    SELECT @id=i.id,@root=i.nhom_quy_id,@previous=i.phien_truoc_id,@number=i.phien_ban,@version=i.phien_ban_goc,@opening=i.so_du_ky_truoc,
        @resource=CONCAT(N'hocbong:fund:',r.hoc_ky_id,N':',r.khoa_hoc_id,N':',r.nganh_noi_bo_id)
        FROM inserted i JOIN dbo.kkht_nhom_quy r WITH(UPDLOCK,HOLDLOCK) ON r.id=i.nhom_quy_id;
    IF APPLOCK_MODE('public',@resource,'Transaction')<>'Exclusive' THROW 51961,'FUND_FENCE_REQUIRED',1;
    UPDATE r SET phien_quy_hien_tai_id=@id FROM dbo.kkht_nhom_quy r
        LEFT JOIN dbo.kkht_phien_quy p ON p.id=r.phien_quy_hien_tai_id
        WHERE r.id=@root AND r.phien_ban_ky_thuat=@version AND r.so_du_ky_truoc=@opening
          AND ISNULL(r.phien_quy_hien_tai_id,0)=ISNULL(@previous,0) AND @number=ISNULL(p.phien_ban,0)+1;
    IF @@ROWCOUNT<>1 THROW 51962,'FUND_VERSION_CONFLICT',1;
END;
GO
