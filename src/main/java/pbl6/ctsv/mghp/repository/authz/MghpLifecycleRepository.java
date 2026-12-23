package pbl6.ctsv.mghp.repository.authz;

import javax.sql.DataSource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import pbl6.ctsv.mghp.dto.authz.Lifecycle;

@Repository
@ConditionalOnProperty(name = "ctsv.foundation.enabled", havingValue = "true")
public class MghpLifecycleRepository {

    private final JdbcTemplate jdbc;

    public MghpLifecycleRepository(DataSource source) {
        jdbc = new JdbcTemplate(source);
        jdbc.setQueryTimeout(2);
    }

    public Lifecycle read() {
        return jdbc.queryForObject(
                """
                        SELECT CAST(CASE WHEN EXISTS(SELECT 1 FROM dbo.mghp_dot_xet WHERE trang_thai IN ('open','closed'))
                          OR EXISTS(SELECT 1 FROM dbo.mghp_yeu_cau_bo_sung y
                            JOIN dbo.mghp_ngu_canh_cap_nhat_minh_chung c ON c.id=y.ngu_canh_minh_chung_id
                            LEFT JOIN dbo.mghp_dot_xet d ON d.id=c.dot_xet_id
                            WHERE y.trang_thai IN ('open','responded','expired') AND c.trang_thai IN ('planning','processing')
                              AND (c.dot_xet_id IS NULL OR d.trang_thai IN ('open','closed')))
                          THEN 1 ELSE 0 END AS bit),
                          CAST(CASE WHEN EXISTS(SELECT 1 FROM dbo.mghp_dot_xet WHERE trang_thai='completed') THEN 1 ELSE 0 END AS bit)
                        """,
                (row, index) -> new Lifecycle(row.getBoolean(1), row.getBoolean(2)));
    }

}
