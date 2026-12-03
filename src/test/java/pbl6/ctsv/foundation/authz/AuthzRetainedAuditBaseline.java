package pbl6.ctsv.foundation.authz;

import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.assertThat;

/** Only the approved AUTHZ05 retired actors required by immutable audit may remain in a fresh baseline. */
public final class AuthzRetainedAuditBaseline {
    private static final String RETIRED_AUTHZ05_ACTOR="""
        ISNULL(u.dia_chi_email,N'') COLLATE Latin1_General_100_BIN2 LIKE N'SYNTHETIC-AUTHZ05-%'
        AND ISNULL(u.dang_hoat_dong,1)=0 AND u.thoi_diem_xoa IS NOT NULL
        AND NOT EXISTS (SELECT 1 FROM dbo.phan_quyen_nguoi_dung g WHERE g.nguoi_dung_id=u.id)
        AND NOT EXISTS (SELECT 1 FROM dbo.dinh_danh_dang_nhap d WHERE d.nguoi_dung_id=u.id)
        AND EXISTS (SELECT 1 FROM dbo.nhat_ky_phan_quyen retained WHERE retained.actor_user_id=u.id)
        """;

    public static void assertFreshUsersAreOnlyRetiredAuthz05Actors(JdbcTemplate sql) {
        assertAppendOnlyAuditProtection(sql);
        assertThat(sql.queryForList("SELECT u.id FROM dbo.nguoi_dung u WHERE NOT ("+RETIRED_AUTHZ05_ACTOR+") ORDER BY u.id",Long.class))
            .as("Fresh AUTHZ baseline permits only inactive, deleted, grant-free, unbound AUTHZ05 actors retained by audit")
            .isEmpty();
    }

    public static void assertOnlyRetainedAuthz05Audit(JdbcTemplate sql) {
        assertAppendOnlyAuditProtection(sql);
        assertThat(sql.queryForList("""
            SELECT a.id FROM dbo.nhat_ky_phan_quyen a
            WHERE NOT EXISTS (SELECT 1 FROM dbo.nguoi_dung u WHERE u.id=a.actor_user_id AND (
            """+RETIRED_AUTHZ05_ACTOR+")) ORDER BY a.id",Long.class))
            .as("Only append-only audit belonging to approved retired AUTHZ05 actors may predate rollback tests")
            .isEmpty();
    }

    private static void assertAppendOnlyAuditProtection(JdbcTemplate sql) {
        assertThat(sql.queryForObject("""
            SELECT COUNT(*) FROM sys.triggers
            WHERE name='TR_nkpq_append_only' AND parent_id=OBJECT_ID('dbo.nhat_ky_phan_quyen') AND is_disabled=0
            """,Integer.class)).as("Append-only audit trigger stays enabled").isEqualTo(1);
        assertThat(sql.queryForObject("""
            SELECT COUNT(*) FROM sys.foreign_keys
            WHERE name='FK_nkpq_actor' AND parent_object_id=OBJECT_ID('dbo.nhat_ky_phan_quyen')
              AND referenced_object_id=OBJECT_ID('dbo.nguoi_dung') AND is_disabled=0 AND is_not_trusted=0
            """,Integer.class)).as("Retained actor remains required by the enabled, trusted audit FK").isEqualTo(1);
    }

    private AuthzRetainedAuditBaseline() {}
}
