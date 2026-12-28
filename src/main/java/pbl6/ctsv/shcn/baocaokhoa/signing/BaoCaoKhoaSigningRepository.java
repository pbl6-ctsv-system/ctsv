package pbl6.ctsv.shcn.baocaokhoa.signing;

import java.math.BigDecimal;
import java.sql.*;
import java.time.*;
import pbl6.ctsv.shcn.shared.access.ShcnRecommendationAccess;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.ca.CaProviderDtos.*;
import pbl6.ctsv.shcn.baocaokhoa.exception.BaoCaoKhoaFailure;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions.*;

/** Adapter-owned SQL ledger with short transactions, fencing and immutable verified artifacts. */
public class BaoCaoKhoaSigningRepository {
    private final pbl6.ctsv.shcn.shared.access.ShcnFacultyAccess facultyAccess;
    public static final String ADAPTER = "ctsv-shcn-bc-khoa-v1", DOCUMENT_TYPE = "SHCN_BAO_CAO_KHOA";

    public record Link(long report) {
    }

    public record RequestRow(long id, long versionId, long providerId, String mode, UUID externalId,
            UUID categoryId, String state, String error) {
    }

    public record DocVersionRow(long id, String title, long inputFileId, String inputHash, String dataHash,
            String state) {
    }

    public record StepRow(long id, int order, Long userId, UUID caUser, String name, String email,
            UUID certificate, String serial, CaPdfPreflight.Box box, String state) {
    }

    public record WorkRow(long id, long requestId, long stepId, UUID operation, long inputFileId,
            String inputHash, String phase, boolean externalMayHaveChanged, UUID lease,
            OffsetDateTime leaseUntil, AuthAccess.Principal principal, String error) {
    }

    private final JdbcTemplate jdbc;
    private final ShcnRecommendationAccess recommendations;

    public BaoCaoKhoaSigningRepository(JdbcTemplate jdbc, ShcnRecommendationAccess recommendations,
            pbl6.ctsv.shcn.shared.access.ShcnFacultyAccess facultyAccess) {
        this.facultyAccess = facultyAccess;
        this.jdbc = jdbc;
        this.recommendations = recommendations;
    }

