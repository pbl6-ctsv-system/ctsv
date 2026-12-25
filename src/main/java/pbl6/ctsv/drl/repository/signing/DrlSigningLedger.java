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

    record Input(long requestId, long slotId, Long classRoundId, long fileId, int pages,
                         int order, String documentId, byte[] fence) {}

    /** The last completed command determines the input even when a later slot signed first. */
    Input input(long attemptId, long actorId, String email, String hash) {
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
                        AND (prior.total=0 OR (r.che_do_thuc_hien='REAL' AND k.id=o.lan_kiem_tra_tep_id
                            AND o.trang_thai_kiem_tra_chu_ky='cryptographic_verified'
                            AND k.trang_thai_kiem_tra_chu_ky=o.trang_thai_kiem_tra_chu_ky))
                    ORDER BY k.so_thu_tu DESC,k.id DESC) checks
                WHERE l.ID=? AND l.NguoiDungID=? AND ((l.TrangThai='IN_PROGRESS' AND l.GiaiDoan='CHECK')
                    OR (l.TrangThai='PENDING_SAVE' AND l.GiaiDoan='SAVE'))
                    AND b.trang_thai='prepared' AND (b.nguoi_dung_noi_bo_id IS NULL OR b.nguoi_dung_noi_bo_id=?)
                    AND l.EmailNguoiKy=? AND src.sha256=? AND src.trang_thai_luu_tru='available'
                    AND (prior.total=0 OR n.sha256_pdf_da_ky=src.sha256)
                """, (rs, i) -> new Input(rs.getLong(1), rs.getLong(2), rs.getObject(3, Long.class),
                rs.getLong(4), rs.getInt(5), rs.getInt(6), rs.getString(7), rs.getBytes(8)),
                attemptId, actorId, actorId, email, hash)
                .stream().findFirst().orElseThrow(() -> new ManagedDocuments.Problem(409, "DOCUMENT_STATE_CONFLICT"));
    }

    /** Common finalization, only after a durable receipt. Never creates a new provider call. */
    void complete(DrlSigningFlowRepository.Step step, ManagedFiles.Info output, Instant now) {
        long attemptId = step.id();
        long actorId = step.request().actorId();
        var signed = step.receipt();
        if (output == null || !output.ready() || signed == null || output.sha256() == null || signed.inputSha256() == null
                || !"VERIFIED".equals(signed.signatureCheck()) || !"NOT_VERIFIED".equals(signed.trustStatus())
                || signed.outputSha256() == null || !output.sha256().equalsIgnoreCase(signed.outputSha256())) {
            throw new ManagedDocuments.Problem(409, "DOCUMENT_STATE_CONFLICT");
        }
        var input = input(attemptId, actorId, signed.certificate().email(), signed.inputSha256());
        long requestId = input.requestId();
        long slotId = input.slotId();
        if (input.fileId() == output.id() || input.fileId() != step.fileId()
                || !signed.documentId().toString().equalsIgnoreCase(input.documentId())) {
            throw new ManagedDocuments.Problem(409, "DOCUMENT_STATE_CONFLICT");
        }
        record Evidence(long provider, long certificate, long receipt) {}
        var evidence = jdbc.query("""
                SELECT r.he_thong_cung_cap_id,l.KiemTraChungThuID,l.BienNhanKyID
                FROM dbo.RLLenhKy l JOIN dbo.yeu_cau_ky r ON r.id=l.YeuCauKyID
                JOIN dbo.lan_goi_dich_vu_ky a ON a.id=l.LanKyID AND a.ma_http=201
                    AND a.lan_kiem_tra_chung_thu_id=l.KiemTraChungThuID AND a.tep_dau_vao_id=?
                JOIN dbo.bien_nhan_ky n ON n.id=l.BienNhanKyID AND n.lan_goi_id=l.LanKyID
                    AND n.yeu_cau_ky_id=r.id AND n.buoc_ky_id=l.BuocKyID AND n.he_thong_cung_cap_id=r.he_thong_cung_cap_id
                    AND n.van_ban_ben_ngoai_id=r.van_ban_ben_ngoai_id AND n.trang_thai_chu_ky_phia_ca='valid'
                WHERE l.ID=? AND l.PhienBan=? AND l.TrangThai='PENDING_SAVE' AND n.duoc_chon=0
                    AND l.SoLanTai>0 AND r.che_do_thuc_hien='REAL'
                    AND n.chu_ky_ben_ngoai_id=? AND n.sha256_pdf_da_ky=? AND n.sha256_van_ban=?
                """, (r, i) -> new Evidence(r.getLong(1), r.getLong(2), r.getLong(3)), input.fileId(), attemptId, step.fence(),
                signed.signatureId(), signed.outputSha256(), signed.inputSha256()).stream().findFirst()
                .orElseThrow(() -> new ManagedDocuments.Problem(409, "DOCUMENT_STATE_CONFLICT"));
        long receipt = evidence.receipt();
        long certificate = evidence.certificate();
        long result = inserted("""
                INSERT dbo.tep_ket_qua_ky(yeu_cau_ky_id,bien_nhan_ky_id,tep_dinh_kem_id,loai_tep_ket_qua,trang_thai_toan_ven,
                    trang_thai_kiem_tra_chu_ky,phuong_phap_kiem_tra,thoi_diem_tai_ve,thoi_diem_xac_minh)
                VALUES(?,?,?,N'PDF',N'pending',N'cryptographic_verified',N'pdfbox-bc-sha256',CONVERT(datetimeoffset(7),?),CONVERT(datetimeoffset(7),?))
                SELECT CAST(SCOPE_IDENTITY() AS bigint)
                """, requestId, receipt, output.id(), DrlWire.wire(now), DrlWire.wire(now));
        // ManagedFiles already persisted the PDFBox upload check. Link a distinct M4 check to this artifact.
        long check = inserted("""
                INSERT dbo.lan_kiem_tra_tep(tep_dinh_kem_id,tep_ket_qua_ky_id,so_thu_tu,sha256_mong_doi,sha256_thuc_te,
                    kieu_noi_dung_thuc_te,kich_thuoc_thuc_te,so_trang_pdf,pdf_co_mat_khau,trang_thai_toan_ven,
                    trang_thai_cau_truc_pdf,trang_thai_kiem_tra_chu_ky,phuong_phap_kiem_tra,thoi_diem_bat_dau,thoi_diem_ket_thuc)
                SELECT TOP(1) t.id,?,k.so_thu_tu+1,t.sha256,t.sha256,'application/pdf',t.kich_thuoc_tep,k.so_trang_pdf,
                    0,'verified','valid','cryptographic_verified','pdfbox-bc-sha256',CONVERT(datetimeoffset(7),?),CONVERT(datetimeoffset(7),?)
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
                UPDATE dbo.RLLenhKy SET TrangThai=N'SIGNED',KetQuaTepID=?,ThuTuBanKy=?,
                    CapNhat=@now,KetThuc=@now,HttpGoc=ISNULL(HttpGoc,200),KetQuaGoc=ISNULL(KetQuaGoc,N'SIGNED')
                WHERE ID=? AND NguoiDungID=? AND PhienBan=? AND TrangThai='PENDING_SAVE' AND BienNhanKyID=?
                """, result, input.order(), attemptId, actorId, step.fence(), receipt);
        updateOne("""
                UPDATE b SET trang_thai='signed',nguoi_dung_noi_bo_id=?,thoi_diem_cap_nhat=?,
                    chung_thu_id=c.chung_thu_ca_id,nguoi_dung_ca_id=c.nguoi_dung_ca_id,so_seri_chung_thu=c.so_seri,
                    lan_kiem_tra_chung_thu_id=c.id,thoi_diem_kiem_tra_chung_thu=c.thoi_diem_kiem_tra,
                    email_nguoi_ky=?,ten_nguoi_ky=c.ten_nguoi_so_huu
                FROM dbo.buoc_ky b JOIN dbo.lan_kiem_tra_chung_thu c ON c.buoc_ky_id=b.id AND c.id=?
                WHERE b.id=? AND b.yeu_cau_ky_id=? AND b.trang_thai='prepared'
                """, actorId, DrlWire.wire(now), signed.certificate().email(), certificate, slotId, requestId);
        updateOne("""
                UPDATE dbo.yeu_cau_ky SET trang_thai=CASE WHEN NOT EXISTS(
                    SELECT 1 FROM dbo.buoc_ky WHERE yeu_cau_ky_id=? AND trang_thai<>N'signed') THEN N'completed' ELSE N'signing' END,
                    thoi_diem_cap_nhat=?
                WHERE id=? AND trang_thai IN ('prepared','signing')
                    AND he_thong_cung_cap_id=? AND che_do_thuc_hien='REAL' AND van_ban_ben_ngoai_id=?
                """, requestId, DrlWire.wire(now), requestId, evidence.provider(), signed.documentId());
        if (input.classRoundId() != null) {
            milestones.advance(input.classRoundId(), actorId, attemptId, now);
        }
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Long>) connection -> audit.append(connection, actorId, null,
                null, "RL_KY_VAN_BAN", "RLLenhKy", Long.toString(attemptId), "CA_DUT", java.util.Map.of(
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
