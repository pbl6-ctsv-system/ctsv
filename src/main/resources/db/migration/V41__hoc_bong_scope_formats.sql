-- T03.3c / contract0.4: preserve V19 history as format1; format2 uses resolved national-major/program IDs.
-- Defaults keep existing V1 consumers working until the coordinated writer cutover (T03.3g/k).
ALTER TABLE dbo.kkht_pham_vi_dot ADD dinh_dang_pham_vi tinyint NOT NULL
    CONSTRAINT df_kkht_pham_vi_dot_format DEFAULT (1) WITH VALUES;
ALTER TABLE dbo.kkht_pham_vi_dot WITH CHECK ADD
    CONSTRAINT ck_kkht_pham_vi_dot_format CHECK (dinh_dang_pham_vi IN (1,2)),
    CONSTRAINT uq_kkht_pham_vi_dot_format UNIQUE (id,dinh_dang_pham_vi);

ALTER TABLE dbo.kkht_nhom_pham_vi ADD dinh_dang_pham_vi tinyint NOT NULL
    CONSTRAINT df_kkht_nhom_pham_vi_format DEFAULT (1) WITH VALUES,
    nganh_quoc_gia_id bigint NULL,
    chuong_trinh_dao_tao_id bigint NULL,
    ma_ctdt_snapshot nvarchar(128) NULL,
    ten_ctdt_snapshot nvarchar(512) NULL;

-- Remove the old all-row pair constraint before allowing format2's NULL legacy FK.
ALTER TABLE dbo.kkht_nhom_pham_vi DROP CONSTRAINT uq_kkht_nhom_pham_vi_pair;
DROP INDEX ix_kkht_nhom_pham_vi_group ON dbo.kkht_nhom_pham_vi;
ALTER TABLE dbo.kkht_nhom_pham_vi ALTER COLUMN nganh_noi_bo_id bigint NULL;
GO

ALTER TABLE dbo.kkht_nhom_pham_vi WITH CHECK ADD
    CONSTRAINT ck_kkht_nhom_pham_vi_format CHECK (dinh_dang_pham_vi IN (1,2)),
    CONSTRAINT ck_kkht_nhom_pham_vi_identity CHECK (
        (dinh_dang_pham_vi=1 AND nganh_noi_bo_id IS NOT NULL
            AND nganh_quoc_gia_id IS NULL AND chuong_trinh_dao_tao_id IS NULL) OR
        (dinh_dang_pham_vi=2 AND nganh_noi_bo_id IS NULL
            AND nganh_quoc_gia_id IS NOT NULL AND chuong_trinh_dao_tao_id IS NOT NULL)),
    CONSTRAINT fk_kkht_nhom_pham_vi_scope_format FOREIGN KEY (pham_vi_id,dinh_dang_pham_vi)
        REFERENCES dbo.kkht_pham_vi_dot(id,dinh_dang_pham_vi),
    CONSTRAINT fk_kkht_nhom_pham_vi_national_major FOREIGN KEY (nganh_quoc_gia_id)
        REFERENCES dbo.nganh_quoc_gia(id),
    CONSTRAINT fk_kkht_nhom_pham_vi_program FOREIGN KEY (chuong_trinh_dao_tao_id)
        REFERENCES dbo.chuong_trinh_dao_tao(id);

CREATE UNIQUE INDEX uq_kkht_nhom_pham_vi_v1
    ON dbo.kkht_nhom_pham_vi(pham_vi_id,khoa_hoc_id,nganh_noi_bo_id)
    WHERE dinh_dang_pham_vi=1;
CREATE UNIQUE INDEX uq_kkht_nhom_pham_vi_v2
    ON dbo.kkht_nhom_pham_vi(pham_vi_id,khoa_hoc_id,nganh_quoc_gia_id,chuong_trinh_dao_tao_id)
    WHERE dinh_dang_pham_vi=2;
CREATE INDEX ix_kkht_nhom_pham_vi_group
    ON dbo.kkht_nhom_pham_vi(khoa_hoc_id,nganh_quoc_gia_id,chuong_trinh_dao_tao_id,pham_vi_id);

-- V19 parent/actor/cohort/legacy-major FKs, root pointer, count/UTC checks and append-only triggers stay intact.
