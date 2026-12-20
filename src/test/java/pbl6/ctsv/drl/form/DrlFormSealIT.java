package pbl6.ctsv.drl.form;

import org.junit.jupiter.api.Tag;
import pbl6.ctsv.drl.fixture.DrlSqlTestSupport;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import com.microsoft.sqlserver.jdbc.SQLServerException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.shared.audit.AuditWriter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;
import static pbl6.ctsv.drl.fixture.DrlFormFixture.begin;
import static pbl6.ctsv.drl.fixture.DrlFormFixture.call;
import static pbl6.ctsv.drl.fixture.DrlFormFixture.createPayload;
import static pbl6.ctsv.drl.fixture.DrlFormFixture.criterionId;
import static pbl6.ctsv.drl.fixture.DrlFormFixture.derivePayload;
import static pbl6.ctsv.drl.fixture.DrlFormFixture.newCode;
import static pbl6.ctsv.drl.fixture.DrlSqlTestSupport.jdbc;

@Tag("drl-sql")
class DrlFormSealIT {
    private static DataSource source;

    @BeforeAll
    static void migrateGuardedDatabase() throws SQLException {
        source = DrlTestDatabase.migrateFresh();
    }

    @Test
    void createsAndSealsWholeTreeWithNewParentIdsAndExactDecimalPoints() throws Exception {
        rollbackTransaction(connection -> {
            String code = newCode();
            var version = call(connection, null, createPayload(code));
            assertThat(version.id()).isPositive();
            assertThat(version.code()).isEqualTo(code);
            assertThat(version.version()).isEqualTo(1);
            assertThat(version.baseId()).isNull();

            var jdbc = jdbc(connection);
            assertThat(jdbc.queryForObject("SELECT DaNiemPhong FROM dbo.RLBieuMau WHERE ID=?", Boolean.class, version.id()))
                    .isTrue();
            assertThat(jdbc.queryForList("""
                    SELECT c.MaNoiDung FROM dbo.RLBieuMauCT c JOIN dbo.RLNhomTieuChi n ON n.ID=c.NhomTieuChiID
                    WHERE n.BieuMauID=? ORDER BY c.ThuTu
                    """, String.class, version.id())).containsExactly("NOTE", "ONE", "TWO", "ZERO");
            var guidance = jdbc.queryForMap("""
                    SELECT p.MaNoiDung AS ParentCode, p.DiemToiDa AS ParentScore, c.DiemToiDa AS GuidanceScore,
                           p.NhomTieuChiID AS ParentGroup, c.NhomTieuChiID AS GuidanceGroup
                    FROM dbo.RLBieuMauCT c JOIN dbo.RLNhomTieuChi n ON n.ID=c.NhomTieuChiID
                    JOIN dbo.RLBieuMauCT p ON p.ID=c.TieuChiChaID
                    WHERE n.BieuMauID=? AND c.MaNoiDung=N'NOTE'
                    """, version.id());
            assertThat(guidance).containsEntry("ParentCode", "ZERO")
                    .containsEntry("ParentScore", new BigDecimal("0.00")).containsEntry("GuidanceScore", null);
            assertThat(guidance.get("GuidanceGroup")).isEqualTo(guidance.get("ParentGroup"));
            assertThat(jdbc.queryForObject("SELECT DiemToiDa FROM dbo.RLBieuMauCT WHERE ID=?", BigDecimal.class,
                    criterionId(jdbc, version.id(), 3, "ONE"))).isEqualTo(new BigDecimal("7.20"));
            assertThat(jdbc.queryForList("SELECT DiemToiThieu FROM dbo.RLXepLoai WHERE BieuMauID=? ORDER BY DiemToiThieu",
                    BigDecimal.class, version.id())).containsExactly(new BigDecimal("0.00"), new BigDecimal("8.10"));
        });
    }

