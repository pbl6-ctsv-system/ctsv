package pbl6.ctsv.drl.round;

import org.junit.jupiter.api.Tag;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import com.microsoft.sqlserver.jdbc.SQLServerException;
import java.math.BigDecimal;
import java.util.function.BiConsumer;
import java.util.function.Function;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@Tag("drl-sql")
class DrlRoundScheduleIT {
    private static DataSource source;

    @BeforeAll
    static void migrate() throws Exception {
        source = DrlTestDatabase.migrateFresh();
    }

    @Test
    void classScoreRequiresSelfConfirmationButDraftDoesNot() throws Exception {
        withClass((jdbc, data) -> {
            assertThat(jdbc.update("""
                    INSERT dbo.RLPhieuDiemCT (PhieuID, BieuMauCTID, DiemCN, DiemLop)
                    VALUES (?, ?, 0, NULL)
                    """, data.first(), data.criterion())).isOne();
            rejects(51717, () -> jdbc.update("UPDATE dbo.RLPhieuDiemCT SET DiemLop = 0 WHERE PhieuID = ?", data.first()));
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"2.31", "2.35", "2.4"})
    void individualScoresRequireTenthsWithinTheOriginalCeiling(String invalid) throws Exception {
        withLegacyCeiling("2.35", (jdbc, data) -> {
            assertThat(jdbc.update("""
                    INSERT dbo.RLPhieuDiemCT (PhieuID, BieuMauCTID, DiemCN) VALUES (?, ?, 2.3)
                    """, data.first(), data.criterion())).isOne();
            rejects(51714, () -> jdbc.update("UPDATE dbo.RLPhieuDiemCT SET DiemCN = ? WHERE PhieuID = ?",
                    new BigDecimal(invalid), data.first()));
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"2.31", "2.35", "2.4"})
    void classScoresRequireTenthsWithinTheOriginalCeiling(String invalid) throws Exception {
        withLegacyCeiling("2.35", (jdbc, data) -> {
            jdbc.update("UPDATE dbo.RLPhieu SET XacNhanSV = 1, NgayXNSV = SYSUTCDATETIME() WHERE ID = ?", data.first());
            assertThat(jdbc.update("""
                    INSERT dbo.RLPhieuDiemCT (PhieuID, BieuMauCTID, DiemLop) VALUES (?, ?, 2.3)
                    """, data.first(), data.criterion())).isOne();
            rejects(51714, () -> jdbc.update("UPDATE dbo.RLPhieuDiemCT SET DiemLop = ? WHERE PhieuID = ?",
                    new BigDecimal(invalid), data.first()));
        });
    }

    @Test
    void oneInvalidCellRejectsTheWholeBatch() throws Exception {
        withLegacyCeiling("2.35", (jdbc, data) -> rejects(51714, () -> jdbc.update("""
                INSERT dbo.RLPhieuDiemCT (PhieuID, BieuMauCTID, DiemCN) VALUES (?, ?, 0), (?, ?, 2.31)
                """, data.first(), data.criterion(), data.second(), data.criterion())));
    }

    @ParameterizedTest
    @ValueSource(strings = {"999.95", "999.99"})
    void highestRepresentableTenthFitsBothColumns(String maximum) throws Exception {
        withLegacyCeiling(maximum, (jdbc, data) -> {
            assertThat(jdbc.update("""
                    INSERT dbo.RLPhieuDiemCT (PhieuID, BieuMauCTID, DiemCN) VALUES (?, ?, 999.9)
                    """, data.first(), data.criterion())).isOne();
            jdbc.update("UPDATE dbo.RLPhieu SET XacNhanSV = 1, NgayXNSV = SYSUTCDATETIME() WHERE ID = ?", data.first());
            assertThat(jdbc.update("UPDATE dbo.RLPhieuDiemCT SET DiemLop = 999.9 WHERE PhieuID = ?",
                    data.first())).isOne();
            rejects(51714, () -> jdbc.update("UPDATE dbo.RLPhieuDiemCT SET DiemLop = 999.99 WHERE PhieuID = ?",
                    data.first()));
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"BatDauSV = DATEADD(hour, 1, BatDauSV)", "KetThucSV = DATEADD(hour, 1, KetThucSV)",
            "BatDauLop = DATEADD(hour, 1, BatDauLop)", "KetThucLop = DATEADD(hour, -1, KetThucLop)"})
    void onlyClassDeadlineExtensionsAreAllowedOnceClassScoringStarts(String change) throws Exception {
        withClass((jdbc, data) -> rejects(51719, () -> jdbc.update(
                "UPDATE dbo.RLDot SET " + change + " WHERE ID = ?", data.round())));
    }

    @Test
    void extensionMustBeStrictlyAfterAFutureCommonDeadline() throws Exception {
        withClass(DrlDossierFixture::createDuringSelfAssessment, (jdbc, data) -> {
            String grant = """
                    UPDATE dbo.RLPhieu SET HanGiaHanSV = (
                        SELECT DATEADD(nanosecond, ?, KetThucSV) FROM dbo.RLDot WHERE ID = ?
                    ) WHERE ID = ?
                    """;
            assertThat(jdbc.update(grant, 100, data.round(), data.first())).isOne();
            rejects(51719, () -> jdbc.update(grant, 0, data.round(), data.first()));
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"KetThucLop = DATEADD(nanosecond, -100, KetThucLop)",
            "BatDauSV = DATEADD(hour, -1, KetThucSV)"})
    void beforeClassScoringAnActiveExtensionMustKeepItsWindow(String change) throws Exception {
        withClass(DrlDossierFixture::createDuringSelfAssessment, (jdbc, data) -> {
            jdbc.update("""
                    UPDATE dbo.RLPhieu SET HanGiaHanSV = (
                        SELECT DATEADD(hour, -1, KetThucLop) FROM dbo.RLDot WHERE ID = ?
                    ) WHERE ID = ?
                    """, data.round(), data.first());
            assertThat(jdbc.update("""
                    UPDATE dbo.RLDot SET KetThucLop = (SELECT HanGiaHanSV FROM dbo.RLPhieu WHERE ID = ?)
                    WHERE ID = ?
                    """, data.first(), data.round())).isOne();
            rejects(51719, () -> jdbc.update("UPDATE dbo.RLDot SET " + change + " WHERE ID = ?", data.round()));
        });
    }

    @Test
    void newRoundCanOmitBothLegacyFacultyDates() throws Exception {
        withClass((jdbc, data) -> {
            long term = DrlDossierFixture.insert(jdbc, "INSERT dbo.hoc_ky (ma) VALUES (CONVERT(nvarchar(36), NEWID()))");
            long round = DrlDossierFixture.insert(jdbc, """
                    INSERT dbo.RLDot (MaDot, TenDot, HocKyID, BieuMauID, BatDauSV, KetThucSV, BatDauLop, KetThucLop)
                    SELECT CONVERT(nvarchar(36), NEWID()), TenDot, ?, BieuMauID, BatDauSV, KetThucSV, BatDauLop, KetThucLop
                    FROM dbo.RLDot WHERE ID = ?
                    """, term, data.round());
            rejects(547, () -> jdbc.update("""
                    UPDATE dbo.RLDot SET BatDauKhoa = KetThucLop WHERE ID = ?
                    """, round));
        });
    }

    @Test
    void canGrantThroughTheClassDeadlineThenShortenOrRevoke() throws Exception {
        withClass((jdbc, data) -> {
            assertThat(jdbc.update("""
                    UPDATE dbo.RLPhieu SET HanGiaHanSV = (SELECT KetThucLop FROM dbo.RLDot WHERE ID = ?)
                    WHERE ID = ?
                    """, data.round(), data.first())).isOne();
            assertThat(jdbc.update("UPDATE dbo.RLPhieu SET HanGiaHanSV = DATEADD(hour, -1, HanGiaHanSV) WHERE ID = ?",
                    data.first())).isOne();
            assertThat(jdbc.update("UPDATE dbo.RLPhieu SET HanGiaHanSV = NULL WHERE ID = ?", data.first())).isOne();
            assertThat(jdbc.queryForObject("SELECT HanGiaHanSV FROM dbo.RLPhieu WHERE ID = ?", Object.class,
                    data.first())).isNull();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"SYSDATETIMEOFFSET()", "DATEADD(second, 1, KetThucLop)"})
    void rejectsDeadlinesAtTheCurrentTimeOrAfterClassDeadline(String expression) throws Exception {
        withClass((jdbc, data) -> rejects(51719, () -> jdbc.update("""
                UPDATE dbo.RLPhieu SET HanGiaHanSV = (SELECT %s FROM dbo.RLDot WHERE ID = ?) WHERE ID = ?
                """.formatted(expression), data.round(), data.first())));
    }

    @Test
    void activePersonalDeadlineBlocksClassClosure() throws Exception {
        withClass((jdbc, data) -> {
            jdbc.update("UPDATE dbo.RLPhieu SET HanGiaHanSV = DATEADD(hour, 1, SYSUTCDATETIME()) WHERE ID = ?", data.first());
            rejects(51719, () -> DrlDossierFixture.closeClass(jdbc, data.root()));
        });
    }

    @Test
    void closedClassRejectsAnyBallotColumnExceptAttendance() throws Exception {
        withClass((jdbc, data) -> {
            DrlDossierFixture.closeClass(jdbc, data.root());
            assertThat(jdbc.update("UPDATE dbo.RLPhieu SET ThamDuHop = NULL WHERE ID = ?", data.first())).isOne();
            rejects(51718, () -> jdbc.update("""
                    UPDATE dbo.RLPhieu SET ThamDuHop = 1, HanGiaHanSV = HanGiaHanSV WHERE ID = ?
                    """, data.first()));
        });
    }

    @Test
    void classClosureRejectsAnUnderstatedSnapshotEvenWithAllScoresAndAnAudit() throws Exception {
        withClass((jdbc, data) -> {
            jdbc.update("UPDATE dbo.RLPhieu SET XacNhanSV = 1, NgayXNSV = SYSUTCDATETIME() WHERE ID = ?", data.first());
            jdbc.update("INSERT dbo.RLPhieuDiemCT (PhieuID, BieuMauCTID, DiemLop) VALUES (?, ?, 10)",
                    data.first(), data.criterion());
            jdbc.update("""
                    UPDATE dbo.RLPhieu SET XacNhanLop = 1, NgayXNLop = SYSUTCDATETIME(),
                        TongDiemLopChot = 0, NguonDiemLopChot = N'LT_CHAM' WHERE ID = ?
                    """, data.first());
            jdbc.update("""
                    UPDATE dbo.RLPhieu SET TongDiemLopChot = 0, NguonDiemLopChot = N'KHONG_TU_DANH_GIA' WHERE ID = ?
                    """, data.second());
            jdbc.update("""
                    INSERT dbo.nhat_ky_thao_tac (su_kien_id, hanh_dong, loai_doi_tuong, doi_tuong_id)
                    VALUES (NEWID(), N'RL_CHOT_LOP', N'RLLopDot', CONVERT(nvarchar(128), ?))
                    """, data.root());
            rejects(51718, () -> jdbc.update("UPDATE dbo.RLLopDot SET NgayChotLop = SYSUTCDATETIME() WHERE ID = ?", data.root()));
        });
    }

    @Test
    void dossierCannotCompleteBeforeClassClosure() throws Exception {
        withClass((jdbc, data) -> {
            DrlDossierFixture.pair(jdbc, data.root());
            rejects(51718, () -> DrlDossierFixture.complete(jdbc, data.root()));
        });
    }

    @Test
    void facultyConfirmationRequiresACompletedDossier() throws Exception {
        withClass((jdbc, data) -> rejects(51718, () -> jdbc.update("""
                UPDATE dbo.RLLopDot SET XacNhanGVCN = 1, NgayXNGVCN = SYSUTCDATETIME() WHERE ID = ?
                """, data.root())));
    }

    @Test
    void classMilestonesCannotBeClearedOnceRecorded() throws Exception {
        withClass((jdbc, data) -> {
            DrlDossierFixture.closeClass(jdbc, data.root());
            DrlDossierFixture.pair(jdbc, data.root());
            DrlDossierFixture.complete(jdbc, data.root());
            jdbc.update("""
                    UPDATE dbo.RLLopDot SET XacNhanGVCN = 1, NgayXNGVCN = SYSUTCDATETIME(),
                        NgayGuiKhoa = SYSUTCDATETIME(), NgayKhoaKy = SYSUTCDATETIME() WHERE ID = ?
                    """, data.root());
            rejects(51718, () -> jdbc.update("UPDATE dbo.RLLopDot SET NgayKhoaKy = NULL WHERE ID = ?", data.root()));
        });
    }

    @Test
    void classClosureAuditIsUniqueWithoutAffectingOtherAuditEvents() throws Exception {
        withClass((jdbc, data) -> {
            DrlDossierFixture.closeClass(jdbc, data.root());
            String audit = """
                    INSERT dbo.nhat_ky_thao_tac (su_kien_id, hanh_dong, loai_doi_tuong, doi_tuong_id)
                    VALUES (NEWID(), ?, ?, CONVERT(nvarchar(128), ?))
                    """;
            assertThat(jdbc.update(audit, "RL_CHOT_LOP", "DifferentObjectType", data.root())).isOne();
            assertThat(jdbc.update(audit, "OTHER_EVENT", "RLLopDot", data.root())).isOne();
            rejects(2601, () -> jdbc.update(audit, "RL_CHOT_LOP", "RLLopDot", data.root()));
        });
    }

    private static void withClass(BiConsumer<JdbcTemplate, DrlDossierFixture.ClassData> scenario) throws Exception {
        withClass(DrlDossierFixture::create, scenario);
    }

    private static void withLegacyCeiling(String maximum,
                                          BiConsumer<JdbcTemplate, DrlDossierFixture.ClassData> scenario) throws Exception {
        withClass(jdbc -> DrlDossierFixture.createWithLegacyCeiling(jdbc, maximum), scenario);
    }

    private static void withClass(Function<JdbcTemplate, DrlDossierFixture.ClassData> fixture,
                                  BiConsumer<JdbcTemplate, DrlDossierFixture.ClassData> scenario) throws Exception {
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            try {
                scenario.accept(jdbc, fixture.apply(jdbc));
            } finally {
                connection.rollback();
            }
        }
    }

    private static void rejects(int errorCode, Runnable write) {
        Throwable failure = catchThrowable(write::run);
        assertThat(failure).as("SQL Server error %s", errorCode).isNotNull();
        assertThat(NestedExceptionUtils.getMostSpecificCause(failure))
                .isInstanceOfSatisfying(SQLServerException.class, sql -> assertThat(sql.getErrorCode()).isEqualTo(errorCode));
    }
}
