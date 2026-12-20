package pbl6.ctsv.drl.schema;

import org.junit.jupiter.api.Tag;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlFormFixture;
import pbl6.ctsv.drl.fixture.DrlSqlTestSupport;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import java.io.StringReader;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import static org.assertj.core.api.Assertions.assertThat;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;

@Tag("drl-sql")
class DrlM3SchemaIT {
    private static final String ZERO_RECEIPT = """
            {"roundId":"%d","committedAt":"2026-12-16T12:00:00Z","consideredCount":0,"addedCount":0,
             "skippedCount":0,"skippedByReason":{}}
            """;
    private static DataSource source;

    @BeforeAll
    static void migrate() throws Exception {
        source = DrlTestDatabase.migrateFresh();
    }


    @Test
    void unconfirmedDraftUsesEffectiveDeadlineAndDoesNotExposeDraftScores() throws Exception {
        rolledBack((connection, jdbc) -> {
            var data = DrlDossierFixture.create(jdbc);
            jdbc.update("""
                    UPDATE dbo.RLPhieu SET HanGiaHanSV = DATEADD(hour, 1, SYSDATETIMEOFFSET()) WHERE ID = ?
                    """, data.first());
            jdbc.update("""
                    INSERT dbo.RLPhieuDiemCT (PhieuID, BieuMauCTID, DiemCN) VALUES (?, ?, 70)
                    """, data.first(), data.criterion());

            assertThat(result(jdbc, data.first()).selfTotal()).isNull();
            var expired = result(jdbc, data.second());
            assertThat(expired.selfTotal()).isEqualByComparingTo("0");
            assertThat(expired.classTotal()).isNull();
            assertThat(expired.finalTotal()).isNull();
            assertThat(expired.finalRating()).isNull();
        });
    }

    @Test
    void confirmedClassTotalFallsBackToDetailBeforeSnapshotExists() throws Exception {
        rolledBack((connection, jdbc) -> {
            var data = scoredRound(jdbc);

            var result = result(jdbc, data.first());
            assertThat(result.selfTotal()).isEqualByComparingTo("82");
            assertThat(result.classTotal()).isEqualByComparingTo("76");
            assertThat(result.classSnapshot()).isNull();
            assertThat(result.classSource()).isNull();
            assertThat(result.officeTotal()).isNull();
            assertThat(result.finalTotal()).isEqualByComparingTo("76");
            assertThat(result.classRating()).isEqualTo("Đạt");
            assertThat(result.finalRating()).isEqualTo("Đạt");
            assertThat(result.published()).isFalse();
        });
    }

    @Test
    void newestOfficeAdjustmentCanBeZeroWhileClassSnapshotAndClassRatingStayIntact() throws Exception {
        rolledBack((connection, jdbc) -> {
            var data = scoredRound(jdbc);
            DrlDossierFixture.closeClass(jdbc, data.classRound());
            DrlDossierFixture.pair(jdbc, data.classRound());
            DrlDossierFixture.complete(jdbc, data.classRound());
            var withoutSelfAssessment = result(jdbc, data.second());
            assertThat(withoutSelfAssessment.classTotal()).isEqualByComparingTo("0");
            assertThat(withoutSelfAssessment.classSnapshot()).isEqualByComparingTo("0");
            assertThat(withoutSelfAssessment.classSource()).isEqualTo("KHONG_TU_DANH_GIA");
            assertThat(withoutSelfAssessment.officeTotal()).isNull();

            long actor = actor(jdbc);
            long file = supportingFile(jdbc);
            long high = rating(jdbc, data.form(), "Đạt");
            long low = rating(jdbc, data.form(), "Chưa đạt");
            // Make identity and timestamps disagree with sequence to exercise the latest-by-number contract.
            appendAdjustment(jdbc, data.first(), 2, "65", "0", high, low, actor, file,
                    "2026-12-15T12:00:00Z");
            appendAdjustment(jdbc, data.first(), 1, "76", "65", high, high, actor, file,
                    "2026-12-16T12:00:00Z");

            var adjusted = result(jdbc, data.first());
            assertThat(adjusted.classTotal()).isEqualByComparingTo("76");
            assertThat(adjusted.classSnapshot()).isEqualByComparingTo("76");
            assertThat(adjusted.classSource()).isEqualTo("LT_CHAM");
            assertThat(adjusted.officeTotal()).isEqualByComparingTo("0");
            assertThat(adjusted.finalTotal()).isEqualByComparingTo("0");
            assertThat(adjusted.classRating()).isEqualTo("Đạt");
            assertThat(adjusted.finalRating()).isEqualTo("Chưa đạt");
        });
    }

