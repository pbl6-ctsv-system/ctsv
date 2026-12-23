package pbl6.ctsv.mghp.repository.intake;

import javax.sql.DataSource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "ctsv.files.enabled", havingValue = "true")
public class MghpFileBindings {

    public record Facts(boolean application, boolean ownApplication, boolean template, boolean publicTemplate,
            boolean publication, boolean upload) {
        public boolean bound() {
            return application || template || publication;
        }
    }

    private final JdbcTemplate jdbc;

    public MghpFileBindings(DataSource source) {
        jdbc = new JdbcTemplate(source);
        jdbc.setQueryTimeout(2);
    }

    public Facts facts(long file, Long student) {
        return jdbc.queryForObject(
                """
                        DECLARE @file bigint=?,@student bigint=?;
                        WITH apps AS (
                         SELECT h.sinh_vien_id,COALESCE(cd.trang_thai,d.trang_thai) roundState
                         FROM dbo.mghp_tep_minh_chung f JOIN dbo.mghp_giay_to_ho_so g ON g.id=f.giay_to_ho_so_id
                         JOIN dbo.mghp_phien_ban_ho_so v ON v.id=g.phien_ban_ho_so_id JOIN dbo.mghp_ho_so h ON h.id=v.ho_so_id
                         JOIN dbo.mghp_dot_xet d ON d.id=h.dot_xet_id
                         LEFT JOIN dbo.mghp_ngu_canh_cap_nhat_minh_chung c ON c.id=v.ngu_canh_minh_chung_id
                         LEFT JOIN dbo.mghp_dot_xet cd ON cd.id=c.dot_xet_id WHERE f.tep_dinh_kem_id=@file
                        ), templates AS (
                         SELECT d.trang_thai FROM dbo.mghp_chinh_sach_dot_xet x JOIN dbo.mghp_dot_xet d ON d.id=x.dot_xet_id WHERE x.tep_mau_don_id=@file
                        )
                        SELECT CAST(CASE WHEN EXISTS(SELECT 1 FROM apps) THEN 1 ELSE 0 END AS bit),
                         CAST(CASE WHEN EXISTS(SELECT 1 FROM apps WHERE sinh_vien_id=@student AND roundState IN ('open','closed','completed')) THEN 1 ELSE 0 END AS bit),
                         CAST(CASE WHEN EXISTS(SELECT 1 FROM templates) THEN 1 ELSE 0 END AS bit),
                         CAST(CASE WHEN EXISTS(SELECT 1 FROM templates WHERE trang_thai IN ('open','closed','completed')) THEN 1 ELSE 0 END AS bit),
                         CAST(CASE WHEN EXISTS(SELECT 1 FROM dbo.mghp_cong_bo WHERE tep_bb_da_ky_id=@file OR tep_qd_da_ky_id=@file) THEN 1 ELSE 0 END AS bit),
                         CAST(CASE WHEN EXISTS(SELECT 1 FROM dbo.luot_tai_tep WHERE tep_id=@file AND (ma_cong_khai LIKE 'ctsv-mghp-%' OR ma_cong_khai LIKE '%/ctsv-mghp-%')) THEN 1 ELSE 0 END AS bit)
                        """,
                (r, n) -> new Facts(r.getBoolean(1), r.getBoolean(2), r.getBoolean(3), r.getBoolean(4), r.getBoolean(5),
                        r.getBoolean(6)),
                file, student);
    }

}
