package pbl6.ctsv.shcn.thongbaodot.repository;

import jakarta.persistence.EntityManager;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.thongbaodot.entity.ThongBaoDot;
import pbl6.ctsv.shcn.thongbaodot.dto.ThongBaoDotDtos.Notice;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions.PreparedPlan;
import pbl6.ctsv.shcn.shared.signing.ShcnSigningFailure;
import static pbl6.ctsv.shcn.thongbaodot.exception.ThongBaoDotFailure.*;
import pbl6.ctsv.shcn.thongbaodot.exception.ThongBaoDotFailure;

/** SQL locks/CAS and Shared Document/Signing DML only; never file or CA network I/O. */
public class ThongBaoDotRepository {
    public static final String DOCUMENT_TYPE = "SHCN_THONG_BAO_DOT", ADAPTER = "ctsv-shcn-pp-tb-v1";

    public record Stored(ThongBaoDot root, long documentVersion, long file, String hash, int noticePages,
            int documentRevision) {
        public Notice dto(String currentHash) {
            return new Notice(root.getId().toString(), root.getPhienBan(), root.getTrangThai(),
                    root.getMaHoSoTaiLieu(), Long.toString(file), noticePages, null, !hash.equals(currentHash),
                    root.getLyDoTraLai(), Base64.getEncoder().encodeToString(root.getPhienBanGhi()),
                    documentRevision);
        }
    }

    private final EntityManager em;
    private final JdbcTemplate jdbc;

    public ThongBaoDotRepository(EntityManager em, JdbcTemplate jdbc) {
        this.em = em;
        this.jdbc = jdbc;
    }

