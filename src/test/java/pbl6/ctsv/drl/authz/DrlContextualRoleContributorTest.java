package pbl6.ctsv.drl.authz;

import java.io.PrintWriter;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.drl.config.DrlConfiguration;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.AccessMode;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRolePresence;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicScope;

import static org.assertj.core.api.Assertions.assertThat;

class DrlContextualRoleContributorTest {

    @Test
    void dataSourceConstructorSetsTwoSecondQueryTimeoutAndTargetsDrlSubsystem() {
        var contributor = new DrlContextualRoleContributor(new NoOpDataSource(), Clock.systemUTC());
        assertThat(contributor.subsystem()).isEqualTo(SubsystemCode.DRL);
        assertThat(contributor.queryTimeoutSeconds()).isEqualTo(2);
    }

    @Test
    void returnsEmptyAndShortCircuitsWhenNoOpenOrPublishedRoundsExist() {
        var sql = new RecordingJdbcTemplate();
        sql.hasActiveRound = false;
        sql.hasHistoricalRound = false;
        var clock = new MutableClock(Instant.parse("2026-12-09T00:00:00Z"));
        var contributor = new DrlContextualRoleContributor(sql, clock);

        var presences = contributor.findDynamicRoles(new UserIdentity(101L, 1001L, 2001L));

        assertThat(presences).isEmpty();
        assertThat(sql.executedSql).hasSize(1);
        assertThat(sql.executedSql.getFirst()).contains("dbo.RLDot");
        assertThat(sql.executedSql).noneMatch(q -> q.contains("RLPhieu"));
        assertThat(sql.executedSql).noneMatch(q -> q.contains("RLKhoaDot") || q.contains("RLLopDot"));
    }

    @Test
    void studentOnlyUsesRoundLifecycleCacheWithoutQueryingRlPhieuOrStaffTables() {
        var sql = new RecordingJdbcTemplate();
        sql.hasActiveRound = true;
        sql.hasHistoricalRound = true;
        var clock = new MutableClock(Instant.parse("2026-12-09T00:00:00Z"));
        var contributor = new DrlContextualRoleContributor(sql, clock);

        var first = contributor.findDynamicRoles(new UserIdentity(106L, 1001L, null));
        var second = contributor.findDynamicRoles(new UserIdentity(107L, 1002L, null));

        assertThat(first).containsExactly(
                new DynamicRolePresence(DynamicScope.CA_NHAN, DynamicRoleCode.SINH_VIEN, AccessMode.ACTIVE));
        assertThat(second).containsExactly(
                new DynamicRolePresence(DynamicScope.CA_NHAN, DynamicRoleCode.SINH_VIEN, AccessMode.ACTIVE));
        // Round lifecycle queried once inside 30s TTL; LopTruong checked in 1 combined query per student; 0 RLPhieu/GVCN/Khoa
        assertThat(sql.countMatching("dbo.RLDot WHERE")).isEqualTo(1);
        assertThat(sql.executedSql).noneMatch(q -> q.contains("RLPhieu"));
        assertThat(sql.executedSql).noneMatch(q -> q.contains("GVCNID"));
        assertThat(sql.executedSql).noneMatch(q -> q.contains("DaiDienKhoaID"));
        assertThat(sql.assigneeParameters).containsExactly(1001L, 1002L);
    }

