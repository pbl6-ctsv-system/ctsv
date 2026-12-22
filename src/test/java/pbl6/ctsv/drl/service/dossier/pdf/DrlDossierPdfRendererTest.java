package pbl6.ctsv.drl.service.dossier.pdf;

import java.awt.image.BufferedImage;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.drl.service.dossier.pdf.DrlDossierPdfRenderer.Distribution;
import pbl6.ctsv.drl.service.dossier.pdf.DrlDossierPdfRenderer.Fonts;
import pbl6.ctsv.drl.service.dossier.pdf.DrlDossierPdfRenderer.Input;
import pbl6.ctsv.drl.service.dossier.pdf.DrlDossierPdfRenderer.Student;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class DrlDossierPdfRendererTest {
    private static final String ROUNDING_NOTE = "Tỷ lệ làm tròn HALF_UP đến một chữ số thập phân. "
            + "Tổng tỷ lệ có thể khác 100% do làm tròn.";

    static Fonts fonts() throws Exception {
        return new DrlDossierPdfRenderer().loadFonts();
    }

    private static Input with(Input source, String content, List<Student> students, List<Distribution> distribution) {
        return new Input(source.classCode(), source.className(), source.facultyName(), source.semesterName(), source.roundCode(),
                source.roundName(), source.startedAt(), source.endedAt(), source.location(), content,
                source.recommendations(), source.leaderName(), source.advisorName(), students, distribution);
    }

    static Input input() {
        return new Input("L-GHEP", "Lớp đánh giá ghép", "Công nghệ thông tin", "Học kỳ I năm học 2026–2027",
                "DRL-SYNTHETIC", "Đợt minh họa",
                Instant.parse("2026-12-20T18:30:00Z"), Instant.parse("2026-12-20T19:00:00Z"),
                "Phòng sinh hoạt lớp", "Lớp đối chiếu kết quả rèn luyện.", null,
                "Nguyễn Văn Lớp", "Trần Thị Giáo", List.of(
                        new Student("3", "001003", "Nguyễn Điểm Tốt", "LỚP-ĐÀO-TẠO-GỐC",
                                "UNEXCUSED_ABSENCE", true, "80.0", "LT_CHAM", "Tốt"),
                        new Student("2", "001002", "Trần Không Tự Đánh Giá", "LỚP-ĐÀO-TẠO-GỐC",
                                "EXCUSED_ABSENCE", false, "0.0", "KHONG_TU_DANH_GIA", "Kém"),
                        new Student("1", "001001", "Lê Điểm Không Thật", "LỚP-ĐÀO-TẠO-GỐC",
                                "PRESENT", true, "0.0", "LT_CHAM", "Kém")),
                List.of(new Distribution("Tốt", "Từ 80 đến dưới 90 điểm", 1, 3, "33.3", ROUNDING_NOTE),
                        new Distribution("Kém", "Dưới 35 điểm", 2, 3, "66.7", ROUNDING_NOTE)));
    }

    @Test
    void summaryColumnLabelsStayLegibleOnPortraitPages() throws Exception {
        var pair = new DrlDossierPdfRenderer().render(input(), fonts());
        try (var document = Loader.loadPDF(pair.documents().getLast().bytes())) {
            assertThat(new PDFTextStripper().getText(document)).contains("TT", "Số thẻ SV", "Họ và tên");
        }
    }

    @Test
    void twoReferenceTemplatesKeepFormalHeaderSectionsAndPinnedScoreRangesWithoutSecretary() throws Exception {
        var pair = new DrlDossierPdfRenderer().render(input(), fonts());
        try (var minutes = Loader.loadPDF(pair.documents().getFirst().bytes());
             var summary = Loader.loadPDF(pair.documents().getLast().bytes())) {
            String minutesText = new PDFTextStripper().getText(minutes);
            String summaryText = new PDFTextStripper().getText(summary);
            for (String text : List.of(minutesText, summaryText)) {
                assertThat(text).contains("ĐẠI HỌC ĐÀ NẴNG", "TRƯỜNG ĐẠI HỌC BÁCH KHOA",
                        "CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM", "Độc lập - Tự do - Hạnh phúc",
                        "Khoa: Công nghệ thông tin", "Lớp: L-GHEP", "Học kỳ I năm học 2026–2027");
                assertThat(text).doesNotContain("Thư ký", "THƯ KÝ", "(Ký, ghi rõ họ tên)", "DT_DiemRL.htm");
            }
            assertThat(minutesText).contains("Đà Nẵng, ngày 21 tháng 12 năm 2026", "BIÊN BẢN HỌP LỚP",
                    "ĐÁNH GIÁ KẾT QUẢ RÈN LUYỆN CỦA SINH VIÊN",
                    "Nội dung: Tổ chức họp đánh giá kết quả rèn luyện của sinh viên.",
                    "I. Thành phần tham dự:", "Chủ nhiệm lớp:", "Đại diện ban cán sự lớp:",
                    "II. Danh sách sinh viên vắng mặt:", "Vắng mặt", "Có phép", "Không phép",
                    "III. Kết quả đánh giá:", "1. Số sinh viên đánh giá kết quả rèn luyện:",
                    "2. Số sinh viên không đánh giá kết quả rèn luyện", "3. Tổng hợp kết quả rèn luyện của lớp:",
                    "Khung điểm", "Từ 80 đến dưới 90 điểm", "Dưới 35 điểm",
                    "4. Nội dung trao đổi:", input().content(), "5. Đề xuất, kiến nghị:",
                    "Cuộc họp kết thúc vào lúc 02:00 ngày 21/12/2026");
            assertThat(summaryText).contains("BẢNG TỔNG HỢP KẾT QUẢ ĐÁNH GIÁ RÈN LUYỆN CỦA SINH VIÊN",
                    "Điểm RL", "Họ và tên", "Số thẻ SV");
            String ratingTable = minutesText.substring(minutesText.indexOf("3. Tổng hợp"),
                    minutesText.indexOf("4. Nội dung"));
            assertThat(ratingTable.indexOf("Tốt")).isLessThan(ratingTable.indexOf("Kém"));
        }
    }

    @Test
    void twoOriginalsUseLockedFactsAndDistinguishNonAssessmentFromRealZero() throws Exception {
        var pair = new DrlDossierPdfRenderer().render(input(), fonts());
        assertThat(pair.documents()).extracting(DrlDossierPdfRenderer.Document::type)
                .containsExactly("BIEN_BAN", "BANG_TONG_HOP");
        try (var minutes = Loader.loadPDF(pair.documents().getFirst().bytes());
             var summary = Loader.loadPDF(pair.documents().getLast().bytes())) {
            String minutesText = new PDFTextStripper().getText(minutes);
            String summaryText = new PDFTextStripper().getText(summary);
            assertThat(minutesText).contains("01:30", "21/12/2026", "Số có mặt: 1", "Số vắng mặt: 2",
                    "Có phép", "Không phép", "33,3%", "66,7%", "N = 3", ROUNDING_NOTE);
            String nonAssessment = minutesText.substring(minutesText.indexOf("2. Số sinh viên"), minutesText.indexOf("3. Tổng hợp"));
            assertThat(nonAssessment).contains("001002", "Trần Không Tự Đánh Giá")
                    .doesNotContain("001001", "Lê Điểm Không Thật");
            assertThat(summaryText).contains("001001", "001002", "001003", "LỚP-ĐÀO-TẠO-GỐC", "80,0", "0,0");
            assertThat(summaryText.indexOf("001001")).isLessThan(summaryText.indexOf("001002"));
            assertThat(summaryText.indexOf("001002")).isLessThan(summaryText.indexOf("001003"));
        }
    }

    @Test
    void aWordLongerThanTheLineWrapsWithoutLosingCharactersOrCrossingTheRightMargin() throws Exception {
        var input = input();
        String content = "i " + "W".repeat(1500);
        var pair = new DrlDossierPdfRenderer().render(with(input, content, input.students(), input.distribution()), fonts());
        try (var minutes = Loader.loadPDF(pair.documents().getFirst().bytes())) {
            assertThat(new PDFTextStripper().getText(minutes).chars().filter(character -> character == 'W').count())
                    .isEqualTo(1500);
            var positions = new PDFTextStripper() {
                @Override
                protected void processTextPosition(TextPosition position) {
                    assertThat(position.getXDirAdj()).isGreaterThanOrEqualTo(56.69f - .5f);
                    assertThat(position.getXDirAdj() + position.getWidthDirAdj())
                            .isLessThanOrEqualTo(getCurrentPage().getMediaBox().getWidth() - 28.35f + .5f);
                    super.processTextPosition(position);
                }
            };
            positions.getText(minutes);
        }
    }

    @Test
    void bothOriginalsUseTwoCentimetreLeftMarginAndOneCentimetreElsewhere() throws Exception {
        var pair = new DrlDossierPdfRenderer().render(input(), fonts());
        for (var original : pair.documents()) {
            try (var document = Loader.loadPDF(original.bytes())) {
                var stripper = new PDFTextStripper() {
                    @Override
                    protected void processTextPosition(TextPosition position) {
                        assertThat(position.getXDirAdj()).isGreaterThanOrEqualTo(56.69f - .5f);
                        assertThat(position.getXDirAdj() + position.getWidthDirAdj())
                                .isLessThanOrEqualTo(getCurrentPage().getMediaBox().getWidth() - 28.35f + .5f);
                        assertThat(position.getYDirAdj() - position.getHeightDir())
                                .isGreaterThanOrEqualTo(28.35f - .5f);
                        assertThat(position.getYDirAdj())
                                .isLessThanOrEqualTo(getCurrentPage().getMediaBox().getHeight() - 28.35f);
                        super.processTextPosition(position);
                    }
                };
                stripper.getText(document);
            }
        }
    }

    @Test
    void paragraphAndFormalHeaderUseOnePointFiveLineSpacingForTheirFontSize() throws Exception {
        var source = input();
        var pair = new DrlDossierPdfRenderer().render(with(source,
                "Dòng giãn cách thứ nhất\nDòng giãn cách thứ hai", source.students(), source.distribution()), fonts());
        var paragraphBaselines = new ArrayList<Float>();
        for (var original : pair.documents()) {
            try (var document = Loader.loadPDF(original.bytes())) {
                var headerBaselines = new ArrayList<Float>();
                var stripper = new PDFTextStripper() {
                    @Override
                    protected void writeString(String text, List<TextPosition> positions) {
                        if (text.startsWith("Dòng giãn cách thứ")) {
                            paragraphBaselines.add(positions.getFirst().getYDirAdj());
                        }
                        if (text.startsWith("ĐẠI HỌC ĐÀ NẴNG") || text.startsWith("TRƯỜNG ĐẠI HỌC BÁCH KHOA")) {
                            headerBaselines.add(positions.getFirst().getYDirAdj());
                        }
                    }
                };
                stripper.getText(document);
                assertThat(headerBaselines).hasSize(2);
                assertThat(headerBaselines.get(1) - headerBaselines.get(0)).isCloseTo(18f, within(.02f));
            }
        }
        assertThat(paragraphBaselines).hasSize(2);
        assertThat(paragraphBaselines.get(1) - paragraphBaselines.get(0)).isCloseTo(16.5f, within(.02f));
    }

    @Test
    void bothPortraitOriginalsKeepFiveBlankZonesAndTheSingleRowSummaryBlockTogether() throws Exception {
        var source = input();
        var students = new ArrayList<Student>();
        for (int i = 1; i <= 85; i++) {
            students.add(new Student(Integer.toString(i), String.format("%06d", i),
                    "Nguyễn Thị Ánh Tuyết Tên Dài " + i, "Lớp đào tạo gốc có tên dài",
                    "PRESENT", true, "80.0", "LT_CHAM", "Tốt"));
        }
        var pair = new DrlDossierPdfRenderer().render(with(source,
                "Nội dung thảo luận tiếng Việt đầy đủ.\n".repeat(120), students,
                List.of(new Distribution("Tốt", "Từ 80 đến dưới 90 điểm", 85, 85, "100.0", ROUNDING_NOTE))), fonts());
        assertThat(pair.documents().getFirst().slots()).extracting(DrlDossierPdfRenderer.Slot::role)
                .containsExactly("gvcn", "lop_truong");
        assertThat(pair.documents().getLast().slots()).extracting(DrlDossierPdfRenderer.Slot::role)
                .containsExactly("khoa", "gvcn", "lop_truong");
        for (var original : pair.documents()) {
            try (var document = Loader.loadPDF(original.bytes())) {
                assertThat(document.getNumberOfPages()).isGreaterThan(1).isEqualTo(original.pageCount());
                assertThat(document.isEncrypted()).isFalse();
                assertThat(document.getSignatureDictionaries()).isEmpty();
                assertThat(original.sha256()).isEqualTo(java.util.HexFormat.of().formatHex(
                        java.security.MessageDigest.getInstance("SHA-256").digest(original.bytes())));
                for (var page : document.getPages()) {
                    assertThat(page.getRotation()).isZero();
                    assertThat(page.getCropBox().getCOSArray().toFloatArray())
                            .containsExactly(page.getMediaBox().getCOSArray().toFloatArray());
                    assertThat(page.getMediaBox().getWidth()).isCloseTo(595.28f, within(.02f));
                    assertThat(page.getMediaBox().getHeight()).isCloseTo(841.89f, within(.02f));
                }
                assertThat(document.getDocumentInformation().getSubject()).isEqualTo("drl-dossier-5");
                var slots = original.slots();
                assertThat(slots).extracting(DrlDossierPdfRenderer.Slot::page)
                        .containsOnly(document.getNumberOfPages());
                boolean summary = original.type().equals("BANG_TONG_HOP");
                if (summary) {
                    var faculty = slots.get(0);
                    var advisor = slots.get(1);
                    var leader = slots.get(2);
                    assertThat(advisor.y()).isEqualTo(leader.y());
                    assertThat(faculty.y()).isEqualTo(advisor.y());
                    assertThat(leader.x()).isCloseTo(56.69, within(.02));
                    assertThat(faculty.x() + faculty.width()).isCloseTo(566.93, within(.02));
                    assertThat(advisor.x() + advisor.width() / 2).isCloseTo(311.81, within(.02));
                } else {
                    assertThat(slots).extracting(DrlDossierPdfRenderer.Slot::y).containsOnly(slots.getFirst().y());
                }
                BufferedImage image = new PDFRenderer(document).renderImageWithDPI(document.getNumberOfPages() - 1, 72);
                for (var slot : slots) {
                    assertThat(slot.width()).isEqualTo(summary ? 150 : 200);
                    assertThat(slot.height()).isEqualTo(summary ? 60 : 80);
                    assertThat(slot.x()).isGreaterThanOrEqualTo(0);
                    assertThat(slot.y()).isGreaterThanOrEqualTo(0);
                    assertThat(slot.x() + slot.width()).isLessThanOrEqualTo(image.getWidth());
                    assertThat(slot.y() + slot.height()).isLessThanOrEqualTo(image.getHeight());
                    for (var other : slots) {
                        if (slot != other) {
                            assertThat(slot.x() + slot.width() <= other.x() || other.x() + other.width() <= slot.x()
                                    || slot.y() + slot.height() <= other.y() || other.y() + other.height() <= slot.y())
                                    .as("signature slots %s/%s do not overlap", slot.role(), other.role()).isTrue();
                        }
                    }
                    int left = (int) Math.ceil(slot.x()) + 2;
                    int right = (int) Math.floor(slot.x() + slot.width()) - 2;
                    int top = (int) Math.ceil(document.getPage(slot.page() - 1).getMediaBox().getHeight()
                            - slot.y() - slot.height()) + 2;
                    int bottom = top + (int) slot.height() - 4;
                    for (int y = top; y < bottom; y++) {
                        for (int x = left; x < right; x++) {
                            assertThat(image.getRGB(x, y) & 0xffffff)
                                    .as("slot %s is blank at %s,%s", slot.role(), x, y).isEqualTo(0xffffff);
                        }
                    }
                }
                String allText = new PDFTextStripper().getText(document);
                assertThat(allText).doesNotContain("Ký và ghi rõ", "Chưa ký", "Ngày ký");
                if (summary) {
                    for (int page = 1; page <= document.getNumberOfPages(); page++) {
                        var stripper = new PDFTextStripper();
                        stripper.setStartPage(page);
                        stripper.setEndPage(page);
                        String text = stripper.getText(document);
                        if (text.contains("0000")) {
                            assertThat(text).contains("Số thẻ SV", "Họ và tên", "Xếp loại");
                        }
                    }
                }
            }
        }
    }

    @Test
    void noStudentsKeepsUndefinedPercentageAsDash() throws Exception {
        var source = input();
        var pair = new DrlDossierPdfRenderer().render(with(source, source.content(), List.of(),
                List.of(new Distribution("Tốt", "Từ 80 đến dưới 90 điểm", 0, 0, null, ROUNDING_NOTE))), fonts());
        try (var document = Loader.loadPDF(pair.documents().getFirst().bytes())) {
            assertThat(new PDFTextStripper().getText(document)).contains("N = 0", "—").doesNotContain("0,0%");
        }
    }

    @Test
    void missingGlyphFailsInsteadOfPrintingAnEmptySquare() throws Exception {
        var source = input();
        var broken = with(source, new String(Character.toChars(0x10ffff)), source.students(), source.distribution());
        assertThatThrownBy(() -> new DrlDossierPdfRenderer().render(broken, fonts()))
                .isInstanceOfSatisfying(DrlDossierPdfRenderer.Failure.class, failure -> {
                    assertThat(failure.status()).isEqualTo(503);
                    assertThat(failure.errorCode()).isEqualTo("DEPENDENCY_UNAVAILABLE");
                });
    }

    @Test
    void unreadableFontBytesReportTheUnavailableDependency() throws Exception {
        var valid = fonts();
        var invalid = new Fonts(new byte[]{1, 2, 3}, valid.bold(), "invalid-font");
        assertThatThrownBy(() -> new DrlDossierPdfRenderer().render(input(), invalid))
                .isInstanceOfSatisfying(DrlDossierPdfRenderer.Failure.class, failure -> {
                    assertThat(failure.status()).isEqualTo(503);
                    assertThat(failure.errorCode()).isEqualTo("DEPENDENCY_UNAVAILABLE");
                });
    }

    @Test
    void fontIoAndRenderingRefuseAnActiveTransactionMarker() throws Exception {
        var fonts = fonts();
        var renderer = new DrlDossierPdfRenderer();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            assertThatThrownBy(renderer::loadFonts).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> renderer.render(input(), fonts)).isInstanceOf(IllegalStateException.class);
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
    }
}
