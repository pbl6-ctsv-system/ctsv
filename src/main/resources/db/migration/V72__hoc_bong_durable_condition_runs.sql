-- T05.1: durable receipt/queue and attempt-scoped condition output. No source/input snapshot tables.
CREATE TABLE dbo.kkht_lan_xet (
 id bigint IDENTITY PRIMARY KEY,
 dot_xet_id bigint NOT NULL REFERENCES dbo.kkht_dot_xet(id),
 hoc_ky_id bigint NOT NULL REFERENCES dbo.hoc_ky(id),
 lan_chay int NOT NULL,
 request_id uniqueidentifier NOT NULL,
 request_hash varchar(43) NOT NULL,
 contract_version varchar(32) NOT NULL,
 nguoi_chay_id bigint NOT NULL REFERENCES dbo.nguoi_dung(id),
 vai_tro_chay_id bigint NOT NULL REFERENCES dbo.vai_tro(id),
 accepted_issuer nvarchar(512) NOT NULL,
 accepted_account_id uniqueidentifier NOT NULL,
 accepted_token_version bigint NOT NULL,
 pham_vi_id bigint NOT NULL REFERENCES dbo.kkht_pham_vi_dot(id),
 input_revision int NOT NULL,
 quy_tac_id bigint NOT NULL REFERENCES dbo.kkht_phien_ban_quy_tac(id),
 cau_hinh_ap_dung_json nvarchar(max) NOT NULL,
 context_revision varchar(43) NOT NULL,
 source_revision varchar(43) NOT NULL,
 fund_revision varchar(43) NOT NULL,
 can_cu_du_lieu nvarchar(max) NOT NULL,
 pipeline_version varchar(64) NOT NULL,
 manifest_version int NOT NULL,
 retry_policy_json nvarchar(512) NOT NULL,
 max_attempts int NOT NULL,
 trang_thai varchar(16) NOT NULL,
 phase varchar(32) NOT NULL,
 dang_hoat_dong bit NOT NULL,
 attempt int NOT NULL,
 generation bigint NOT NULL,
 worker_owner uniqueidentifier NULL,
 lease_until datetimeoffset(7) NULL,
 heartbeat_at datetimeoffset(7) NULL,
 next_retry_at datetimeoffset(7) NULL,
 attempt_deadline datetimeoffset(7) NULL,
 processed int NOT NULL,
 total int NOT NULL,
 published_generation bigint NULL,
 completed_at datetimeoffset(7) NULL,
 result_hash varchar(43) NULL,
 requested_at datetimeoffset(7) NOT NULL,
 started_at datetimeoffset(7) NULL,
 updated_at datetimeoffset(7) NOT NULL,
 terminal_at datetimeoffset(7) NULL,
 last_error_code varchar(64) NULL,
 last_error_message nvarchar(256) NULL,
 retryable bit NOT NULL,
 attempt_history_json nvarchar(max) NOT NULL,
 phien_ban_ky_thuat rowversion NOT NULL,
 CONSTRAINT uq_kkht_run_number UNIQUE(dot_xet_id,lan_chay),
 CONSTRAINT uq_kkht_run_receipt UNIQUE(nguoi_chay_id,request_id),
 CONSTRAINT ck_kkht_run_positive CHECK(lan_chay>0 AND input_revision>0 AND manifest_version=1 AND accepted_token_version>=0
  AND max_attempts BETWEEN 1 AND 10 AND attempt BETWEEN 0 AND max_attempts AND generation>=attempt AND processed>=0 AND total>=processed),
 CONSTRAINT ck_kkht_run_json CHECK(ISJSON(cau_hinh_ap_dung_json)=1 AND ISJSON(can_cu_du_lieu)=1 AND ISJSON(retry_policy_json)=1 AND ISJSON(attempt_history_json)=1),
 CONSTRAINT ck_kkht_run_state CHECK((trang_thai IN('queued','running','retry_wait') AND dang_hoat_dong=1)
  OR(trang_thai IN('succeeded','failed','stale') AND dang_hoat_dong=0)),
 CONSTRAINT ck_kkht_run_phase CHECK(phase IN('queued','validating','conditions','classification','amounts','ranking','publishing','finished')),
 CONSTRAINT ck_kkht_run_owner CHECK((trang_thai='running' AND worker_owner IS NOT NULL AND lease_until IS NOT NULL AND heartbeat_at IS NOT NULL
  AND attempt_deadline IS NOT NULL AND attempt>0 AND started_at IS NOT NULL AND next_retry_at IS NULL)
  OR(trang_thai<>'running' AND worker_owner IS NULL AND lease_until IS NULL AND heartbeat_at IS NULL AND attempt_deadline IS NULL)),
 CONSTRAINT ck_kkht_run_queued CHECK(trang_thai<>'queued' OR(attempt=0 AND generation=0 AND processed=0 AND started_at IS NULL AND next_retry_at IS NULL AND last_error_code IS NULL AND last_error_message IS NULL AND retryable=0)),
 CONSTRAINT ck_kkht_run_retry CHECK((trang_thai='retry_wait' AND next_retry_at IS NOT NULL AND attempt>0 AND started_at IS NOT NULL
  AND last_error_code IS NOT NULL AND last_error_message IS NOT NULL AND retryable=1)
  OR(trang_thai<>'retry_wait' AND next_retry_at IS NULL)),
 CONSTRAINT ck_kkht_run_publish CHECK((trang_thai='succeeded' AND published_generation IS NOT NULL AND published_generation=generation
  AND completed_at IS NOT NULL AND result_hash IS NOT NULL AND phase='finished' AND processed=total AND terminal_at IS NULL
  AND last_error_code IS NULL AND last_error_message IS NULL AND retryable=0)
  OR(trang_thai<>'succeeded' AND published_generation IS NULL AND completed_at IS NULL AND result_hash IS NULL)),
 CONSTRAINT ck_kkht_run_terminal CHECK((trang_thai IN('failed','stale') AND terminal_at IS NOT NULL AND last_error_code IS NOT NULL AND last_error_message IS NOT NULL AND retryable=0)
  OR(trang_thai NOT IN('failed','stale') AND terminal_at IS NULL)),
 CONSTRAINT ck_kkht_run_utc CHECK(DATEPART(TZOFFSET,requested_at)=0 AND DATEPART(TZOFFSET,updated_at)=0
  AND (started_at IS NULL OR DATEPART(TZOFFSET,started_at)=0) AND (lease_until IS NULL OR DATEPART(TZOFFSET,lease_until)=0)
  AND (heartbeat_at IS NULL OR DATEPART(TZOFFSET,heartbeat_at)=0) AND (attempt_deadline IS NULL OR DATEPART(TZOFFSET,attempt_deadline)=0)
  AND (next_retry_at IS NULL OR DATEPART(TZOFFSET,next_retry_at)=0) AND (completed_at IS NULL OR DATEPART(TZOFFSET,completed_at)=0)
  AND (terminal_at IS NULL OR DATEPART(TZOFFSET,terminal_at)=0))
);
CREATE UNIQUE INDEX uq_kkht_run_active ON dbo.kkht_lan_xet(dot_xet_id) WHERE dang_hoat_dong=1;
CREATE INDEX ix_kkht_run_queue ON dbo.kkht_lan_xet(trang_thai,next_retry_at,requested_at) INCLUDE(attempt,max_attempts);
CREATE INDEX ix_kkht_run_watchdog ON dbo.kkht_lan_xet(trang_thai,lease_until,attempt_deadline);
GO
CREATE TABLE dbo.kkht_ket_qua_xet (
 id bigint IDENTITY PRIMARY KEY,
 lan_xet_id bigint NOT NULL REFERENCES dbo.kkht_lan_xet(id),
 generation bigint NOT NULL,
 sinh_vien_id bigint NOT NULL REFERENCES dbo.sinh_vien(id),
 hoc_ky_id bigint NOT NULL REFERENCES dbo.hoc_ky(id),
 khoa_hoc_id bigint NOT NULL REFERENCES dbo.khoa_hoc(id),
 nganh_noi_bo_id bigint NOT NULL REFERENCES dbo.nganh_noi_bo(id),
 chuong_trinh_id bigint NOT NULL REFERENCES dbo.chuong_trinh_dao_tao(id),
 phien_quy_id bigint NOT NULL REFERENCES dbo.kkht_phien_quy(id),
 diem_tb_hoc_bong decimal(20,10) NULL,
 diem_ren_luyen decimal(20,10) NULL,
 hoc_phi_da_nop decimal(28,10) NOT NULL,
 trang_thai varchar(16) NOT NULL,
 ly_do nvarchar(256) NULL,
 can_cu_json nvarchar(max) NOT NULL,
 CONSTRAINT uq_kkht_result_student UNIQUE(lan_xet_id,generation,sinh_vien_id),
 CONSTRAINT ck_kkht_result CHECK(generation>0 AND hoc_phi_da_nop>=0 AND ISJSON(can_cu_json)=1
  AND((trang_thai='KHONG_XET' AND diem_tb_hoc_bong IS NULL AND ly_do IS NOT NULL)
   OR(trang_thai IN('DAT','KHONG_DAT') AND diem_tb_hoc_bong IS NOT NULL AND diem_tb_hoc_bong BETWEEN 0 AND 10
    AND diem_ren_luyen IS NOT NULL AND diem_ren_luyen BETWEEN 0 AND 100)))
);
CREATE TABLE dbo.kkht_kiem_tra_dieu_kien (
 id bigint IDENTITY PRIMARY KEY,
 ket_qua_id bigint NOT NULL REFERENCES dbo.kkht_ket_qua_xet(id),
 ma_dieu_kien varchar(40) NOT NULL,
 thuc_te nvarchar(128) NULL,
 nguong nvarchar(128) NULL,
 ket_qua varchar(20) NOT NULL,
 CONSTRAINT uq_kkht_result_condition UNIQUE(ket_qua_id,ma_dieu_kien),
 CONSTRAINT ck_kkht_condition_type CHECK(ma_dieu_kien IN('ACADEMIC_AVERAGE_MIN','CONDUCT_SCORE_MIN','COURSE_FINAL_GRADE_MIN','GRADUATION_ELIGIBLE','PROGRAM_TYPE')),
 CONSTRAINT ck_kkht_condition_value CHECK((ket_qua='KHONG_AP_DUNG' AND thuc_te IS NULL AND nguong IS NULL)
  OR(ket_qua IN('DAT','KHONG_DAT') AND thuc_te IS NOT NULL AND nguong IS NOT NULL))
);
GO
CREATE TRIGGER dbo.tr_kkht_run_history ON dbo.kkht_lan_xet AFTER UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL OR d.trang_thai IN('succeeded','failed','stale'))
  THROW 51972,'RUN_HISTORY_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id WHERE i.generation<d.generation OR i.attempt<d.attempt OR i.attempt>d.attempt+1
   OR EXISTS(SELECT i.dot_xet_id,i.hoc_ky_id,i.lan_chay,i.request_id,i.request_hash,i.contract_version,i.nguoi_chay_id,i.vai_tro_chay_id,
     i.accepted_issuer,i.accepted_account_id,i.accepted_token_version,i.pham_vi_id,i.input_revision,i.quy_tac_id,i.cau_hinh_ap_dung_json,
     i.context_revision,i.source_revision,i.fund_revision,i.can_cu_du_lieu,i.pipeline_version,i.manifest_version,i.retry_policy_json,i.max_attempts,i.total,i.requested_at
    EXCEPT SELECT d.dot_xet_id,d.hoc_ky_id,d.lan_chay,d.request_id,d.request_hash,d.contract_version,d.nguoi_chay_id,d.vai_tro_chay_id,
     d.accepted_issuer,d.accepted_account_id,d.accepted_token_version,d.pham_vi_id,d.input_revision,d.quy_tac_id,d.cau_hinh_ap_dung_json,
     d.context_revision,d.source_revision,d.fund_revision,d.can_cu_du_lieu,d.pipeline_version,d.manifest_version,d.retry_policy_json,d.max_attempts,d.total,d.requested_at))
  THROW 51972,'RUN_CONTEXT_IMMUTABLE',1;