    @Test
    void resolvesActiveAndHistoryOnlyMultiRolesWithExplicitIsNotNullSqlPredicates() {
        var sql = new RecordingJdbcTemplate();
        sql.hasActiveRound = true;
        sql.hasHistoricalRound = true;
        sql.lopTruongHistory = true;
        sql.gvcnActive = true;
        sql.khoaHistory = true;
        var contributor = new DrlContextualRoleContributor(sql, new MutableClock(Instant.parse("2026-12-09T00:00:00Z")));

        var presences = contributor.findDynamicRoles(new UserIdentity(105L, 1005L, 2005L));

        assertThat(presences).containsExactlyInAnyOrder(
                new DynamicRolePresence(DynamicScope.CA_NHAN, DynamicRoleCode.SINH_VIEN, AccessMode.ACTIVE),
                new DynamicRolePresence(DynamicScope.LOP, DynamicRoleCode.LOP_TRUONG, AccessMode.HISTORY_ONLY),
                new DynamicRolePresence(DynamicScope.LOP, DynamicRoleCode.GVCN, AccessMode.ACTIVE),
                new DynamicRolePresence(DynamicScope.DON_VI, DynamicRoleCode.KHOA, AccessMode.HISTORY_ONLY));

        assertThat(sql.executedSql).anyMatch(q -> q.contains("LopTruongID = ?") && q.contains("LopTruongID IS NOT NULL"));
        assertThat(sql.executedSql).anyMatch(q -> q.contains("GVCNID = ?") && q.contains("GVCNID IS NOT NULL"));
        assertThat(sql.executedSql).anyMatch(q -> q.contains("DaiDienKhoaID = ?") && q.contains("DaiDienKhoaID IS NOT NULL"));
        assertThat(sql.executedSql).noneMatch(q -> q.contains("RLPhieu"));
        // Student ID (1005) checked once for LopTruong; Staff ID (2005) checked once each for GVCN and Khoa
        assertThat(sql.assigneeParameters).containsExactly(1005L, 2005L, 2005L);
    }

    @Test
    void roundLifecycleCacheExpiresAfterThirtySecondsAndHonorsImmediateAndAfterCommitInvalidation() {
        var sql = new RecordingJdbcTemplate();
        sql.hasActiveRound = false;
        sql.hasHistoricalRound = true;
        var clock = new MutableClock(Instant.parse("2026-12-09T00:00:00Z"));
        var contributor = new DrlContextualRoleContributor(sql, clock);

        // Initial load: HISTORY_ONLY
        assertThat(contributor.findDynamicRoles(new UserIdentity(10L, 100L, null)))
                .containsExactly(new DynamicRolePresence(
                        DynamicScope.CA_NHAN, DynamicRoleCode.SINH_VIEN, AccessMode.HISTORY_ONLY));
        assertThat(sql.countMatching("dbo.RLDot WHERE")).isEqualTo(1);

        // Round opens in DB, but within 29s cache still serves HISTORY_ONLY without extra RLDot query
        sql.hasActiveRound = true;
        clock.advance(Duration.ofSeconds(29));
        assertThat(contributor.findDynamicRoles(new UserIdentity(10L, 100L, null)))
                .containsExactly(new DynamicRolePresence(
                        DynamicScope.CA_NHAN, DynamicRoleCode.SINH_VIEN, AccessMode.HISTORY_ONLY));
        assertThat(sql.countMatching("dbo.RLDot WHERE")).isEqualTo(1);

        // At 30s TTL boundary, cache reloads and observes ACTIVE
        clock.advance(Duration.ofSeconds(1));
        assertThat(contributor.findDynamicRoles(new UserIdentity(10L, 100L, null)))
                .containsExactly(new DynamicRolePresence(
                        DynamicScope.CA_NHAN, DynamicRoleCode.SINH_VIEN, AccessMode.ACTIVE));
        assertThat(sql.countMatching("dbo.RLDot WHERE")).isEqualTo(2);

        // Immediate invalidate forces reload within TTL
        sql.hasActiveRound = false;
        contributor.invalidate();
        assertThat(contributor.findDynamicRoles(new UserIdentity(10L, 100L, null)))
                .containsExactly(new DynamicRolePresence(
                        DynamicScope.CA_NHAN, DynamicRoleCode.SINH_VIEN, AccessMode.HISTORY_ONLY));
        assertThat(sql.countMatching("dbo.RLDot WHERE")).isEqualTo(3);

        // invalidateAfterCommit waits until TransactionSynchronization.afterCommit fires
        sql.hasActiveRound = true;
        TransactionSynchronizationManager.initSynchronization();
        try {
            contributor.invalidateAfterCommit();
            assertThat(contributor.findDynamicRoles(new UserIdentity(10L, 100L, null)))
                    .containsExactly(new DynamicRolePresence(
                            DynamicScope.CA_NHAN, DynamicRoleCode.SINH_VIEN, AccessMode.HISTORY_ONLY));
            for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
                sync.afterCommit();
            }
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
        assertThat(contributor.findDynamicRoles(new UserIdentity(10L, 100L, null)))
                .containsExactly(new DynamicRolePresence(
                        DynamicScope.CA_NHAN, DynamicRoleCode.SINH_VIEN, AccessMode.ACTIVE));
        assertThat(sql.countMatching("dbo.RLDot WHERE")).isEqualTo(4);

        // invalidateAfterCommit outside an active transaction clears cache immediately
        sql.hasActiveRound = false;
        contributor.invalidateAfterCommit();
        assertThat(contributor.findDynamicRoles(new UserIdentity(10L, 100L, null)))
                .containsExactly(new DynamicRolePresence(
                        DynamicScope.CA_NHAN, DynamicRoleCode.SINH_VIEN, AccessMode.HISTORY_ONLY));
        assertThat(sql.countMatching("dbo.RLDot WHERE")).isEqualTo(5);
    }

