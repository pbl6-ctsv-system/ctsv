package pbl6.ctsv.shcn.thongbaodot.signing;

import java.math.BigDecimal;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.ca.CaProviderDtos.*;
import pbl6.ctsv.shcn.thongbaodot.dto.PhoPhongSigningDtos.LichSuDTO;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions.ResolvedPlan;
import static pbl6.ctsv.shcn.thongbaodot.exception.ThongBaoDotFailure.*;

/** Phó phòng-owned DML on the shared signing ledger. All methods require a short caller-owned transaction. */
public class PhoPhongSigningRepository {
    public static final String ADAPTER = "ctsv-shcn-pp-tb-v1";

    public record RequestRow(long id, long versionId, long providerId, String mode, UUID externalId,
            UUID categoryId, String state, String error) {
    }

    public record DocVersionRow(long id, String title, long inputFileId, String inputHash) {
    }

    public record StepRow(long id, Long userId, String name, String email, UUID certificate, String serial,
            CaPdfPreflight.Box box, String state) {
    }

    public record WorkRow(long id, long requestId, long stepId, UUID operation, long inputFileId,
            String inputHash, String phase, boolean externalMayHaveChanged, UUID lease,
            OffsetDateTime leaseUntil, AuthAccess.Principal principal, String error) {
    }

    public record OutputRow(long fileId, String signedAtIso) {
    }

    private final JdbcTemplate jdbc;