    @Test
    void multiBallotLedgerAppendKeepsFrozenBallotsAndRollsBackCompanionsAndRevision() throws Exception {
        rolledBack((connection, jdbc) -> {
            var data = scoredRound(jdbc);
            DrlDossierFixture.closeClass(jdbc, data.classRound());
            DrlDossierFixture.pair(jdbc, data.classRound());
            DrlDossierFixture.complete(jdbc, data.classRound());
            long actor = actor(jdbc);
            long file = supportingFile(jdbc);
            long rating = rating(jdbc, data.form(), "Chưa đạt");
            long originalRating = rating(jdbc, data.form(), "Đạt");
            jdbc.update("INSERT dbo.RLDotPhienBanKetQua (DotID) VALUES (?)", data.round());
            var firstRoot = ballotHash(jdbc, data.first());
            var secondRoot = ballotHash(jdbc, data.second());
            var firstCompanion = companion(jdbc, data.first());
            var secondCompanion = companion(jdbc, data.second());
            var savepoint = connection.setSavepoint();
            // Model the future caller's revision write in the same transaction as the append.
            jdbc.update("UPDATE dbo.RLDotPhienBanKetQua SET PhienBanKetQua = 3 WHERE DotID = ?", data.round());
            assertThat(jdbc.update("""
                    INSERT dbo.RLDieuChinhDiem (PhieuID, LanDieuChinh, TongDiemTruoc, TongDiemSau, XepLoaiTruocID,
                        XepLoaiSauID, LyDo, TepToTrinhID, NguoiDieuChinhID, ThoiDiemDieuChinh, PhienBanKetQuaSau,
                        MaChongTrung, MaBamYeuCau)
                    VALUES
                      (?, 1, 76, 1, ?, ?, N'Synthetic M3 append', ?, ?, SYSDATETIMEOFFSET(), 1,
                        NEWID(), REPLICATE('a', 64)),
                      (?, 2, 1, 2, ?, ?, N'Synthetic M3 append', ?, ?, SYSDATETIMEOFFSET(), 2,
                        NEWID(), REPLICATE('a', 64)),
                      (?, 1, 0, 1, ?, ?, N'Synthetic M3 append', ?, ?, SYSDATETIMEOFFSET(), 3,
                        NEWID(), REPLICATE('a', 64))
                    """, data.first(), originalRating, rating, file, actor, data.first(), rating, rating, file, actor,
                    data.second(), rating, rating, file, actor)).isEqualTo(3);
            assertThat(ballotHash(jdbc, data.first())).isEqualTo(firstRoot);
            assertThat(ballotHash(jdbc, data.second())).isEqualTo(secondRoot);
            assertAdvanced(jdbc, data.first(), firstCompanion);
            assertAdvanced(jdbc, data.second(), secondCompanion);
            assertThat(ledgerCount(jdbc, data)).isEqualTo(3);
            assertThat(revision(jdbc, data.round())).isEqualTo(3);

            connection.rollback(savepoint);
            assertThat(ledgerCount(jdbc, data)).isZero();
            assertThat(revision(jdbc, data.round())).isZero();
            assertRestored(jdbc, data.first(), firstCompanion);
            assertRestored(jdbc, data.second(), secondCompanion);
        });
    }

