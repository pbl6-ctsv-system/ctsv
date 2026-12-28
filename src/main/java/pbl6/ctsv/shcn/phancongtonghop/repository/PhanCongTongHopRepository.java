package pbl6.ctsv.shcn.phancongtonghop.repository;

import jakarta.persistence.EntityManager;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.phancongtonghop.entity.*;
import pbl6.ctsv.shcn.phancongtonghop.dto.PhanCongTongHopDtos.*;
import static pbl6.ctsv.shcn.phancongtonghop.exception.PhanCongTongHopFailure.*;

/** Own aggregates use JPA; native SQL preserves SQL Server range locks, CAS and trigger tokens. */
@Repository
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
public class PhanCongTongHopRepository {
    public static final String DOCUMENT_TYPE = "phan_cong_gvcn_tong_hop";

    public record Document(long id, long versionId, Long fileId, String datasetHash) {
    }

    private final EntityManager em;
    private final JdbcTemplate jdbc;

    public PhanCongTongHopRepository(EntityManager em, JdbcTemplate jdbc) {
        this.em = em;
        this.jdbc = jdbc;
    }

    private void transaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("SHCN repository requires a local transaction");
    }

    public Optional<DanhSachPhanCongTongHop> lock(long id) {
        transaction();
        em.flush();
        var ids = jdbc.query(
                "SELECT id FROM shcn.shcn_danh_sach_phan_cong_tong_hop WITH(UPDLOCK,HOLDLOCK) WHERE id=?",
                (r, n) -> r.getLong(1), id);
        em.clear();
        return ids.isEmpty() ? Optional.empty()
                : Optional.ofNullable(em.find(DanhSachPhanCongTongHop.class, id));
    }

    /** Same draft/gap -> faculty range order as TK-01, including an empty draft range. */
    public int nextVersion(String year) {
        transaction();
        em.flush();
        var drafts = jdbc.query(
                "SELECT id FROM shcn.shcn_danh_sach_phan_cong_tong_hop WITH(UPDLOCK,HOLDLOCK,INDEX(uq_shcn_pc_tong_hop_nhap)) WHERE nam_hoc=? AND trang_thai='NHAP'",
                (r, n) -> r.getLong(1), year);
        if (!drafts.isEmpty() || processing(year).isPresent())
            throw conflict("SHCN_DA_CO_BAN_DANG_XU_LY");
        long last = Objects.requireNonNull(jdbc.queryForObject(
                "SELECT COALESCE(MAX(CONVERT(bigint,phien_ban)),0) FROM shcn.shcn_danh_sach_phan_cong_tong_hop WITH(UPDLOCK,HOLDLOCK) WHERE nam_hoc=?",
                Long.class, year));
        if (last >= Integer.MAX_VALUE)
            throw conflict("SHCN_HET_MIEN_PHIEN_BAN");
        return (int) last + 1;
    }

    public DanhSachPhanCongTongHop create(DanhSachPhanCongTongHop root) {
        transaction();
        em.persist(root);
        em.flush();
        em.refresh(root);
        return root;
    }

    public Optional<BanDangXuLyDTO> processing(String year) {
        transaction();
        return jdbc.query(
                "SELECT id,phien_ban,trang_thai FROM shcn.shcn_danh_sach_phan_cong_tong_hop WITH(UPDLOCK,HOLDLOCK) WHERE nam_hoc=? AND trang_thai IN ('NHAP','CHO_PHO_PHONG_XAC_NHAN','CHO_BGH_KY') ORDER BY id",
                (r, n) -> new BanDangXuLyDTO(Long.toString(r.getLong(1)), r.getInt(2), r.getString(3)), year)
                .stream().findFirst();
    }

    public Optional<Long> effective(String year) {
        transaction();
        return jdbc.query(
                "SELECT id FROM shcn.shcn_danh_sach_phan_cong_tong_hop WITH(HOLDLOCK) WHERE nam_hoc=? AND trang_thai='CO_HIEU_LUC'",
                (r, n) -> r.getLong(1), year).stream().findFirst();
    }

    public boolean hasReturnedAfterEffective(String year) {
        transaction();
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT CASE WHEN EXISTS(SELECT 1 FROM shcn.shcn_danh_sach_phan_cong_tong_hop r WITH(HOLDLOCK) WHERE r.nam_hoc=? AND r.trang_thai='BI_TRA_LAI' AND r.phien_ban>COALESCE((SELECT MAX(e.phien_ban) FROM shcn.shcn_danh_sach_phan_cong_tong_hop e WITH(HOLDLOCK) WHERE e.nam_hoc=r.nam_hoc AND e.trang_thai='CO_HIEU_LUC'),0)) THEN 1 ELSE 0 END",
                Boolean.class, year));
    }

    public List<NguonKhoaDTO> currentSources(String year) {
        transaction();
        em.flush();
        // HOLDLOCK pins faculty versions until final submission commits. No source content is copied.
        return jdbc.query(
                """
            SELECT id,ma_khoa,phien_ban,trang_thai,ngay_gui_chuyen_vien
            FROM shcn.shcn_danh_sach_phan_cong_khoa WITH(HOLDLOCK)
            WHERE nam_hoc=? AND trang_thai='DA_GUI_CHUYEN_VIEN' ORDER BY ma_khoa,id
            """, (r, n) -> new NguonKhoaDTO(Long.toString(r.getLong(1)), r.getString(2), null,
                        r.getInt(3), r.getString(4), instant(r.getObject(5, OffsetDateTime.class)), false),
                year);
    }

    public List<NguonKhoaDTO> sources(long id) {
        transaction();
        return jdbc.query("""
            SELECT k.id,k.ma_khoa,k.phien_ban,k.trang_thai,k.ngay_gui_chuyen_vien
            FROM shcn.shcn_tong_hop_nguon_khoa n WITH(HOLDLOCK)
            JOIN shcn.shcn_danh_sach_phan_cong_khoa k WITH(HOLDLOCK) ON k.id=n.ma_danh_sach_khoa
            WHERE n.ma_danh_sach_tong_hop=? ORDER BY k.ma_khoa,k.id
            """, (r, n) -> new NguonKhoaDTO(Long.toString(r.getLong(1)), r.getString(2), null, r.getInt(3),
                r.getString(4), instant(r.getObject(5, OffsetDateTime.class)), false), id);
    }

    public List<DongTongHopLopDTO> lines(Collection<String> sourceIds) {
        transaction();
        if (sourceIds.isEmpty())
            return List.of();
        var result = new ArrayList<DongTongHopLopDTO>();
        var ids = new ArrayList<>(sourceIds);
        for (int start = 0; start < ids.size(); start += 500) {
            var part = ids.subList(start, Math.min(start + 500, ids.size()));
            result.addAll(
                    jdbc.query("""
                SELECT d.id,k.ma_khoa,d.ma_lop,d.ma_giao_vien,d.ghi_chu
                FROM shcn.shcn_phan_cong_gvcn_khoa d WITH(HOLDLOCK)
                JOIN shcn.shcn_danh_sach_phan_cong_khoa k WITH(HOLDLOCK) ON k.id=d.ma_danh_sach_khoa
                WHERE k.id IN (
                """ + String.join(",", Collections.nCopies(part.size(), "?")) + ")",
                            (r, n) -> new DongTongHopLopDTO(Long.toString(r.getLong(1)), r.getString(2), null,
                                    r.getString(3), null, r.getString(4), null, r.getString(5)),
                            part.toArray()));
        }
        return result.stream()
                .sorted(Comparator.comparing(DongTongHopLopDTO::maKhoa).thenComparing(DongTongHopLopDTO::maLop))
                .toList();
    }

    public void sync(long id, List<NguonKhoaDTO> sources) {
        transaction();
        em.flush();
        jdbc.update("DELETE FROM shcn.shcn_tong_hop_nguon_khoa WHERE ma_danh_sach_tong_hop=?", id);
        em.clear();
        for (var source : sources)
            em.persist(new TongHopNguonKhoa(id, Long.parseLong(source.maDanhSachKhoa()), source.maKhoa()));
        em.flush();
        em.clear();
    }

    public Page<DanhSachPhanCongTongHop> page(String year, String state, int page, int size, int offset,
            Collection<String> visible) {
        transaction();
        var states = new ArrayList<>(visible);
        if (state != null)
            states.retainAll(Arrays.asList(state.split(",")));
        if (states.isEmpty())
            return new Page<>(List.of(), page, size, 0);
        String where = " where trangThai in :states" + (year == null ? "" : " and namHoc=:year");
        var q = em.createQuery("from DanhSachPhanCongTongHop" + where + " order by ngayTao desc,id desc",
                DanhSachPhanCongTongHop.class).setFirstResult(offset).setMaxResults(size);
        var count = em.createQuery("select count(id) from DanhSachPhanCongTongHop" + where, Long.class);
        if (year != null) {
            q.setParameter("year", year);
            count.setParameter("year", year);
        }
        q.setParameter("states", states);
        count.setParameter("states", states);
        return new Page<>(q.getResultList(), page, size, count.getSingleResult());
    }

    private void changed(int count) {
        if (count != 1)
            throw conflict("VERSION_CONFLICT");
        em.clear();
    }

    public void save(long id, byte[] token, String semester, String note, OffsetDateTime now) {
        transaction();
        em.flush();
        changed(jdbc.update(
                "UPDATE shcn.shcn_danh_sach_phan_cong_tong_hop SET ma_hoc_ky=?,ghi_chu=?,ngay_cap_nhat=? WHERE id=? AND phien_ban_ghi=? AND trang_thai='NHAP'",
                semester, note, now, id, token));
    }

    public void delete(long id) {
        transaction();
        em.flush();
        jdbc.update("DELETE FROM shcn.shcn_tong_hop_nguon_khoa WHERE ma_danh_sach_tong_hop=?", id);
        byte[] token = jdbc.queryForObject(
                "SELECT phien_ban_ghi FROM shcn.shcn_danh_sach_phan_cong_tong_hop WHERE id=?", byte[].class,
                id);
        changed(jdbc.update(
                "DELETE FROM shcn.shcn_danh_sach_phan_cong_tong_hop WHERE id=? AND phien_ban_ghi=? AND trang_thai='NHAP'",
                id, token));
    }

    public UUID createDocument(DanhSachPhanCongTongHop root, long actor, long file, String hash,
            OffsetDateTime now) {
        transaction();
        String title = "Danh sách phân công GVCN toàn trường — " + root.getNamHoc() + " — Phiên bản "
                + root.getPhienBan();
        UUID code = UUID.randomUUID();
        Long id = jdbc.queryForObject(
                """
            INSERT dbo.van_ban(ma_van_ban,ma_phan_he,loai_van_ban,tieu_de,nguoi_tao_id,thoi_diem_tao,thoi_diem_cap_nhat)
            VALUES(?,N'SHCN',?,?,?, ?,?);SELECT CAST(SCOPE_IDENTITY() AS bigint)
            """,
                Long.class, code.toString(), DOCUMENT_TYPE, title, actor, now, now);
        jdbc.update(
                """
            INSERT dbo.phien_ban_van_ban(van_ban_id,so_phien_ban,tieu_de_tai_thoi_diem_chot,tep_goc_id,ma_tham_chieu_nghiep_vu,
                lan_sua_doi_nghiep_vu,sha256_tap_du_lieu,trang_thai_noi_dung,nguoi_chot_id,thoi_diem_chot,nguoi_tao_id,thoi_diem_tao)
            VALUES(?,?,?,?,?,?,?,N'locked',?,?,?,?)
            """,
                id, root.getPhienBan(), title, file, "shcn_danh_sach_phan_cong_tong_hop:" + root.getId(),
                root.getPhienBan(), hash, actor, now, actor, now);
        return code;
    }

    public Optional<Document> document(DanhSachPhanCongTongHop root) {
        transaction();
        if (root.getMaHoSoTaiLieu() == null)
            return Optional.empty();
        return jdbc.query(
                """
            SELECT TOP(1) v.id,p.id,p.tep_goc_id,p.sha256_tap_du_lieu
            FROM dbo.van_ban v WITH(HOLDLOCK) JOIN dbo.phien_ban_van_ban p WITH(HOLDLOCK) ON p.van_ban_id=v.id
            WHERE CONVERT(varchar(36),v.ma_van_ban)=? AND v.ma_phan_he=N'SHCN' AND v.loai_van_ban=?
              AND p.ma_tham_chieu_nghiep_vu=? AND p.trang_thai_noi_dung=N'locked'
            ORDER BY p.so_phien_ban DESC,p.id DESC
            """,
                (r, n) -> new Document(r.getLong(1), r.getLong(2), r.getObject(3, Long.class), r.getString(4)),
                root.getMaHoSoTaiLieu(), DOCUMENT_TYPE, "shcn_danh_sach_phan_cong_tong_hop:" + root.getId())
                .stream().findFirst();
    }

    public void submit(long id, byte[] token, UUID document, OffsetDateTime now) {
        transaction();
        em.flush();
        changed(jdbc.update(
                "UPDATE shcn.shcn_danh_sach_phan_cong_tong_hop SET trang_thai='CHO_PHO_PHONG_XAC_NHAN',ma_ho_so_tai_lieu=?,ngay_cap_nhat=? WHERE id=? AND phien_ban_ghi=? AND trang_thai='NHAP'",
                document.toString(), now, id, token));
    }

    public void attachPreview(long id, byte[] token, UUID document, OffsetDateTime now) {
        transaction();
        em.flush();
        changed(jdbc.update(
                "UPDATE shcn.shcn_danh_sach_phan_cong_tong_hop SET ma_ho_so_tai_lieu=?,ngay_cap_nhat=? WHERE id=? AND phien_ban_ghi=? AND trang_thai='NHAP'",
                document.toString(), now, id, token));
    }

    public void review(long version, long user, boolean approve, String note, OffsetDateTime now) {
        transaction();
        jdbc.update(
                "INSERT dbo.ghi_nhan_xem_van_ban(phien_ban_van_ban_id,nguoi_nhan_xet_id,loai_nhan_xet,ket_qua_nhan_xet,ghi_chu,thoi_diem_nhan_xet) VALUES(?,?,N'shcn_deputy_review',?,?,?)",
                version, user, approve ? "approved" : "returned", note, now);
    }

    public void approve(long id, byte[] token, String account, boolean approve, String reason,
            OffsetDateTime now) {
        transaction();
        em.flush();
        changed(jdbc.update(
                "UPDATE shcn.shcn_danh_sach_phan_cong_tong_hop SET trang_thai=?,ma_nguoi_xac_nhan=?,ngay_xac_nhan=?,ly_do_tra_lai=?,ngay_cap_nhat=? WHERE id=? AND phien_ban_ghi=? AND trang_thai='CHO_PHO_PHONG_XAC_NHAN'",
                approve ? "CHO_BGH_KY" : "BI_TRA_LAI", account, now, reason, now, id, token));
    }

    public void audit(long user, String action, long id, String reason) {
        transaction();
        jdbc.update(
                "INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,ly_do,thoi_diem_tao) VALUES(?,N'user',?,?,N'shcn_danh_sach_phan_cong_tong_hop',?,?,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))",
                UUID.randomUUID().toString(), user, action, Long.toString(id), reason);
    }

    public boolean ownsFile(long file) {
        transaction();
        return !jdbc
                .query("""
        SELECT TOP(1) r.id FROM shcn.shcn_danh_sach_phan_cong_tong_hop r
        JOIN dbo.van_ban v ON CONVERT(varchar(36),v.ma_van_ban)=r.ma_ho_so_tai_lieu AND v.ma_phan_he=N'SHCN' AND v.loai_van_ban=?
        JOIN dbo.phien_ban_van_ban p ON p.van_ban_id=v.id AND p.ma_tham_chieu_nghiep_vu=CONCAT(N'shcn_danh_sach_phan_cong_tong_hop:',r.id)
        WHERE p.tep_goc_id=? OR EXISTS(
            SELECT 1 FROM dbo.yeu_cau_ky q JOIN dbo.tep_ket_qua_ky a ON a.yeu_cau_ky_id=q.id
            JOIN dbo.bien_nhan_ky n ON n.id=a.bien_nhan_ky_id AND n.yeu_cau_ky_id=q.id AND n.duoc_chon=1
            WHERE q.phien_ban_van_ban_id=p.id AND q.phien_ban_adapter=N'ctsv-shcn-bgh-pc-v1'
              AND a.tep_dinh_kem_id=? AND a.trang_thai_toan_ven=N'verified' AND a.trang_thai_kiem_tra_chu_ky=N'cryptographic_verified')
        """,
                        (r, n) -> r.getLong(1), DOCUMENT_TYPE, file, file)
                .isEmpty();
    }

    public List<String> fileStates(long file) {
        transaction();
        return jdbc.query(
                """
            SELECT DISTINCT r.trang_thai FROM shcn.shcn_danh_sach_phan_cong_tong_hop r
            JOIN dbo.van_ban v ON CONVERT(varchar(36),v.ma_van_ban)=r.ma_ho_so_tai_lieu AND v.ma_phan_he=N'SHCN' AND v.loai_van_ban=?
            JOIN dbo.phien_ban_van_ban p ON p.van_ban_id=v.id AND p.ma_tham_chieu_nghiep_vu=CONCAT(N'shcn_danh_sach_phan_cong_tong_hop:',r.id)
            WHERE p.tep_goc_id=? OR EXISTS(SELECT 1 FROM dbo.yeu_cau_ky q JOIN dbo.tep_ket_qua_ky a ON a.yeu_cau_ky_id=q.id
                WHERE q.phien_ban_van_ban_id=p.id AND q.phien_ban_adapter=N'ctsv-shcn-bgh-pc-v1' AND a.tep_dinh_kem_id=?
                AND a.trang_thai_toan_ven=N'verified' AND a.trang_thai_kiem_tra_chu_ky=N'cryptographic_verified')
            """,
                (r, n) -> r.getString(1), DOCUMENT_TYPE, file, file);
    }

    public static String instant(OffsetDateTime v) {
        return v == null ? null : v.toInstant().toString();
    }
}