    @Test
    void concurrentInvalidationDuringLifecycleLoadPreventsCachingStaleSnapshot() {
        var sql = new RecordingJdbcTemplate();
        sql.hasActiveRound = false;
        sql.hasHistoricalRound = true;
        var clock = new MutableClock(Instant.parse("2026-12-09T00:00:00Z"));
        var contributor = new DrlContextualRoleContributor(sql, clock);

        // Simulate DRL-105 committing and calling invalidate() while a slow bootstrap query is reading pre-commit RLDot
        sql.onLifecycleQuery = () -> {
            sql.onLifecycleQuery = null;
            sql.hasActiveRound = true;
            contributor.invalidate();
        };

        var first = contributor.findDynamicRoles(new UserIdentity(30L, 300L, null));
        assertThat(first).containsExactly(
                new DynamicRolePresence(DynamicScope.CA_NHAN, DynamicRoleCode.SINH_VIEN, AccessMode.HISTORY_ONLY));
        assertThat(sql.countMatching("dbo.RLDot WHERE")).isEqualTo(1);

        // Same instant (within 30s TTL): stale snapshot MUST NOT have been cached, so next call reloads ACTIVE immediately
        var second = contributor.findDynamicRoles(new UserIdentity(30L, 300L, null));
        assertThat(second).containsExactly(
                new DynamicRolePresence(DynamicScope.CA_NHAN, DynamicRoleCode.SINH_VIEN, AccessMode.ACTIVE));
        assertThat(sql.countMatching("dbo.RLDot WHERE")).isEqualTo(2);
    }