    private void tx() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("SHCN notice repository requires transaction");
        em.flush();
    }

    public List<Stored> list(long dot) {
        tx();
        return em
                .createQuery("select t from ThongBaoDot t where t.maDot=:dot order by t.phienBan desc",
                        ThongBaoDot.class)
                .setParameter("dot", dot).getResultList().stream().map(this::document).toList();
    }

    private Stored document(ThongBaoDot root) {
        var rows = jdbc.query(
                """
   SELECT TOP(1) p.id,p.tep_goc_id,p.sha256_tap_du_lieu,p.ma_tham_chieu_nghiep_vu,p.so_phien_ban
   FROM dbo.van_ban v WITH(HOLDLOCK) JOIN dbo.phien_ban_van_ban p WITH(HOLDLOCK) ON p.van_ban_id=v.id
   WHERE CONVERT(varchar(36),v.ma_van_ban)=? AND v.ma_phan_he=N'SHCN' AND v.loai_van_ban=?
   ORDER BY p.so_phien_ban DESC,p.id DESC
   """,
                (r, n) -> {
                    String prefix = "dot:" + root.getMaDot() + ":v:" + root.getPhienBan() + ":p:",
                            metadata = r.getString(4);
                    if (metadata == null || !metadata.startsWith(prefix))
                        throw new IllegalStateException("Invalid SHCN notice metadata");
                    int pages = Integer.parseInt(metadata.substring(prefix.length()));
                    if (pages < 1)
                        throw new IllegalStateException("Invalid SHCN notice page count");
                    return new Stored(root, r.getLong(1), r.getLong(2), r.getString(3), pages, r.getInt(5));
                }, root.getMaHoSoTaiLieu(), DOCUMENT_TYPE);
        if (rows.size() != 1)
            throw new IllegalStateException("Missing SHCN notice document");
        return rows.getFirst();
    }

    public Stored find(long dot, long id) {
        return list(dot).stream().filter(r -> r.root().getId() == id).findFirst()
                .orElseThrow(() -> new ThongBaoDotFailure(404, "NOT_FOUND"));
    }

    public Stored save(long dot, String title, String account, long user, long file, String hash, int pages,
            OffsetDateTime now) {
        tx();
        var all = list(dot);
        var draft = all.stream().filter(t -> "NHAP".equals(t.root().getTrangThai())).findFirst();
        int version = draft.map(t -> t.root().getPhienBan())
                .orElseGet(() -> all.stream().mapToInt(t -> t.root().getPhienBan()).max().orElse(0) + 1);
        String code = draft.map(t -> t.root().getMaHoSoTaiLieu()).orElseGet(() -> UUID.randomUUID().toString());
        long document;
        if (draft.isPresent())
            document = Objects.requireNonNull(jdbc.queryForObject(
                    "SELECT id FROM dbo.van_ban WITH(UPDLOCK,HOLDLOCK) WHERE CONVERT(varchar(36),ma_van_ban)=? AND ma_phan_he=N'SHCN' AND loai_van_ban=?",
                    Long.class, code, DOCUMENT_TYPE));
        else
            document = Objects.requireNonNull(jdbc.queryForObject(
                    "INSERT dbo.van_ban(ma_van_ban,ma_phan_he,loai_van_ban,tieu_de,nguoi_tao_id,thoi_diem_tao,thoi_diem_cap_nhat) VALUES(?,N'SHCN',?,?,?,?,?); SELECT CAST(SCOPE_IDENTITY() AS bigint)",
                    Long.class, code, DOCUMENT_TYPE, title, user, now, now));
        int revision = Objects.requireNonNull(jdbc.queryForObject(
                "SELECT COALESCE(MAX(so_phien_ban),0)+1 FROM dbo.phien_ban_van_ban WITH(UPDLOCK,HOLDLOCK) WHERE van_ban_id=?",
                Integer.class, document));
        jdbc.update(
                """
   INSERT dbo.phien_ban_van_ban(van_ban_id,so_phien_ban,tieu_de_tai_thoi_diem_chot,tep_goc_id,ma_tham_chieu_nghiep_vu,lan_sua_doi_nghiep_vu,sha256_tap_du_lieu,trang_thai_noi_dung,nguoi_tao_id,thoi_diem_tao)
   VALUES(?,?,?,?,?,?,?,N'draft',?,?)
   """,
                document, revision, title, file, "dot:" + dot + ":v:" + version + ":p:" + pages, version, hash,
                user, now);
        long id;
        if (draft.isPresent()) {
            var root = draft.get().root();
            id = root.getId();
            changed(jdbc.update(
                    "UPDATE shcn.shcn_thong_bao_dot SET ngay_cap_nhat=? WHERE id=? AND phien_ban_ghi=? AND trang_thai='NHAP'",
                    now, id, root.getPhienBanGhi()));
        } else {
            var root = ThongBaoDot.draft(dot, version, code, account, now);
            em.persist(root);
            em.flush();
            id = root.getId();
        }
        changed(jdbc.update(
                "UPDATE shcn.shcn_dot_sinh_hoat SET ngay_cap_nhat=? WHERE id=? AND trang_thai IN('NHAP','BI_TRA_LAI')",
                now, dot));
        em.clear();
        return find(dot, id);
    }

    public void submit(long dot, Stored stored, byte[] version, long user, PreparedPlan plan,
            OffsetDateTime now) {
        tx();
        if (jdbc.queryForObject(
                "SELECT COUNT_BIG(*) FROM dbo.he_thong_ngoai WITH(HOLDLOCK) WHERE id=? AND dang_hoat_dong=1",
                Long.class, plan.providerId()) != 1L)
            throw new ShcnSigningFailure(503, "SIGNING_CONFIGURATION_REQUIRED");
        changed(jdbc.update(
                "UPDATE dbo.phien_ban_van_ban SET trang_thai_noi_dung=N'locked',nguoi_chot_id=?,thoi_diem_chot=? WHERE id=? AND thoi_diem_chot IS NULL",
                user, now, stored.documentVersion()));
        long request = Objects.requireNonNull(jdbc.queryForObject(
                """
   INSERT dbo.yeu_cau_ky(ma_yeu_cau,phien_ban_van_ban_id,he_thong_cung_cap_id,danh_muc_ca_id,phien_ban_adapter,che_do_thuc_hien,trang_thai,nguoi_yeu_cau_id,thoi_diem_yeu_cau,thoi_diem_tao,thoi_diem_cap_nhat)
   VALUES(?,?,?,?,?,?,N'prepared',?,?,?,?);SELECT CAST(SCOPE_IDENTITY() AS bigint)
   """,
                Long.class, UUID.randomUUID().toString(), stored.documentVersion(), plan.providerId(),
                plan.categoryId().toString(), ADAPTER, plan.mode(), user, now, now, now));
        jdbc.update(
                "INSERT dbo.buoc_ky(yeu_cau_ky_id,thu_tu_ky,vai_tro_nguoi_ky,so_trang,trang_thai,thoi_diem_tao,thoi_diem_cap_nhat) VALUES(?,1,N'PHO_PHONG_CTSV',?,N'waiting',?,?)",
                request, stored.noticePages(), now, now);
        changed(jdbc.update(
                "UPDATE shcn.shcn_thong_bao_dot SET trang_thai='CHO_PHO_PHONG_DUYET_KY',ngay_trinh_ky=?,ngay_cap_nhat=? WHERE id=? AND ma_dot=? AND phien_ban_ghi=? AND trang_thai='NHAP'",
                now, now, stored.root().getId(), dot, version));
        changed(jdbc.update(
                "UPDATE shcn.shcn_dot_sinh_hoat SET trang_thai='CHO_PHO_PHONG_DUYET_KY',ngay_cap_nhat=? WHERE id=? AND trang_thai IN('NHAP','BI_TRA_LAI') AND ngay_phat_hanh IS NULL",
                now, dot));
        em.clear();
    }

    public void delete(Stored stored, byte[] version) {
        tx();
        int changed = jdbc.update(
                "DELETE shcn.shcn_thong_bao_dot WHERE id=? AND phien_ban_ghi=? AND trang_thai='NHAP'",
                stored.root().getId(), version);
        if (changed != 1)
            throw new ThongBaoDotFailure(412, "VERSION_CONFLICT");
        changed(jdbc.update(
                "UPDATE shcn.shcn_dot_sinh_hoat SET ngay_cap_nhat=SYSUTCDATETIME() WHERE id=? AND trang_thai IN('NHAP','BI_TRA_LAI')",
                stored.root().getMaDot()));
        em.clear();
    }

    private static void changed(int count) {
        if (count != 1)
            throw conflict("VERSION_CONFLICT");
    }

    public void audit(long user, String action, long id) {
        tx();
        jdbc.update(
                "INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,thoi_diem_tao) VALUES(?,N'user',?,?,N'shcn_thong_bao_dot',?,SYSUTCDATETIME())",
                UUID.randomUUID().toString(), user, action, Long.toString(id));
    }

    public boolean ownsFile(long file) {
        tx();
        return signedFile(file, false, false) || Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT CASE WHEN EXISTS(SELECT 1 FROM dbo.van_ban v JOIN dbo.phien_ban_van_ban p ON p.van_ban_id=v.id WHERE v.ma_phan_he=N'SHCN' AND v.loai_van_ban=? AND p.tep_goc_id=?) THEN 1 ELSE 0 END",
                Boolean.class, DOCUMENT_TYPE, file));
    }

    public boolean visibleFile(long file, boolean prepare) {
        tx();
        return signedFile(file, true, prepare) || Boolean.TRUE.equals(jdbc.queryForObject(
                """
   SELECT CASE WHEN EXISTS(SELECT 1 FROM shcn.shcn_thong_bao_dot t
    JOIN dbo.van_ban v ON CONVERT(varchar(36),v.ma_van_ban)=t.ma_ho_so_tai_lieu AND v.ma_phan_he=N'SHCN' AND v.loai_van_ban=?
    JOIN dbo.phien_ban_van_ban p ON p.van_ban_id=v.id
    JOIN shcn.shcn_dot_sinh_hoat d ON d.id=t.ma_dot
    WHERE p.tep_goc_id=? AND (?=1 OR(t.trang_thai<>'NHAP' AND p.thoi_diem_chot IS NOT NULL
     AND d.trang_thai IN('CHO_PHO_PHONG_DUYET_KY','BI_TRA_LAI','DA_DUYET_KY','DA_PHAT_HANH')))) THEN 1 ELSE 0 END
   """,
                Boolean.class, DOCUMENT_TYPE, file, prepare ? 1 : 0));
    }

    private boolean signedFile(long file, boolean visible, boolean prepare) {
        String guard = visible
                ? " AND t.id IS NOT NULL AND t.trang_thai IN('DA_DUYET_KY','DA_THAY_THE') AND q.trang_thai=N'completed' AND a.trang_thai_toan_ven=N'verified' AND a.trang_thai_kiem_tra_chu_ky=N'cryptographic_verified' AND n.duoc_chon=1"
                : "";
        if (visible && !prepare)
            guard += " AND EXISTS(SELECT 1 FROM shcn.shcn_dot_sinh_hoat d WHERE d.id=t.ma_dot AND d.trang_thai IN('CHO_PHO_PHONG_DUYET_KY','BI_TRA_LAI','DA_DUYET_KY','DA_PHAT_HANH'))";
        return Boolean.TRUE.equals(jdbc.queryForObject("""
   SELECT CASE WHEN EXISTS(SELECT 1 FROM dbo.van_ban v
    JOIN dbo.phien_ban_van_ban p ON p.van_ban_id=v.id
    JOIN dbo.yeu_cau_ky q ON q.phien_ban_van_ban_id=p.id AND q.phien_ban_adapter=?
    JOIN dbo.tep_ket_qua_ky a ON a.yeu_cau_ky_id=q.id
    JOIN dbo.bien_nhan_ky n ON n.id=a.bien_nhan_ky_id AND n.yeu_cau_ky_id=q.id
    LEFT JOIN shcn.shcn_thong_bao_dot t ON t.ma_ho_so_tai_lieu=CONVERT(varchar(36),v.ma_van_ban)
    WHERE v.ma_phan_he=N'SHCN' AND v.loai_van_ban=? AND a.tep_dinh_kem_id=?
   """ + guard + ") THEN 1 ELSE 0 END", Boolean.class, ADAPTER, DOCUMENT_TYPE, file));
    }
}