END;
GO
CREATE TRIGGER dbo.tr_kkht_result_append ON dbo.kkht_ket_qua_xet AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted) THROW 51973,'RESULT_APPEND_ONLY',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.kkht_lan_xet r WITH(UPDLOCK,HOLDLOCK) ON r.id=i.lan_xet_id
   LEFT JOIN dbo.kkht_phien_quy p ON p.id=i.phien_quy_id LEFT JOIN dbo.kkht_nhom_quy q ON q.id=p.nhom_quy_id
   WHERE r.id IS NULL OR r.trang_thai<>'running' OR r.generation<>i.generation OR r.hoc_ky_id<>i.hoc_ky_id
    OR r.lease_until<=SYSUTCDATETIME() OR r.attempt_deadline<=SYSUTCDATETIME()
    OR q.hoc_ky_id<>i.hoc_ky_id OR q.khoa_hoc_id<>i.khoa_hoc_id OR q.nganh_noi_bo_id<>i.nganh_noi_bo_id)
  THROW 51973,'RUN_FENCE_LOST',1;
END;
GO
CREATE TRIGGER dbo.tr_kkht_condition_append ON dbo.kkht_kiem_tra_dieu_kien AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted) THROW 51974,'CONDITION_APPEND_ONLY',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.kkht_ket_qua_xet k ON k.id=i.ket_qua_id
  JOIN dbo.kkht_lan_xet r WITH(UPDLOCK,HOLDLOCK) ON r.id=k.lan_xet_id
  WHERE k.trang_thai='KHONG_XET' OR r.trang_thai<>'running' OR r.generation<>k.generation
    OR r.lease_until<=SYSUTCDATETIME() OR r.attempt_deadline<=SYSUTCDATETIME()) THROW 51974,'RUN_FENCE_LOST',1;
END;
