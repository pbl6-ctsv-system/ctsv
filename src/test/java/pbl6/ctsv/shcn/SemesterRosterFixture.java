package pbl6.ctsv.shcn;

import org.springframework.jdbc.core.JdbcTemplate;

/** One eligible student per training class in an isolated HTTP test source. */
public final class SemesterRosterFixture {
    private SemesterRosterFixture() {}
    public static void addMembers(JdbcTemplate jdbc,long source,String term){
        jdbc.update("""
            DECLARE @members TABLE (id bigint);
            INSERT dbo.sinh_vien(mssv,ho_ten,he_thong_nguon_id,lop_hien_tai_id,dang_hien_dien_nguon)
            OUTPUT inserted.id INTO @members
            SELECT CONVERT(nvarchar(36),NEWID()),N'Synthetic member',he_thong_nguon_id,id,1
            FROM dbo.lop_sinh_hoat WHERE he_thong_nguon_id=? AND dang_hien_dien_nguon=1;
            INSERT dbo.du_lieu_hoc_vu_dong_bo(he_thong_nguon_id,sinh_vien_id,hoc_ky_id,hp_dang_ky,dang_hien_dien_nguon)
            SELECT h.he_thong_nguon_id,m.id,h.id,1,1 FROM dbo.hoc_ky h CROSS JOIN @members m
            WHERE h.he_thong_nguon_id=? AND h.ma=?;
            """,source,source,term);
    }
}