    @Test
    void sealsAllCriteriaAndRatingsEvenWhenTheCallerLimitsRowCount() throws Exception {
        rollbackTransaction(connection -> {
            String payload = """
                    {"formCode":"%s","title":"Mẫu đủ dòng","maxScore":"10","groups":[
                      {"displayOrder":1,"name":"Nhóm","maxScore":"10","criteria":[
                        {"criterionCode":"A","kind":"SCORING","displayOrder":1,"content":"A","maxScore":"5"},
                        {"criterionCode":"B","kind":"SCORING","displayOrder":2,"content":"B","maxScore":"5"}
                      ]}
                    ],"ratingThresholds":[{"minScore":"0","label":"Kém"},{"minScore":"5","label":"Đạt"}]}
                    """.formatted(newCode());
            var jdbc = jdbc(connection);
            // Set the limit in the same batch so JDBC cannot reset it before EXEC.
            long id = jdbc.queryForObject("SET ROWCOUNT 1; EXEC dbo.RL_TaoBieuMau @BaseFormVersionID=NULL, @Payload=?",
                    (rs, row) -> rs.getLong("FormVersionId"), payload);
            jdbc.execute("SET ROWCOUNT 0");
            assertThat(jdbc.queryForObject("SELECT DaNiemPhong FROM dbo.RLBieuMau WHERE ID=?", Boolean.class, id)).isTrue();
            assertThat(jdbc.queryForList("""
                    SELECT c.MaNoiDung FROM dbo.RLBieuMauCT c JOIN dbo.RLNhomTieuChi n ON n.ID=c.NhomTieuChiID
                    WHERE n.BieuMauID=? ORDER BY c.ThuTu
                    """, String.class, id)).containsExactly("A", "B");
            assertThat(jdbc.queryForList("SELECT TenXepLoai FROM dbo.RLXepLoai WHERE BieuMauID=? ORDER BY DiemToiThieu",
                    String.class, id)).containsExactly("Kém", "Đạt");
        });
    }

    @Test
    void checksTrimmedParentCodeLengthBeforeMatchingEquivalentUnicode() throws Exception {
        rollbackTransaction(connection -> {
            String prefix = "A".repeat(63);
            String scoringCode = prefix + "é";
            var base = call(connection, null, createPayload(newCode()).replace("ZERO", "\u00a0" + scoringCode + " "));
            var jdbc = jdbc(connection);
            assertThat(jdbc.queryForObject("SELECT TieuChiChaID FROM dbo.RLBieuMauCT WHERE ID=?", Long.class,
                    criterionId(jdbc, base.id(), 3, "NOTE"))).isEqualTo(criterionId(jdbc, base.id(), 3, scoringCode));

            // Same collation key, but the decomposed parent reference uses 65 UTF-16 units.
            String invalid = derivePayload()
                    .replace("\"parentCriterionCode\":\"ZERO\"", "\"parentCriterionCode\":\"" + prefix + "e\u0301\"")
                    .replace("ZERO", scoringCode);
            assertSqlError(51726, () -> call(connection, base.id(), invalid));
        });
    }

    @Test
    void derivesFromAnOlderSourceWhileAllocatingTheNextCodeVersion() throws Exception {
        rollbackTransaction(connection -> {
            var base = call(connection, null, createPayload(newCode()));
            call(connection, base.id(), derivePayload());
            var derived = call(connection, base.id(), derivePayload().replace("Mẫu điểm rèn luyện tổng hợp", "Bản kế thừa"));

            assertThat(derived.code()).isEqualTo(base.code());
            assertThat(derived.id()).isNotEqualTo(base.id());
            assertThat(derived.version()).isEqualTo(3);
            assertThat(derived.baseId()).isEqualTo(base.id());
            var jdbc = jdbc(connection);
            assertThat(jdbc.queryForObject("SELECT PhienBanGocID FROM dbo.RLBieuMau WHERE ID=?", Long.class, derived.id()))
                    .isEqualTo(base.id());
            assertThat(jdbc.queryForObject("SELECT TenBieuMau FROM dbo.RLBieuMau WHERE ID=?", String.class, base.id()))
                    .isEqualTo("Mẫu điểm rèn luyện tổng hợp");
            assertThat(jdbc.queryForObject("SELECT TenBieuMau FROM dbo.RLBieuMau WHERE ID=?", String.class, derived.id()))
                    .isEqualTo("Bản kế thừa");
            long baseCriterion = criterionId(jdbc, base.id(), 3, "ZERO");
            long derivedCriterion = criterionId(jdbc, derived.id(), 3, "ZERO");
            assertThat(derivedCriterion).isNotEqualTo(baseCriterion);
            assertThat(jdbc.queryForObject("SELECT TieuChiChaID FROM dbo.RLBieuMauCT WHERE ID=?", Long.class,
                    criterionId(jdbc, derived.id(), 3, "NOTE"))).isEqualTo(derivedCriterion);
        });
    }

