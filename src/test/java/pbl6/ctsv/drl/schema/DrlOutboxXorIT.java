package pbl6.ctsv.drl.schema;

import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;

import static org.assertj.core.api.Assertions.assertThat;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;
import static pbl6.ctsv.drl.fixture.DrlSqlTestSupport.*;

@Tag("drl-sql")
class DrlOutboxXorIT {
    private static DataSource source;
    private static long systemId;
    private static long version;
    private static long semester;
    private static long signing;
    private static long accounting;
    private static long job;
    private static long other;

    @BeforeAll
    static void migrate() throws Exception {
        source = DrlTestDatabase.migrateFresh();
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            var jdbc = jdbc(connection);
            systemId = insert(jdbc, "INSERT dbo.he_thong_ngoai(ma) VALUES(NEWID())");
            semester = insert(jdbc, "INSERT dbo.hoc_ky(ma) VALUES(NEWID())");
            long decision = insert(jdbc, "INSERT dbo.mghp_quyet_dinh(ma_qd) VALUES(NEWID())");
            version = insert(jdbc, "INSERT dbo.mghp_phien_ban_qd(quyet_dinh_id,lan_sua_doi) VALUES(?,1)", decision);
            signing = request(jdbc, "ctsv-drl-b5h-v1", null);
            accounting = batch(jdbc, null);
            job = outbox(jdbc);
            other = outbox(jdbc);
            connection.commit();
        }
    }

    private static long outbox(JdbcTemplate jdbc) {
        return insert(jdbc, """
                INSERT dbo.hang_cho_gui(su_kien_id,he_thong_dich_id,khoa_chong_trung)
                VALUES(NEWID(),?,NEWID())
                """, systemId);
    }

    private static long request(JdbcTemplate jdbc, String adapter, Long id) {
        return insert(jdbc, """
                INSERT dbo.yeu_cau_ky(ma_yeu_cau,phien_ban_adapter,ban_tin_gui_id) VALUES(NEWID(),?,?)
                """, adapter, id);
    }

    private static long batch(JdbcTemplate jdbc, Long id) {
        return insert(jdbc, """
                INSERT dbo.mghp_dot_gui_ke_toan(yeu_cau_ben_ngoai_id,he_thong_dich_id,phien_ban_qd_id,
                    hoc_ky_id,phien_ban_cau_truc_du_lieu,sha256_du_lieu_gui,ma_qd_luc_gui,so_qd_luc_gui,
                    ngay_qd_luc_gui,lan_sua_doi_qd_luc_gui,thoi_diem_cong_bo_luc_gui,sha256_pdf_da_ky,
                    phien_ban_adapter,ban_tin_gui_id)
                VALUES(NEWID(),?,?,?,'1',REPLICATE('a',64),'IT','1','20260101',1,SYSDATETIMEOFFSET(),
                       REPLICATE('b',64),'IT',?)
                """, systemId, version, semester, id);
    }

    @Test
    void unrelatedSigningAndAccountingWritesProceedWhileFirstTransactionIsOpen() throws Exception {
        inRollback(source, (holder, first) -> {
            assertThat(first.update("""
                    UPDATE dbo.yeu_cau_ky SET thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=?
                    """, signing)).isOne();
            inRollback(source, (waiter, second) -> {
                second.execute("SET LOCK_TIMEOUT 3000");
                long id = request(second, "ctsv-shcn-tk02-v1", null);
                assertThat(second.update("""
                        UPDATE dbo.yeu_cau_ky SET thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=?
                        """, id)).isOne();
                assertThat(second.update("UPDATE dbo.mghp_dot_gui_ke_toan SET so_lan_thu=1 WHERE id=?", accounting)).isOne();
            });
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void independentKeysProceedOnBothSides(boolean signFirst) throws Exception {
        inRollback(source, (holder, first) -> {
            assign(first, signFirst, job);
            inRollback(source, (waiter, second) -> {
                second.execute("SET LOCK_TIMEOUT 3000");
                request(second, "ctsv-p11-v1", other);
                batch(second, outbox(second));
            });
        });
    }

    @Test
    void mixedInsertChecksEveryNonNullKey() throws Exception {
        inRollback(source, (connection, jdbc) -> {
            batch(jdbc, job);
            assertSqlError(51048, () -> jdbc.update("""
                    INSERT dbo.yeu_cau_ky(ma_yeu_cau,ban_tin_gui_id)
                    VALUES(NEWID(),NULL),(NEWID(),?),(NEWID(),?)
                    """, other, job));
        });
    }

    @Test
    void mixedAccountingUpdateRejectsTheWholeStatement() throws Exception {
        inRollback(source, (connection, jdbc) -> {
            assign(jdbc, true, job);
            long free = batch(jdbc, null);
            long conflict = batch(jdbc, null);
            assertSqlError(51048, () -> jdbc.update("""
                    UPDATE dbo.mghp_dot_gui_ke_toan
                    SET ban_tin_gui_id = CASE id WHEN ? THEN ? WHEN ? THEN ? END
                    WHERE id IN (?,?,?)
                    """, free, other, conflict, job, accounting, free, conflict));
        });
        assertThat(new JdbcTemplate(source).queryForObject("""
                SELECT COUNT(*) FROM dbo.mghp_dot_gui_ke_toan WHERE ban_tin_gui_id IN (?,?)
                """, Integer.class, job, other)).isZero();
    }

    @Test
    void releasingJobAllowsHandoverButAnotherBatchCannotClaimASigningJob() throws Exception {
        inRollback(source, (connection, jdbc) -> {
            assign(jdbc, true, job);
            assign(jdbc, true, null);
            assign(jdbc, false, job);
            assign(jdbc, true, other);
            assertSqlError(51048, () -> batch(jdbc, other));
        });
    }

    private static void assign(JdbcTemplate jdbc, boolean sign, Long id) {
        int rows = sign
                ? jdbc.update("UPDATE dbo.yeu_cau_ky SET ban_tin_gui_id=? WHERE id=?", id, signing)
                : jdbc.update("UPDATE dbo.mghp_dot_gui_ke_toan SET ban_tin_gui_id=? WHERE id=?", id, accounting);
        assertThat(rows).isOne();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void oppositeClaimWaitsAndRechecksAfterCommit(boolean signFirst) throws Exception {
        race(signFirst, true);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void oppositeClaimSucceedsAfterRollback(boolean signFirst) throws Exception {
        race(signFirst, false);
    }

    private static void race(boolean signFirst, boolean commit) throws Exception {
        try (var holder = source.getConnection(); var waiter = source.getConnection();
             var pool = Executors.newSingleThreadExecutor()) {
            var first = jdbc(holder);
            var second = jdbc(waiter);
            second.execute("SET LOCK_TIMEOUT 10000");
            int owner = first.queryForObject("SELECT @@SPID", Integer.class);
            int waiting = second.queryForObject("SELECT @@SPID", Integer.class);
            holder.setAutoCommit(false);
            // The waiting statement commits on success. Read the winner from the other connection.
            boolean signingWins = commit ? signFirst : !signFirst;
            try {
                assign(first, signFirst, job);
                var claim = pool.submit(() -> {
                    if (commit) {
                        assertSqlError(51048, "Outbox job cannot belong to both signing and accounting.",
                                () -> assign(second, !signFirst, job));
                    } else {
                        assign(second, !signFirst, job);
                    }
                });
                awaitSqlBlock(source, waiting, owner);
                if (commit) {
                    holder.commit();
                } else {
                    holder.rollback();
                }
                claim.get(12, TimeUnit.SECONDS);
                assertThat(first.queryForObject("SELECT ban_tin_gui_id FROM dbo.yeu_cau_ky WHERE id=?",
                        Long.class, signing)).isEqualTo(signingWins ? job : null);
                assertThat(first.queryForObject("SELECT ban_tin_gui_id FROM dbo.mghp_dot_gui_ke_toan WHERE id=?",
                        Long.class, accounting)).isEqualTo(signingWins ? null : job);
            } finally {
                holder.rollback();
                assign(first, signingWins, null);
                holder.commit();
            }
        }
    }
}
