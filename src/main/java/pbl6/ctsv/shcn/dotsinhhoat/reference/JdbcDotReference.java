package pbl6.ctsv.shcn.dotsinhhoat.reference;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.shcn.dotsinhhoat.dto.DotDtos.*;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;

//shcn: owner-authorized read-only adapter. Never imports/writes Foundation entities or source data.
public final class JdbcDotReference implements DotReference {
    private final JdbcTemplate jdbc;
    private final AcademicSemesterSource semesters;
    private final String sourceCode;

    public JdbcDotReference(JdbcTemplate jdbc, AcademicSemesterSource semesters, String sourceCode) {
        this.jdbc = jdbc;
        this.semesters = semesters;
        this.sourceCode = sourceCode;
    }

    private static void tx() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("SHCN read adapter needs transaction");
    }

    private long source() {
        tx();
        if (sourceCode == null || sourceCode.isBlank())
            throw DotFailure.unavailable();
        var sources = jdbc.query(
                "SELECT id FROM dbo.he_thong_ngoai WITH(HOLDLOCK) WHERE ma=? AND dang_hoat_dong=1",
                (r, n) -> r.getLong(1), sourceCode);
        if (sources.size() != 1)
            throw DotFailure.unavailable();
        return sources.getFirst();
    }

    private void validCode(String code) {
        validCodes(Collections.singletonList(code));
    }

    private void validCodes(Collection<String> codes) {
        var unique = new LinkedHashSet<>(codes);
        if (unique.isEmpty())
            return;
        for (String code : unique) {
            if (code == null)
                throw DotFailure.unavailable();
            try {
                DotRequests.code(code, "maHocKy");
            } catch (DotFailure e) {
                throw DotFailure.unavailable();
            }
        }
        final String payload;
        try {
            payload = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(unique);
        } catch (java.io.IOException e) {
            throw DotFailure.unavailable();
        }
        // Preserve the DB varchar round-trip guard without one query per class/cohort.
        boolean safe = Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT CASE WHEN EXISTS(
                SELECT 1 FROM OPENJSON(?) j
                WHERE CONVERT(nvarchar(128),CONVERT(varchar(32),j.[value])) COLLATE Latin1_General_100_BIN2
                    <> CONVERT(nvarchar(128),j.[value]) COLLATE Latin1_General_100_BIN2
            ) THEN 0 ELSE 1 END
            """, Boolean.class, payload));
        if (!safe)
            throw DotFailure.unavailable();
    }

    @Override
    public void requireSemester(String code) {
        long src = source();
        var ids = jdbc.query(
                "SELECT id FROM dbo.hoc_ky WITH(UPDLOCK,HOLDLOCK) WHERE he_thong_nguon_id=? AND dang_hien_dien_nguon=1 AND ma=?",
                (r, n) -> r.getLong(1), src, code);
        if (ids.isEmpty())
            throw DotFailure.invalid("maHocKy");
        if (ids.size() != 1)
            throw DotFailure.unavailable();
        validCode(code);
        var semester = semesters.findById(ids.getFirst()).orElseThrow(DotFailure::unavailable);
        if (!semester.present() || !Objects.equals(code, semester.code()))
            throw DotFailure.invalid("maHocKy");
        // SHCN drafts need no verified start/end milestones from MGHP.
    }

    @Override
    public NhomLopDTO groups(String code) {
        return projection(code).groups();
    }

    @Override
    public HocKyDTO semester(String code) {
        requireSemester(code);
        return jdbc.queryForObject(
                "SELECT ma,ten,nam_hoc_nguon FROM dbo.hoc_ky WITH(HOLDLOCK) WHERE he_thong_nguon_id=? AND ma=? AND dang_hien_dien_nguon=1",
                (r, n) -> new HocKyDTO(r.getString(1), r.getString(2), r.getString(3)), source(), code);
    }

    @Override
    public String semesterName(String code) {
        var names = jdbc.query("SELECT ten FROM dbo.hoc_ky WITH(HOLDLOCK) WHERE he_thong_nguon_id=? AND ma=?",
                (r, n) -> r.getString(1), source(), code);
        return names.size() == 1 ? names.getFirst() : null;
    }

    @Override
    public SemesterAudienceResolver.Projection requireAudiences(String code, List<DoiTuong> values) {
        var snapshot = projection(code);
        var catalog = snapshot.groups();
        var allowed = new HashSet<String>();
        catalog.khoaHoc().forEach(v -> allowed.add("KHOA_HOC:" + v.ma()));
        catalog.lopTreTienDo().forEach(v -> allowed.add("LOP:" + v.ma()));
        for (int i = 0; i < values.size(); i++) {
            var v = values.get(i);
            if (!allowed.contains(v.loaiDoiTuong() + ":" + v.maDoiTuong()))
                throw DotFailure.invalid("doiTuongApDung[" + i + "].maDoiTuong");
        }
        return snapshot;
    }

    @Override
    public Page<HocKyDTO> semesters(Query q) {
        long src = source();
        if (Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT CASE WHEN EXISTS(SELECT ma FROM dbo.hoc_ky WITH(HOLDLOCK) WHERE he_thong_nguon_id=? AND dang_hien_dien_nguon=1 GROUP BY ma HAVING COUNT_BIG(*)>1) THEN 1 ELSE 0 END",
                Boolean.class, src)))
            throw DotFailure.unavailable();
        String from = " FROM dbo.hoc_ky h WITH(HOLDLOCK)";
        String filter = " WHERE h.he_thong_nguon_id=? AND h.dang_hien_dien_nguon=1 AND (?=N'' OR CHARINDEX(?,COALESCE(h.ma,N''))>0 OR CHARINDEX(?,COALESCE(h.ten,N''))>0)";
        Object[] params = { src, q.q(), q.q(), q.q() };
        long total = Objects
                .requireNonNull(jdbc.queryForObject("SELECT COUNT_BIG(*)" + from + filter, Long.class, params));
        var args = new ArrayList<Object>(Arrays.asList(params));
        args.add(q.offset());
        args.add(q.size());
        var items = jdbc
                .query("""
            SELECT h.ma,h.ten,h.nam_hoc_nguon,p.id,p.phien_ban,p.ngay_co_hieu_luc,
              CASE WHEN EXISTS(SELECT 1 FROM shcn.shcn_dot_sinh_hoat d WITH(HOLDLOCK) WHERE d.ma_hoc_ky=h.ma AND d.trang_thai IN('NHAP','BI_TRA_LAI','CHO_PHO_PHONG_DUYET_KY')) THEN 1 ELSE 0 END co_dot
            """
                        + from
                        + " LEFT JOIN shcn.shcn_danh_sach_phan_cong_tong_hop p WITH(HOLDLOCK) ON p.nam_hoc=h.nam_hoc_nguon AND p.trang_thai='CO_HIEU_LUC'"
                        + filter + " ORDER BY h.id " + (q.descending() ? "DESC" : "ASC")
                        + " OFFSET ? ROWS FETCH NEXT ? ROWS ONLY", (r, n) -> {
                            PhanCongHieuLuc active = r.getObject(4) == null ? null
                                    : new PhanCongHieuLuc(Long.toString(r.getLong(4)), r.getInt(5),
                                            r.getObject(6, java.time.OffsetDateTime.class).toInstant()
                                                    .toString());
                            return new HocKyDTO(r.getString(1), r.getString(2), r.getString(3), active,
                                    r.getBoolean(7));
                        }, args.toArray());
        validCodes(items.stream().map(HocKyDTO::ma).toList());
        return new Page<>(items, q.page(), q.size(), total);
    }

    @Override
    public SemesterAudienceResolver.Projection projection(String code) {
        requireSemester(code);
        long src = source();
        long semester = Objects.requireNonNull(jdbc.queryForObject(
                "SELECT id FROM dbo.hoc_ky WITH(HOLDLOCK) WHERE he_thong_nguon_id=? AND ma=? AND dang_hien_dien_nguon=1",
                Long.class, src, code));
        var projection = new JdbcSemesterAudienceSource(jdbc).load(src, semester);
        var codes = new LinkedHashSet<String>();
        projection.groups().khoaHoc().forEach(v -> codes.add(v.ma()));
        projection.groups().lopTreTienDo().forEach(v -> codes.add(v.ma()));
        projection.members().forEach(r -> codes.add(r.member().classCode()));
        validCodes(codes);
        return projection;
    }

    @Override
    public Page<LopTheoKyDTO> classes(String semester, String type, String selector, Query q) {
        return SemesterAudienceResolver.classes(projection(semester), type, selector, q);
    }

    @Override
    public Page<SinhVienTheoKyDTO> students(String semester, String classroom, Query q) {
        return SemesterAudienceResolver.students(projection(semester), classroom, q);
    }
}