    @Test
    @Timeout(30)
    void concurrentDerivationsWaitAndCommitDistinctSequentialVersions() throws Exception {
        // A committed source and two committed results are needed to observe the database race across sessions.
        try (var owner = source.getConnection(); var executor = Executors.newSingleThreadExecutor()) {
            begin(owner);
            var base = call(owner, null, createPayload(newCode()));
            owner.commit();
            begin(owner);
            try {
                var first = call(owner, base.id(), derivePayload());
                int ownerSession = sessionId(owner);
                var waitingSession = new CompletableFuture<Integer>();
                var waiting = executor.submit(() -> {
                    try (var contender = source.getConnection()) {
                        begin(contender);
                        try {
                            waitingSession.complete(sessionId(contender));
                            var result = call(contender, base.id(), derivePayload());
                            contender.commit();
                            return result;
                        } finally {
                            contender.rollback();
                        }
                    }
                });

                DrlSqlTestSupport.awaitSqlBlock(source, waitingSession.get(5, TimeUnit.SECONDS), ownerSession);
                assertThat(waiting.isDone()).isFalse();
                owner.commit();
                var second = waiting.get(5, TimeUnit.SECONDS);

                assertThat(first.version()).isEqualTo(2);
                assertThat(second.version()).isEqualTo(3);
                assertThat(second.id()).isNotEqualTo(first.id());
                assertThat(second.baseId()).isEqualTo(base.id());
                assertThat(new JdbcTemplate(source).queryForList("""
                        SELECT SoPhienBan FROM dbo.RLBieuMau WHERE MaBieuMau=? AND DaNiemPhong=1 ORDER BY SoPhienBan
                        """, Integer.class, base.code())).containsExactly(1, 2, 3);
            } finally {
                owner.rollback();
            }
        }
    }

