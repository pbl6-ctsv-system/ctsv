package pbl6.ctsv.drl.repository;

/** Shared SQL for a pinned ballot (p) in a round (d). Each caller decides whether self scores are visible. */
public final class DrlScoreSql {
    private DrlScoreSql() {}

    // A class total requires complete pinned criteria, valid cells and valid group/ballot totals.
    // Missing or invalid class data stays null; a genuine saved zero remains 0.0.
    public static final String CLASS_TOTAL = """
            CASE WHEN p.XacNhanLop=1 AND expected.CriteriaCount>0
                    AND summary.DetailCount=expected.CriteriaCount AND summary.FilledClassCount=expected.CriteriaCount
                    AND summary.InvalidClassCount=0 AND summary.StoredClassTotal<=m.DiemToiDa
                    AND NOT EXISTS (
                        SELECT 1 FROM dbo.RLPhieuDiemCT ct JOIN dbo.RLBieuMauCT c ON c.ID=ct.BieuMauCTID
                        JOIN dbo.RLNhomTieuChi n ON n.ID=c.NhomTieuChiID
                        WHERE ct.PhieuID=p.ID AND n.BieuMauID<>d.BieuMauID
                    ) AND NOT EXISTS (
                        SELECT 1 FROM dbo.RLPhieuDiemCT ct JOIN dbo.RLBieuMauCT c ON c.ID=ct.BieuMauCTID
                        JOIN dbo.RLNhomTieuChi n ON n.ID=c.NhomTieuChiID
                        WHERE ct.PhieuID=p.ID GROUP BY n.ID,n.DiemToiDa HAVING SUM(ct.DiemLop)>n.DiemToiDa
                    ) THEN summary.StoredClassTotal END AS StoredClassTotal
            """;
    public static final String JOINS = """
            JOIN dbo.RLBieuMau m ON m.ID=d.BieuMauID
            CROSS APPLY (
                SELECT COUNT(*) AS CriteriaCount FROM dbo.RLBieuMauCT c
                JOIN dbo.RLNhomTieuChi n ON n.ID=c.NhomTieuChiID
                WHERE n.BieuMauID=d.BieuMauID AND c.LoaiDong=0
            ) expected
            OUTER APPLY (
                SELECT COUNT(*) AS DetailCount, SUM(ct.DiemCN) AS StoredTotal,
                       COUNT(ct.DiemLop) AS FilledClassCount, SUM(ct.DiemLop) AS StoredClassTotal,
                       SUM(CASE WHEN c.LoaiDong<>0 OR ct.DiemLop<0 OR ct.DiemLop>c.DiemToiDa
                                     OR ct.DiemLop%0.1<>0 THEN 1 ELSE 0 END) AS InvalidClassCount
                FROM dbo.RLPhieuDiemCT ct JOIN dbo.RLBieuMauCT c ON c.ID=ct.BieuMauCTID
                WHERE ct.PhieuID=p.ID
            ) summary
            """;
}