    private void tx() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Faculty signing requires a local transaction");
    }

    private static BaoCaoKhoaFailure conflict(String code) {
        return new BaoCaoKhoaFailure(409, code);
    }

    private static void changed(int count) {
        if (count != 1)
            throw conflict("SIGNING_NOT_READY");
    }

    private static UUID uuid(String value) {
        return value == null ? null : UUID.fromString(value);
    }

    public Optional<Link> link(long id) {
        tx();
        return jdbc
                .query("SELECT id FROM shcn.shcn_bao_cao_khoa WHERE id=?", (r, n) -> new Link(r.getLong(1)), id)
                .stream().findFirst();
    }

    public Optional<Link> linkByRequest(long request) {
        tx();
        return jdbc.query("""
            SELECT b.id FROM dbo.yeu_cau_ky q
            JOIN dbo.phien_ban_van_ban p ON p.id=q.phien_ban_van_ban_id
            JOIN dbo.van_ban v ON v.id=p.van_ban_id AND v.ma_phan_he=N'SHCN' AND v.loai_van_ban=?
            JOIN shcn.shcn_bao_cao_khoa b ON b.ma_ho_so_tai_lieu=CONVERT(varchar(36),v.ma_van_ban)
            WHERE q.id=? AND q.phien_ban_adapter=?
            """, (r, n) -> new Link(r.getLong(1)), DOCUMENT_TYPE, request, ADAPTER).stream().findFirst();
    }

    private static RequestRow request(ResultSet r) throws SQLException {
        return new RequestRow(r.getLong(1), r.getLong(2), r.getLong(3), r.getString(4), uuid(r.getString(5)),
                uuid(r.getString(6)), r.getString(7), r.getString(8));
    }

    private static final String REQUEST_COLUMNS = "id,phien_ban_van_ban_id,he_thong_cung_cap_id,che_do_thuc_hien,van_ban_ben_ngoai_id,danh_muc_ca_id,trang_thai,ma_loi_gan_nhat";

    public Optional<RequestRow> requestByVersion(long version) {
        tx();
        var rows = jdbc.query("SELECT " + REQUEST_COLUMNS
                + " FROM dbo.yeu_cau_ky WITH(UPDLOCK,HOLDLOCK) WHERE phien_ban_van_ban_id=? AND phien_ban_adapter=?",
                (r, n) -> request(r), version, ADAPTER);
        if (rows.size() > 1)
            throw conflict("SIGNING_NOT_READY");
        return rows.stream().findFirst();
    }

    public RequestRow lockRequest(long request) {
        tx();
        return jdbc
                .query("SELECT " + REQUEST_COLUMNS
                        + " FROM dbo.yeu_cau_ky WITH(UPDLOCK,HOLDLOCK) WHERE id=? AND phien_ban_adapter=?",
                        (r, n) -> request(r), request, ADAPTER)
                .stream().findFirst().orElseThrow(() -> conflict("SIGNING_NOT_READY"));
    }

    private static DocVersionRow doc(ResultSet r) throws SQLException {
        return new DocVersionRow(r.getLong(1), r.getString(2), r.getLong(3), r.getString(4), r.getString(5),
                r.getString(6));
    }

    public Optional<DocVersionRow> latestDocument(long report) {
        tx();
        return jdbc
                .query("""
            SELECT TOP(1) p.id,p.tieu_de_tai_thoi_diem_chot,p.tep_goc_id,f.sha256,p.sha256_tap_du_lieu,p.trang_thai_noi_dung
            FROM shcn.shcn_bao_cao_khoa b WITH(HOLDLOCK)
            JOIN dbo.van_ban v WITH(HOLDLOCK) ON CONVERT(varchar(36),v.ma_van_ban)=b.ma_ho_so_tai_lieu AND v.ma_phan_he=N'SHCN' AND v.loai_van_ban=?
            JOIN dbo.phien_ban_van_ban p WITH(HOLDLOCK) ON p.van_ban_id=v.id
            JOIN dbo.tep_dinh_kem f WITH(HOLDLOCK) ON f.id=p.tep_goc_id
            WHERE b.id=? ORDER BY p.so_phien_ban DESC,p.id DESC
            """,
                        (r, n) -> doc(r), DOCUMENT_TYPE, report)
                .stream().findFirst();
    }

    public DocVersionRow docVersion(long version) {
        tx();
        return jdbc
                .query("""
            SELECT p.id,p.tieu_de_tai_thoi_diem_chot,p.tep_goc_id,f.sha256,p.sha256_tap_du_lieu,p.trang_thai_noi_dung
            FROM dbo.phien_ban_van_ban p WITH(HOLDLOCK)
            JOIN dbo.van_ban v WITH(HOLDLOCK) ON v.id=p.van_ban_id AND v.ma_phan_he=N'SHCN' AND v.loai_van_ban=?
            JOIN dbo.tep_dinh_kem f WITH(HOLDLOCK) ON f.id=p.tep_goc_id WHERE p.id=? AND p.trang_thai_noi_dung=N'locked'
            """,
                        (r, n) -> doc(r), DOCUMENT_TYPE, version)
                .stream().findFirst().orElseThrow(() -> conflict("FILE_NOT_READY"));
    }

    public SignerProfile profile(long source, long user) {
        tx();
        var rows = jdbc.query("""
            SELECT c.ho_ten,u.dia_chi_email FROM dbo.can_bo c WITH(HOLDLOCK)
            JOIN dbo.nguoi_dung u WITH(HOLDLOCK) ON u.id=c.nguoi_dung_id AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
            WHERE c.he_thong_nguon_id=? AND c.nguoi_dung_id=? AND c.dang_hien_dien_nguon=1
            """, (r, n) -> new SignerProfile(r.getString(1), r.getString(2)), source, user);
        if (rows.size() != 1)
            throw conflict("SIGNING_NOT_READY");
        return rows.getFirst();
    }

    public Set<String> facultyScopes(pbl6.ctsv.foundation.api.FoundationAccess.Identity actor, long source,
            String role, String permission) {
        tx();
        if ("shcn_truong_khoa".equals(role))
            return facultyAccess.reportScopes(actor.userId());
        if (!"shcn_thu_ky_khoa".equals(role) || !Set.of("shcn.baoCaoKhoa.read", "shcn.baoCaoKhoa.signThuKy")
                .contains(Objects.requireNonNullElse(permission, "")))
            return Set.of();
        return facultyAccess.secretaryScopes(actor.userId());
    }

    public List<Long> recipients(long source, String faculty, boolean head, String issuer) {
        tx();
        if (!head) {
            // Narrow to linked, active accounts. Foundation decides live grants, exceptions and switches.
            var candidates = jdbc.queryForList("""
                SELECT DISTINCT u.id FROM dbo.nguoi_dung u WITH(HOLDLOCK)
                JOIN dbo.phan_quyen_nguoi_dung p WITH(HOLDLOCK) ON p.nguoi_dung_id=u.id
                JOIN dbo.dinh_danh_dang_nhap d WITH(HOLDLOCK) ON d.nguoi_dung_id=u.id
                JOIN dbo.TaiKhoan a WITH(HOLDLOCK) ON d.ma_chu_the_dang_nhap=CONVERT(varchar(36),a.ID)
                WHERE u.dang_hoat_dong=1 AND a.TrangThai=1 AND d.ma_nha_cung_cap=?
                  AND d.thoi_diem_xac_minh IS NOT NULL AND p.ma_phan_he=N'SHCN'
                  AND p.la_grant_chuan=1 AND p.don_vi_id IS NULL
                  AND p.hieu_luc_tu<=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')
                  AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den>TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))
                ORDER BY u.id
                """, Long.class, issuer);
            return candidates.stream().filter(recommendations::allowed).toList();
        }
        var candidates = jdbc.query(
                """
            SELECT DISTINCT u.id FROM dbo.nguoi_dung u WITH(HOLDLOCK)
            JOIN dbo.can_bo cb WITH(HOLDLOCK) ON cb.nguoi_dung_id=u.id AND cb.he_thong_nguon_id=? AND cb.dang_hien_dien_nguon=1
            JOIN dbo.don_vi f WITH(HOLDLOCK) ON f.id=cb.don_vi_nguon_id AND f.he_thong_nguon_id=? AND f.dang_hien_dien_nguon=1
            JOIN dbo.dinh_danh_dang_nhap d WITH(HOLDLOCK) ON d.nguoi_dung_id=u.id AND d.ma_nha_cung_cap=? AND d.thoi_diem_xac_minh IS NOT NULL
            JOIN dbo.TaiKhoan a WITH(HOLDLOCK) ON CONVERT(varchar(36),a.ID)=d.ma_chu_the_dang_nhap AND a.TrangThai=1
            WHERE u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL AND f.ma=?
            """,
                (r, n) -> r.getLong(1), source, source, issuer, faculty);
        return candidates.stream().filter(user -> facultyAccess.reportScopes(user).contains(faculty)).toList();
    }

    public boolean facultyReader(pbl6.ctsv.foundation.api.FoundationAccess.Identity who, long source,
            String faculty) {
        return facultyScopes(who, source, "shcn_thu_ky_khoa", "shcn.baoCaoKhoa.read").contains(faculty)
                || facultyScopes(who, source, "shcn_truong_khoa", "shcn.baoCaoKhoa.read").contains(faculty);
    }

    public String staffCode(long source, long user) {
        tx();
        var rows = jdbc.query(
                "SELECT ma_cb FROM dbo.can_bo WITH(HOLDLOCK) WHERE he_thong_nguon_id=? AND nguoi_dung_id=? AND dang_hien_dien_nguon=1",
                (r, n) -> r.getString(1), source, user);
        if (rows.size() != 1 || rows.getFirst() == null || rows.getFirst().isBlank())
            throw conflict("SIGNING_NOT_READY");
        return rows.getFirst();
    }

    public List<StepRow> steps(long request) {
        tx();
        var rows = jdbc.query(
                """
            SELECT s.id,s.thu_tu_ky,s.nguoi_dung_noi_bo_id,s.nguoi_dung_ca_id,s.ten_nguoi_ky,s.email_nguoi_ky,s.chung_thu_id,s.so_seri_chung_thu,
                s.so_trang,s.toa_do_x,s.toa_do_y,s.chieu_rong,s.chieu_cao,s.trang_thai,s.vai_tro_nguoi_ky
            FROM dbo.buoc_ky s WITH(UPDLOCK,HOLDLOCK) JOIN dbo.yeu_cau_ky q ON q.id=s.yeu_cau_ky_id
            WHERE q.id=? AND q.phien_ban_adapter=? ORDER BY s.thu_tu_ky,s.id
            """,
                (r, n) -> {
                    int order = r.getInt(2);
                    if (order < 1 || order > 2
                            || !(order == 1 ? "THU_KY_KHOA" : "TRUONG_KHOA").equals(r.getString(15)))
                        throw conflict("SIGNING_NOT_READY");
                    var box = r.getObject(10) == null ? null
                            : new CaPdfPreflight.Box(r.getInt(9), r.getDouble(10), r.getDouble(11),
                                    r.getDouble(12), r.getDouble(13));
                    return new StepRow(r.getLong(1), order, r.getObject(3, Long.class), uuid(r.getString(4)),
                            r.getString(5), r.getString(6), uuid(r.getString(7)), r.getString(8), box,
                            r.getString(14));
                }, request, ADAPTER);
        if (rows.size() != 2 || rows.get(0).order() != 1 || rows.get(1).order() != 2)
            throw conflict("SIGNING_NOT_READY");
        return rows;
    }

    public StepRow step(long request, int order) {
        return steps(request).stream().filter(s -> s.order() == order).findFirst()
                .orElseThrow(() -> conflict("SIGNING_NOT_READY"));
    }

    public Optional<Long> output(long request, int order) {
        tx();
        return jdbc
                .query("""
            SELECT a.tep_dinh_kem_id FROM dbo.yeu_cau_ky q
            JOIN dbo.bien_nhan_ky n ON n.yeu_cau_ky_id=q.id AND n.duoc_chon=1
            JOIN dbo.buoc_ky s ON s.id=n.buoc_ky_id AND s.yeu_cau_ky_id=q.id AND s.thu_tu_ky=? AND s.trang_thai=N'completed'
            JOIN dbo.tep_ket_qua_ky a ON a.yeu_cau_ky_id=q.id AND a.bien_nhan_ky_id=n.id
            WHERE q.id=? AND q.phien_ban_adapter=? AND a.loai_tep_ket_qua=?
                AND a.trang_thai_toan_ven=N'verified' AND a.trang_thai_kiem_tra_chu_ky=N'cryptographic_verified'
            """,
                        (r, n) -> r.getLong(1), order, request, ADAPTER,
                        order == 1 ? "step_signed_pdf" : "final_signed_pdf")
                .stream().findFirst();
    }

    public void preview(long report, byte[] version, long user, long file, String hash, String title) {
        tx();
        String code = jdbc.queryForObject(
                "SELECT ma_ho_so_tai_lieu FROM shcn.shcn_bao_cao_khoa WITH(UPDLOCK,HOLDLOCK) WHERE id=?",
                String.class, report);
        long document;
        if (code == null) {
            code = UUID.randomUUID().toString();
            document = Objects.requireNonNull(jdbc.queryForObject(
                    "INSERT dbo.van_ban(ma_van_ban,ma_phan_he,loai_van_ban,tieu_de,nguoi_tao_id,thoi_diem_tao,thoi_diem_cap_nhat) VALUES(?,N'SHCN',?,?,?,SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET());SELECT CAST(SCOPE_IDENTITY() AS bigint)",
                    Long.class, code, DOCUMENT_TYPE, title, user));
        } else
            document = Objects.requireNonNull(jdbc.queryForObject(
                    "SELECT id FROM dbo.van_ban WITH(UPDLOCK,HOLDLOCK) WHERE CONVERT(varchar(36),ma_van_ban)=? AND ma_phan_he=N'SHCN' AND loai_van_ban=?",
                    Long.class, code, DOCUMENT_TYPE));
        int revision = Objects.requireNonNull(jdbc.queryForObject(
                "SELECT COALESCE(MAX(so_phien_ban),0)+1 FROM dbo.phien_ban_van_ban WITH(UPDLOCK,HOLDLOCK) WHERE van_ban_id=?",
                Integer.class, document));
        jdbc.update(
                "INSERT dbo.phien_ban_van_ban(van_ban_id,so_phien_ban,tieu_de_tai_thoi_diem_chot,tep_goc_id,ma_tham_chieu_nghiep_vu,sha256_tap_du_lieu,trang_thai_noi_dung,nguoi_tao_id,thoi_diem_tao) VALUES(?,?,?,?,?,?,N'draft',?,SYSDATETIMEOFFSET())",
                document, revision, title, file, "bao-cao-khoa:" + report, hash, user);
        changed(jdbc.update(
                "UPDATE shcn.shcn_bao_cao_khoa SET ma_ho_so_tai_lieu=?,ngay_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND phien_ban_ghi=? AND trang_thai='DANG_SOAN'",
                code, report, version));
    }

    public long prepare(DocVersionRow doc, long user, ResolvedPlan first) {
        tx();
        if (!Objects.equals(jdbc.queryForObject(
                "SELECT COUNT_BIG(*) FROM dbo.he_thong_ngoai WITH(HOLDLOCK) WHERE id=? AND dang_hoat_dong=1",
                Long.class, first.providerId()), 1L))
            throw new BaoCaoKhoaFailure(503, "SIGNING_CONFIGURATION_REQUIRED");
        changed(jdbc.update(
                "UPDATE dbo.phien_ban_van_ban SET trang_thai_noi_dung=N'locked',nguoi_chot_id=?,thoi_diem_chot=SYSDATETIMEOFFSET() WHERE id=? AND thoi_diem_chot IS NULL",
                user, doc.id()));
        long request = Objects.requireNonNull(jdbc.queryForObject(
                """
            INSERT dbo.yeu_cau_ky(ma_yeu_cau,phien_ban_van_ban_id,he_thong_cung_cap_id,danh_muc_ca_id,phien_ban_adapter,che_do_thuc_hien,trang_thai,nguoi_yeu_cau_id,thoi_diem_yeu_cau,thoi_diem_tao,thoi_diem_cap_nhat)
            VALUES(?,?,?,?,?,?,N'prepared',?,SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET());SELECT CAST(SCOPE_IDENTITY() AS bigint)
            """,
                Long.class, UUID.randomUUID().toString(), doc.id(), first.providerId(),
                first.categoryId().toString(), ADAPTER, first.mode(), user));
        jdbc.update(
                "INSERT dbo.buoc_ky(yeu_cau_ky_id,thu_tu_ky,vai_tro_nguoi_ky,nguoi_dung_noi_bo_id,ten_nguoi_ky,email_nguoi_ky,trang_thai,thoi_diem_tao,thoi_diem_cap_nhat) VALUES(?,1,N'THU_KY_KHOA',?,?,?,N'waiting',SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET())",
                request, user, first.signerDisplayName(), first.signerEmail());
        jdbc.update(
                "INSERT dbo.buoc_ky(yeu_cau_ky_id,thu_tu_ky,vai_tro_nguoi_ky,trang_thai,thoi_diem_tao,thoi_diem_cap_nhat) VALUES(?,2,N'TRUONG_KHOA',N'pending',SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET())",
                request);
        return request;
    }

    public void enqueue(long report, byte[] version, RequestRow request, StepRow step, long user, String staff,
            ResolvedPlan plan, CaPdfPreflight.Box box, AuthAccess.Principal principal, long input,
            String hash) {
        tx();
        changed(jdbc.update(
                """
            UPDATE dbo.buoc_ky SET nguoi_dung_noi_bo_id=?,ten_nguoi_ky=?,email_nguoi_ky=?,so_trang=?,toa_do_x=?,toa_do_y=?,chieu_rong=?,chieu_cao=?,trang_thai=N'queued',thoi_diem_cap_nhat=SYSDATETIMEOFFSET()
            WHERE id=? AND yeu_cau_ky_id=? AND (nguoi_dung_noi_bo_id IS NULL OR nguoi_dung_noi_bo_id=?) AND trang_thai IN(N'waiting',N'pending')
            """,
                user, plan.signerDisplayName(), plan.signerEmail(), box.page(), BigDecimal.valueOf(box.x()),
                BigDecimal.valueOf(box.y()), BigDecimal.valueOf(box.width()), BigDecimal.valueOf(box.height()),
                step.id(), request.id(), user));
        changed(jdbc.update(
                "UPDATE dbo.yeu_cau_ky SET trang_thai=N'queued',ma_loi_gan_nhat=NULL,thoi_diem_bat_dau=COALESCE(thoi_diem_bat_dau,SYSDATETIMEOFFSET()),thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND phien_ban_adapter=? AND trang_thai=N'prepared'",
                request.id(), ADAPTER));
        UUID operation = UUID.randomUUID();
        jdbc.update(
                "INSERT dbo.uy_quyen_ky(buoc_ky_id,loai_uy_quyen,email_nguoi_duoc_uy_quyen_ky,tham_chieu_minh_chung,trang_thai,thoi_diem_uy_quyen,nguoi_ghi_nhan_id,thoi_diem_ghi_nhan) VALUES(?,N'self',?,?,N'active',SYSDATETIMEOFFSET(),?,SYSDATETIMEOFFSET())",
                step.id(), plan.signerEmail(), "SHCN-BCK-02:" + operation + ":" + hash, user);
        jdbc.update(
                """
            INSERT dbo.lan_goi_dich_vu_ky(yeu_cau_ky_id,buoc_ky_id,loai_thao_tac,so_thu_tu_lan_goi,ma_lien_ket_yeu_cau,sha256_dau_vao_du_kien,ket_luan,co_the_da_thay_doi_ben_ngoai,thoi_diem_bat_dau,phien_ban_adapter,tep_dau_vao_id,giai_doan_xu_ly,nha_phat_hanh_auth,chu_the_auth,phien_ban_auth)
            SELECT ?,?,N'sign',COALESCE(MAX(so_thu_tu_lan_goi),0)+1,?,?,N'queued',0,SYSDATETIMEOFFSET(),?,?,N'queued',?,?,?
            FROM dbo.lan_goi_dich_vu_ky WITH(UPDLOCK,HOLDLOCK) WHERE yeu_cau_ky_id=?
            """,
                request.id(), step.id(), operation.toString(), hash, ADAPTER, input, principal.issuer(),
                principal.accountId().toString(), principal.tokenVersion(), request.id());
        changed(jdbc.update(
                "UPDATE shcn.shcn_bao_cao_khoa SET trang_thai=?,ma_thu_ky_khoa=CASE WHEN ?=1 THEN ? ELSE ma_thu_ky_khoa END,ngay_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND phien_ban_ghi=? AND trang_thai=?",
                step.order() == 1 ? "CHO_THU_KY_KHOA_KY" : "CHO_TRUONG_KHOA_KY", step.order(), staff, report,
                version, step.order() == 1 ? "DANG_SOAN" : "CHO_TRUONG_KHOA_KY"));
    }

    public void recordError(WorkRow w, UUID lease, String phase, String code, boolean uncertain) {
        tx();
        owned(w.id(), lease, false);
        boolean receipt = findReceipt(w.id()).isPresent();
        String stopped = uncertain ? "unknown" : phase;
        jdbc.update(
                "UPDATE dbo.lan_goi_dich_vu_ky SET giai_doan_xu_ly=?,ket_luan=?,ma_loi=?,co_the_da_thay_doi_ben_ngoai=?,lease_den=NULL WHERE id=? AND phien_ban_adapter=?",
                stopped, uncertain ? "unknown" : "rejected", code, uncertain, w.id(), ADAPTER);
        boolean safe = !uncertain && !receipt && "failed".equals(phase);
        changed(jdbc.update(
                "UPDATE dbo.yeu_cau_ky SET trang_thai=?,ma_loi_gan_nhat=?,thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND phien_ban_adapter=?",
                uncertain ? "unknown" : safe ? "prepared" : "failed", code, w.requestId(), ADAPTER));
        changed(jdbc.update(
                "UPDATE dbo.buoc_ky SET trang_thai=?,thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND yeu_cau_ky_id=?",
                uncertain ? "unknown" : safe ? "waiting" : "failed", w.stepId(), w.requestId()));
        var link = linkByRequest(w.requestId()).orElseThrow(() -> conflict("SIGNING_NOT_READY"));
        var step = steps(w.requestId()).stream().filter(s -> s.id() == w.stepId()).findFirst()
                .orElseThrow(() -> conflict("SIGNING_NOT_READY"));
        if (safe && step.order() == 1)
            changed(jdbc.update(
                    "UPDATE shcn.shcn_bao_cao_khoa SET trang_thai='DANG_SOAN',ngay_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND trang_thai='CHO_THU_KY_KHOA_KY'",
                    link.report()));
        else
            changed(jdbc.update(
                    "UPDATE shcn.shcn_bao_cao_khoa SET ngay_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND trang_thai=?",
                    link.report(), step.order() == 1 ? "CHO_THU_KY_KHOA_KY" : "CHO_TRUONG_KHOA_KY"));
    }

    public boolean canReconcile(WorkRow w) {
        tx();
        if (!Set.of("unknown", "download", "storage").contains(w.phase()))
            return false;
        Long idle = jdbc.queryForObject(
                "SELECT COUNT_BIG(*) FROM dbo.lan_goi_dich_vu_ky WHERE id=? AND phien_ban_adapter=? AND (lease_den IS NULL OR lease_den<=SYSDATETIMEOFFSET())",
                Long.class, w.id(), ADAPTER);
        return Objects.equals(idle, 1L) && (findReceipt(w.id()).isPresent()
                || w.externalMayHaveChanged() && lockRequest(w.requestId()).externalId() != null);
    }

    public void resume(long report, byte[] version, WorkRow w) {
        tx();
        if (!canReconcile(w))
            throw conflict("RECONCILIATION_UNAVAILABLE");
        boolean receipt = findReceipt(w.id()).isPresent();
        jdbc.update(
                "UPDATE dbo.lan_goi_dich_vu_ky SET giai_doan_xu_ly=?,lease_token=NULL,lease_den=NULL WHERE id=? AND phien_ban_adapter=?",
                receipt ? "download" : "reconcile", w.id(), ADAPTER);
        changed(jdbc.update(
                "UPDATE dbo.yeu_cau_ky SET trang_thai=N'queued',ma_loi_gan_nhat=NULL,thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND phien_ban_adapter=?",
                w.requestId(), ADAPTER));
        changed(jdbc.update(
                "UPDATE dbo.buoc_ky SET trang_thai=N'queued',thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND yeu_cau_ky_id=?",
                w.stepId(), w.requestId()));
        changed(jdbc.update(
                "UPDATE shcn.shcn_bao_cao_khoa SET ngay_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND phien_ban_ghi=? AND trang_thai IN('CHO_THU_KY_KHOA_KY','CHO_TRUONG_KHOA_KY')",
                report, version));
    }

    /** Called only after CMS, revision and stored hash verification outside SQL. Never updates a verified artifact. */
    public void completeSigning(WorkRow w, UUID lease, long report, int order, long file, String signedHash,
            String staff) {
        tx();
        owned(w.id(), lease, true);
        var step = step(w.requestId(), order);
        if (step.id() != w.stepId())
            throw conflict("SIGNING_NOT_READY");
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
        if (receipt == null || checks.isEmpty() || order == 2 && output(w.requestId(), 1).isEmpty())
            throw conflict("FILE_NOT_READY");
        jdbc.update(
                """
            INSERT dbo.tep_ket_qua_ky(yeu_cau_ky_id,bien_nhan_ky_id,tep_dinh_kem_id,loai_tep_ket_qua,trang_thai_toan_ven,trang_thai_kiem_tra_chu_ky,phuong_phap_kiem_tra,lan_kiem_tra_tep_id,thoi_diem_tai_ve,thoi_diem_xac_minh)
            VALUES(?,?,?,?,N'verified',N'cryptographic_verified',N'pdfbox-bc-sha256',?,SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET())
            """,
                w.requestId(), receipt, file, order == 1 ? "step_signed_pdf" : "final_signed_pdf",
                checks.getFirst());
        changed(jdbc.update(
                "UPDATE dbo.lan_goi_dich_vu_ky SET giai_doan_xu_ly=N'completed',ket_luan=N'completed',ma_loi=NULL,tep_dau_ra_id=?,luot_luu_tep_id=?,thoi_diem_ket_thuc=SYSDATETIMEOFFSET(),lease_den=NULL WHERE id=? AND phien_ban_adapter=?",
                file, w.operation().toString(), w.id(), ADAPTER));
        changed(jdbc.update(
                "UPDATE dbo.buoc_ky SET trang_thai=N'completed',thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND yeu_cau_ky_id=?",
                w.stepId(), w.requestId()));
        changed(jdbc.update(
                "UPDATE dbo.yeu_cau_ky SET trang_thai=?,ma_loi_gan_nhat=NULL,thoi_diem_hoan_tat=CASE WHEN ?=2 THEN SYSDATETIMEOFFSET() ELSE NULL END,thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND phien_ban_adapter=?",
                order == 1 ? "prepared" : "completed", order, w.requestId(), ADAPTER));
        changed(jdbc.update(
                "UPDATE shcn.shcn_bao_cao_khoa SET trang_thai=?,ma_truong_khoa=CASE WHEN ?=2 THEN ? ELSE NULL END,ngay_gui_ctsv=CASE WHEN ?=2 THEN SYSDATETIMEOFFSET() ELSE NULL END,ngay_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND trang_thai=?",
                order == 1 ? "CHO_TRUONG_KHOA_KY" : "HOAN_TAT_DA_GUI_CTSV", order, staff, order, report,
                order == 1 ? "CHO_THU_KY_KHOA_KY" : "CHO_TRUONG_KHOA_KY"));
        audit(step.userId(), order == 1 ? "THU_KY_KHOA_KY_BAO_CAO" : "TRUONG_KHOA_KY_BAO_CAO_GUI_CTSV", report);
    }

    public void audit(long user, String action, long report) {
        tx();
        jdbc.update(
                "INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,thoi_diem_tao) VALUES(?,N'user',?,?,N'shcn_bao_cao_khoa',?,SYSDATETIMEOFFSET())",
                UUID.randomUUID().toString(), user, action, Long.toString(report));
    }

    public boolean ownsFile(long file) {
        tx();
        return Boolean.TRUE.equals(jdbc.queryForObject(
                """
            SELECT CASE WHEN EXISTS(SELECT 1 FROM dbo.phien_ban_van_ban p JOIN dbo.van_ban v ON v.id=p.van_ban_id
                WHERE v.ma_phan_he=N'SHCN' AND v.loai_van_ban=? AND p.tep_goc_id=?)
            OR EXISTS(SELECT 1 FROM dbo.tep_ket_qua_ky a JOIN dbo.yeu_cau_ky q ON q.id=a.yeu_cau_ky_id
                WHERE q.phien_ban_adapter=? AND a.tep_dinh_kem_id=?) THEN 1 ELSE 0 END
            """,
                Boolean.class, DOCUMENT_TYPE, file, ADAPTER, file));
    }

    public List<Link> fileLinks(long file) {
        tx();
        return jdbc.query(
                """
            SELECT DISTINCT b.id FROM shcn.shcn_bao_cao_khoa b
            JOIN dbo.van_ban v ON CONVERT(varchar(36),v.ma_van_ban)=b.ma_ho_so_tai_lieu AND v.ma_phan_he=N'SHCN' AND v.loai_van_ban=?
            JOIN dbo.phien_ban_van_ban p ON p.van_ban_id=v.id
            WHERE p.tep_goc_id=? OR EXISTS(SELECT 1 FROM dbo.yeu_cau_ky q
                JOIN dbo.tep_ket_qua_ky a ON a.yeu_cau_ky_id=q.id AND a.trang_thai_toan_ven=N'verified' AND a.trang_thai_kiem_tra_chu_ky=N'cryptographic_verified'
                WHERE q.phien_ban_van_ban_id=p.id AND q.phien_ban_adapter=? AND a.tep_dinh_kem_id=?)
            """,
                (r, n) -> new Link(r.getLong(1)), DOCUMENT_TYPE, file, ADAPTER, file);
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
                "UPDATE dbo.yeu_cau_ky SET van_ban_ben_ngoai_id=?,thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=? AND phien_ban_adapter=? AND (van_ban_ben_ngoai_id IS NULL OR van_ban_ben_ngoai_id=?)",
                external.toString(), w.requestId(), ADAPTER, external.toString()));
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
        recordReceipt(w, lease, provider, receipt, "SHCN-BCK-02-v1");
    }

    public void recordRecoveredReceipt(WorkRow w, UUID lease, long provider, Receipt receipt) {
        recordReceipt(w, lease, provider, receipt, "SHCN-BCK-02-recovered-v1");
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
}