    @Test
    @Timeout(30)
    void concurrentCreatesForSameNewCodeWaitAndRejectDuplicateWith51727() throws Exception {
        String code = newCode();
        try (var owner = source.getConnection(); var executor = Executors.newSingleThreadExecutor()) {
            begin(owner);
            try {
                var first = call(owner, null, createPayload(code));
                int ownerSession = sessionId(owner);
                var waitingSession = new CompletableFuture<Integer>();
                var waiting = executor.submit(() -> {
                    try (var contender = source.getConnection()) {
                        begin(contender);
                        try {
                            waitingSession.complete(sessionId(contender));
                            var failure = assertSqlError(51727, () -> call(contender, null, createPayload(code)));
                            assertThat(failure.getSQLServerError().getProcedureName())
                                    .isIn("RL_TaoBieuMau", "dbo.RL_TaoBieuMau");
                            return failure.getErrorCode();
                        } finally {
                            contender.rollback();
                        }
                    }
                });

                DrlSqlTestSupport.awaitSqlBlock(source, waitingSession.get(5, TimeUnit.SECONDS), ownerSession);
                assertThat(waiting.isDone()).isFalse();
                owner.commit();
                assertThat(waiting.get(5, TimeUnit.SECONDS)).isEqualTo(51727);
                assertThat(first.version()).isEqualTo(1);
                assertThat(new JdbcTemplate(source).queryForObject(
                        "SELECT COUNT(*) FROM dbo.RLBieuMau WHERE MaBieuMau=?", Integer.class, code)).isEqualTo(1);
            } finally {
                owner.rollback();
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidTrees")
    void rejectsInvalidTreeWithoutLeavingAVersion(String description, String literal, String replacement, int errorCode) throws Exception {
        String code = newCode();
        String valid = createPayload(code);
        String invalid = valid.replace(literal, replacement);
        assertThat(invalid).as(description).isNotEqualTo(valid);

        rollbackTransaction(connection -> {
            var failure = assertSqlError(errorCode, () -> call(connection, null, invalid));
            assertThat(failure.getSQLServerError().getProcedureName()).isIn("RL_TaoBieuMau", "dbo.RL_TaoBieuMau");
        });

        assertThat(new JdbcTemplate(source).queryForObject("SELECT COUNT(*) FROM dbo.RLBieuMau WHERE MaBieuMau=?",
                Integer.class, code)).isZero();
    }

    private static Stream<Arguments> invalidTrees() {
        return Stream.of(
                Arguments.of("reject a whitespace-only title while preserving valid multiline text",
                        "Mẫu điểm rèn luyện tổng hợp", "\\t\\n", 51726),
                Arguments.of("reject a padded criterion kind", "\"SCORING\"", "\"SCORING \"", 51726),
                Arguments.of("reject a form maximum with a redundant second decimal",
                        "\"10\",\"generalInstructions\"", "\"10.00\",\"generalInstructions\"", 51726),
                Arguments.of("reject a group maximum with a redundant second decimal",
                        "\"10\",\"criteria\"", "\"10.00\",\"criteria\"", 51726),
                Arguments.of("reject out-of-range form and group ceilings", "\"10\"", "\"1000\"", 51726),
                Arguments.of("reject trailing hundredths", "\"7.2\"", "\"2.30\"", 51726),
                Arguments.of("reject a criterion in hundredths", "\"7.2\"", "\"2.35\"", 51726),
                Arguments.of("reject a threshold in hundredths", "\"8.1\"", "\"8.15\"", 51726),
                Arguments.of("reject excess decimal precision before SQL rounding", "\"7.2\"", "\"7.251\"", 51726),
                Arguments.of("reject a score sent as a JSON number", "\"7.2\"", "7.2", 51726),
                Arguments.of("reject a scoring line beyond the group ceiling", "\"7.2\"", "\"10.1\"", 51726),
                Arguments.of("reject group ceilings whose total differs from the form ceiling",
                        "\"10\",\"criteria\"", "\"9\",\"criteria\"", 51726),
                Arguments.of("reject a duplicate criterion code under the database collation", "\"TWO\"", "\"one\"", 51726),
                Arguments.of("reject duplicate criterion display order in a group", "\"displayOrder\":6", "\"displayOrder\":5", 51726),
                Arguments.of("reject duplicate thresholds with different decimal spelling", "\"8.1\"", "\"0.0\"", 51726),
                Arguments.of("reject a rating scale without a zero threshold", "\"minScore\":\"0\"", "\"minScore\":\"0.1\"", 51726),
                Arguments.of("reject a threshold beyond the form ceiling", "\"8.1\"", "\"10.1\"", 51726),
                Arguments.of("reject case-variant JSON property keys under binary collation",
                        "\"title\":", "\"Title\":", 51726),
                Arguments.of("reject guidance whose parent is another guidance line", "\"parentCriterionCode\":\"ZERO\"",
                        "\"parentCriterionCode\":\"NOTE\"", 51705));
    }

    @Test
    void creatingTheSameCodeWithDifferentCaseConflictsUnderDatabaseCollation() throws Exception {
        rollbackTransaction(connection -> {
            String code = newCode();
            call(connection, null, createPayload(code));
            assertSqlError(51727, () -> call(connection, null, createPayload(code.toLowerCase(Locale.ROOT))));
        });
    }

    @Test
    void derivesOnlyFromAnExistingVersion() throws Exception {
        rollbackTransaction(connection ->
                assertSqlError(51728, () -> call(connection, Long.MAX_VALUE, derivePayload())));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("sealedMutations")
    void rejectsChangesToAnUnpinnedSealedTree(String description, String sql) throws Exception {
        rollbackTransaction(connection -> {
            var version = call(connection, null, createPayload(newCode()));
            assertSqlError(51725, () -> executeUpdate(connection, sql, version.id()));
        });
    }

    private static Stream<Arguments> sealedMutations() {
        return Stream.of(
                Arguments.of("rename sealed root", "UPDATE dbo.RLBieuMau SET TenBieuMau=N'Đổi tên' WHERE ID=?"),
                Arguments.of("unseal root", "UPDATE dbo.RLBieuMau SET DaNiemPhong=0 WHERE ID=?"),
                Arguments.of("insert group into sealed version", """
                        INSERT dbo.RLNhomTieuChi(BieuMauID,TenNhom,ThuTu,DiemToiDa) VALUES (?,N'Nhóm thêm',99,0)
                        """),
                Arguments.of("update group in sealed version", """
                        UPDATE dbo.RLNhomTieuChi SET TenNhom=N'Đổi nhóm' WHERE BieuMauID=?
                        """),
                Arguments.of("insert score line into sealed version", """
                        INSERT dbo.RLBieuMauCT(NhomTieuChiID,MaNoiDung,LoaiDong,NoiDung,ThuTu,DiemToiDa)
                        SELECT ID,N'THEM',0,N'Dòng thêm',99,0 FROM dbo.RLNhomTieuChi WHERE BieuMauID=?
                        """),
                Arguments.of("update guidance in sealed version", """
                        UPDATE c SET NoiDung=N'Đổi hướng dẫn' FROM dbo.RLBieuMauCT c
                        JOIN dbo.RLNhomTieuChi n ON n.ID=c.NhomTieuChiID WHERE n.BieuMauID=? AND c.MaNoiDung=N'NOTE'
                        """),
                Arguments.of("delete standalone score line from sealed version", """
                        DELETE c FROM dbo.RLBieuMauCT c JOIN dbo.RLNhomTieuChi n ON n.ID=c.NhomTieuChiID
                        WHERE n.BieuMauID=? AND c.MaNoiDung=N'ONE'
                        """),
                Arguments.of("delete rating from sealed version", "DELETE FROM dbo.RLXepLoai WHERE BieuMauID=?"));
    }

    @Test
    void cannotDeleteACompleteUnpinnedSealedVersion() throws Exception {
        rollbackTransaction(connection -> {
            var form = call(connection, null, createPayload(newCode()));
            // SQL Server enforces the child FK before the AFTER DELETE guard on a complete tree.
            try (var delete = connection.prepareStatement("DELETE dbo.RLBieuMau WHERE ID=?")) {
                delete.setLong(1, form.id());
                assertSqlError(547, delete::executeUpdate);
            }
            assertThat(jdbc(connection).queryForObject("SELECT COUNT(*) FROM dbo.RLBieuMau WHERE ID=?",
                    Integer.class, form.id())).isEqualTo(1);
        });
    }

    @Test
    void ownerCannotInsertEvenAnUnsealedRootOutsideTheProcedure() throws Exception {
        rollbackTransaction(connection -> assertSqlError(51725, () -> executeUpdate(connection, """
                INSERT dbo.RLBieuMau(MaBieuMau,SoPhienBan,TenBieuMau,DiemToiDa,DaNiemPhong)
                VALUES (?,1,N'Draft outside procedure',10,0)
                """, newCode())));
    }

    @ParameterizedTest(name = "sealed version is the destination = {0}")
    @ValueSource(booleans = {false, true})
    void validatesBothOldAndNewParentWhenMovingAChild(boolean sealedIsDestination) throws Exception {
        rollbackTransaction(connection -> {
            var sealed = call(connection, null, createPayload(newCode()));
            var draft = stageUnsealedForGuardTest(connection);
            var jdbc = jdbc(connection);
            long sealedGroupId = jdbc.queryForObject("SELECT ID FROM dbo.RLNhomTieuChi WHERE BieuMauID=?", Long.class, sealed.id());
            long sealedStandaloneScore = criterionId(jdbc, sealed.id(), 3, "ONE");

            long destination = sealedIsDestination ? sealedGroupId : draft.groupId();
            long child = sealedIsDestination ? draft.criterionId() : sealedStandaloneScore;
            assertSqlError(51725, () -> executeUpdate(connection,
                    "UPDATE dbo.RLBieuMauCT SET NhomTieuChiID=? WHERE ID=?", destination, child));
        });
    }

    @Test
    void unsealedGuidanceRequiresAScoringParentInItsOwnGroup() throws Exception {
        rollbackTransaction(connection -> {
            var draft = stageUnsealedForGuardTest(connection);
            long otherGroup = insert(jdbc(connection), """
                    INSERT dbo.RLNhomTieuChi(BieuMauID,TenNhom,ThuTu,DiemToiDa)
                    VALUES (?,N'Nhóm khác',1,0)
                    """, draft.id());
            assertSqlError(51705, () -> executeUpdate(connection, """
                    INSERT dbo.RLBieuMauCT(NhomTieuChiID,MaNoiDung,LoaiDong,TieuChiChaID,NoiDung,ThuTu)
                    VALUES (?,N'NOTE',1,?,N'Hướng dẫn',1)
                    """, otherGroup, draft.criterionId()));
        });
    }

    @Test
    void roundCannotPinACompleteButUnsealedForm() throws Exception {
        rollbackTransaction(connection -> {
            var draft = stageUnsealedForGuardTest(connection);
            long semesterId = insert(jdbc(connection), "INSERT dbo.hoc_ky(ma) VALUES (?)", newCode());

            assertSqlError(51725, () -> executeUpdate(connection, """
                    INSERT dbo.RLDot(MaDot,TenDot,HocKyID,BieuMauID,BatDauSV,KetThucSV,BatDauLop,KetThucLop,BatDauKhoa,KetThucKhoa)
                    SELECT ?,N'Đợt test chưa niêm phong',?,?,DATEADD(day,-2,t),DATEADD(day,-1,t),
                           t,DATEADD(day,1,t),t,DATEADD(day,2,t)
                    FROM (VALUES (SYSDATETIMEOFFSET())) AS schedule(t)
                    """, newCode(), semesterId, draft.id()));
        });
    }

    @ParameterizedTest(name = "runtime cannot issue DML against {0}")
    @ValueSource(strings = {"RLBieuMau", "RLNhomTieuChi", "RLBieuMauCT", "RLXepLoai"})
    void restrictedRuntimeCanExecuteTheProcedureAndReadButCannotDeleteTableRows(String table) throws Exception {
        rollbackTransaction(connection -> {
            var jdbc = jdbc(connection);
            jdbc.execute("CREATE USER drl_form_runtime_it WITHOUT LOGIN");
            jdbc.execute("ALTER ROLE drl_form_runtime ADD MEMBER drl_form_runtime_it");
            jdbc.execute("EXECUTE AS USER=N'drl_form_runtime_it'");
            try {
                var version = call(connection, null, createPayload(newCode()));
                assertThat(jdbc.queryForObject("SELECT DaNiemPhong FROM dbo.RLBieuMau WHERE ID=?", Boolean.class, version.id()))
                        .isTrue();
                String objectName = "dbo." + table;
                assertThat(jdbc.queryForList("""
                        SELECT DISTINCT permission_name FROM sys.fn_my_permissions(?, 'OBJECT')
                        WHERE permission_name IN ('SELECT', 'INSERT', 'UPDATE', 'DELETE')
                        """, String.class, objectName)).containsExactly("SELECT");
                assertSqlError(229, () -> executeUpdate(connection, "DELETE FROM dbo." + table + " WHERE 1=0"));
            } finally {
                jdbc.execute("REVERT");
            }
        });
    }

    @Test
    void callerRollbackRemovesTheSealedTreeAuditAndCommandReceipt() throws Exception {
        long formId;
        long groupId;
        long guidanceId;
        long auditId;
        UUID commandId = UUID.randomUUID();
        try (var connection = source.getConnection()) {
            begin(connection);
            try {
                var version = call(connection, null, createPayload(newCode()));
                var jdbc = jdbc(connection);
                formId = version.id();
                groupId = jdbc.queryForObject("SELECT ID FROM dbo.RLNhomTieuChi WHERE BieuMauID=?", Long.class, formId);
                guidanceId = criterionId(jdbc, formId, 3, "NOTE");
                long actorId = insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES (N'DRL102 synthetic actor')");
                auditId = new AuditWriter().append(connection, actorId, null, commandId,
                        "RL_TAO_BIEU_MAU", "RLBieuMau", Long.toString(formId), null, Map.of());
                executeUpdate(connection, """
                        INSERT dbo.RLBieuMauBienNhan(NguoiDungID,LoaiLenh,MaChongTrung,MaBamYeuCau,BieuMauID)
                        VALUES (?,0,CONVERT(uniqueidentifier,?),?,?)
                        """, actorId, commandId.toString(), new byte[32], formId);
                assertThat(jdbc.queryForObject("SELECT DaNiemPhong FROM dbo.RLBieuMau WHERE ID=?", Boolean.class, formId))
                        .isTrue();
            } finally {
                connection.rollback();
            }
        }

        var observer = new JdbcTemplate(source);
        assertThat(observer.queryForObject("SELECT COUNT(*) FROM dbo.RLBieuMau WHERE ID=?", Integer.class, formId)).isZero();
        assertThat(observer.queryForObject("SELECT COUNT(*) FROM dbo.RLNhomTieuChi WHERE ID=?", Integer.class, groupId)).isZero();
        assertThat(observer.queryForObject("SELECT COUNT(*) FROM dbo.RLBieuMauCT WHERE ID=?", Integer.class, guidanceId)).isZero();
        assertThat(observer.queryForObject("SELECT COUNT(*) FROM dbo.RLXepLoai WHERE BieuMauID=?", Integer.class, formId)).isZero();
        assertThat(observer.queryForObject("SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE id=?", Integer.class, auditId)).isZero();
        assertThat(observer.queryForObject("SELECT COUNT(*) FROM dbo.RLBieuMauBienNhan WHERE BieuMauID=?", Integer.class,
                formId)).isZero();
    }

    private static UnsealedTree stageUnsealedForGuardTest(Connection connection) {
        var jdbc = jdbc(connection);
        jdbc.execute("EXECUTE AS USER=N'drl_form_executor'");
        try {
            long id = insert(jdbc, """
                    INSERT dbo.RLBieuMau(MaBieuMau,SoPhienBan,TenBieuMau,DiemToiDa,DaNiemPhong)
                    VALUES (?,1,N'Bản thử chưa niêm phong',10,0)
                    """, newCode());
            long groupId = insert(jdbc, """
                    INSERT dbo.RLNhomTieuChi(BieuMauID,TenNhom,ThuTu,DiemToiDa)
                    VALUES (?,N'Nhóm chưa niêm phong',99,10)
                    """, id);
            long criterionId = insert(jdbc, """
                    INSERT dbo.RLBieuMauCT(NhomTieuChiID,MaNoiDung,LoaiDong,NoiDung,ThuTu,DiemToiDa)
                    VALUES (?,N'DRAFT',0,N'Tiêu chí chưa niêm phong',99,10)
                    """, groupId);
            jdbc.update("INSERT dbo.RLXepLoai(BieuMauID,DiemToiThieu,TenXepLoai) VALUES (?,0,N'Kém')", id);
            return new UnsealedTree(id, groupId, criterionId);
        } finally {
            jdbc.execute("REVERT");
        }
    }

    private static void executeUpdate(Connection connection, String sql, Object... parameters) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < parameters.length; index++) {
                statement.setObject(index + 1, parameters[index]);
            }
            statement.executeUpdate();
        }
    }

    private static int sessionId(Connection connection) {
        return jdbc(connection).queryForObject("SELECT @@SPID", Integer.class);
    }

    private static SQLServerException assertSqlError(int errorCode, SqlAction action) {
        var failure = assertThrows(SQLServerException.class, action::run);
        assertThat(failure.getErrorCode()).isEqualTo(errorCode);
        return failure;
    }

    private static void rollbackTransaction(TransactionCase test) throws Exception {
        try (Connection connection = source.getConnection()) {
            begin(connection);
            try {
                test.run(connection);
            } finally {
                connection.rollback();
            }
        }
    }

    private interface TransactionCase {
        void run(Connection connection) throws Exception;
    }

    private interface SqlAction {
        void run() throws SQLException;
    }

    private record UnsealedTree(long id, long groupId, long criterionId) {}
}