    @Test
    void zeroAddReceiptPreservesBodyAndResolvedSetAndRollsBack() throws Exception {
        rolledBack((connection, jdbc) -> {
            var data = DrlDossierFixture.create(jdbc);
            long actor = actor(jdbc);
            String key = UUID.randomUUID().toString();
            String body = ZERO_RECEIPT.formatted(data.round());
            var savepoint = connection.setSavepoint();
            assertThat(writeReceipt(jdbc, actor, data.round(), key, body, "[]")).isOne();
            var receipt = jdbc.queryForMap("""
                    SELECT PhanHoi, SinhVienDaXacDinh, DATEPART(TZOFFSET, ThoiDiemTao) AS OffsetMinutes
                    FROM dbo.RLDanhSachXetBienNhan WHERE NguoiDungID = ? AND DotID = ?
                        AND ThaoTac = 'ADD_STUDENTS' AND MaChongTrung = CONVERT(uniqueidentifier, ?)
                    """, actor, data.round(), key);
            assertThat(receipt).containsEntry("PhanHoi", body).containsEntry("SinhVienDaXacDinh", "[]")
                    .containsEntry("OffsetMinutes", 0);
            connection.rollback(savepoint);
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM dbo.RLDanhSachXetBienNhan
                    WHERE NguoiDungID = ? AND DotID = ? AND MaChongTrung = CONVERT(uniqueidentifier, ?)
                    """, Integer.class, actor, data.round(), key)).isZero();
        });
    }

    @Test
    void receiptKeyCanBeReusedByAnotherActorOrRoundButNotInTheSameScope() throws Exception {
        rolledBack((connection, jdbc) -> {
            var firstRound = DrlDossierFixture.create(jdbc);
            var secondRound = DrlDossierFixture.create(jdbc);
            long firstActor = actor(jdbc);
            long otherActor = actor(jdbc);
            String key = UUID.randomUUID().toString();
            assertThat(writeReceipt(jdbc, firstActor, firstRound.round(), key, ZERO_RECEIPT.formatted(firstRound.round()),
                    "[]")).isOne();
            assertThat(writeReceipt(jdbc, otherActor, firstRound.round(), key, ZERO_RECEIPT.formatted(firstRound.round()),
                    "[]")).isOne();
            assertThat(writeReceipt(jdbc, firstActor, secondRound.round(), key,
                    ZERO_RECEIPT.formatted(secondRound.round()), "[]")).isOne();
            assertThat(jdbc.queryForList("""
                    SELECT c.name
                    FROM sys.indexes i
                    JOIN sys.index_columns ic ON ic.object_id = i.object_id AND ic.index_id = i.index_id
                    JOIN sys.columns c ON c.object_id = ic.object_id AND c.column_id = ic.column_id
                    WHERE i.object_id = OBJECT_ID(N'dbo.RLDanhSachXetBienNhan') AND i.is_primary_key = 1
                    """, String.class)).containsExactlyInAnyOrder("NguoiDungID", "DotID", "ThaoTac", "MaChongTrung");
            DrlSqlTestSupport.assertSqlError(2627, () -> writeReceipt(jdbc, firstActor, firstRound.round(), key,
                    ZERO_RECEIPT.formatted(firstRound.round()), "[]"));
        });
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"[]|[]", "{}|{}", "not JSON|[]", "{}|not JSON"})
    void receiptRequiresObjectResponseAndArrayOfResolvedIds(String body, String studentIds) throws Exception {
        rolledBack((connection, jdbc) -> {
            var data = DrlDossierFixture.create(jdbc);
            long actor = actor(jdbc);
            DrlSqlTestSupport.assertSqlError(547, () -> writeReceipt(jdbc, actor, data.round(),
                    UUID.randomUUID().toString(), body, studentIds));
        });
    }

    @Test
    void emptyAdjustmentLedgerAndM3CoveringIndexesMatchContractInSysIndexes() throws Exception {
        rolledBack((connection, jdbc) -> {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLDieuChinhDiem", Integer.class)).isZero();
            var data = scoredRound(jdbc);
            var viewRow = result(jdbc, data.first());
            assertThat(viewRow.officeTotal()).isNull();
            assertThat(viewRow.finalTotal()).isEqualByComparingTo(viewRow.classTotal());
            assertThat(viewRow.finalRating()).isEqualTo(viewRow.classRating());

            assertIndexColumns(jdbc, "dbo.RLPhieu", "IX_RLPhieu_SinhVien", false,
                    List.of("SinhVienID", "LopDotID"),
                    List.of("XacNhanSV", "XacNhanLop", "KhongDanhGia", "HanGiaHanSV",
                            "TongDiemLopChot", "NguonDiemLopChot"));
            assertIndexColumns(jdbc, "dbo.RLPhieu", "IX_RLPhieu_LopDot_ID", false,
                    List.of("LopDotID", "ID"),
                    List.of("SinhVienID", "XacNhanSV", "XacNhanLop", "KhongDanhGia", "HanGiaHanSV",
                            "TongDiemLopChot", "NguonDiemLopChot"));
            assertIndexColumns(jdbc, "dbo.RLDieuChinhDiem", "UX_RLDieuChinhDiem_Phieu_Lan", true,
                    List.of("PhieuID", "LanDieuChinh"), List.of("TongDiemSau"));
            assertThat(jdbc.queryForObject("""
                    SELECT ic.is_descending_key
                    FROM sys.indexes i
                    JOIN sys.index_columns ic ON ic.object_id = i.object_id AND ic.index_id = i.index_id
                    JOIN sys.columns c ON c.object_id = ic.object_id AND c.column_id = ic.column_id
                    WHERE i.object_id = OBJECT_ID(N'dbo.RLDieuChinhDiem')
                      AND i.name = N'UX_RLDieuChinhDiem_Phieu_Lan' AND c.name = N'LanDieuChinh'
                    """, Boolean.class)).isTrue();
            assertIndexColumns(jdbc, "dbo.RLDieuChinhDiem", "IX_RLDieuChinhDiem_TepToTrinh", false,
                    List.of("TepToTrinhID"), List.of());
        });
    }

    @Test
    void actualExecutionPlansSeekCoveringIndexesWithZeroKeyLookupOnAllFourReadPathsAndResultView() throws Exception {
        rolledBack((connection, jdbc) -> {
            var seeded = seedForActualPlan(jdbc);
            jdbc.execute("UPDATE STATISTICS dbo.RLPhieu WITH FULLSCAN");
            jdbc.execute("UPDATE STATISTICS dbo.RLLopDot WITH FULLSCAN");
            jdbc.execute("UPDATE STATISTICS dbo.RLKhoaDot WITH FULLSCAN");

            // 1. Personal read path (SinhVienID -> IX_RLPhieu_SinhVien)
            String personalPlan = captureActualPlan(connection, """
                    SELECT ID, LopDotID, XacNhanSV, XacNhanLop, KhongDanhGia, HanGiaHanSV,
                           TongDiemLopChot, NguonDiemLopChot
                    FROM dbo.RLPhieu WHERE SinhVienID = ?
                    """, seeded.studentId());
            assertBallotCoveringSeek(personalPlan, "[IX_RLPhieu_SinhVien]");

            // 2. Class read path (LopDotID -> IX_RLPhieu_LopDot_ID)
            String classPlan = captureActualPlan(connection, """
                    SELECT ID, SinhVienID, XacNhanSV, XacNhanLop, KhongDanhGia, HanGiaHanSV,
                           TongDiemLopChot, NguonDiemLopChot
                    FROM dbo.RLPhieu WHERE LopDotID = ? ORDER BY ID
                    """, seeded.classRoundId());
            assertBallotCoveringSeek(classPlan, "[IX_RLPhieu_LopDot_ID]");

            // 3. Faculty read path (KhoaDotID -> RLLopDot -> IX_RLPhieu_LopDot_ID)
            String facultyPlan = captureActualPlan(connection, """
                    SELECT p.ID, p.LopDotID, p.SinhVienID, p.XacNhanSV, p.XacNhanLop, p.KhongDanhGia,
                           p.HanGiaHanSV, p.TongDiemLopChot, p.NguonDiemLopChot
                    FROM dbo.RLLopDot l
                    JOIN dbo.RLPhieu p ON p.LopDotID = l.ID
                    WHERE l.KhoaDotID = ?
                    """, seeded.facultyRoundId());
            assertBallotCoveringSeek(facultyPlan, "[IX_RLPhieu_LopDot_ID]");

            // 4. Management read path (DotID -> RLKhoaDot -> RLLopDot -> IX_RLPhieu_LopDot_ID)
            String managementPlan = captureActualPlan(connection, """
                    SELECT p.ID, p.LopDotID, p.SinhVienID, p.XacNhanSV, p.XacNhanLop, p.KhongDanhGia,
                           p.HanGiaHanSV, p.TongDiemLopChot, p.NguonDiemLopChot
                    FROM dbo.RLKhoaDot k
                    JOIN dbo.RLLopDot l ON l.KhoaDotID = k.ID
                    JOIN dbo.RLPhieu p ON p.LopDotID = l.ID
                    WHERE k.DotID = ?
                    """, seeded.roundId());
            assertBallotCoveringSeek(managementPlan, "[IX_RLPhieu_LopDot_ID]");

            // 5. dbo.RLKetQuaSV view on personal and class read paths
            String viewPersonalPlan = captureActualPlan(connection, """
                    SELECT PhieuID, TongDiemCN, TongDiemLop, DiemCuoi, XepLoai
                    FROM dbo.RLKetQuaSV WHERE SinhVienID = ?
                    """, seeded.studentId());
            assertBallotCoveringSeek(viewPersonalPlan, "[IX_RLPhieu_SinhVien]");

            String viewClassPlan = captureActualPlan(connection, """
                    SELECT PhieuID, SinhVienID, TongDiemCN, TongDiemLop, DiemCuoi, XepLoai
                    FROM dbo.RLKetQuaSV WHERE LopDotID = ?
                    """, seeded.classRoundId());
            assertBallotCoveringSeek(viewClassPlan, "[IX_RLPhieu_LopDot_ID]");
        });
    }

    private static void assertIndexColumns(JdbcTemplate jdbc, String table, String indexName, boolean unique,
                                           List<String> expectedKeys, List<String> expectedIncludes) {
        Boolean isUnique = jdbc.queryForObject(
                "SELECT is_unique FROM sys.indexes WHERE object_id = OBJECT_ID(?) AND name = ?",
                Boolean.class, table, indexName);
        assertThat(isUnique).as("Index %s on %s", indexName, table).isEqualTo(unique);
        List<String> keys = jdbc.queryForList("""
                SELECT c.name
                FROM sys.indexes i
                JOIN sys.index_columns ic ON ic.object_id = i.object_id AND ic.index_id = i.index_id
                JOIN sys.columns c ON c.object_id = ic.object_id AND c.column_id = ic.column_id
                WHERE i.object_id = OBJECT_ID(?) AND i.name = ? AND ic.is_included_column = 0
                ORDER BY ic.key_ordinal
                """, String.class, table, indexName);
        List<String> includes = jdbc.queryForList("""
                SELECT c.name
                FROM sys.indexes i
                JOIN sys.index_columns ic ON ic.object_id = i.object_id AND ic.index_id = i.index_id
                JOIN sys.columns c ON c.object_id = ic.object_id AND c.column_id = ic.column_id
                WHERE i.object_id = OBJECT_ID(?) AND i.name = ? AND ic.is_included_column = 1
                """, String.class, table, indexName);
        assertThat(keys).containsExactlyElementsOf(expectedKeys);
        assertThat(includes).containsExactlyInAnyOrderElementsOf(expectedIncludes);
    }

    private static PlanSeed seedForActualPlan(JdbcTemplate jdbc) {
        String prefix = "M3P-" + UUID.randomUUID().toString().substring(0, 8);
        long form = DrlFormFixture.call(jdbc, null, """
                {"formCode":"%s","title":"Synthetic M3 Plan","maxScore":"100","groups":[
                  {"displayOrder":1,"name":"Test","maxScore":"100","criteria":[
                    {"criterionCode":"SCORE","kind":"SCORING","displayOrder":1,"content":"Test score","maxScore":"100"}
                  ]}
                ],"ratingThresholds":[{"minScore":"0","label":"Chưa đạt"},{"minScore":"60","label":"Đạt"}]}
                """.formatted(prefix)).id();
        long targetRound = 0;
        long targetFacultyRound = 0;
        long targetClassRound = 0;
        long targetStudent = 0;
        // Create 6 rounds x 4 classes x 20 students = 480 ballots so SQL Server's cost optimizer chooses Index Seek.
        for (int r = 0; r < 6; r++) {
            String roundCode = prefix + "-R" + r;
            long term = insert(jdbc, "INSERT dbo.hoc_ky (ma) VALUES (?)", roundCode);
            long round = insert(jdbc, """
                    INSERT dbo.RLDot (MaDot, TenDot, HocKyID, BieuMauID, BatDauSV, KetThucSV, BatDauLop, KetThucLop)
                    SELECT ?, N'Synthetic M3 Plan', ?, ?, DATEADD(day, -3, t), DATEADD(day, -2, t), DATEADD(day, -1, t),
                        DATEADD(day, 1, t) FROM (VALUES (SYSDATETIMEOFFSET())) AS schedule(t)
                    """, roundCode, term, form);
            for (int f = 0; f < 2; f++) {
                long faculty = insert(jdbc, "INSERT dbo.don_vi (ma) VALUES (?)", roundCode + "-F" + f);
                long facultyRound = insert(jdbc, "INSERT dbo.RLKhoaDot (DotID, KhoaID) VALUES (?, ?)", round, faculty);
                for (int c = 0; c < 2; c++) {
                    long classroom = insert(jdbc, "INSERT dbo.lop_sinh_hoat (ma, khoa_quan_ly_id) VALUES (?, ?)",
                            roundCode + "-F" + f + "C" + c, faculty);
                    long classRound = insert(jdbc, "INSERT dbo.RLLopDot (KhoaDotID, LopID) VALUES (?, ?)",
                            facultyRound, classroom);
                    jdbc.update("""
                            ;WITH nums AS (
                                SELECT TOP (20) ROW_NUMBER() OVER (ORDER BY (SELECT NULL)) AS n
                                FROM sys.all_columns
                            )
                            INSERT dbo.sinh_vien (mssv, lop_hien_tai_id)
                            SELECT CONCAT(?, '-', n), ? FROM nums
                            """, roundCode + "-F" + f + "C" + c, classroom);
                    jdbc.update("""
                            INSERT dbo.RLPhieu (LopDotID, SinhVienID)
                            SELECT ?, id FROM dbo.sinh_vien WHERE lop_hien_tai_id = ?
                            """, classRound, classroom);
                    if (r == 0 && f == 0 && c == 0) {
                        targetRound = round;
                        targetFacultyRound = facultyRound;
                        targetClassRound = classRound;
                        targetStudent = jdbc.queryForObject(
                                "SELECT TOP (1) SinhVienID FROM dbo.RLPhieu WHERE LopDotID = ? ORDER BY ID",
                                Long.class, classRound);
                    }
                }
            }
        }
        return new PlanSeed(targetRound, targetFacultyRound, targetClassRound, targetStudent);
    }

    private static String captureActualPlan(Connection connection, String sql, long param) throws Exception {
        try (Statement toggle = connection.createStatement()) {
            toggle.execute("SET STATISTICS XML ON");
        }
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setLong(1, param);
            boolean hasResult = ps.execute();
            String xml = null;
            while (hasResult || ps.getUpdateCount() != -1) {
                if (hasResult) {
                    try (var rs = ps.getResultSet()) {
                        while (rs.next()) {
                            String candidate = rs.getString(1);
                            if (candidate != null && candidate.contains("<ShowPlanXML")) {
                                xml = candidate;
                            }
                        }
                    }
                }
                hasResult = ps.getMoreResults();
            }
            assertThat(xml).as("Actual ShowPlanXML for query: %s", sql).isNotBlank();
            return xml;
        } finally {
            try (Statement toggle = connection.createStatement()) {
                toggle.execute("SET STATISTICS XML OFF");
            }
        }
    }

    private static void assertBallotCoveringSeek(String showPlanXml, String expectedIndex) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        var document = factory.newDocumentBuilder().parse(new InputSource(new StringReader(showPlanXml)));
        NodeList relOps = document.getElementsByTagNameNS("*", "RelOp");
        List<String> ballotOps = new ArrayList<>();
        for (int i = 0; i < relOps.getLength(); i++) {
            Element relOp = (Element) relOps.item(i);
            NodeList indexScans = relOp.getElementsByTagNameNS("*", "IndexScan");
            for (int j = 0; j < indexScans.getLength(); j++) {
                Element scan = (Element) indexScans.item(j);
                if (scan.getParentNode() != relOp) {
                    continue;
                }
                NodeList objects = scan.getElementsByTagNameNS("*", "Object");
                for (int k = 0; k < objects.getLength(); k++) {
                    Element obj = (Element) objects.item(k);
                    if ("[RLPhieu]".equals(obj.getAttribute("Table"))) {
                        String lookup = scan.getAttribute("Lookup");
                        assertThat(lookup).as("Key Lookup on RLPhieu in plan: %s", showPlanXml)
                                .isNotIn("1", "true");
                        ballotOps.add(relOp.getAttribute("PhysicalOp") + ":" + obj.getAttribute("Index"));
                    }
                }
            }
        }
        assertThat(ballotOps).as("RLPhieu operators in plan: %s", showPlanXml)
                .isNotEmpty()
                .allMatch(op -> op.equals("Index Seek:" + expectedIndex));
    }

    private static ScoredRound scoredRound(JdbcTemplate jdbc) {
        String code = "M3-" + UUID.randomUUID();
        long term = insert(jdbc, "INSERT dbo.hoc_ky (ma) VALUES (?)", code);
        long faculty = insert(jdbc, "INSERT dbo.don_vi (ma) VALUES (?)", code);
        long classroom = insert(jdbc, "INSERT dbo.lop_sinh_hoat (ma, khoa_quan_ly_id) VALUES (?, ?)", code, faculty);
        long form = DrlFormFixture.call(jdbc, null, """
                {"formCode":"%s","title":"Synthetic M3","maxScore":"100","groups":[
                  {"displayOrder":1,"name":"Test","maxScore":"100","criteria":[
                    {"criterionCode":"SCORE","kind":"SCORING","displayOrder":1,"content":"Test score","maxScore":"100"}
                  ]}
                ],"ratingThresholds":[{"minScore":"0","label":"Chưa đạt"},{"minScore":"60","label":"Đạt"}]}
                """.formatted(code)).id();
        long round = insert(jdbc, """
                INSERT dbo.RLDot (MaDot, TenDot, HocKyID, BieuMauID, BatDauSV, KetThucSV, BatDauLop, KetThucLop)
                SELECT ?, N'Synthetic M3', ?, ?, DATEADD(day, -3, t), DATEADD(day, -2, t), DATEADD(day, -1, t),
                    DATEADD(day, 1, t) FROM (VALUES (SYSDATETIMEOFFSET())) AS schedule(t)
                """, code, term, form);
        long facultyRound = insert(jdbc, "INSERT dbo.RLKhoaDot (DotID, KhoaID) VALUES (?, ?)", round, faculty);
        long classRound = insert(jdbc, "INSERT dbo.RLLopDot (KhoaDotID, LopID) VALUES (?, ?)", facultyRound, classroom);
        long first = ballot(jdbc, classroom, classRound);
        long second = ballot(jdbc, classroom, classRound);
        long criterion = DrlFormFixture.criterionId(jdbc, form, 1, "SCORE");
        jdbc.update("UPDATE dbo.RLDot SET TrangThai = 1 WHERE ID = ?", round);
        jdbc.update("INSERT dbo.RLPhieuDiemCT (PhieuID, BieuMauCTID, DiemCN) VALUES (?, ?, 82)", first, criterion);
        jdbc.update("UPDATE dbo.RLPhieu SET XacNhanSV = 1, NgayXNSV = SYSDATETIMEOFFSET() WHERE ID = ?", first);
        jdbc.update("UPDATE dbo.RLPhieuDiemCT SET DiemLop = 76 WHERE PhieuID = ?", first);
        jdbc.update("UPDATE dbo.RLPhieu SET XacNhanLop = 1, NgayXNLop = SYSDATETIMEOFFSET() WHERE ID = ?", first);
        return new ScoredRound(round, form, classRound, first, second);
    }

    private static long ballot(JdbcTemplate jdbc, long classroom, long classRound) {
        long student = insert(jdbc, "INSERT dbo.sinh_vien (mssv, lop_hien_tai_id) VALUES (?, ?)",
                "M3-" + UUID.randomUUID(), classroom);
        return insert(jdbc, "INSERT dbo.RLPhieu (LopDotID, SinhVienID) VALUES (?, ?)", classRound, student);
    }

    private static long actor(JdbcTemplate jdbc) {
        return insert(jdbc, "INSERT dbo.nguoi_dung (dia_chi_email) VALUES (?)", UUID.randomUUID() + "@example.invalid");
    }

    private static long supportingFile(JdbcTemplate jdbc) {
        return insert(jdbc, """
                INSERT dbo.tep_dinh_kem (ten_tep, kieu_noi_dung, trang_thai_luu_tru, sha256)
                VALUES (N'synthetic-drl.pdf', N'application/pdf', N'available', ?)
                """, DrlDossierFixture.HASH);
    }

    private static long rating(JdbcTemplate jdbc, long form, String name) {
        return jdbc.queryForObject("SELECT ID FROM dbo.RLXepLoai WHERE BieuMauID = ? AND TenXepLoai = ?",
                Long.class, form, name);
    }

    private static void appendAdjustment(JdbcTemplate jdbc, long ballot, int number, String before, String after,
                                         long oldRating, long newRating, long actor, long file, String timestamp) {
        assertThat(jdbc.update("""
                INSERT dbo.RLDieuChinhDiem (PhieuID, LanDieuChinh, TongDiemTruoc, TongDiemSau, XepLoaiTruocID,
                    XepLoaiSauID, LyDo, TepToTrinhID, NguoiDieuChinhID, ThoiDiemDieuChinh, PhienBanKetQuaSau,
                    MaChongTrung, MaBamYeuCau)
                VALUES (?, ?, ?, ?, ?, ?, N'Synthetic M3 append', ?, ?, CONVERT(datetimeoffset(7), ?), ?,
                    NEWID(), REPLICATE('a', 64))
                """, ballot, number, new BigDecimal(before), new BigDecimal(after), oldRating, newRating, file,
                actor, timestamp, number)).isOne();
    }

    private static Result result(JdbcTemplate jdbc, long ballot) {
        return jdbc.queryForObject("""
                SELECT TongDiemCN, TongDiemLop, TongDiemLopChot, NguonDiemLopChot, TongDiemCTSV,
                    DiemCuoi, XepLoaiLop, XepLoai, DaCongBo FROM dbo.RLKetQuaSV WHERE PhieuID = ?
                """, (row, i) -> new Result(row.getBigDecimal(1), row.getBigDecimal(2), row.getBigDecimal(3),
                row.getString(4), row.getBigDecimal(5), row.getBigDecimal(6), row.getString(7), row.getString(8),
                row.getBoolean(9)), ballot);
    }

    private static byte[] ballotHash(JdbcTemplate jdbc, long ballot) {
        return jdbc.queryForObject("""
                SELECT HASHBYTES('SHA2_256', (
                    SELECT * FROM dbo.RLPhieu WHERE ID = ? FOR JSON PATH, INCLUDE_NULL_VALUES, WITHOUT_ARRAY_WRAPPER
                ))
                """, byte[].class, ballot);
    }

    private static BallotVersion companion(JdbcTemplate jdbc, long ballot) {
        return jdbc.queryForObject("SELECT LanGhi, PhienBan FROM dbo.RLPhieuPhienBan WHERE PhieuID = ?",
                (row, i) -> new BallotVersion(row.getLong(1), row.getBytes(2)), ballot);
    }

    private static void assertAdvanced(JdbcTemplate jdbc, long ballot, BallotVersion before) {
        var after = companion(jdbc, ballot);
        assertThat(after.count()).isEqualTo(before.count() + 1);
        assertThat(after.token()).isNotEqualTo(before.token());
    }

    private static void assertRestored(JdbcTemplate jdbc, long ballot, BallotVersion before) {
        var restored = companion(jdbc, ballot);
        assertThat(restored.count()).isEqualTo(before.count());
        assertThat(restored.token()).isEqualTo(before.token());
    }

    private static int ledgerCount(JdbcTemplate jdbc, ScoredRound data) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLDieuChinhDiem WHERE PhieuID IN (?, ?)", Integer.class,
                data.first(), data.second());
    }

    private static long revision(JdbcTemplate jdbc, long round) {
        return jdbc.queryForObject("SELECT PhienBanKetQua FROM dbo.RLDotPhienBanKetQua WHERE DotID = ?", Long.class, round);
    }

    private static int writeReceipt(JdbcTemplate jdbc, long actor, long round, String key, String body, String studentIds) {
        return jdbc.update("""
                INSERT dbo.RLDanhSachXetBienNhan (NguoiDungID, DotID, ThaoTac, MaChongTrung, MaBamYeuCau,
                    PhanHoi, SinhVienDaXacDinh)
                VALUES (?, ?, 'ADD_STUDENTS', CONVERT(uniqueidentifier, ?), ?, ?, ?)
                """, actor, round, key, new byte[32], body, studentIds);
    }

    private static void rolledBack(DrlSqlTestSupport.SqlTransaction scenario) throws Exception {
        DrlSqlTestSupport.inRollback(source, scenario);
    }

    private record PlanSeed(long roundId, long facultyRoundId, long classRoundId, long studentId) {}
    private record ScoredRound(long round, long form, long classRound, long first, long second) {}
    private record BallotVersion(long count, byte[] token) {}
    private record Result(BigDecimal selfTotal, BigDecimal classTotal, BigDecimal classSnapshot, String classSource,
                          BigDecimal officeTotal, BigDecimal finalTotal, String classRating, String finalRating,
                          boolean published) {}
}
