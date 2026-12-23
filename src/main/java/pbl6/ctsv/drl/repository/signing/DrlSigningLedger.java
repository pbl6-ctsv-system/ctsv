package pbl6.ctsv.drl.repository.signing;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.foundation.api.SigningIdentityMutationGuard;
import pbl6.ctsv.shared.documents.ManagedSigning;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shared.audit.AuditWriter;
import pbl6.ctsv.drl.service.signing.DrlSigningPort;
import pbl6.ctsv.drl.dto.DrlWire;

/** Technical command ledger. The caller owns the transaction and the document/identity checks. */
public final class DrlSigningLedger implements SigningIdentityMutationGuard {
    public record Attempt(long id, long requestId, long slotId, String fingerprint,
                          String state, String phase, byte[] fence, Integer originalStatus, String originalResult) {}

    public record SigningAttempt(long slotId, long requestId, long userId, String state,
                                 Long uploadId, Long signId, Long receiptId, Long resultId,
                                 Long certificateCheckId, String email) {}

    private final JdbcTemplate jdbc;
    private final ManagedSigning signing;
    private final AuditWriter audit = new AuditWriter();
    private final pbl6.ctsv.drl.service.signing.DrlSigningMilestones milestones;

    public DrlSigningLedger(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.signing = new ManagedSigning(jdbc);
        this.milestones = new pbl6.ctsv.drl.service.signing.DrlSigningMilestones(jdbc);
    }

    /** The identity writer already holds the same user lock as command admission. */
    @Override
    public boolean hasOpenSigningAttempt(long userId) {
        return jdbc.queryForObject("""
                SELECT CASE WHEN EXISTS (
                    SELECT 1 FROM dbo.RLLenhKy WHERE NguoiDungID=? AND KetThuc IS NULL
                ) THEN 1 ELSE 0 END
                """, Boolean.class, userId);
    }