    public PhoPhongSigningRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private void tx() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Phó phòng signing requires a local transaction");
    }

    private static void changed(int n) {
        if (n != 1)
            throw conflict("SIGNING_NOT_READY");
    }

    private static UUID uuid(String s) {
        return s == null ? null : UUID.fromString(s);
    }

    private static final String REQUEST_COLUMNS = "id,phien_ban_van_ban_id,he_thong_cung_cap_id,che_do_thuc_hien,van_ban_ben_ngoai_id,danh_muc_ca_id,trang_thai,ma_loi_gan_nhat";

    private static RequestRow request(ResultSet r) throws SQLException {
        return new RequestRow(r.getLong(1), r.getLong(2), r.getLong(3), r.getString(4), uuid(r.getString(5)),
                uuid(r.getString(6)), r.getString(7), r.getString(8));
    }

    public Optional<RequestRow> requestByVersion(long version) {
        tx();
        var rows = jdbc.query("SELECT " + REQUEST_COLUMNS
                + " FROM dbo.yeu_cau_ky WITH(UPDLOCK,HOLDLOCK) WHERE phien_ban_van_ban_id=? AND phien_ban_adapter=?",
                (r, n) -> request(r), version, ADAPTER);
        if (rows.size() > 1)
            throw conflict("SIGNING_NOT_READY");
        return rows.stream().findFirst();
    }

    public RequestRow lockRequest(long id) {
        tx();
        return jdbc
                .query("SELECT " + REQUEST_COLUMNS
                        + " FROM dbo.yeu_cau_ky WITH(UPDLOCK,HOLDLOCK) WHERE id=? AND phien_ban_adapter=?",
                        (r, n) -> request(r), id, ADAPTER)
                .stream().findFirst().orElseThrow(() -> conflict("SIGNING_NOT_READY"));
    }

    public record Link(long dot, long notice) {
    }

    public record NoticeRow(long id, long dot, String state, byte[] version, long documentVersion, long file,
            int noticePages) {
        public NoticeRow {
            version = version.clone();
        }

        @Override
        public byte[] version() {
            return version.clone();
        }
    }

    public Optional<Link> linkByRequest(long request) {
        tx();
        return jdbc
                .query("""
            SELECT t.ma_dot,t.id FROM dbo.yeu_cau_ky q
            JOIN dbo.phien_ban_van_ban p ON p.id=q.phien_ban_van_ban_id
            JOIN dbo.van_ban v ON v.id=p.van_ban_id AND v.ma_phan_he=N'SHCN' AND v.loai_van_ban=N'SHCN_THONG_BAO_DOT'
            JOIN shcn.shcn_thong_bao_dot t ON t.ma_ho_so_tai_lieu=CONVERT(varchar(36),v.ma_van_ban)
            WHERE q.id=? AND q.phien_ban_adapter=?
            """,
                        (r, n) -> new Link(r.getLong(1), r.getLong(2)), request, ADAPTER)
                .stream().findFirst();
    }

    /** Caller has locked the round first; all commands/worker use the same order. */
    public NoticeRow lockNotice(long dot, long notice) {
        tx();
        return jdbc
                .query("""
            SELECT t.id,t.ma_dot,t.trang_thai,t.phien_ban_ghi,p.id,p.tep_goc_id,p.ma_tham_chieu_nghiep_vu,t.phien_ban
            FROM shcn.shcn_thong_bao_dot t WITH(UPDLOCK,HOLDLOCK)
            JOIN dbo.van_ban v WITH(HOLDLOCK) ON CONVERT(varchar(36),v.ma_van_ban)=t.ma_ho_so_tai_lieu
                AND v.ma_phan_he=N'SHCN' AND v.loai_van_ban=N'SHCN_THONG_BAO_DOT'
            CROSS APPLY(SELECT TOP(1) p.* FROM dbo.phien_ban_van_ban p WITH(HOLDLOCK)
                WHERE p.van_ban_id=v.id ORDER BY p.so_phien_ban DESC,p.id DESC)p
            WHERE t.id=? AND t.ma_dot=?
            """,
                        (r, n) -> {
                            String prefix = "dot:" + dot + ":v:" + r.getInt(8) + ":p:",
                                    metadata = r.getString(7);
                            if (metadata == null || !metadata.startsWith(prefix))
                                throw conflict("SIGNING_NOT_READY");
                            int pages = Integer.parseInt(metadata.substring(prefix.length()));
                            if (pages < 1)
                                throw conflict("SIGNING_NOT_READY");
                            return new NoticeRow(r.getLong(1), r.getLong(2), r.getString(3), r.getBytes(4),
                                    r.getLong(5), r.getLong(6), pages);
                        }, notice, dot)
                .stream().findFirst().orElseThrow(
                        () -> new pbl6.ctsv.shcn.thongbaodot.exception.ThongBaoDotFailure(404, "NOT_FOUND"));
    }

    public pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions.SignerProfile profile(long user) {
        tx();
        return jdbc.query(
                "SELECT ho_ten,dia_chi_email FROM dbo.nguoi_dung WITH(HOLDLOCK) WHERE id=? AND dang_hoat_dong=1",
                (r, n) -> new pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions.SignerProfile(r.getString(1),
                        r.getString(2)),
                user).stream().findFirst().orElseThrow(() -> conflict("SIGNING_NOT_READY"));
    }

    public DocVersionRow docVersion(long version) {
        tx();
        return jdbc
                .query("""
            SELECT p.id,p.tieu_de_tai_thoi_diem_chot,p.tep_goc_id,f.sha256
            FROM dbo.phien_ban_van_ban p WITH(HOLDLOCK)
            JOIN dbo.van_ban d WITH(HOLDLOCK) ON d.id=p.van_ban_id AND d.ma_phan_he=N'SHCN' AND d.loai_van_ban=N'SHCN_THONG_BAO_DOT'
            JOIN dbo.tep_dinh_kem f WITH(HOLDLOCK) ON f.id=p.tep_goc_id
            WHERE p.id=? AND p.trang_thai_noi_dung=N'locked'
            """,
                        (r, n) -> new DocVersionRow(r.getLong(1), r.getString(2), r.getLong(3), r.getString(4)),
                        version)
                .stream().findFirst().orElseThrow(() -> conflict("FILE_NOT_READY"));
    }

    public StepRow singleStep(long request) {
        tx();
        var rows = jdbc.query(
                """
            SELECT s.id,s.nguoi_dung_noi_bo_id,s.ten_nguoi_ky,s.email_nguoi_ky,s.chung_thu_id,s.so_seri_chung_thu,
                s.so_trang,s.toa_do_x,s.toa_do_y,s.chieu_rong,s.chieu_cao,s.trang_thai,s.thu_tu_ky,s.vai_tro_nguoi_ky
            FROM dbo.buoc_ky s WITH(UPDLOCK,HOLDLOCK) JOIN dbo.yeu_cau_ky q ON q.id=s.yeu_cau_ky_id
            WHERE q.id=? AND q.phien_ban_adapter=?
            """,
                (r, n) -> {
                    if (r.getInt(13) != 1 || !"PHO_PHONG_CTSV".equals(r.getString(14)))
                        throw conflict("SIGNING_STEP_NOT_READY");
                    CaPdfPreflight.Box box = r.getObject(8) == null ? null
                            : new CaPdfPreflight.Box(r.getInt(7), r.getDouble(8), r.getDouble(9),
                                    r.getDouble(10), r.getDouble(11));
                    return new StepRow(r.getLong(1), r.getObject(2, Long.class), r.getString(3), r.getString(4),
                            uuid(r.getString(5)), r.getString(6), box, r.getString(12));
                }, request, ADAPTER);
        if (rows.size() != 1)
            throw conflict("SIGNING_STEP_NOT_READY");
        return rows.getFirst();
    }

    public Optional<OutputRow> verifiedOutput(long request) {
        tx();
        return jdbc
                .query("""
            SELECT TOP(1) a.tep_dinh_kem_id,n.thoi_diem_ky FROM dbo.yeu_cau_ky q
            JOIN dbo.bien_nhan_ky n ON n.yeu_cau_ky_id=q.id AND n.duoc_chon=1
            JOIN dbo.tep_ket_qua_ky a ON a.yeu_cau_ky_id=q.id AND a.bien_nhan_ky_id=n.id
            WHERE q.id=? AND q.phien_ban_adapter=? AND a.trang_thai_toan_ven=N'verified'
                AND a.trang_thai_kiem_tra_chu_ky=N'cryptographic_verified' ORDER BY a.id DESC
            """,
                        (r, n) -> new OutputRow(r.getLong(1),
                                r.getObject(2, OffsetDateTime.class).toInstant().toString()),
                        request, ADAPTER)
                .stream().findFirst();
    }

    public void enqueue(long root, byte[] version, long request, long step, long user, ResolvedPlan plan,
            CaPdfPreflight.Box box, AuthAccess.Principal principal, long input, String hash) {
        tx();
        changed(jdbc.update(
                """
            UPDATE dbo.buoc_ky SET nguoi_dung_noi_bo_id=?,ten_nguoi_ky=?,email_nguoi_ky=?,so_trang=?,toa_do_x=?,toa_do_y=?,
                chieu_rong=?,chieu_cao=?,trang_thai=N'queued',thoi_diem_cap_nhat=SYSDATETIMEOFFSET()
            WHERE id=? AND yeu_cau_ky_id=? AND trang_thai=N'waiting'
            """,
                user, plan.signerDisplayName(), plan.signerEmail(), box.page(), BigDecimal.valueOf(box.x()),
                BigDecimal.valueOf(box.y()), BigDecimal.valueOf(box.width()), BigDecimal.valueOf(box.height()),
                step, request));
        changed(jdbc.update(
                "UPDATE dbo.yeu_cau_ky SET trang_thai=N'queued',ma_loi_gan_nhat=NULL,thoi_diem_bat_dau=COALESCE(thoi_diem_bat_dau,SYSDATETIMEOFFSET()),thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND phien_ban_adapter=? AND trang_thai=N'prepared'",
                request, ADAPTER));
        UUID operation = UUID.randomUUID();
        jdbc.update(
                """
            INSERT dbo.uy_quyen_ky(buoc_ky_id,loai_uy_quyen,email_nguoi_duoc_uy_quyen_ky,tham_chieu_minh_chung,trang_thai,
                thoi_diem_uy_quyen,nguoi_ghi_nhan_id,thoi_diem_ghi_nhan)
            VALUES(?,N'self_deputy',?,?,N'active',SYSDATETIMEOFFSET(),?,SYSDATETIMEOFFSET())
            """,
                step, plan.signerEmail(), "SHCN-PP-03:" + operation + ":" + hash, user);
        jdbc.update(
                """
            INSERT dbo.lan_goi_dich_vu_ky(yeu_cau_ky_id,buoc_ky_id,loai_thao_tac,so_thu_tu_lan_goi,ma_lien_ket_yeu_cau,
                sha256_dau_vao_du_kien,ket_luan,co_the_da_thay_doi_ben_ngoai,thoi_diem_bat_dau,phien_ban_adapter,
                tep_dau_vao_id,giai_doan_xu_ly,nha_phat_hanh_auth,chu_the_auth,phien_ban_auth)
            SELECT ?,?,N'sign',COALESCE(MAX(so_thu_tu_lan_goi),0)+1,?,?,N'queued',0,SYSDATETIMEOFFSET(),?,?,N'queued',?,?,?
            FROM dbo.lan_goi_dich_vu_ky WITH(UPDLOCK,HOLDLOCK) WHERE yeu_cau_ky_id=?
            """,
                request, step, operation.toString(), hash, ADAPTER, input, principal.issuer(),
                principal.accountId().toString(), principal.tokenVersion(), request);
        touch(root, version);
    }

    public Optional<WorkRow> latestWork(long request) {
        tx();
        return jdbc
                .query("""
            SELECT TOP(1) id,yeu_cau_ky_id,buoc_ky_id,ma_lien_ket_yeu_cau,tep_dau_vao_id,sha256_dau_vao_du_kien,giai_doan_xu_ly,
                co_the_da_thay_doi_ben_ngoai,lease_token,lease_den,nha_phat_hanh_auth,chu_the_auth,phien_ban_auth,ma_loi
            FROM dbo.lan_goi_dich_vu_ky WITH(UPDLOCK,HOLDLOCK) WHERE yeu_cau_ky_id=? AND phien_ban_adapter=? ORDER BY id DESC
            """,
                        (r, n) -> new WorkRow(r.getLong(1), r.getLong(2), r.getLong(3), uuid(r.getString(4)),
                                r.getLong(5), r.getString(6), r.getString(7), r.getBoolean(8),
                                uuid(r.getString(9)), r.getObject(10, OffsetDateTime.class),
                                new AuthAccess.Principal(r.getString(11), uuid(r.getString(12)), r.getLong(13)),
                                r.getString(14)),
                        request, ADAPTER)
                .stream().findFirst();
    }

    public List<Long> dueRequests() {
        tx();
        return jdbc.queryForList(
                """
            SELECT TOP(8) a.yeu_cau_ky_id FROM dbo.lan_goi_dich_vu_ky a
            JOIN dbo.yeu_cau_ky q ON q.id=a.yeu_cau_ky_id AND q.phien_ban_adapter=a.phien_ban_adapter
            WHERE a.phien_ban_adapter=? AND q.trang_thai IN(N'queued',N'signing')
                AND a.giai_doan_xu_ly IN(N'queued',N'uploaded',N'download',N'storage',N'upload_intent',N'sign_intent',N'reconcile')
                AND (a.lease_den IS NULL OR a.lease_den<=SYSDATETIMEOFFSET())
                AND NOT EXISTS(SELECT 1 FROM dbo.lan_goi_dich_vu_ky newer WHERE newer.yeu_cau_ky_id=a.yeu_cau_ky_id AND newer.phien_ban_adapter=a.phien_ban_adapter AND newer.id>a.id)
            ORDER BY a.id
            """,
                Long.class, ADAPTER);
    }

    public boolean claim(WorkRow w, UUID lease) {
        tx();
        return jdbc.update(
                "UPDATE dbo.lan_goi_dich_vu_ky SET lease_token=?,lease_den=DATEADD(minute,5,SYSDATETIMEOFFSET()) WHERE id=? AND phien_ban_adapter=? AND giai_doan_xu_ly=? AND (lease_den IS NULL OR lease_den<=SYSDATETIMEOFFSET())",
                lease.toString(), w.id(), ADAPTER, w.phase()) == 1;
    }

    public void owned(long work, UUID lease, boolean unexpired) {
        tx();
        String token = lease == null ? "lease_token IS NULL" : "lease_token=?";
        var args = new ArrayList<Object>(List.of(work, ADAPTER));
        if (lease != null)
            args.add(lease.toString());
        long count = Objects.requireNonNull(jdbc.queryForObject(
                "SELECT COUNT_BIG(*) FROM dbo.lan_goi_dich_vu_ky WITH(UPDLOCK,HOLDLOCK) WHERE id=? AND phien_ban_adapter=? AND "
                        + token + (unexpired ? " AND lease_den>SYSDATETIMEOFFSET()" : ""),
                Long.class, args.toArray()));
        if (count != 1)
            throw conflict("SIGNING_LEASE_LOST");
    }

    public void markSigningActive(long request, long step) {
        tx();
        changed(jdbc.update(
                "UPDATE dbo.yeu_cau_ky SET trang_thai=N'signing',thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND phien_ban_adapter=? AND trang_thai IN(N'queued',N'signing')",
                request, ADAPTER));
        changed(jdbc.update(
                "UPDATE dbo.buoc_ky SET trang_thai=N'signing',thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND yeu_cau_ky_id=? AND trang_thai IN(N'queued',N'signing')",
                step, request));
    }

    public void updatePhase(WorkRow w, UUID lease, String phase) {
        tx();
        owned(w.id(), lease, true);
        jdbc.update(
                "UPDATE dbo.lan_goi_dich_vu_ky SET giai_doan_xu_ly=?,co_the_da_thay_doi_ben_ngoai=?,lease_den=DATEADD(minute,5,SYSDATETIMEOFFSET()) WHERE id=?",
                phase, Set.of("upload_intent", "sign_intent").contains(phase), w.id());
    }

    public void recordCertificate(long step, Certificate cert) {
        tx();
        Long check = jdbc.queryForObject(
                """
            INSERT dbo.lan_kiem_tra_chung_thu(buoc_ky_id,chung_thu_ca_id,so_seri,nguoi_dung_ca_id,ten_nguoi_so_huu,hieu_luc_tu,hieu_luc_den,
                trang_thai_ca,hop_le_theo_ca,khoa_rieng_san_sang_theo_ca,thoi_diem_kiem_tra,ket_qua)
            VALUES(?,?,?,?,?,?,?,?,?,?,SYSDATETIMEOFFSET(),N'verified');SELECT CAST(SCOPE_IDENTITY() AS bigint)
            """,
                Long.class, step, cert.id().toString(), cert.serialNumber(), cert.user().toString(),
                cert.userDisplay(), cert.validFrom().atOffset(ZoneOffset.UTC),
                cert.validTo().atOffset(ZoneOffset.UTC), cert.status(), cert.valid(), cert.hasPrivateKey());
        changed(jdbc.update(
                "UPDATE dbo.buoc_ky SET nguoi_dung_ca_id=?,chung_thu_id=?,so_seri_chung_thu=?,ten_nguoi_ky=?,lan_kiem_tra_chung_thu_id=?,thoi_diem_kiem_tra_chung_thu=SYSDATETIMEOFFSET(),thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=?",
                cert.user().toString(), cert.id().toString(), cert.serialNumber(), cert.userDisplay(), check,
                step));
    }

    public void recordUploaded(WorkRow w, UUID lease, UUID external) {
        tx();
        owned(w.id(), lease, false);
        changed(jdbc.update(
                "UPDATE dbo.yeu_cau_ky SET van_ban_ben_ngoai_id=?,thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND phien_ban_adapter=?",
                external.toString(), w.requestId(), ADAPTER));
        jdbc.update(
                "UPDATE dbo.lan_goi_dich_vu_ky SET van_ban_ca_phan_hoi_id=?,giai_doan_xu_ly=N'uploaded',ket_luan=N'uploaded',co_the_da_thay_doi_ben_ngoai=0 WHERE id=?",
                external.toString(), w.id());
    }

    public Optional<Receipt> findReceipt(long work) {
        tx();
        return jdbc
                .query("""
            SELECT n.chu_ky_ben_ngoai_id,n.van_ban_ben_ngoai_id,n.chung_thu_id,n.so_seri_chung_thu,n.email_nguoi_ky,n.ten_nguoi_ky,
                n.sha256_van_ban,n.sha256_pdf_da_ky,n.thoi_diem_ky,n.trang_thai_chu_ky_phia_ca
            FROM dbo.bien_nhan_ky n JOIN dbo.lan_goi_dich_vu_ky a ON a.id=n.lan_goi_id AND a.yeu_cau_ky_id=n.yeu_cau_ky_id AND a.buoc_ky_id=n.buoc_ky_id
            WHERE a.id=? AND a.phien_ban_adapter=? AND n.duoc_chon=1
            """,
                        (r, n) -> new Receipt(uuid(r.getString(1)), uuid(r.getString(2)), uuid(r.getString(3)),
                                r.getString(4), r.getString(5), r.getString(6), r.getString(7), r.getString(8),
                                r.getObject(9, OffsetDateTime.class).toInstant(), r.getString(10)),
                        work, ADAPTER)
                .stream().findFirst();
    }

    public void recordReceipt(WorkRow w, UUID lease, long provider, Receipt receipt) {
        recordReceipt(w, lease, provider, receipt, "SHCN-PP-03-v1");
    }

    public void recordRecoveredReceipt(WorkRow w, UUID lease, long provider, Receipt receipt) {
        recordReceipt(w, lease, provider, receipt, "SHCN-PP-03-recovered-v1");
    }

    private void recordReceipt(WorkRow w, UUID lease, long provider, Receipt receipt, String contract) {
        tx();
        owned(w.id(), lease, false);
        if (findReceipt(w.id()).isPresent())
            throw conflict("SIGNING_NOT_READY");
        jdbc.update(
                """
            INSERT dbo.bien_nhan_ky(yeu_cau_ky_id,buoc_ky_id,lan_goi_id,he_thong_cung_cap_id,chu_ky_ben_ngoai_id,van_ban_ben_ngoai_id,
                chung_thu_id,so_seri_chung_thu,ten_nguoi_ky,email_nguoi_ky,sha256_van_ban,sha256_pdf_da_ky,trang_thai_chu_ky_phia_ca,
                duoc_chon,thoi_diem_ky,thoi_diem_tiep_nhan,phien_ban_hop_dong)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,1,?,SYSDATETIMEOFFSET(),?)
            """,
                w.requestId(), w.stepId(), w.id(), provider, receipt.id().toString(),
                receipt.document().toString(), receipt.certificate().toString(), receipt.certificateSerial(),
                receipt.signerName(), receipt.signerEmail(), receipt.documentHash(), receipt.signedPdfHash(),
                receipt.status(), receipt.signedAt().atOffset(ZoneOffset.UTC), contract);
        jdbc.update(
                "UPDATE dbo.lan_goi_dich_vu_ky SET giai_doan_xu_ly=N'download',ket_luan=N'receipt',chu_ky_ca_phan_hoi_id=?,sha256_pdf_phan_hoi=?,co_the_da_thay_doi_ben_ngoai=0 WHERE id=?",
                receipt.id().toString(), receipt.signedPdfHash(), w.id());
    }

    public void recordError(WorkRow w, UUID lease, String phase, String code, boolean uncertain) {
        tx();
        owned(w.id(), lease, false);
        jdbc.update(
                "UPDATE dbo.lan_goi_dich_vu_ky SET giai_doan_xu_ly=?,ket_luan=?,ma_loi=?,co_the_da_thay_doi_ben_ngoai=?,lease_den=NULL WHERE id=?",
                uncertain ? "unknown" : phase, uncertain ? "unknown" : "rejected", code, uncertain, w.id());
        changed(jdbc.update(
                "UPDATE dbo.yeu_cau_ky SET trang_thai=?,ma_loi_gan_nhat=?,thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND phien_ban_adapter=?",
                uncertain ? "unknown" : ("failed".equals(phase) ? "prepared" : "failed"), code, w.requestId(),
                ADAPTER));
        changed(jdbc.update(
                "UPDATE dbo.buoc_ky SET trang_thai=?,thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND yeu_cau_ky_id=?",
                uncertain ? "unknown" : ("failed".equals(phase) ? "waiting" : "failed"), w.stepId(),
                w.requestId()));
    }

    public boolean safePreDispatch(WorkRow w) {
        tx();
        return "failed".equals(w.phase()) && !w.externalMayHaveChanged() && w.error() != null
                && Set.of("CA_CERTIFICATE_SELECTION_REQUIRED", "CA_CERTIFICATE_NOT_READY", "CA_BINDING_INVALID",
                        "CA_NOT_CONFIGURED", "SIGNING_AUTHORIZATION_REVOKED").contains(w.error())
                && findReceipt(w.id()).isEmpty();
    }

    public boolean canReconcile(WorkRow w) {
        tx();
        if (!Set.of("failed", "unknown", "download", "storage").contains(w.phase()))
            return false;
        Long idle = jdbc.queryForObject(
                "SELECT COUNT_BIG(*) FROM dbo.lan_goi_dich_vu_ky WHERE id=? AND phien_ban_adapter=? AND (lease_den IS NULL OR lease_den<=SYSDATETIMEOFFSET())",
                Long.class, w.id(), ADAPTER);
        return Objects.equals(idle, 1L) && (findReceipt(w.id()).isPresent() || safePreDispatch(w)
                || w.externalMayHaveChanged() && lockRequest(w.requestId()).externalId() != null);
    }

    public void releaseForNewConsent(long root, byte[] version, WorkRow w) {
        tx();
        if (!canReconcile(w) || !safePreDispatch(w))
            throw conflict("RECONCILIATION_UNAVAILABLE");
        jdbc.update(
                "UPDATE dbo.lan_goi_dich_vu_ky SET giai_doan_xu_ly=N'awaiting_consent',lease_den=NULL,lease_token=NULL WHERE id=?",
                w.id());
        jdbc.update(
                "UPDATE dbo.buoc_ky SET trang_thai=N'waiting',nguoi_dung_noi_bo_id=NULL,email_nguoi_ky=NULL,ten_nguoi_ky=NULL,chung_thu_id=NULL,so_seri_chung_thu=NULL,nguoi_dung_ca_id=NULL,lan_kiem_tra_chung_thu_id=NULL,thoi_diem_kiem_tra_chung_thu=NULL,so_trang=NULL,toa_do_x=NULL,toa_do_y=NULL,chieu_rong=NULL,chieu_cao=NULL,thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND yeu_cau_ky_id=?",
                w.stepId(), w.requestId());
        jdbc.update(
                "UPDATE dbo.yeu_cau_ky SET trang_thai=N'prepared',ma_loi_gan_nhat=NULL,thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND phien_ban_adapter=?",
                w.requestId(), ADAPTER);
        touch(root, version);
    }

    public void resumePostReceipt(long root, byte[] version, WorkRow w) {
        tx();
        if (!canReconcile(w) || findReceipt(w.id()).isEmpty())
            throw conflict("RECONCILIATION_UNAVAILABLE");
        jdbc.update(
                "UPDATE dbo.lan_goi_dich_vu_ky SET giai_doan_xu_ly=N'download',ket_luan=N'queued',ma_loi=NULL,co_the_da_thay_doi_ben_ngoai=0,lease_token=NULL,lease_den=NULL WHERE id=?",
                w.id());
        jdbc.update(
                "UPDATE dbo.yeu_cau_ky SET trang_thai=N'queued',ma_loi_gan_nhat=NULL,thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND phien_ban_adapter=?",
                w.requestId(), ADAPTER);
        jdbc.update(
                "UPDATE dbo.buoc_ky SET trang_thai=N'queued',thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND yeu_cau_ky_id=?",
                w.stepId(), w.requestId());
        touch(root, version);
    }

    public void resumeUnknown(long notice, byte[] version, WorkRow w) {
        tx();
        if (!canReconcile(w) || !w.externalMayHaveChanged() || lockRequest(w.requestId()).externalId() == null)
            throw conflict("RECONCILIATION_UNAVAILABLE");
        jdbc.update(
                "UPDATE dbo.lan_goi_dich_vu_ky SET giai_doan_xu_ly=N'reconcile',lease_token=NULL,lease_den=NULL WHERE id=?",
                w.id());
        jdbc.update(
                "UPDATE dbo.yeu_cau_ky SET trang_thai=N'queued',thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND phien_ban_adapter=?",
                w.requestId(), ADAPTER);
        jdbc.update(
                "UPDATE dbo.buoc_ky SET trang_thai=N'queued',thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND yeu_cau_ky_id=?",
                w.stepId(), w.requestId());
        touch(notice, version);
    }

    private void touch(long notice, byte[] version) {
        tx();
        changed(jdbc.update(
                "UPDATE shcn.shcn_thong_bao_dot SET ngay_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND phien_ban_ghi=? AND trang_thai='CHO_PHO_PHONG_DUYET_KY'",
                notice, version));
        changed(jdbc.update(
                "UPDATE shcn.shcn_dot_sinh_hoat SET ngay_cap_nhat=SYSDATETIMEOFFSET() WHERE id=(SELECT ma_dot FROM shcn.shcn_thong_bao_dot WHERE id=?) AND trang_thai='CHO_PHO_PHONG_DUYET_KY'",
                notice));
    }

    public void review(long version, long user, String result, String reason) {
        tx();
        jdbc.update(
                "INSERT dbo.ghi_nhan_xem_van_ban(phien_ban_van_ban_id,nguoi_nhan_xet_id,loai_nhan_xet,ket_qua_nhan_xet,ghi_chu,thoi_diem_nhan_xet) VALUES(?,?,N'PHO_PHONG_CTSV',?,?,SYSDATETIMEOFFSET())",
                version, user, result, reason);
    }

    public void audit(long user, String action, long notice, String reason) {
        tx();
        jdbc.update(
                "INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,ly_do,thoi_diem_tao) VALUES(?,N'user',?,?,N'shcn_thong_bao_dot',?,?,SYSDATETIMEOFFSET())",
                UUID.randomUUID().toString(), user, action, Long.toString(notice), reason);
    }

    public void returnNotice(NoticeRow notice, long request, long user, String account, String reason) {
        tx();
        changed(jdbc.update(
                "UPDATE dbo.yeu_cau_ky SET trang_thai=N'cancelled',thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND phien_ban_adapter=? AND trang_thai=N'prepared'",
                request, ADAPTER));
        jdbc.update(
                "UPDATE dbo.buoc_ky SET trang_thai=N'cancelled',thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE yeu_cau_ky_id=? AND trang_thai=N'waiting'",
                request);
        review(notice.documentVersion(), user, "returned", reason);
        changed(jdbc.update(
                "UPDATE shcn.shcn_thong_bao_dot SET trang_thai='BI_TRA_LAI',ma_nguoi_duyet_ky=?,ngay_duyet_ky=SYSDATETIMEOFFSET(),ly_do_tra_lai=?,ngay_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND ma_dot=? AND phien_ban_ghi=? AND trang_thai='CHO_PHO_PHONG_DUYET_KY'",
                account, reason, notice.id(), notice.dot(), notice.version()));
        changed(jdbc.update(
                "UPDATE shcn.shcn_dot_sinh_hoat SET trang_thai='BI_TRA_LAI',ngay_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND trang_thai='CHO_PHO_PHONG_DUYET_KY' AND ngay_phat_hanh IS NULL",
                notice.dot()));
        audit(user, "PHO_PHONG_TRA_LAI_THONG_BAO", notice.id(), reason);
    }

    public void completeSigning(WorkRow w, UUID lease, long notice, long dot, long file, String signedHash) {
        tx();
        owned(w.id(), lease, true);
        Long receipt = jdbc.queryForObject(
                "SELECT id FROM dbo.bien_nhan_ky WITH(HOLDLOCK) WHERE lan_goi_id=? AND yeu_cau_ky_id=? AND buoc_ky_id=? AND duoc_chon=1 AND sha256_pdf_da_ky=?",
                Long.class, w.id(), w.requestId(), w.stepId(), signedHash);
        var checks = jdbc.query(
                """
            SELECT TOP(1) c.id FROM dbo.lan_kiem_tra_tep c WITH(HOLDLOCK)
            JOIN dbo.tep_dinh_kem f WITH(HOLDLOCK) ON f.id=c.tep_dinh_kem_id
            JOIN dbo.buoc_ky s ON s.id=? AND s.yeu_cau_ky_id=? AND s.nguoi_dung_noi_bo_id=f.nguoi_so_huu_id
            JOIN dbo.luot_tai_tep u WITH(HOLDLOCK) ON u.id=? AND u.tep_id=f.id AND u.nguoi_dung_id=s.nguoi_dung_noi_bo_id
                AND u.sha256=f.sha256 COLLATE Latin1_General_100_BIN2 AND u.trang_thai='committed'
            WHERE f.id=? AND f.sha256=? AND f.trang_thai_luu_tru=N'available' AND f.thoi_diem_xoa IS NULL
                AND f.loai_tai_nguyen=N'raw' AND f.kieu_phan_phoi=N'authenticated'
                AND c.trang_thai_toan_ven=N'verified' AND c.sha256_mong_doi=f.sha256 AND c.sha256_thuc_te=f.sha256 ORDER BY c.id DESC
            """,
                (r, n) -> r.getLong(1), w.stepId(), w.requestId(), w.operation().toString(), file, signedHash);
        if (receipt == null || checks.isEmpty())
            throw conflict("FILE_NOT_READY");
        jdbc.update(
                """
            INSERT dbo.tep_ket_qua_ky(yeu_cau_ky_id,bien_nhan_ky_id,tep_dinh_kem_id,loai_tep_ket_qua,trang_thai_toan_ven,
                trang_thai_kiem_tra_chu_ky,phuong_phap_kiem_tra,lan_kiem_tra_tep_id,thoi_diem_tai_ve,thoi_diem_xac_minh)
            VALUES(?,?,?,N'final_signed_pdf',N'verified',N'cryptographic_verified',N'pdfbox-bc-sha256',?,SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET())
            """,
                w.requestId(), receipt, file, checks.getFirst());
        jdbc.update(
                "UPDATE dbo.lan_goi_dich_vu_ky SET giai_doan_xu_ly=N'completed',ket_luan=N'completed',ma_loi=NULL,tep_dau_ra_id=?,luot_luu_tep_id=?,thoi_diem_ket_thuc=SYSDATETIMEOFFSET(),lease_den=NULL WHERE id=?",
                file, w.operation().toString(), w.id());
        changed(jdbc.update(
                "UPDATE dbo.buoc_ky SET trang_thai=N'completed',thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND yeu_cau_ky_id=?",
                w.stepId(), w.requestId()));
        changed(jdbc.update(
                "UPDATE dbo.yeu_cau_ky SET trang_thai=N'completed',ma_loi_gan_nhat=NULL,thoi_diem_hoan_tat=SYSDATETIMEOFFSET(),thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND phien_ban_adapter=?",
                w.requestId(), ADAPTER));
        var signer = singleStep(w.requestId());
        var document = lockRequest(w.requestId());
        review(document.versionId(), signer.userId(), "approved", null);
        changed(jdbc.update(
                "UPDATE shcn.shcn_thong_bao_dot SET trang_thai='DA_DUYET_KY',ma_nguoi_duyet_ky=?,ngay_duyet_ky=SYSDATETIMEOFFSET(),ngay_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND ma_dot=? AND trang_thai='CHO_PHO_PHONG_DUYET_KY'",
                w.principal().accountId().toString(), notice, dot));
        changed(jdbc.update(
                "UPDATE shcn.shcn_dot_sinh_hoat SET trang_thai='DA_DUYET_KY',ngay_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND trang_thai='CHO_PHO_PHONG_DUYET_KY' AND ngay_phat_hanh IS NULL",
                dot));
        audit(signer.userId(), "PHO_PHONG_KY_THONG_BAO_HOAN_TAT", notice, null);
    }

    public List<LichSuDTO> history(long root) {
        tx();
        return jdbc.query(
                "SELECT id,hanh_dong,ly_do,thoi_diem_tao FROM dbo.nhat_ky_thao_tac WHERE loai_doi_tuong=N'shcn_thong_bao_dot' AND doi_tuong_id=? ORDER BY id DESC",
                (r, n) -> new LichSuDTO(Long.toString(r.getLong(1)), r.getString(2), r.getString(3),
                        r.getObject(4, OffsetDateTime.class).toInstant().toString()),
                Long.toString(root));
    }
}
