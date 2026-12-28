package pbl6.ctsv.shcn.shared.roster;

/**
 * Read-only counterpart of the ĐRL candidate filter (HT1, unit group 199, eligible only).
 * SHCN also needs a union of terms for annual drafts and a join to class officers
 * within the caller's transaction. Resolve each student per term before either filter.
 * Callers provide bound parameters only. No advisor assignment is a membership test.
 */
public final class SemesterRosterSql {
    private SemesterRosterSql() {
    }

    private static final String TERMS = """
        WITH terms AS (
            SELECT h.id,h.he_thong_nguon_id
            FROM dbo.hoc_ky h WITH(HOLDLOCK)
            WHERE h.he_thong_nguon_id=? AND h.dang_hien_dien_nguon=1
        """;
    private static final String MEMBER_QUERY = """
        ), loads AS (
            SELECT a.he_thong_nguon_id,a.hoc_ky_id,a.sinh_vien_id
            FROM dbo.du_lieu_hoc_vu_dong_bo a WITH(HOLDLOCK)
            JOIN terms h ON h.id=a.hoc_ky_id AND h.he_thong_nguon_id=a.he_thong_nguon_id
            WHERE a.dang_hien_dien_nguon=1
            GROUP BY a.he_thong_nguon_id,a.hoc_ky_id,a.sinh_vien_id
            HAVING COUNT_BIG(*)=1 AND MAX(a.hp_dang_ky)>0
        ), placements AS (
            SELECT p.he_thong_nguon_id,p.hoc_ky_id,p.sinh_vien_id,
                   MIN(p.lop_ren_luyen_id) receiving_id,COUNT(DISTINCT p.lop_ren_luyen_id) receiving_count
            FROM dbo.phan_lop_ren_luyen p WITH(HOLDLOCK)
            JOIN terms h ON p.hoc_ky_id=h.id AND p.he_thong_nguon_id=h.he_thong_nguon_id
            JOIN dbo.lop_sinh_hoat g WITH(HOLDLOCK) ON g.id=p.lop_ren_luyen_id
              AND g.he_thong_nguon_id=p.he_thong_nguon_id AND g.dang_hien_dien_nguon=1 AND g.lop_ghep_nguon=N'1'
            WHERE p.dang_hien_dien_nguon=1
            GROUP BY p.he_thong_nguon_id,p.hoc_ky_id,p.sinh_vien_id
        ), eligible AS (
            SELECT a.he_thong_nguon_id,a.hoc_ky_id,s.id student_id,s.nguoi_dung_id,
                   s.khoa_hoc_hien_tai_id cohort_id,l.id class_id,u.id faculty_id,
                   l.ma class_code,l.ten class_name,u.ma faculty_code,u.ten faculty_name,
                   %s
                   CASE WHEN r.receiving_id IS NULL THEN 0 ELSE 1 END delayed
            FROM loads a
            JOIN dbo.sinh_vien s WITH(HOLDLOCK) ON s.id=a.sinh_vien_id
              AND s.he_thong_nguon_id=a.he_thong_nguon_id AND s.dang_hien_dien_nguon=1
            JOIN dbo.lop_sinh_hoat training WITH(HOLDLOCK) ON training.id=s.lop_hien_tai_id
              AND training.he_thong_nguon_id=a.he_thong_nguon_id AND training.dang_hien_dien_nguon=1
              AND training.hinh_thuc_dao_tao_nguon=N'HT1'
              AND CONVERT(varbinary(1024),training.hinh_thuc_dao_tao_nguon)=CONVERT(varbinary(1024),N'HT1')
            LEFT JOIN placements r ON r.sinh_vien_id=s.id AND r.hoc_ky_id=a.hoc_ky_id
              AND r.he_thong_nguon_id=a.he_thong_nguon_id
            JOIN dbo.lop_sinh_hoat l WITH(HOLDLOCK) ON l.id=COALESCE(r.receiving_id,training.id)
              AND l.he_thong_nguon_id=a.he_thong_nguon_id AND l.dang_hien_dien_nguon=1
            JOIN dbo.don_vi u WITH(HOLDLOCK) ON u.id=l.khoa_quan_ly_id
              AND u.he_thong_nguon_id=a.he_thong_nguon_id AND u.dang_hien_dien_nguon=1
              AND TRIM(u.ma_bo_phan_nguon)=N'199'
            WHERE r.receiving_count IS NULL OR r.receiving_count=1
        )
        """;

    // Keep programme data out of faculty assignments. Only the round preview
    // needs class programme metadata. All variants share the same predicates.
    private static final String MEMBERS = MEMBER_QUERY.formatted("");
    private static final String ONE_TERM = TERMS + " AND h.id=? ";
    /** Parameters in order are source id, semester id. */
    public static final String SEMESTER = ONE_TERM + MEMBER_QUERY.formatted("s.mssv,s.ho_ten,");
    public static final String AUDIENCE = ONE_TERM + MEMBER_QUERY
            .formatted("s.mssv,s.ho_ten,l.khoa_hoc_id class_cohort_id,l.chuong_trinh_dao_tao_id program_id,");
    /** Parameters in order are source id, school year, optional semester code twice. */
    public static final String SCOPE = TERMS + " AND h.nam_hoc_nguon=? AND (? IS NULL OR h.ma=?) " + MEMBERS;
    /** Parameter is source id. Used only for the cross-term menu or catalogue. */
    public static final String ALL_TERMS = TERMS + MEMBERS;

    /** Parameters are source id and round id three times. Compare both directions
     * before changing a schedule or distributing an already signed class list. */
    public static final String ROUND_CHANGED = TERMS + """
          AND h.ma=(SELECT ma_hoc_ky FROM shcn.shcn_dot_sinh_hoat WITH(HOLDLOCK) WHERE id=?)
        """ + MEMBERS + """
        , expected AS (
            SELECT DISTINCT e.class_code AS ma_lop,e.faculty_code AS ma_khoa
            FROM eligible e
            LEFT JOIN dbo.khoa_hoc k WITH(HOLDLOCK) ON k.id=e.cohort_id
              AND k.he_thong_nguon_id=e.he_thong_nguon_id AND k.dang_hien_dien_nguon=1
            JOIN shcn.shcn_doi_tuong_ap_dung target WITH(HOLDLOCK) ON target.ma_dot=?
              AND ((e.delayed=0 AND target.loai_doi_tuong='KHOA_HOC' AND target.ma_doi_tuong=k.ma)
                OR (e.delayed=1 AND target.loai_doi_tuong='LOP' AND target.ma_doi_tuong=e.class_code))
        ), saved AS (
            SELECT ma_lop,ma_khoa FROM shcn.shcn_lich_hop_lop WITH(HOLDLOCK) WHERE ma_dot=?
        )
        SELECT CASE WHEN (SELECT COUNT_BIG(*) FROM terms)<>1 OR EXISTS(
            SELECT 1 FROM expected x FULL JOIN saved y ON y.ma_lop=x.ma_lop AND y.ma_khoa=x.ma_khoa
            WHERE x.ma_lop IS NULL OR y.ma_lop IS NULL
        ) THEN 1 ELSE 0 END
        """;
}