    public List<SigningAttempt> signingAttempts(Set<Long> slotIds) {
        if (slotIds.isEmpty()) {
            return List.of();
        }
        String ids = slotIds.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(",", "[", "]"));
        return jdbc.query("""
                SELECT BuocKyID, YeuCauKyID, NguoiDungID, TrangThai, LanTaiLenID, LanKyID, BienNhanKyID, KetQuaTepID,
                       KiemTraChungThuID, EmailNguoiKy
                FROM dbo.RLLenhKy WHERE BuocKyID IN (SELECT id FROM OPENJSON(?) WITH(id bigint '$'))
                ORDER BY BuocKyID, ID
                """, (row, index) -> new SigningAttempt(row.getLong(1), row.getLong(2), row.getLong(3),
                row.getString(4), row.getObject(5, Long.class), row.getObject(6, Long.class),
                row.getObject(7, Long.class), row.getObject(8, Long.class),
                row.getObject(9, Long.class), row.getString(10)), ids);
    }

    public List<ManagedSigning.SlotHistory> slotHistory(List<Long> requestIds) {
        return signing.slotHistory("DRL", DrlDossierRepository.SIGNING_ADAPTER, requestIds);
    }

    public void reassignUnsigned(List<ManagedSigning.Replacement> recipients) {
        signing.reassignUnsigned("DRL", DrlDossierRepository.SIGNING_ADAPTER, recipients);
    }

    public long start(long versionId, long requestId, long slotId, long actorId, UUID key, String fingerprint,
                      String email, String fullName) {
        signing.requireSlot("DRL", DrlDossierRepository.SIGNING_ADAPTER, versionId, requestId, slotId);
        return jdbc.queryForObject("""
                DECLARE @now datetimeoffset(7) = SYSUTCDATETIME();
                INSERT dbo.RLLenhKy (YeuCauKyID, BuocKyID, NguoiDungID, MaChongTrung, VanTay,
                    TrangThai, GiaiDoan, BatDau, CapNhat, EmailNguoiKy, HoTenCTSV)
                OUTPUT inserted.ID
                VALUES (?, ?, ?, CONVERT(uniqueidentifier, ?), ?, 'IN_PROGRESS', 'CHECK', @now, @now, ?, ?)
                """, Long.class, requestId, slotId, actorId, key.toString(), fingerprint, email, fullName);
    }

    public Optional<Attempt> find(long actorId, UUID key) {
        return jdbc.query("""
                SELECT ID, YeuCauKyID, BuocKyID, VanTay, TrangThai, GiaiDoan, PhienBan, HttpGoc, KetQuaGoc
                FROM dbo.RLLenhKy WHERE NguoiDungID = ? AND MaChongTrung = CONVERT(uniqueidentifier, ?)
                """, (row, index) -> new Attempt(row.getLong("ID"), row.getLong("YeuCauKyID"),
                row.getLong("BuocKyID"), row.getString("VanTay"), row.getString("TrangThai"),
                row.getString("GiaiDoan"), row.getBytes("PhienBan"), row.getObject("HttpGoc", Integer.class),
                row.getString("KetQuaGoc")), actorId, key.toString()).stream().findFirst();
    }

    private record Input(long requestId, long slotId, Long classRoundId, long fileId, int pages,
                         int order, String documentId, byte[] fence) {}

    /** The last completed command determines the input even when a later slot signed first. */
    private Input input(long attemptId, long actorId, DrlSigningPort.SignedPdf signed) {
        return jdbc.query("""
                SELECT r.id, b.id, v.LopDotID, src.id, checks.so_trang_pdf, prior.total+1,
                       r.van_ban_ben_ngoai_id, l.PhienBan
                FROM dbo.RLLenhKy l
                JOIN dbo.yeu_cau_ky r ON r.id=l.YeuCauKyID
                JOIN dbo.buoc_ky b ON b.id=l.BuocKyID AND b.yeu_cau_ky_id=r.id
                JOIN dbo.phien_ban_van_ban p ON p.id=r.phien_ban_van_ban_id
                LEFT JOIN dbo.RLVanBanKy v ON v.PhienBanVanBanID=p.id
                CROSS APPLY (SELECT COUNT(*) AS total FROM dbo.RLLenhKy x
                             WHERE x.YeuCauKyID=r.id AND x.TrangThai='SIGNED') prior
                LEFT JOIN dbo.RLLenhKy prev ON prev.YeuCauKyID=r.id AND prev.ThuTuBanKy=prior.total
                LEFT JOIN dbo.bien_nhan_ky n ON n.id=prev.BienNhanKyID AND n.yeu_cau_ky_id=r.id
                    AND n.duoc_chon=1 AND n.van_ban_ben_ngoai_id=r.van_ban_ben_ngoai_id
                LEFT JOIN dbo.tep_ket_qua_ky o ON o.id=prev.KetQuaTepID AND o.yeu_cau_ky_id=r.id
                    AND o.bien_nhan_ky_id=n.id AND o.trang_thai_toan_ven='verified'
                JOIN dbo.tep_dinh_kem src ON src.id=CASE WHEN prior.total=0 THEN p.tep_goc_id ELSE o.tep_dinh_kem_id END
                CROSS APPLY (SELECT TOP(1) k.so_trang_pdf FROM dbo.lan_kiem_tra_tep k
                    WHERE k.tep_dinh_kem_id=src.id AND k.trang_thai_toan_ven='verified'
                        AND k.trang_thai_cau_truc_pdf='valid' AND k.pdf_co_mat_khau=0 AND k.so_trang_pdf>0
                        AND k.sha256_mong_doi=src.sha256 AND k.sha256_thuc_te=src.sha256
                        AND (prior.total=0 OR (k.id=o.lan_kiem_tra_tep_id AND k.trang_thai_kiem_tra_chu_ky='SIMULATED'))
                    ORDER BY k.so_thu_tu DESC,k.id DESC) checks
                WHERE l.ID=? AND l.NguoiDungID=? AND l.TrangThai='IN_PROGRESS' AND l.GiaiDoan='CHECK'
                    AND b.trang_thai='prepared' AND (b.nguoi_dung_noi_bo_id IS NULL OR b.nguoi_dung_noi_bo_id=?)
                    AND l.EmailNguoiKy=? AND src.sha256=? AND src.trang_thai_luu_tru='available'
                    AND (prior.total=0 OR n.sha256_pdf_da_ky=src.sha256)
                """, (rs, i) -> new Input(rs.getLong(1), rs.getLong(2), rs.getObject(3, Long.class),
                rs.getLong(4), rs.getInt(5), rs.getInt(6), rs.getString(7), rs.getBytes(8)),
                attemptId, actorId, actorId, signed.certificate().email(), signed.inputSha256())
                .stream().findFirst().orElseThrow(() -> new ManagedDocuments.Problem(409, "DOCUMENT_STATE_CONFLICT"));
    }

    /** Persists a complete STUB signature and its Shared evidence in the caller transaction. */
    public void completeStub(long attemptId, long actorId, ManagedFiles.Info output, DrlSigningPort.SignedPdf signed,
                             Instant now) {
        if (output == null || !output.ready() || signed == null || output.sha256() == null || signed.inputSha256() == null
                || !"SIMULATED".equals(signed.signatureCheck()) || !"NOT_VERIFIED".equals(signed.trustStatus())
                || signed.outputSha256() == null || !output.sha256().equalsIgnoreCase(signed.outputSha256())) {
            throw new ManagedDocuments.Problem(409, "DOCUMENT_STATE_CONFLICT");
        }
        var input = input(attemptId, actorId, signed);
        long requestId = input.requestId();
        long slotId = input.slotId();
        String documentId = input.documentId() == null ? signed.documentId().toString() : input.documentId();
        if (input.fileId() == output.id()) {
            throw new ManagedDocuments.Problem(409, "DOCUMENT_STATE_CONFLICT");
        }
        Long existingProvider = jdbc.query("SELECT TOP(1) id FROM dbo.he_thong_ngoai WHERE ma=N'DRL_CA_STUB'",
                (rs, index) -> rs.getLong(1)).stream().findFirst().orElse(null);
        long provider = existingProvider == null ? inserted(
                "INSERT dbo.he_thong_ngoai(ma) VALUES(N'DRL_CA_STUB'); SELECT CAST(SCOPE_IDENTITY() AS bigint)") : existingProvider;
        long certificate = inserted("""
                INSERT dbo.lan_kiem_tra_chung_thu(buoc_ky_id,chung_thu_ca_id,nguoi_dung_ca_id,so_seri,ten_nguoi_so_huu,
                    trang_thai_ca,hop_le_theo_ca,khoa_rieng_san_sang_theo_ca,thoi_diem_kiem_tra,hieu_luc_tu,hieu_luc_den)
                VALUES(?,?,?,?,?,N'active',1,1,CONVERT(datetimeoffset(7),?),CONVERT(datetimeoffset(7),?),CONVERT(datetimeoffset(7),?))
                SELECT CAST(SCOPE_IDENTITY() AS bigint)
                """, slotId, signed.certificate().id().toString(), signed.certificate().owner().toString(), signed.certificate().serial(),
                signed.certificate().name(), DrlWire.wire(now), DrlWire.wire(now.minusSeconds(1)), DrlWire.wire(now.plusSeconds(86400)));
        long call = inserted("""
                INSERT dbo.lan_goi_dich_vu_ky(yeu_cau_ky_id,buoc_ky_id,loai_thao_tac,ma_lien_ket_yeu_cau,
                    lan_kiem_tra_chung_thu_id,ma_http,van_ban_ca_luc_goi_id,chu_ky_ca_phan_hoi_id,
                    sha256_dau_vao_du_kien,sha256_pdf_phan_hoi,tep_dau_vao_id,co_the_da_thay_doi_ben_ngoai,
                    phien_ban_adapter,phien_ban_hop_dong,trang_thai_ca_phan_hoi,thoi_diem_bat_dau,thoi_diem_ket_thuc)
                VALUES(?,?,'SIGN',NEWID(),?,201,?,?,?,?,?,0,'ctsv-drl-b5h-v1','STUB','valid',?,?)
                SELECT CAST(SCOPE_IDENTITY() AS bigint)
                """, requestId, slotId, certificate, documentId, signed.signatureId().toString(), signed.inputSha256(),
                signed.outputSha256(), input.fileId(), DrlWire.wire(now), DrlWire.wire(now));
        long receipt = inserted("""
                INSERT dbo.bien_nhan_ky(yeu_cau_ky_id,buoc_ky_id,lan_goi_id,he_thong_cung_cap_id,chu_ky_ben_ngoai_id,
                    van_ban_ben_ngoai_id,nguoi_thao_tac_phia_ca_id,chung_thu_id,so_seri_chung_thu,ten_nguoi_ky,email_nguoi_ky,
                    sha256_van_ban,sha256_pdf_da_ky,trang_thai_chu_ky_phia_ca,duoc_chon,thoi_diem_ky,ung_dung_nguon)
                SELECT ?,l.BuocKyID,?,?,?,?,?,?,?,?,?,?,?,N'valid',0,?,N'DRL-STUB'
                FROM dbo.RLLenhKy l WHERE l.ID=?
                SELECT CAST(SCOPE_IDENTITY() AS bigint)
                """, requestId, call, provider, signed.signatureId().toString(), documentId, signed.certificate().owner().toString(),
                signed.certificate().id().toString(), signed.certificate().serial(), signed.certificate().name(), signed.certificate().email(),
                signed.inputSha256(), signed.outputSha256(), DrlWire.wire(now), attemptId);
        long result = inserted("""
                INSERT dbo.tep_ket_qua_ky(yeu_cau_ky_id,bien_nhan_ky_id,tep_dinh_kem_id,loai_tep_ket_qua,trang_thai_toan_ven,
                    trang_thai_kiem_tra_chu_ky,phuong_phap_kiem_tra,thoi_diem_tai_ve,thoi_diem_xac_minh)
                VALUES(?,?,?,N'PDF',N'pending',N'SIMULATED',N'DRL-STUB',CONVERT(datetimeoffset(7),?),CONVERT(datetimeoffset(7),?))
                SELECT CAST(SCOPE_IDENTITY() AS bigint)
                """, requestId, receipt, output.id(), DrlWire.wire(now), DrlWire.wire(now));
        // ManagedFiles already persisted the PDFBox upload check. Link a distinct M4 check to this artifact.
        long check = inserted("""
                INSERT dbo.lan_kiem_tra_tep(tep_dinh_kem_id,tep_ket_qua_ky_id,so_thu_tu,sha256_mong_doi,sha256_thuc_te,
                    kieu_noi_dung_thuc_te,kich_thuoc_thuc_te,so_trang_pdf,pdf_co_mat_khau,trang_thai_toan_ven,
                    trang_thai_cau_truc_pdf,trang_thai_kiem_tra_chu_ky,phuong_phap_kiem_tra,thoi_diem_bat_dau,thoi_diem_ket_thuc)
                SELECT TOP(1) t.id,?,k.so_thu_tu+1,t.sha256,t.sha256,'application/pdf',t.kich_thuoc_tep,k.so_trang_pdf,
                    0,'verified','valid','SIMULATED','DRL-STUB',CONVERT(datetimeoffset(7),?),CONVERT(datetimeoffset(7),?)
                FROM dbo.tep_dinh_kem t JOIN dbo.lan_kiem_tra_tep k ON k.tep_dinh_kem_id=t.id
                WHERE t.id=? AND t.sha256=? AND t.kich_thuoc_tep=? AND t.trang_thai_luu_tru='available'
                    AND t.pham_vi_hien_thi='module:drl' AND t.kieu_noi_dung='application/pdf'
                    AND k.sha256_thuc_te=t.sha256 AND k.sha256_mong_doi=t.sha256 AND k.kich_thuoc_thuc_te=t.kich_thuoc_tep
                    AND k.trang_thai_toan_ven='verified' AND k.trang_thai_cau_truc_pdf='valid'
                    AND k.pdf_co_mat_khau=0 AND k.so_trang_pdf=? AND k.so_thu_tu IS NOT NULL
                ORDER BY k.so_thu_tu DESC
                SELECT CAST(SCOPE_IDENTITY() AS bigint)
                """, result, DrlWire.wire(now), DrlWire.wire(now), output.id(), output.sha256(), output.size(), input.pages());
        updateOne("UPDATE dbo.tep_ket_qua_ky SET lan_kiem_tra_tep_id=?,trang_thai_toan_ven=N'verified' WHERE id=?", check, result);
        updateOne("""
                UPDATE dbo.bien_nhan_ky SET duoc_chon=1 WHERE id=? AND duoc_chon=0
                """, receipt);
        updateOne("""
                DECLARE @now datetimeoffset(7)=SYSUTCDATETIME();
                UPDATE dbo.RLLenhKy SET TrangThai=N'SIGNED',GiaiDoan=N'SAVE',KiemTraChungThuID=?,LanKyID=?,BienNhanKyID=?,
                    KetQuaTepID=?,ThuTuBanKy=?,SoLanTai=1,CapNhat=@now,KetThuc=@now,HttpGoc=200,KetQuaGoc=N'SIGNED'
                WHERE ID=? AND NguoiDungID=? AND PhienBan=? AND KetThuc IS NULL
                """, certificate, call, receipt, result, input.order(), attemptId, actorId, input.fence());
        updateOne("""
                UPDATE dbo.buoc_ky SET trang_thai='signed',nguoi_dung_noi_bo_id=?,thoi_diem_cap_nhat=?,
                    chung_thu_id=?,nguoi_dung_ca_id=?,so_seri_chung_thu=?,lan_kiem_tra_chung_thu_id=?,
                    thoi_diem_kiem_tra_chung_thu=?,email_nguoi_ky=?,ten_nguoi_ky=?
                WHERE id=? AND yeu_cau_ky_id=? AND trang_thai='prepared'
                """, actorId, DrlWire.wire(now), signed.certificate().id().toString(), signed.certificate().owner().toString(),
                signed.certificate().serial(), certificate, DrlWire.wire(now), signed.certificate().email(),
                signed.certificate().name(), slotId, requestId);
        updateOne("""
                UPDATE dbo.yeu_cau_ky SET trang_thai=CASE WHEN NOT EXISTS(
                    SELECT 1 FROM dbo.buoc_ky WHERE yeu_cau_ky_id=? AND trang_thai<>N'signed') THEN N'completed' ELSE N'signing' END,
                    che_do_thuc_hien=N'STUB',he_thong_cung_cap_id=?,van_ban_ben_ngoai_id=?,thoi_diem_cap_nhat=?
                WHERE id=? AND trang_thai IN ('prepared','signing')
                    AND (he_thong_cung_cap_id IS NULL OR (he_thong_cung_cap_id=? AND che_do_thuc_hien='STUB'))
                    AND (van_ban_ben_ngoai_id IS NULL OR van_ban_ben_ngoai_id=?)
                """, requestId, provider, documentId, DrlWire.wire(now), requestId, provider, documentId);
        if (input.classRoundId() != null) {
            milestones.advance(input.classRoundId(), actorId, attemptId, now);
        }
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Long>) connection -> audit.append(connection, actorId, null,
                null, "RL_KY_VAN_BAN", "RLLenhKy", Long.toString(attemptId), "DRL-STUB", java.util.Map.of(
                        "requestId", Long.toString(requestId), "slotId", Long.toString(slotId),
                        "resultId", Long.toString(result), "state", "SIGNED")));
    }

    private void updateOne(String sql, Object... args) {
        if (jdbc.update(sql, args) != 1) throw new ManagedDocuments.Problem(409, "DOCUMENT_STATE_CONFLICT");
    }

    private long inserted(String sql, Object... args) {
        Long id = jdbc.queryForObject(sql, Long.class, args);
        if (id == null) throw new ManagedDocuments.Problem(409, "DOCUMENT_STATE_CONFLICT");
        return id;
    }
}
