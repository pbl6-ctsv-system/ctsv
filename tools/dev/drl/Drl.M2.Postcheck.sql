-- Read-only DRL-111 evidence. Supply numeric RoundId, ClassA, ClassB, ManagerProfileId via sqlcmd -v.
SET NOCOUNT ON;
IF DB_NAME()<>N'ctsv_dev' OR CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))<>N'DEV2022'
 OR SUSER_SNAME((SELECT owner_sid FROM sys.databases WHERE database_id=DB_ID()))<>ORIGINAL_LOGIN()
 OR NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1')
 THROW 51000,'Wrong M2 DEV target/owner/marker',1;
DECLARE @round bigint=$(RoundId), @manager bigint=(SELECT nguoi_dung_id FROM dbo.can_bo WHERE id=$(ManagerProfileId));
DECLARE @classes TABLE(id bigint PRIMARY KEY);
INSERT @classes VALUES($(ClassA)),($(ClassB));
IF @manager IS NULL OR NOT EXISTS(SELECT 1 FROM dbo.RLDot WHERE ID=@round AND MaDot=N'DRL-2510-01' AND TrangThai=1)
 OR (SELECT COUNT(*) FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=@round AND l.ID IN (SELECT id FROM @classes))<>2
 THROW 51000,'Wrong M2 round/classes/manager',1;

DECLARE @audits TABLE(id bigint PRIMARY KEY);
INSERT @audits SELECT id FROM dbo.nhat_ky_thao_tac
 WHERE hanh_dong=N'RL_SUA_LICH' AND loai_doi_tuong=N'RLDot' AND doi_tuong_id=CONVERT(nvarchar(30),@round)
 AND ly_do LIKE N'DRL-111: chuyển pha %';
IF (SELECT COUNT(*) FROM @audits)<>2
 OR EXISTS(SELECT 1 FROM dbo.nhat_ky_thao_tac WHERE id IN (SELECT id FROM @audits) AND (nguoi_dung_id IS NULL OR nguoi_dung_id<>@manager))
 OR EXISTS(SELECT 1 FROM @audits a WHERE (SELECT COUNT(*) FROM dbo.chi_tiet_nhat_ky_thao_tac d WHERE d.nhat_ky_id=a.id AND d.ten_truong IN (N'BatDauSV',N'KetThucSV',N'BatDauLop',N'KetThucLop') AND d.thoi_diem_cu IS NOT NULL AND d.thoi_diem_moi IS NOT NULL)<>4)
 THROW 51000,'Missing schedule audit actor/reason/before-after timestamps',1;
DECLARE @first bigint=(SELECT MIN(id) FROM @audits), @last bigint=(SELECT MAX(id) FROM @audits);
IF EXISTS(SELECT ten_truong,thoi_diem_moi FROM dbo.chi_tiet_nhat_ky_thao_tac WHERE nhat_ky_id=@first
 EXCEPT SELECT ten_truong,thoi_diem_cu FROM dbo.chi_tiet_nhat_ky_thao_tac WHERE nhat_ky_id=@last)
 THROW 51000,'Schedule audit chain is broken',1;
IF EXISTS(SELECT ten_truong,thoi_diem_moi FROM dbo.chi_tiet_nhat_ky_thao_tac WHERE nhat_ky_id=@last
 EXCEPT SELECT v.field,v.value FROM dbo.RLDot d CROSS APPLY(VALUES(N'BatDauSV',d.BatDauSV),(N'KetThucSV',d.KetThucSV),(N'BatDauLop',d.BatDauLop),(N'KetThucLop',d.KetThucLop))v(field,value) WHERE d.ID=@round)
 THROW 51000,'Final schedule differs from audited result',1;

IF EXISTS(SELECT 1 FROM dbo.RLLopDot l WHERE l.ID IN (SELECT id FROM @classes) AND (l.NgayChotLop IS NULL OR l.NgayLapHoSo IS NULL))
 OR EXISTS(SELECT 1 FROM @classes c WHERE (SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac a WHERE a.hanh_dong=N'RL_CHOT_LOP' AND a.loai_doi_tuong=N'RLLopDot' AND a.doi_tuong_id=CONVERT(nvarchar(30),c.id))<>1)
 OR EXISTS(SELECT 1 FROM @classes c WHERE (SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac a WHERE a.hanh_dong=N'DRL_DOSSIER_CREATED' AND a.loai_doi_tuong=N'RLLopDot' AND a.doi_tuong_id=CONVERT(nvarchar(30),c.id))<>1)
 OR EXISTS(SELECT 1 FROM dbo.nhat_ky_thao_tac a JOIN dbo.RLLopDot l ON a.doi_tuong_id=CONVERT(nvarchar(30),l.ID) JOIN dbo.sinh_vien s ON s.id=l.LopTruongID WHERE l.ID IN (SELECT id FROM @classes) AND a.loai_doi_tuong=N'RLLopDot' AND a.hanh_dong IN (N'RL_CHOT_LOP',N'DRL_DOSSIER_CREATED') AND (a.nguoi_dung_id IS NULL OR s.nguoi_dung_id IS NULL OR a.nguoi_dung_id<>s.nguoi_dung_id))
 THROW 51000,'Missing or duplicated class/dossier completion audit',1;
IF EXISTS(SELECT 1 FROM dbo.RLPhieu WHERE LopDotID IN (SELECT id FROM @classes) AND (TongDiemLopChot IS NULL OR NguonDiemLopChot IS NULL OR ThamDuHop IS NULL))
 OR EXISTS(SELECT 1 FROM dbo.RLPhieu WHERE LopDotID NOT IN (SELECT id FROM @classes) AND (XacNhanSV<>0 OR XacNhanLop<>0 OR TongDiemLopChot IS NOT NULL))
 THROW 51000,'Incomplete selected roster or changed outside ballots',1;
IF (SELECT COUNT(*) FROM dbo.RLVanBanKy WHERE LopDotID IN (SELECT id FROM @classes))<>4
 OR (SELECT COUNT(*) FROM dbo.RLVanBanKy k JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=k.PhienBanVanBanID JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id WHERE k.LopDotID IN (SELECT id FROM @classes) AND b.trang_thai=N'prepared' AND r.trang_thai=N'prepared')<>10
 THROW 51000,'Expected four originals and ten prepared signing slots',1;
SELECT 'PASS schedule-audit actor/reason/four before-after values/chain/live result';
SELECT 'PASS one class-lock and one dossier audit per selected class, with actual leaders';
SELECT 'PASS full roster snapshots/attendance; unselected ballots pristine; four originals/ten slots';
SELECT CONVERT(varchar(30),LopDotID) classRoundId,CONVERT(varchar(30),NguonDiemLopChot) scoreSource,COUNT(*) ballots,MIN(TongDiemLopChot) minScore,MAX(TongDiemLopChot) maxScore FROM dbo.RLPhieu WHERE LopDotID IN (SELECT id FROM @classes) GROUP BY LopDotID,NguonDiemLopChot;
SELECT CONVERT(varchar(30),k.LopDotID) classRoundId,k.LoaiVanBan,CONVERT(varchar(32),k.LayoutVersion) layout,CONVERT(varchar(64),t.sha256) sha256 FROM dbo.RLVanBanKy k JOIN dbo.phien_ban_van_ban v ON v.id=k.PhienBanVanBanID JOIN dbo.tep_dinh_kem t ON t.id=v.tep_goc_id WHERE k.LopDotID IN (SELECT id FROM @classes) ORDER BY k.LopDotID,k.LoaiVanBan;