    @Test
    void shortCircuitsStatusQueriesBasedOnLifecycleAndActiveMatch() {
        var sql = new RecordingJdbcTemplate();
        sql.hasActiveRound = true;
        sql.hasHistoricalRound = true;
        sql.lopTruongActive = true;
        sql.gvcnActive = true;
        sql.khoaActive = true;
        var contributor = new DrlContextualRoleContributor(sql, new MutableClock(Instant.parse("2026-12-09T00:00:00Z")));

        var presences = contributor.findDynamicRoles(new UserIdentity(20L, 200L, 300L));

        assertThat(presences).containsExactlyInAnyOrder(
                new DynamicRolePresence(DynamicScope.CA_NHAN, DynamicRoleCode.SINH_VIEN, AccessMode.ACTIVE),
                new DynamicRolePresence(DynamicScope.LOP, DynamicRoleCode.LOP_TRUONG, AccessMode.ACTIVE),
                new DynamicRolePresence(DynamicScope.LOP, DynamicRoleCode.GVCN, AccessMode.ACTIVE),
                new DynamicRolePresence(DynamicScope.DON_VI, DynamicRoleCode.KHOA, AccessMode.ACTIVE));
        // When both active and historical rounds exist, each role resolves in 1 combined IN (1, 2) query (3 total, not 6)
        assertThat(sql.assigneeParameters).containsExactly(200L, 300L, 300L);
        assertThat(sql.statusParameters).isEmpty();

        // When only an active round exists (no published historical rounds), non-monitor student must NOT query TrangThai = 2
        sql.executedSql.clear();
        sql.statusParameters.clear();
        sql.assigneeParameters.clear();
        sql.hasActiveRound = true;
        sql.hasHistoricalRound = false;
        sql.lopTruongActive = false;
        sql.lopTruongHistory = true;
        contributor.invalidate();

        var activeOnlyStudent = contributor.findDynamicRoles(new UserIdentity(22L, 202L, null));
        assertThat(activeOnlyStudent).containsExactly(
                new DynamicRolePresence(DynamicScope.CA_NHAN, DynamicRoleCode.SINH_VIEN, AccessMode.ACTIVE));
        assertThat(sql.statusParameters).containsOnly(1);
        assertThat(sql.assigneeParameters).containsExactly(202L);

        // When only historical rounds exist, must NOT issue TrangThai = 1 queries
        sql.executedSql.clear();
        sql.statusParameters.clear();
        sql.assigneeParameters.clear();
        sql.hasActiveRound = false;
        sql.hasHistoricalRound = true;
        sql.khoaHistory = true;
        contributor.invalidate();

        var historical = contributor.findDynamicRoles(new UserIdentity(21L, null, 300L));
        assertThat(historical).containsExactly(
                new DynamicRolePresence(DynamicScope.DON_VI, DynamicRoleCode.KHOA, AccessMode.HISTORY_ONLY));
        assertThat(sql.statusParameters).containsOnly(2);
        // Staff identity checks both GVCN and KHOA against TrangThai = 2
        assertThat(sql.assigneeParameters).containsExactly(300L, 300L);
    }

    @Test
    void drlConfigurationRegistersContributorWithoutCreatingSecondJdbcTemplateBean() {
        // Without DataSource: context loads cleanly and skips contributor bean
        new ApplicationContextRunner()
                .withUserConfiguration(DrlConfiguration.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(DrlContextualRoleContributor.class);
                });

