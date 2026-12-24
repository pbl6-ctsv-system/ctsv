package pbl6.ctsv.drl.schema;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.function.BiConsumer;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlFormFixture;
import pbl6.ctsv.drl.fixture.DrlSqlTestSupport;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;
import static pbl6.ctsv.drl.fixture.DrlSqlTestSupport.assertSqlError;

@Tag("drl-sql")
class DrlSchemaIT {
    private static DataSource fresh;

    @BeforeAll
    static void migrateFreshDatabase() throws Exception {
        fresh = DrlTestDatabase.migrateFresh();
    }

    @ParameterizedTest
    @CsvSource(nullValues = "NULL", value = {
            "ctsv_dev,            DEV2022, owner, owner",
            "ctsv_drl_fresh_test, OTHER,   owner, owner",
            "ctsv_drl_fresh_test, DEV2022, owner, other",
            "ctsv_drl_fresh_test, DEV2022, NULL,  owner",
            "ctsv_drl_fresh_test, DEV2022, owner, NULL"
    })
    void rejectsUnsafeDatabaseMetadata(String database, String instance, String owner, String login) {
        assertThatThrownBy(() -> DrlTestDatabase.requireTestDatabase(database, instance, owner, login))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void createsTheAgreedTablesAndResultView() {
        var jdbc = new JdbcTemplate(fresh);
        assertThat(jdbc.queryForList("""
                SELECT name FROM sys.tables WHERE schema_id = SCHEMA_ID('dbo') AND name LIKE 'RL%'
                """, String.class)).containsExactlyInAnyOrder(
                "RLBieuMau", "RLNhomTieuChi", "RLBieuMauCT", "RLXepLoai", "RLDot", "RLKhoaDot",
                "RLLopDot", "RLPhieu", "RLPhieuDiemCT", "RLHopLop", "RLVanBanKy", "RLBieuMauBienNhan",
                "RLDotPhienBanKetQua", "RLDotBienNhan", "RLDanhSachXetBienNhan", "RLDieuChinhDiem",
                "RLLenhKy", "RLDoiSoatKy");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.columns c JOIN sys.tables t ON t.object_id = c.object_id
                WHERE t.schema_id = SCHEMA_ID('dbo') AND t.name LIKE 'RL%'
                    AND t.name NOT IN ('RLBieuMauBienNhan', 'RLDotBienNhan', 'RLDanhSachXetBienNhan',
                                       'RLLenhKy', 'RLDoiSoatKy')
                """, Integer.class)).isEqualTo(111);
        assertThat(jdbc.queryForList("""
                SELECT name FROM sys.columns WHERE object_id = OBJECT_ID('dbo.RLKetQuaSV', 'V')
                ORDER BY column_id
                """, String.class)).containsExactly("PhieuID", "SinhVienID", "LopDotID", "DotID",
                "HocKyID", "TongDiemCN", "TongDiemLop", "XepLoai", "DaCongBo",
                "TongDiemLopChot", "NguonDiemLopChot", "TongDiemCTSV", "DiemCuoi", "XepLoaiLop");
        var flyway = DrlTestDatabase.flyway(fresh);
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
    }

    @Test
    void ratingThresholdsBallotsAndCriterionScoresHaveIdentityKeysAndUniqueBusinessKeys() {
        var jdbc = new JdbcTemplate(fresh);
        assertThat(jdbc.queryForList("""
                SELECT CONCAT(t.name COLLATE DATABASE_DEFAULT, '/', k.type COLLATE DATABASE_DEFAULT, '/',
                       STRING_AGG(CONCAT(c.name COLLATE DATABASE_DEFAULT,
                           CASE WHEN c.is_identity = 1 THEN ' IDENTITY' ELSE '' END), ',')
                           WITHIN GROUP (ORDER BY ic.key_ordinal))
                FROM sys.key_constraints k
                JOIN sys.tables t ON t.object_id = k.parent_object_id
                JOIN sys.index_columns ic ON ic.object_id = t.object_id AND ic.index_id = k.unique_index_id
                JOIN sys.columns c ON c.object_id = t.object_id AND c.column_id = ic.column_id
                WHERE t.schema_id = SCHEMA_ID('dbo') AND t.name IN ('RLXepLoai', 'RLPhieu', 'RLPhieuDiemCT')
                  AND ic.key_ordinal > 0
                GROUP BY t.name, k.object_id, k.type
                """, String.class)).containsExactlyInAnyOrder(
                "RLXepLoai/PK/ID IDENTITY", "RLXepLoai/UQ/BieuMauID,DiemToiThieu",
                "RLPhieu/PK/ID IDENTITY", "RLPhieu/UQ/LopDotID,SinhVienID", "RLPhieu/UQ/HocKyID,SinhVienID",
                "RLPhieuDiemCT/PK/ID IDENTITY", "RLPhieuDiemCT/UQ/PhieuID,BieuMauCTID");
    }

    @Test
    void requiresATrustedSemesterForeignKeyOnBallots() {
        var jdbc = new JdbcTemplate(fresh);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.foreign_key_columns c
                JOIN sys.foreign_keys k ON k.object_id = c.constraint_object_id
                WHERE c.parent_object_id = OBJECT_ID('dbo.RLPhieu')
                  AND COL_NAME(c.parent_object_id, c.parent_column_id) = 'HocKyID'
                  AND c.referenced_object_id = OBJECT_ID('dbo.hoc_ky')
                  AND COL_NAME(c.referenced_object_id, c.referenced_column_id) = 'id'
                  AND k.is_disabled = 0 AND k.is_not_trusted = 0
                """, Integer.class)).isOne();
    }

    @Test
    void exposesEachClassScoreOnSaveAndPublishesAllStudentsTogether() throws Exception {
        withBallots((jdbc, b) -> {
            assertThat(result(jdbc, b.first())).isEqualTo(new Result(null, null, null, false));
            jdbc.update("""
                    INSERT dbo.RLPhieuDiemCT (PhieuID, BieuMauCTID, DiemCN) VALUES (?, ?, 64.7)
                    """, b.first(), b.criterion());
            assertThat(result(jdbc, b.first()).individual()).isNull();
            jdbc.update("UPDATE dbo.RLPhieu SET XacNhanSV = 1, NgayXNSV = SYSDATETIMEOFFSET() WHERE ID = ?", b.first());
            assertThat(result(jdbc, b.first()).individual()).isEqualByComparingTo("64.7");

            startClassScoring(jdbc, b.round());
            assertThat(result(jdbc, b.second()).individual()).isEqualByComparingTo("0");
            jdbc.update("UPDATE dbo.RLPhieuDiemCT SET DiemLop = 65.2 WHERE PhieuID = ?", b.first());
            saveClassScore(jdbc, b.first());
            assertThat(result(jdbc, b.first())).isEqualTo(
                    new Result(new BigDecimal("64.70"), new BigDecimal("65.20"), "Khá", false));
            assertThat(result(jdbc, b.second()).classScore()).isNull();
            jdbc.update("UPDATE dbo.RLPhieu SET XacNhanSV = 1, NgayXNSV = SYSDATETIMEOFFSET() WHERE ID = ?", b.second());
            jdbc.update("""
                    INSERT dbo.RLPhieuDiemCT (PhieuID, BieuMauCTID, DiemLop)
                    VALUES (?, ?, 0), (?, ?, 0), (?, ?, 0)
                    """, b.second(), b.criterion(), b.second(), b.secondCriterion(), b.second(), b.thirdCriterion());
            jdbc.update("""
                    INSERT dbo.RLPhieuDiemCT (PhieuID, BieuMauCTID, DiemLop) VALUES (?, ?, 0), (?, ?, 0)
                    """, b.first(), b.secondCriterion(), b.first(), b.thirdCriterion());
            saveClassScore(jdbc, b.second());
            assertThat(result(jdbc, b.second()).rating()).isEqualTo("Kém");

            publishRound(jdbc, b);
            assertThat(result(jdbc, b.first()).published()).isTrue();
            assertThat(result(jdbc, b.second())).isEqualTo(
                    new Result(new BigDecimal("0.00"), new BigDecimal("0.00"), "Kém", true));
        });
    }

    @Test
    void rejectsPublicationBeforeCtsvConfirmsTheClass() throws Exception {
        withBallots((jdbc, b) -> assertSqlError(51703, "CTSV confirmation", () ->
                jdbc.update("UPDATE dbo.RLDot SET TrangThai = 2, PhienBanKetQuaCongBo = 0 WHERE ID = ?", b.round())));
    }

    @Test
    void rejectsScoresOnGuidanceRowsAndOverTheCriterionMaximum() throws Exception {
        withBallots((jdbc, b) -> assertInvalidDraft(jdbc, b.first(), b.guidance(), 1));
        withBallots((jdbc, b) -> assertInvalidDraft(jdbc, b.first(), b.criterion(), 81));
    }

    @Test
    void checksGroupTotalsOnMultiRowDraftSaves() throws Exception {
        withBallots((jdbc, b) -> assertSqlError(51715, "group or ballot maximum", () -> jdbc.update("""
                INSERT dbo.RLPhieuDiemCT (PhieuID, BieuMauCTID, DiemCN) VALUES (?, ?, 75), (?, ?, 20)
                """, b.first(), b.criterion(), b.first(), b.secondCriterion())));
    }

    @Test
    void rejectsAPresentSemesterThatDoesNotBelongToTheBallotsClass() throws Exception {
        DrlSqlTestSupport.inRollback(fresh, (connection, jdbc) -> {
            var data = DrlDossierFixture.create(jdbc);
            long otherTerm = insert(jdbc, "INSERT dbo.hoc_ky (ma) VALUES (?)", UUID.randomUUID().toString());
            assertSqlError(51710, () -> jdbc.update("""
                    INSERT dbo.RLPhieu (LopDotID, SinhVienID, HocKyID) VALUES (?, ?, ?)
                    """, data.root(), data.spareStudent(), otherTerm));
        });
    }

    @Test
    void rejectsChangingTheSemesterOfAnExistingBallot() throws Exception {
        DrlSqlTestSupport.inRollback(fresh, (connection, jdbc) -> {
            var data = DrlDossierFixture.create(jdbc);
            long otherTerm = insert(jdbc, "INSERT dbo.hoc_ky (ma) VALUES (?)", UUID.randomUUID().toString());
            assertSqlError(51710, () -> jdbc.update(
                    "UPDATE dbo.RLPhieu SET HocKyID = ? WHERE ID = ?", otherTerm, data.first()));
        });
    }

    @Test
    void permitsTheSameStudentInDifferentSemesters() throws Exception {
        DrlSqlTestSupport.inRollback(fresh, (connection, jdbc) -> {
            var current = DrlDossierFixture.create(jdbc);
            var next = DrlDossierFixture.create(jdbc);
            assertThat(jdbc.update("""
                    INSERT dbo.RLPhieu (LopDotID, SinhVienID, HocKyID)
                    SELECT ?, SinhVienID, ? FROM dbo.RLPhieu WHERE ID = ?
                    """, next.root(), next.term(), current.first())).isOne();
        });
    }

    @Test
    void aSemesterDuplicateRejectsTheEntireBatch() throws Exception {
        DrlSqlTestSupport.inRollback(fresh, (connection, jdbc) -> {
            var data = DrlDossierFixture.create(jdbc);
            long otherClass = DrlDossierFixture.anotherRoot(jdbc, data);
            assertSqlError(2627, "UQ_RLPhieu_HocKy_SinhVien", () -> jdbc.update("""
                    INSERT dbo.RLPhieu (LopDotID, SinhVienID, HocKyID)
                    SELECT ?, ?, ?
                    UNION ALL
                    SELECT ?, SinhVienID, HocKyID FROM dbo.RLPhieu WHERE ID = ?
                    """, otherClass, data.spareStudent(), data.term(), otherClass, data.first()));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLPhieu WHERE LopDotID = ?",
                    Integer.class, otherClass)).isZero();
        });
    }

    @Test
    void rejectsTheSameStudentInAnotherClassOfTheRound() throws Exception {
        withBallots((jdbc, b) -> {
            long otherClass = insert(jdbc, """
                    INSERT dbo.lop_sinh_hoat (ma, khoa_quan_ly_id)
                    SELECT ?, KhoaID FROM dbo.RLKhoaDot WHERE ID = ?
                    """, UUID.randomUUID().toString(), b.facultyRound());
            long otherRoundClass = insert(jdbc, "INSERT dbo.RLLopDot (KhoaDotID, LopID) VALUES (?, ?)",
                    b.facultyRound(), otherClass);
            var violation = assertSqlError(2627, "UQ_RLPhieu_HocKy_SinhVien", () -> jdbc.update("""
                    INSERT dbo.RLPhieu (LopDotID, SinhVienID, HocKyID)
                    SELECT ?, SinhVienID, HocKyID FROM dbo.RLPhieu WHERE ID = ?
                    """, otherRoundClass, b.first()));
            var problem = DrlProblem.rejectedWrite(new IllegalStateException(violation));
            assertThat(problem.status().value()).isEqualTo(409);
            assertThat(problem.errorCode()).isEqualTo("DRL_STUDENT_BALLOT_EXISTS_IN_SEMESTER");
        });
    }

    @Test
    void removingTheLastBallotReleasesADraftWithoutTouchingItsScheduleVersion() throws Exception {
        DrlSqlTestSupport.inRollback(fresh, (connection, jdbc) -> {
            var draft = DrlDossierFixture.create(jdbc);
            String version = "SELECT PhienBan FROM dbo.RLDot WHERE ID=?";
            var before = jdbc.queryForObject(version, byte[].class, draft.round());
            jdbc.update("DELETE dbo.RLHopLop WHERE LopDotID=?", draft.root());
            assertThat(jdbc.update("DELETE dbo.RLPhieu WHERE LopDotID=?", draft.root())).isEqualTo(2);
            jdbc.update("DELETE dbo.RLLopDot WHERE ID=?", draft.root());
            jdbc.update("DELETE dbo.RLKhoaDot WHERE ID=?", draft.facultyRound());
            assertThat(jdbc.queryForObject(version, byte[].class, draft.round())).isEqualTo(before);
            assertThat(jdbc.update("DELETE dbo.RLDot WHERE ID=?", draft.round())).isOne();
        });
    }

    @Test
    void emptyDraftDeletionPreservesBothCreationAndZeroAddReceipts() throws Exception {
        withBallots((jdbc, b) -> {
            long actor = insert(jdbc, "INSERT dbo.nguoi_dung (dia_chi_email) VALUES (?)",
                    UUID.randomUUID() + "@example.test");
            long term = insert(jdbc, "INSERT dbo.hoc_ky (ma) VALUES (?)", UUID.randomUUID().toString());
            long empty = insert(jdbc, """
                    INSERT dbo.RLDot (MaDot, TenDot, HocKyID, BieuMauID, BatDauSV, KetThucSV, BatDauLop, KetThucLop)
                    SELECT ?, TenDot, ?, BieuMauID, BatDauSV, KetThucSV, BatDauLop, KetThucLop
                    FROM dbo.RLDot WHERE ID = ?
                    """, UUID.randomUUID().toString(), term, b.round());
            jdbc.update("""
                    INSERT dbo.RLDotBienNhan (NguoiDungID, DotID, MaChongTrung, MaBamYeuCau)
                    VALUES (?, ?, NEWID(), ?)
                    """, actor, empty, new byte[32]);
            jdbc.update("""
                    INSERT dbo.RLDanhSachXetBienNhan (NguoiDungID, DotID, ThaoTac, MaChongTrung,
                                                       MaBamYeuCau, PhanHoi, SinhVienDaXacDinh)
                    VALUES (?, ?, 'ADD_STUDENTS', NEWID(), ?, N'{"addedCount":0}', N'[]')
                    """, actor, empty, new byte[32]);
            assertThat(jdbc.update("DELETE FROM dbo.RLDot WHERE ID = ?", empty)).isOne();
            assertThat(jdbc.queryForObject("""
                    SELECT b.PhanHoi FROM dbo.RLDotBienNhan a
                    JOIN dbo.RLDanhSachXetBienNhan b ON b.DotID = a.DotID WHERE a.DotID = ?
                    """, String.class, empty)).isEqualTo("{\"addedCount\":0}");
        });
    }

    @Test
    void rejectsReusingPublishedTitleWithCaseOrSpacingDifferences() throws Exception {
        withBallots((jdbc, b) -> {
            startClassScoring(jdbc, b.round());
            publishRound(jdbc, b);
            assertSqlError(51729, () -> jdbc.update("""
                    INSERT dbo.RLDot (MaDot, TenDot, HocKyID, BieuMauID, BatDauSV, KetThucSV, BatDauLop, KetThucLop)
                    SELECT ?, N'  đỢt   đrl ', HocKyID, BieuMauID, BatDauSV, KetThucSV, BatDauLop, KetThucLop
                    FROM dbo.RLDot WHERE ID = ?
                    """, UUID.randomUUID().toString(), b.round()));
        });
    }

    @Test
    void rejectsTheSameStudentInAnotherRoundOfTheSemesterAfterPublication() throws Exception {
        withBallots((jdbc, b) -> {
            startClassScoring(jdbc, b.round());
            publishRound(jdbc, b);
            assertThat(result(jdbc, b.first()).published()).isTrue();

            long nextRound = insert(jdbc, """
                    INSERT dbo.RLDot (MaDot, TenDot, HocKyID, BieuMauID, BatDauSV, KetThucSV, BatDauLop, KetThucLop)
                    SELECT ?, N'Đợt bổ sung', HocKyID, BieuMauID, BatDauSV, KetThucSV, BatDauLop, KetThucLop
                    FROM dbo.RLDot WHERE ID = ?
                    """, UUID.randomUUID().toString(), b.round());
            long nextFacultyRound = insert(jdbc, """
                    INSERT dbo.RLKhoaDot (DotID, KhoaID) SELECT ?, KhoaID FROM dbo.RLKhoaDot WHERE ID = ?
                    """, nextRound, b.facultyRound());
            long classroom = jdbc.queryForObject("SELECT LopID FROM dbo.RLLopDot WHERE ID = ?",
                    Long.class, b.roundClass());
            long nextRoundClass = insert(jdbc, "INSERT dbo.RLLopDot (KhoaDotID, LopID) VALUES (?, ?)",
                    nextFacultyRound, classroom);
            long otherBallot = createBallot(jdbc, UUID.randomUUID().toString(), classroom, nextRoundClass, b.term());
            assertThat(jdbc.queryForObject("SELECT DotID FROM dbo.RLKetQuaSV WHERE PhieuID = ?",
                    Long.class, otherBallot))
                    .isEqualTo(nextRound);

            assertSqlError(2627, "UQ_RLPhieu_HocKy_SinhVien", () -> jdbc.update("""
                    INSERT dbo.RLPhieu (LopDotID, SinhVienID, HocKyID)
                    SELECT ?, SinhVienID, HocKyID FROM dbo.RLPhieu WHERE ID = ?
                    """, nextRoundClass, b.first()));
        });
    }

    @Test
    void classClosureLocksTheSavedScores() throws Exception {
        withBallots((jdbc, b) -> {
            jdbc.update("UPDATE dbo.RLPhieu SET XacNhanSV = 1, NgayXNSV = SYSDATETIMEOFFSET() WHERE ID IN (?, ?)",
                    b.first(), b.second());
            jdbc.update("""
                    INSERT dbo.RLPhieuDiemCT (PhieuID, BieuMauCTID, DiemLop) VALUES (?, ?, 70), (?, ?, 60)
                    """, b.first(), b.criterion(), b.second(), b.criterion());
            saveClassScore(jdbc, b.first());
            saveClassScore(jdbc, b.second());
            jdbc.update("""
                    INSERT dbo.nhat_ky_thao_tac (su_kien_id, hanh_dong, loai_doi_tuong, doi_tuong_id)
                    VALUES (NEWID(), N'RL_CHOT_LOP', N'RLLopDot', CONVERT(nvarchar(128), ?))
                    """, b.roundClass());
            assertSqlError(51712, "class scores are closed", () ->
                    jdbc.update("UPDATE dbo.RLPhieuDiemCT SET DiemLop = 75 WHERE PhieuID = ?", b.first()));
        });
    }

    @Test
    void linksBothClassDocumentsToDistinctSharedVersions() throws Exception {
        withBallots((jdbc, b) -> {
            insert(jdbc, "INSERT dbo.RLHopLop (LopDotID) VALUES (?)", b.roundClass());
            for (int type = 1; type <= 2; type++) {
                long document = insert(jdbc, "INSERT dbo.van_ban (ma_van_ban) VALUES (NEWID())");
                long version = insert(jdbc, "INSERT dbo.phien_ban_van_ban (van_ban_id, so_phien_ban) VALUES (?, 1)", document);
                jdbc.update("INSERT dbo.RLVanBanKy (LopDotID, LoaiVanBan, PhienBanVanBanID) VALUES (?, ?, ?)",
                        b.roundClass(), type, version);
            }
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(DISTINCT v.van_ban_id) FROM dbo.RLVanBanKy k
                    JOIN dbo.phien_ban_van_ban v ON v.id = k.PhienBanVanBanID WHERE k.LopDotID = ?
                    """, Integer.class, b.roundClass())).isEqualTo(2);
            assertThatThrownBy(() -> jdbc.update("""
                    UPDATE dbo.RLVanBanKy SET PhienBanVanBanID = -1 WHERE LopDotID = ? AND LoaiVanBan = 2
                    """, b.roundClass())).isInstanceOf(DataAccessException.class).hasStackTraceContaining("phien_ban_van_ban");
        });
    }

    private static void assertInvalidDraft(JdbcTemplate jdbc, long ballot, long criterion, int score) {
        assertSqlError(51714, "invalid criterion", () -> jdbc.update("""
                INSERT dbo.RLPhieuDiemCT (PhieuID, BieuMauCTID, DiemCN) VALUES (?, ?, ?)
                """, ballot, criterion, score));
    }

    private static void startClassScoring(JdbcTemplate jdbc, long round) {
        jdbc.update("""
                UPDATE dbo.RLDot SET KetThucSV = DATEADD(minute, -1, SYSDATETIMEOFFSET()),
                    BatDauLop = SYSDATETIMEOFFSET() WHERE ID = ?
                """, round);
    }

    private static void publishRound(JdbcTemplate jdbc, Ballots b) {
        long officer = insert(jdbc, "INSERT dbo.nguoi_dung (dia_chi_email) VALUES (?)",
                UUID.randomUUID() + "@example.test");
        jdbc.update("INSERT dbo.RLDotPhienBanKetQua (DotID) VALUES (?)", b.round());
        DrlSqlTestSupport.publishDossier(jdbc, b.round(), b.facultyRound(), b.roundClass(), officer);
    }

    private static void saveClassScore(JdbcTemplate jdbc, long ballot) {
        jdbc.update("UPDATE dbo.RLPhieu SET XacNhanLop = 1, NgayXNLop = SYSDATETIMEOFFSET() WHERE ID = ?", ballot);
    }

    private static Result result(JdbcTemplate jdbc, long ballot) {
        return jdbc.queryForObject("""
                SELECT TongDiemCN, TongDiemLop, XepLoai, DaCongBo FROM dbo.RLKetQuaSV WHERE PhieuID = ?
                """, (row, index) -> new Result(row.getBigDecimal(1), row.getBigDecimal(2),
                row.getString(3), row.getBoolean(4)), ballot);
    }

    private static void withBallots(BiConsumer<JdbcTemplate, Ballots> scenario) throws Exception {
        DrlSqlTestSupport.inRollback(fresh, (connection, jdbc) -> scenario.accept(jdbc, createBallots(jdbc)));
    }

    private static Ballots createBallots(JdbcTemplate jdbc) {
        String code = UUID.randomUUID().toString();
        long term = insert(jdbc, "INSERT dbo.hoc_ky (ma) VALUES (?)", code);
        long unit = insert(jdbc, "INSERT dbo.don_vi (ma) VALUES (?)", code);
        long classroom = insert(jdbc, "INSERT dbo.lop_sinh_hoat (ma, khoa_quan_ly_id) VALUES (?, ?)", code, unit);
        long form = DrlFormFixture.call(jdbc, null, """
                {"formCode":"%s","title":"ĐRL","maxScore":"100","groups":[
                  {"displayOrder":1,"name":"Nhóm I","maxScore":"90","criteria":[
                    {"criterionCode":"C1","kind":"SCORING","displayOrder":1,"content":"Tiêu chí chấm","maxScore":"80"},
                    {"criterionCode":"C2","kind":"SCORING","displayOrder":2,"content":"Tiêu chí chấm","maxScore":"40"},
                    {"criterionCode":"G1","kind":"GUIDANCE","displayOrder":3,"content":"Hướng dẫn","parentCriterionCode":"C1"}
                  ]},
                  {"displayOrder":2,"name":"Nhóm II","maxScore":"10","criteria":[
                    {"criterionCode":"C3","kind":"SCORING","displayOrder":1,"content":"Tiêu chí chấm","maxScore":"10"}
                  ]}
                ],"ratingThresholds":[{"minScore":"0","label":"Kém"},{"minScore":"65","label":"Khá"}]}
                """.formatted(code)).id();
        long criterion = DrlFormFixture.criterionId(jdbc, form, 1, "C1");
        long secondCriterion = DrlFormFixture.criterionId(jdbc, form, 1, "C2");
        long thirdCriterion = DrlFormFixture.criterionId(jdbc, form, 2, "C3");
        long guidance = DrlFormFixture.criterionId(jdbc, form, 1, "G1");
        long round = insert(jdbc, """
                INSERT dbo.RLDot (MaDot, TenDot, HocKyID, BieuMauID, BatDauSV, KetThucSV, BatDauLop,
                                  KetThucLop, BatDauKhoa, KetThucKhoa)
                SELECT ?, N'Đợt ĐRL', ?, ?, DATEADD(day, -1, t), DATEADD(day, 1, t), DATEADD(day, 1, t),
                       DATEADD(day, 3, t), DATEADD(day, 2, t), DATEADD(day, 5, t)
                FROM (VALUES (SYSDATETIMEOFFSET())) AS schedule(t)
                """, code, term, form);
        long facultyRound = insert(jdbc, "INSERT dbo.RLKhoaDot (DotID, KhoaID) VALUES (?, ?)", round, unit);
        long roundClass = insert(jdbc, "INSERT dbo.RLLopDot (KhoaDotID, LopID) VALUES (?, ?)", facultyRound, classroom);
        long first = createBallot(jdbc, code + "-1", classroom, roundClass, term);
        long second = createBallot(jdbc, code + "-2", classroom, roundClass, term);
        jdbc.update("UPDATE dbo.RLDot SET TrangThai = 1 WHERE ID = ?", round);
        return new Ballots(round, facultyRound, roundClass, first, second, criterion, secondCriterion,
                thirdCriterion, guidance, term);
    }

    private static long createBallot(JdbcTemplate jdbc, String studentCode, long classroom, long roundClass, long term) {
        long student = insert(jdbc, "INSERT dbo.sinh_vien (mssv, lop_hien_tai_id) VALUES (?, ?)", studentCode, classroom);
        return insert(jdbc, "INSERT dbo.RLPhieu (LopDotID, SinhVienID, HocKyID) VALUES (?, ?, ?)",
                roundClass, student, term);
    }

    private record Ballots(long round, long facultyRound, long roundClass, long first, long second,
                           long criterion, long secondCriterion, long thirdCriterion, long guidance, long term) {}

    private record Result(BigDecimal individual, BigDecimal classScore, String rating, boolean published) {}
}