        // With DataSource + Boot JdbcTemplateAutoConfiguration: exactly 1 JdbcTemplate bean and 1 DRL contributor
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(JdbcTemplateAutoConfiguration.class))
                .withUserConfiguration(DrlConfiguration.class)
                .withBean(DataSource.class, NoOpDataSource::new)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBeansOfType(JdbcTemplate.class)).hasSize(1);
                    assertThat(context.getBeansOfType(SubsystemContextualRoleContributor.class))
                            .hasSize(1)
                            .values()
                            .first()
                            .isInstanceOf(DrlContextualRoleContributor.class);
                    var contributor = context.getBean(DrlContextualRoleContributor.class);
                    assertThat(contributor.queryTimeoutSeconds()).isEqualTo(2);
                });
    }

    @Test
    void returnsEmptyForNullIdentityOrUserWithoutStudentAndStaffIds() {
        var sql = new RecordingJdbcTemplate();
        sql.hasActiveRound = true;
        var contributor = new DrlContextualRoleContributor(sql, new MutableClock(Instant.parse("2026-12-09T00:00:00Z")));

        assertThat(contributor.findDynamicRoles(null)).isEmpty();
        assertThat(contributor.findDynamicRoles(new UserIdentity(1L, null, null))).isEmpty();
        assertThat(sql.executedSql).isEmpty();
    }

    private static final class RecordingJdbcTemplate extends JdbcTemplate {
        final List<String> executedSql = new ArrayList<>();
        final List<Long> assigneeParameters = new ArrayList<>();
        final List<Integer> statusParameters = new ArrayList<>();
        Runnable onLifecycleQuery;
        boolean hasActiveRound;
        boolean hasHistoricalRound;
        boolean lopTruongActive;
        boolean lopTruongHistory;
        boolean gvcnActive;
        boolean gvcnHistory;
        boolean khoaActive;
        boolean khoaHistory;

        @Override
        public <T> T queryForObject(String sql, RowMapper<T> rowMapper) {
            executedSql.add(sql);
            throw new UnsupportedOperationException("Unexpected RowMapper queryForObject: " + sql);
        }

        @Override
        public <T> List<T> query(String sql, RowMapper<T> rowMapper) {
            executedSql.add(sql);
            if (sql.contains("dbo.RLDot")) {
                boolean activeSnapshot = hasActiveRound;
                boolean historicalSnapshot = hasHistoricalRound;
                if (onLifecycleQuery != null) {
                    onLifecycleQuery.run();
                }
                @SuppressWarnings("unchecked")
                T row = (T) mapLifecycle(rowMapper, activeSnapshot, historicalSnapshot);
                return List.of(row);
            }
            throw new UnsupportedOperationException("Unexpected query: " + sql);
        }

        private <T> T mapLifecycle(RowMapper<T> mapper, boolean activeValue, boolean historicalValue) {
            try {
                var rs = (ResultSet) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{ResultSet.class},
                        (proxy, method, args) -> {
                            if ("getInt".equals(method.getName())) {
                                int col = args[0] instanceof Integer i ? i : ("has_active".equals(args[0]) ? 1 : 2);
                                return col == 1 ? (activeValue ? 1 : 0) : (historicalValue ? 1 : 0);
                            }
                            if ("getBoolean".equals(method.getName())) {
                                int col = args[0] instanceof Integer i ? i : ("has_active".equals(args[0]) ? 1 : 2);
                                return col == 1 ? activeValue : historicalValue;
                            }
                            throw new UnsupportedOperationException(method.getName());
                        });
                return mapper.mapRow(rs, 0);
            } catch (SQLException ex) {
                throw new IllegalStateException(ex);
            }
        }

        @Override
        public <T> T queryForObject(String sql, Class<T> requiredType, Object... args) {
            executedSql.add(sql);
            assigneeParameters.add(((Number) args[0]).longValue());
            if (args.length == 1) {
                boolean activeMatch;
                boolean historyMatch;
                if (sql.contains("LopTruongID")) {
                    activeMatch = lopTruongActive;
                    historyMatch = lopTruongHistory;
                } else if (sql.contains("GVCNID")) {
                    activeMatch = gvcnActive;
                    historyMatch = gvcnHistory;
                } else if (sql.contains("DaiDienKhoaID")) {
                    activeMatch = khoaActive;
                    historyMatch = khoaHistory;
                } else {
                    throw new UnsupportedOperationException("Unexpected SQL: " + sql);
                }
                Integer mode;
                if (activeMatch) {
                    mode = 2;
                } else if (historyMatch) {
                    mode = 1;
                } else {
                    mode = null;
                }
                return requiredType.cast(mode);
            }
            int status = ((Number) args[1]).intValue();
            statusParameters.add(status);
            boolean matched;
            if (sql.contains("LopTruongID")) {
                matched = status == 1 ? lopTruongActive : (status == 2 && lopTruongHistory);
            } else if (sql.contains("GVCNID")) {
                matched = status == 1 ? gvcnActive : (status == 2 && gvcnHistory);
            } else if (sql.contains("DaiDienKhoaID")) {
                matched = status == 1 ? khoaActive : (status == 2 && khoaHistory);
            } else {
                throw new UnsupportedOperationException("Unexpected SQL: " + sql);
            }
            return requiredType.cast(matched ? 1 : 0);
        }

        long countMatching(String fragment) {
            return executedSql.stream().filter(s -> s.contains(fragment)).count();
        }
    }

    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> current;

        MutableClock(Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        void advance(Duration delta) {
            current.updateAndGet(t -> t.plus(delta));
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }

    private static final class NoOpDataSource implements DataSource {
        @Override public Connection getConnection() { throw new UnsupportedOperationException(); }
        @Override public Connection getConnection(String u, String p) { throw new UnsupportedOperationException(); }
        @Override public PrintWriter getLogWriter() { return null; }
        @Override public void setLogWriter(PrintWriter out) {}
        @Override public void setLoginTimeout(int seconds) {}
        @Override public int getLoginTimeout() { return 0; }
        @Override public Logger getParentLogger() { return Logger.getGlobal(); }
        @Override public <T> T unwrap(Class<T> iface) { throw new UnsupportedOperationException(); }
        @Override public boolean isWrapperFor(Class<?> iface) { return false; }
    }
}
