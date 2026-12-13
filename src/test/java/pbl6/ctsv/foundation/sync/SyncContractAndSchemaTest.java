package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import jakarta.persistence.Column;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import pbl6.ctsv.foundation.entity.DiemKyHoc;
import pbl6.ctsv.foundation.entity.HocPhan;
import pbl6.ctsv.foundation.entity.KhungChuongTrinh;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Unit tests for CT-26 contract pinning, wire JSON schemas, mapping rules, tuition adapter, and target diffing. */
class SyncContractAndSchemaTest {

    // ---- Catalog, contract lockstep, and retired-field rejection ----

    @Test
    void catalogExposesAll24Ct26ResourcesIncludingUnits() {
        var resources = FoundationResourceCatalog.all();
        assertThat(resources).hasSize(24);
        assertThat(resources.stream().map(FoundationResourceCatalog.Resource::resource).toList())
                .doesNotHaveDuplicates()
                .contains("staff", "class-advisors", "class-officers", "students", "units")
                .doesNotContain("internal-majors");
        assertThat(FoundationResourceCatalog.resource("programs").fields())
                .extracting(FoundationResourceCatalog.Field::json)
                .contains("national_major_source_id")
                .doesNotContain("internal_major_source_id");
        assertThat(FoundationResourceCatalog.resource("programs").fields())
                .noneMatch(field -> field.target().contains("nganh_noi_bo"));

        var units = FoundationResourceCatalog.resource("units");
        assertThat(units.table()).isEqualTo("DonVi");
        assertThat(units.target()).isEqualTo("don_vi");
        assertThat(units.fields()).extracting(FoundationResourceCatalog.Field::target).containsExactly(
                "ma_dinh_danh_ben_ngoai", "ma", "ten", "ma_bo_phan_nguon", "thoi_diem_cap_nhat_nguon",
                "dang_hien_dien_nguon", "luu_tru_nguon", "is_us_nguon");

        var staff = FoundationResourceCatalog.resource("staff");
        assertThat(staff.table()).isEqualTo("HoSoCanBo");
        assertThat(staff.target()).isEqualTo("can_bo");
        assertThat(staff.fields().stream().map(FoundationResourceCatalog.Field::target).toList())
                .containsExactly(
                        "ma_dinh_danh_ben_ngoai",
                        "ma_cb",
                        "don_vi_nguon_id",
                        "ho_ten",
                        "ma_chuc_vu_nguon",
                        "dia_chi_email",
                        "huu_tri_nguon",
                        "het_hieu_luc_nguon",
                        "thuoc_don_vi_nguon",
                        "ma_bo_phan_nguon")
                .doesNotContain(
                        "la_giang_vien",
                        "nguoi_dung_id",
                        "so_dien_thoai",
                        "ma_gv",
                        "hoc_ham",
                        "can_bo_ben_ngoai_id");

        var staffCode = staff.fields().stream()
                .filter(f -> f.json().equals("staff_code"))
                .findFirst()
                .orElseThrow();
        assertThat(staffCode.nullable()).isFalse();
        assertThat(staffCode.target()).isEqualTo("ma_cb");

        var staffUnit = staff.fields().stream()
                .filter(f -> f.json().equals("unit_source_id"))
                .findFirst()
                .orElseThrow();
        assertThat(staffUnit.parent()).isEqualTo("don_vi");
        assertThat(staffUnit.raw()).isEqualTo("don_vi_nguon_id_goc_nguon");

        var advisors = FoundationResourceCatalog.resource("class-advisors");
        assertThat(advisors.table()).isEqualTo("CVHT_GV");
        assertThat(advisors.target()).isEqualTo("phan_cong_co_van_lop");
        assertThat(advisors.fields().stream().map(FoundationResourceCatalog.Field::target).toList())
                .containsExactly(
                        "ma_dinh_danh_ben_ngoai",
                        "lop_id",
                        "hoc_ky_id",
                        "can_bo_id",
                        "ngay_gan_nguon",
                        "nguoi_gan_nguon",
                        "can_bo_chu_nhiem_id")
                .doesNotContain("vai_tro_co_van", "hieu_luc_tu", "hieu_luc_den");

        var advisorParents = advisors.fields().stream()
                .filter(f -> f.parent() != null)
                .map(f -> f.json() + "->" + f.parent() + ":" + f.target() + ":" + f.raw())
                .toList();
        assertThat(advisorParents).containsExactly(
                "class_source_id->lop_sinh_hoat:lop_id:lop_id_goc_nguon",
                "plan_source_id->hoc_ky:hoc_ky_id:hoc_ky_id_goc_nguon",
                "staff_source_id->can_bo:can_bo_id:can_bo_id_goc_nguon",
                "homeroom_staff_source_id->can_bo:can_bo_chu_nhiem_id:can_bo_chu_nhiem_id_goc_nguon");

        var students = FoundationResourceCatalog.resource("students");
        assertThat(students.fields()).noneMatch(f -> f.json().equals("position_code"));
        var positionCode = FoundationResourceCatalog.resource("class-officers").fields().stream()
                .filter(f -> f.json().equals("position_code"))
                .findFirst()
                .orElseThrow();
        assertThat(positionCode.sql()).isEqualTo("MaChucVu");
        assertThat(positionCode.target()).isEqualTo("ma_chuc_vu_nguon");
        assertThat(positionCode.localType()).isEqualTo("nvarchar(64)");
        assertThat(positionCode.nullable()).isFalse();

        assertThat(List.of("staff", "class-advisors", "class-officers")).allSatisfy(name ->
                assertThat(new JdbcFoundationTarget(name).resource()).isEqualTo(name));
    }

    @Test
    void schemaAndCt26CatalogCoverEveryCatalogResourceWithMatchingFields() throws Exception {
        JsonNode ct26;
        JsonNode defs;
        try (var ct26Stream = getClass().getResourceAsStream("/contracts/ct26-resources.json");
             var schemaStream = getClass().getResourceAsStream("/contracts/sis-ct26.schema.json")) {
            ct26 = SyncTestSupport.JSON.readTree(ct26Stream);
            defs = SyncTestSupport.JSON.readTree(schemaStream).path("$defs");
        }

        var ct26Names = new LinkedHashSet<String>();
        for (JsonNode row : ct26) {
            String name = row.required("resource").asText();
            assertThat(ct26Names.add(name)).as("Unique CT-26 profile %s", name).isTrue();
            var entry = SyncResourceRegistry.entry(name);
            var profile = row.required("profile");
            assertThat(entry.sourceUrl()).isEqualTo(row.required("url").asText());
            assertThat(entry.defaultLimit()).isEqualTo(profile.required("defaultLimit").asInt());
            assertThat(entry.maxLimit()).isEqualTo(profile.required("maxLimit").asInt());
            assertThat(entry.maxRows()).isEqualTo(profile.required("maxRows").asLong());
            assertThat(entry.maxBytes()).isEqualTo(profile.required("maxBytes").asLong());
            assertThat(entry.deadlineSeconds()).isEqualTo(profile.required("deadlineSeconds").asLong());
        }
        assertThat(ct26Names).hasSize(24).contains("units", "staff", "class-advisors");

        for (var resource : FoundationResourceCatalog.all()) {
            assertThat(ct26Names).contains(resource.resource());
            JsonNode dataDef = defs.path(resource.resource() + "_ct_data");
            assertThat(dataDef.isObject()).as(resource.resource() + "_ct_data").isTrue();
            var expectedJsonFields = resource.fields().stream()
                    .map(FoundationResourceCatalog.Field::json)
                    .filter(name -> !name.equals("source_id"))
                    .toList();
            var schemaFields = new ArrayList<String>();
            dataDef.path("properties").fieldNames().forEachRemaining(schemaFields::add);
            assertThat(schemaFields).as(resource.resource()).containsExactlyInAnyOrderElementsOf(expectedJsonFields);
        }

        assertThat(defs.path("staff_ct_data").path("properties").path("staff_code").path("type").asText())
                .isEqualTo("string");
        assertThat(defs.path("students_ct_data").path("properties").has("position_code")).isFalse();
        assertThat(ct26Names).contains("class-officers").doesNotContain("recognized-course-results", "student-progress");

        // Retired internal_major_source_id must stay absent and rejected via additionalProperties=false.
        for (String name : List.of("programs_item", "programs_ct_data")) {
            var schema = defs.path(name);
            assertThat(schema.path("required")).noneMatch(v -> "internal_major_source_id".equals(v.asText()));
            assertThat(schema.path("properties").has("internal_major_source_id")).isFalse();
            assertThat(schema.required("additionalProperties").booleanValue()).isFalse();
        }
    }

    @Test
    void ctSyncTargetAndSchemaStrictlyRefuseScaleOver10AndPrecisionOver18() throws Exception {
        var target = new JdbcFoundationTarget("academic-results");
        var schema = new CtSchema("academic-results");

        schema.validate(academicPage("1.1234567890"));
        assertThatThrownBy(() -> schema.validate(academicPage("1.12345678901")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("CT response schema mismatch");

        Connection conn = mockEmptyConnection();
        assertThatThrownBy(() -> target.apply(conn, 10L, academicItem("1.12345678901")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Decimal outside baseline");
        assertThatThrownBy(() -> target.apply(conn, 10L, academicItem("1000000000000000000")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Decimal outside baseline");
    }

    @Test
    void contractBytesArePinnedAcrossRepositories() throws Exception {
        var expected = Map.of(
                "ct26-resources.json", "99e9fc84a19e9b203ac249a5badd2160a7f8b7e2e4fc640b219df7db8b1ed3b4",
                "foundation-resources.json", "1eee6098d8dac2079f864c072e50440fbf34acff6a02a02607f2b37cbfcb4bff",
                "sis-ct26.schema.json", "03f09a70ed92fd17082561a6ba25f8fd9d775c44d210a083f600d3784ac6980f");
        var utf8 = StandardCharsets.UTF_8;
        for (var entry : expected.entrySet()) {
            try (var in = getClass().getResourceAsStream("/contracts/" + entry.getKey())) {
                assertThat(in).as(entry.getKey()).isNotNull();
                byte[] bytes = new String(in.readAllBytes(), utf8).replace("\r\n", "\n").getBytes(utf8);
                byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
                assertThat(HexFormat.of().formatHex(digest)).as(entry.getKey()).isEqualTo(entry.getValue());
            }
        }
    }

    // ---- Wire schema validation across all 24 resources ----

    @Test
    void unitsRequireBooleanPresenceUtcTimestampsAndUtf16ColumnLimits() throws Exception {
        var schema = new CtSchema("units");
        var data = SyncTestSupport.wireFixture("units");
        schema.validate(SyncTestSupport.wirePage(data));
        schema.validate(SyncTestSupport.wirePage(data.deepCopy().put("is_active", true).putNull("unit_name")
                .putNull("department_code").put("updated_at", "2026-11-12T01:02:03+00:00")));
        for (String field : List.of("unit_code", "department_code", "archive_status", "unit_classification")) {
            schema.validate(SyncTestSupport.wirePage(data.deepCopy().put(field, "😀".repeat(64))));
            assertThatThrownBy(() -> schema.validate(SyncTestSupport.wirePage(data.deepCopy().put(field, "😀".repeat(64) + "A"))))
                    .as(field).isInstanceOf(IllegalArgumentException.class);
        }
        for (var bad : List.of(
                data.deepCopy().put("is_active", "0"),
                data.deepCopy().put("is_active", 1),
                data.deepCopy().putNull("is_active"),
                data.deepCopy().putNull("unit_code"),
                data.deepCopy().put("unit_name", "😀".repeat(257)),
                data.deepCopy().put("updated_at", "2026-11-12T01:02:03+07:00"))) {
            assertThatThrownBy(() -> schema.validate(SyncTestSupport.wirePage(bad)))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void allValidatorsCoexistWithoutMixingResourceConstraints() throws Exception {
        var validators = new LinkedHashMap<String, CtSchema>();
        for (String resource : SyncTestSupport.wireResources()) {
            validators.put(resource, new CtSchema(resource));
        }
        assertThat(validators).hasSize(24);
        for (var entry : validators.entrySet()) {
            var data = SyncTestSupport.wireFixture(entry.getKey());
            entry.getValue().validate(SyncTestSupport.wirePage(data));
            var invalid = SyncTestSupport.wirePage(data.deepCopy().put("unexpected_field", true));
            assertThatThrownBy(() -> entry.getValue().validate(invalid))
                    .as(entry.getKey()).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> new CtSchema("unregistered")).isInstanceOf(IllegalArgumentException.class);
    }

    @TestFactory
    Stream<DynamicTest> perResourceContractChecks() throws Exception {
        JsonNode definitions;
        try (var in = getClass().getResourceAsStream("/contracts/sis-ct26.schema.json")) {
            definitions = SyncTestSupport.JSON.readTree(in).path("$defs");
        }
        return SyncTestSupport.wireResources().stream().flatMap(resource -> Stream.of(
                DynamicTest.dynamicTest(resource + ": valid, empty and nullable", () -> {
                    var validator = new CtSchema(resource);
                    var p = SyncTestSupport.wirePage(SyncTestSupport.wireFixture(resource));
                    validator.validate(p);
                    p.withArray("items").removeAll();
                    validator.validate(p);
                    var data = SyncTestSupport.wireFixture(resource);
                    var props = definitions.path(resource + "_ct_data").path("properties");
                    for (var name : new ArrayList<>(data.properties().stream().map(Map.Entry::getKey).toList())) {
                        if (props.path(name).path("anyOf").isArray()) {
                            data.putNull(name);
                        }
                    }
                    validator.validate(SyncTestSupport.wirePage(data));
                }),
                DynamicTest.dynamicTest(resource + ": missing, extra and wrong shape", () -> {
                    var validator = new CtSchema(resource);
                    var d = SyncTestSupport.wireFixture(resource);
                    for (var key : new ArrayList<>(d.properties().stream().map(Map.Entry::getKey).toList())) {
                        var bad = d.deepCopy();
                        bad.remove(key);
                        assertThatThrownBy(() -> validator.validate(SyncTestSupport.wirePage(bad)))
                                .isInstanceOf(IllegalArgumentException.class);
                    }
                    assertThatThrownBy(() -> validator.validate(SyncTestSupport.wirePage(d.deepCopy().put("unexpected", 1))))
                            .isInstanceOf(IllegalArgumentException.class);
                    var bad = SyncTestSupport.wirePage(d);
                    bad.put("to_version", "9223372036854775808");
                    assertThatThrownBy(() -> validator.validate(bad)).isInstanceOf(RuntimeException.class);
                }),
                DynamicTest.dynamicTest(resource + ": delta/delete/window", () -> {
                    var validator = new CtSchema(resource);
                    var p = SyncTestSupport.wirePage(SyncTestSupport.wireFixture(resource))
                            .put("mode", "incremental").put("from_version", "10");
                    var item = (ObjectNode) p.path("items").get(0);
                    item.put("change_version", "11");
                    validator.validate(p);
                    item.put("operation", "delete").putNull("data");
                    validator.validate(p);
                    item.put("change_version", "10");
                    assertThatThrownBy(() -> validator.validate(p)).isInstanceOf(IllegalArgumentException.class);
                }),
                DynamicTest.dynamicTest(resource + ": SQL text/number boundary", () -> {
                    var props = definitions.path(resource + "_ct_data").path("properties");
                    String field = null;
                    int max = 0;
                    for (var entry : props.properties()) {
                        for (var branch : entry.getValue().path("anyOf")) {
                            if (branch.has("maxLength")) {
                                field = entry.getKey();
                                max = branch.path("maxLength").asInt();
                                break;
                            }
                        }
                    }
                    var d = SyncTestSupport.wireFixture(resource);
                    if (field != null) {
                        d.put(field, "😀".repeat(max / 2 + 1));
                    } else {
                        String first = d.fieldNames().next();
                        d.put(first, true);
                    }
                    var validator = new CtSchema(resource);
                    assertThatThrownBy(() -> validator.validate(SyncTestSupport.wirePage(d)))
                            .isInstanceOf(IllegalArgumentException.class);
                })));
    }

    @Test
    void validBigintBeyondJavascriptPrecisionIsPreservedAsString() {
        var page = SyncTestSupport.fullPage(UUID.randomUUID(), 15, null,
                SyncTestSupport.ethnicityChange(9007199254740993L, "DT"));
        new CtSchema("ethnicities").validate(page);
        assertThat(CtSchema.number(page.path("items").get(0).path("source_id"))).isEqualTo(9007199254740993L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"legacy", "overflow", "duplicate", "order", "window", "full-delete", "offset", "utf16"})
    void rejectsInvalidWireBeforeDurableMutation(String variant) {
        var page = SyncTestSupport.fullPage(UUID.randomUUID(), 15, null,
                SyncTestSupport.ethnicityChange(2, "DT"),
                SyncTestSupport.ethnicityChange(10, "OTHER"));
        switch (variant) {
            case "legacy" -> {
                page.remove("from_version");
                page.remove("to_version");
            }
            case "overflow" -> page.put("to_version", "9223372036854775808");
            case "duplicate" -> ((ObjectNode) page.path("items").get(1)).put("source_id", "2");
            case "order" -> ((ObjectNode) page.path("items").get(1)).put("source_id", "1");
            case "window" -> {
                page.put("mode", "incremental");
                page.put("from_version", "14");
                for (var row : page.path("items")) {
                    ((ObjectNode) row).put("change_version", "14");
                }
            }
            case "full-delete" -> ((ObjectNode) page.path("items").get(0)).put("operation", "delete").putNull("data");
            case "offset" -> page.put("as_of", "2026-11-12T07:00:00+07:00");
            case "utf16" -> ((ObjectNode) page.path("items").get(0).path("data")).put("code", "😀".repeat(65));
            default -> throw new IllegalArgumentException(variant);
        }
        assertThatThrownBy(() -> new CtSchema("ethnicities").validate(page))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---- Optional equivalent/replaced course mapping ----

    record CourseMapping(String resource, String table, String column, String wireField, Class<?> entity) {
        @Override
        public String toString() {
            return resource;
        }
    }

    static Stream<CourseMapping> equivalentCourseMappings() {
        return Stream.of(
                new CourseMapping("curriculum-items", "khung_chuong_trinh", "hoc_phan_duoc_thay_the_id",
                        "replaced_course_source_id", KhungChuongTrinh.class),
                new CourseMapping("course-results", "diem_ky_hoc", "hoc_phan_tuong_duong_id",
                        "equivalent_course_source_id", DiemKyHoc.class));
    }

    @ParameterizedTest
    @MethodSource("equivalentCourseMappings")
    void equivalentCourseCatalogPermitsNullWhileRetainingCourseParent(CourseMapping mapping) {
        var resource = FoundationResourceCatalog.resource(mapping.resource());
        assertThat(resource.target()).isEqualTo(mapping.table());
        assertThat(resource.fields()).filteredOn(field -> field.target().equals(mapping.column()))
                .singleElement().satisfies(field -> {
                    assertThat(field.json()).isEqualTo(mapping.wireField());
                    assertThat(field.nullable()).as(mapping.column()).isTrue();
                    assertThat(field.parent()).isEqualTo("hoc_phan");
                });
    }

    @ParameterizedTest
    @MethodSource("equivalentCourseMappings")
    void equivalentCourseEntityMapsOptionalCourseForeignKey(CourseMapping mapping) {
        assertThat(Arrays.asList(mapping.entity().getDeclaredFields()))
                .filteredOn(field -> field.isAnnotationPresent(Column.class)
                        && field.getAnnotation(Column.class).name().equals(mapping.column()))
                .singleElement().satisfies(field -> {
                    assertThat(field.getType()).isEqualTo(Long.class);
                    assertThat(field.getAnnotation(Column.class).nullable()).as(mapping.column()).isTrue();
                });
        assertThat(Arrays.asList(mapping.entity().getDeclaredFields()))
                .filteredOn(field -> field.isAnnotationPresent(JoinColumn.class)
                        && field.getAnnotation(JoinColumn.class).name().equals(mapping.column()))
                .singleElement().satisfies(field -> {
                    assertThat(field.getType()).isEqualTo(HocPhan.class);
                    assertThat(field.getAnnotation(ManyToOne.class).optional()).isTrue();
                });
    }

    @ParameterizedTest
    @MethodSource("equivalentCourseMappings")
    void equivalentCourseCtUpsertAcceptsExplicitNullAndRealSourceId(CourseMapping mapping) throws Exception {
        var validator = new CtSchema(mapping.resource());
        var data = SyncTestSupport.wireFixture(mapping.resource());
        validator.validate(SyncTestSupport.wirePage(data.deepCopy().put(mapping.wireField(), "1202")));
        validator.validate(SyncTestSupport.wirePage(data.deepCopy().putNull(mapping.wireField())));

        var missingField = data.deepCopy();
        missingField.remove(mapping.wireField());
        assertThatThrownBy(() -> validator.validate(SyncTestSupport.wirePage(missingField)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> validator.validate(SyncTestSupport.wirePage(data.deepCopy().put(mapping.wireField(), 1202))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @MethodSource("equivalentCourseMappings")
    void equivalentCourseListItemAcceptsExplicitNullAndRealSourceId(CourseMapping mapping) throws Exception {
        ObjectNode root;
        try (var stream = getClass().getResourceAsStream("/contracts/sis-ct26.schema.json")) {
            root = (ObjectNode) SyncTestSupport.JSON.readTree(stream);
        }
        root.put("$ref", "#/$defs/" + mapping.resource() + "_item");
        var schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(root);
        var item = SyncTestSupport.wireFixture(mapping.resource()).put("source_id", "1401");
        assertThat(schema.validate(item.deepCopy().put(mapping.wireField(), "1202"))).isEmpty();
        assertThat(schema.validate(item.deepCopy().putNull(mapping.wireField()))).isEmpty();

        var missingField = item.deepCopy();
        missingField.remove(mapping.wireField());
        assertThat(schema.validate(missingField)).isNotEmpty();
        assertThat(schema.validate(item.deepCopy().put(mapping.wireField(), 1202))).isNotEmpty();
    }

    // ---- HocPhiNguonAdapter normalization ----

    @Test
    void tuitionAdapterMapsOnlyApprovedColumnsAndKeepsSourceStudentKeyRatherThanMssv() {
        var normalized = HocPhiNguonAdapter.chuanHoa(tuitionRow("12345678.1234567890"));
        assertThat(normalized.path("source_id").asText()).isEqualTo("101");
        assertThat(normalized.path("data").path("student_record_code").asText()).isEqualTo("202");
        assertThat(normalized.path("data").path("semester_code").asText()).isEqualTo("2510");
        assertThat(normalized.path("data").path("paid_tuition").asText()).isEqualTo("12345678.1234567890");
        assertThat(normalized.path("data").size()).isEqualTo(3);
    }

    @Test
    void tuitionAdapterAcceptsZeroButRejectsNullBlankDashNegativeAndExcessPrecision() {
        assertThat(HocPhiNguonAdapter.chuanHoa(tuitionRow("0")).path("data").path("paid_tuition").asText())
                .isEqualTo("0");
        for (String bad : new String[]{"", "-", "-1", "NaN", "1e3", "0.12345678901", "1000000000000000000"}) {
            assertThatThrownBy(() -> HocPhiNguonAdapter.chuanHoa(tuitionRow(bad)))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> HocPhiNguonAdapter.chuanHoa(tuitionRow("1").putNull("SoTien")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void tuitionAdapterRejectsImplicitSemesterSuffixAlternativeAmountAndOverflowId() {
        assertThatThrownBy(() -> HocPhiNguonAdapter.chuanHoa(tuitionRow("1").put("IDCode", "251")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> HocPhiNguonAdapter.chuanHoa(tuitionRow("1").put("Sotienthu", "2")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> HocPhiNguonAdapter.chuanHoa(tuitionRow("1").put("ID", "9223372036854775808")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void tuitionAdapterRecordCodeUsesTextContractAndKeepsLeadingZeros() {
        for (String code : new String[]{"001", "HS-A"}) {
            assertThat(HocPhiNguonAdapter.chuanHoa(tuitionRow("1").put("MaHS", code))
                    .path("data").path("student_record_code").asText()).isEqualTo(code);
        }
        for (String bad : new String[]{"", " ", "X".repeat(129)}) {
            assertThatThrownBy(() -> HocPhiNguonAdapter.chuanHoa(tuitionRow("1").put("MaHS", bad)))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void tuitionAdapterDoesNotModifyRawPayload() {
        var raw = tuitionRow("12.30");
        var copy = raw.deepCopy();
        HocPhiNguonAdapter.chuanHoa(raw);
        assertThat(raw).isEqualTo(copy);
    }

    // ---- JdbcFoundationTarget diffing & parent guard rules ----

    @Test
    void unchangedUpsertSkipsSqlUpdateEvenWhenMappingVersionChanges() throws Exception {
        var executedSql = new ArrayList<String>();
        Connection conn = mockConnection(executedSql, (sql, rs) -> {
            when(rs.next()).thenReturn(true, false);
            when(rs.getLong(1)).thenReturn(77L);
            when(rs.getObject(2)).thenReturn("KINH");
            when(rs.getObject(3)).thenReturn("Kinh");
            when(rs.getObject(4)).thenReturn(Boolean.TRUE);
            when(rs.getObject(5)).thenReturn("normalized");
            when(rs.getObject(6)).thenReturn(null);
        });

        var target = new JdbcFoundationTarget(FoundationResourceCatalog.resource("ethnicities"), "ct26-0.2.0");
        Long id = target.apply(conn, 10L, upsert("1001", SyncTestSupport.JSON.createObjectNode().put("code", "KINH").put("name", "Kinh")));

        assertThat(id).isEqualTo(77L);
        assertThat(executedSql).hasSize(1);
        assertThat(executedSql.getFirst()).startsWith("SELECT id,");
        assertThat(executedSql).noneMatch(sql -> sql.startsWith("UPDATE "));
    }

    @Test
    void returningAbsentRowZeroToOneTriggersUpdateWithSyncTimestamp() throws Exception {
        var executedSql = new ArrayList<String>();
        Connection conn = mockConnection(executedSql, (sql, rs) -> {
            when(rs.next()).thenReturn(true, false);
            when(rs.getLong(1)).thenReturn(77L);
            when(rs.getObject(2)).thenReturn("KINH");
            when(rs.getObject(3)).thenReturn("Kinh");
            when(rs.getObject(4)).thenReturn(Boolean.FALSE);
            when(rs.getObject(5)).thenReturn("normalized");
            when(rs.getObject(6)).thenReturn(null);
        });

        var target = new JdbcFoundationTarget("ethnicities");
        Long id = target.apply(conn, 10L, upsert("1001", SyncTestSupport.JSON.createObjectNode().put("code", "KINH").put("name", "Kinh")));

        assertThat(id).isEqualTo(77L);
        assertThat(executedSql).anyMatch(sql ->
                sql.startsWith("UPDATE dbo.[dan_toc] SET ") && sql.contains("thoi_diem_dong_bo=SYSUTCDATETIME()"));
    }

    @Test
    void caseOnlyOrTrailingSpaceChangeTriggersUpdateDespiteCiCollation() throws Exception {
        var executedSql = new ArrayList<String>();
        Connection conn = mockConnection(executedSql, (sql, rs) -> {
            when(rs.next()).thenReturn(true, false);
            when(rs.getLong(1)).thenReturn(88L);
            when(rs.getObject(2)).thenReturn("KINH");
            when(rs.getObject(3)).thenReturn("kinh");
            when(rs.getObject(4)).thenReturn(Boolean.TRUE);
            when(rs.getObject(5)).thenReturn("normalized");
            when(rs.getObject(6)).thenReturn(null);
        });

        var target = new JdbcFoundationTarget("ethnicities");
        target.apply(conn, 10L, upsert("1001", SyncTestSupport.JSON.createObjectNode().put("code", "KINH").put("name", "Kinh")));

        assertThat(executedSql).anyMatch(sql -> sql.startsWith("UPDATE dbo.[dan_toc] SET "));
    }

    @Test
    void resolvedForeignKeyOnlyChangeTriggersUpdateEvenWhenRawSourceIdMatches() throws Exception {
        var executedSql = new ArrayList<String>();
        Connection conn = mockConnection(executedSql, (sql, rs) -> {
            if (sql.contains("FROM dbo.[chuong_trinh_dao_tao]")) {
                when(rs.next()).thenReturn(true, false);
                when(rs.getLong(1)).thenReturn(99L);
                when(rs.getObject(2)).thenReturn("CT-01");
                when(rs.getObject(3)).thenReturn("CNTT");
                when(rs.getObject(4)).thenReturn(10L);
                when(rs.getObject(5)).thenReturn("80001");
                when(rs.getObject(23)).thenReturn(Boolean.TRUE);
                when(rs.getObject(24)).thenReturn("normalized");
            } else if (sql.contains("FROM dbo.dong_bo_luot")) {
                when(rs.next()).thenReturn(true, false);
                when(rs.getString(1)).thenReturn("11111111-1111-4111-8111-111111111111");
            } else if (sql.contains("FROM dbo.dong_bo_trang_thai")) {
                when(rs.next()).thenReturn(true, false);
                when(rs.getString(1)).thenReturn("11111111-1111-4111-8111-111111111111");
                when(rs.getObject(2)).thenReturn(5L);
                when(rs.getBoolean(3)).thenReturn(false);
            } else if (sql.contains("FROM dbo.[nganh_quoc_gia]")) {
                when(rs.next()).thenReturn(true, false);
                when(rs.getLong(1)).thenReturn(20L);
            }
        });

        var target = new JdbcFoundationTarget("programs");
        var data = SyncTestSupport.emptyData("programs")
                .put("code", "CT-01")
                .put("name", "CNTT")
                .put("national_major_source_id", "80001");
        Long id = target.apply(conn, 10L, upsert("2001", data));

        assertThat(id).isEqualTo(99L);
        assertThat(executedSql).anyMatch(sql ->
                sql.startsWith("UPDATE dbo.[chuong_trinh_dao_tao] SET ") && sql.contains("thoi_diem_dong_bo=SYSUTCDATETIME()"));
    }

    @Test
    void dirtyParentRejectsForeignKeyResolutionEvenWhenSourceEpochMatches() throws Exception {
        var executedSql = new ArrayList<String>();
        Connection conn = mockConnection(executedSql, (sql, rs) -> {
            if (sql.contains("FROM dbo.dong_bo_luot")) {
                when(rs.next()).thenReturn(true, false);
                when(rs.getString(1)).thenReturn("11111111-1111-4111-8111-111111111111");
            } else if (sql.contains("FROM dbo.dong_bo_trang_thai")) {
                when(rs.next()).thenReturn(true, false);
                when(rs.getString(1)).thenReturn("11111111-1111-4111-8111-111111111111");
                when(rs.getObject(2)).thenReturn(5L);
                when(rs.getBoolean(3)).thenReturn(true);
            } else {
                when(rs.next()).thenReturn(false);
            }
        });

        var target = new JdbcFoundationTarget("programs");
        var data = SyncTestSupport.emptyData("programs")
                .put("code", "CT-01")
                .put("name", "CNTT")
                .put("national_major_source_id", "80001");

        assertThatThrownBy(() -> target.apply(conn, 10L, upsert("2001", data)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("FK_MAPPING_REQUIRED");
    }

    @Test
    void applyChangeWithVerifiedParentsSkipsPerRowEpochQueriesWhileStillResolvingForeignKey() throws Exception {
        var executedSql = new ArrayList<String>();
        Connection conn = mockConnection(executedSql, (sql, rs) -> {
            if (sql.contains("FROM dbo.[nganh_quoc_gia]")) {
                when(rs.next()).thenReturn(true, false);
                when(rs.getLong(1)).thenReturn(501L);
            } else if (sql.startsWith("INSERT dbo.[chuong_trinh_dao_tao]")) {
                when(rs.next()).thenReturn(true, false);
                when(rs.getLong(1)).thenReturn(901L);
            } else {
                when(rs.next()).thenReturn(false);
            }
        });

        var target = new JdbcFoundationTarget("programs");
        var data = SyncTestSupport.emptyData("programs")
                .put("code", "CT-01")
                .put("name", "CNTT")
                .put("national_major_source_id", "80001");

        var applied = target.applyChangeWithVerifiedParents(conn, 10L, upsert("2001", data));
        assertThat(applied).isEqualTo(new SyncTarget.Applied(901L, true));
        assertThat(executedSql)
                .noneMatch(sql -> sql.contains("dong_bo_luot") || sql.contains("dong_bo_trang_thai"));
        assertThat(executedSql).filteredOn(sql -> sql.contains("FROM dbo.[nganh_quoc_gia]"))
                .singleElement().asString()
                .contains("he_thong_nguon_id=?", "ma_dinh_danh_ben_ngoai=?")
                .doesNotContain("dang_hien_dien_nguon");
    }

    @Test
    void unknownDeleteSkipsZeroRowMarkAbsentUpdateAndReturnsNull() throws Exception {
        var executedSql = new ArrayList<String>();
        Connection conn = mockConnection(executedSql, (sql, rs) -> when(rs.next()).thenReturn(false));

        Long local = new JdbcFoundationTarget("ethnicities").apply(conn, 10L, SyncTestSupport.deleteItem(9999, 5));

        assertThat(local).isNull();
        assertThat(executedSql).hasSize(1);
        assertThat(executedSql.getFirst()).contains("UPDLOCK", "HOLDLOCK");
        assertThat(executedSql).noneMatch(sql -> sql.startsWith("UPDATE "));
    }

    @Test
    void valueEqualityDistinguishesNullZeroCaseDateIntegralAndEquivalentBigDecimalScale() {
        assertThat(JdbcFoundationTarget.valuesEqual(null, null)).isTrue();
        assertThat(JdbcFoundationTarget.valuesEqual(null, "")).isFalse();
        assertThat(JdbcFoundationTarget.valuesEqual(null, BigDecimal.ZERO)).isFalse();
        assertThat(JdbcFoundationTarget.valuesEqual(BigDecimal.ZERO, new BigDecimal("0.0000000000"))).isTrue();
        assertThat(JdbcFoundationTarget.valuesEqual(new BigDecimal("1.5000000000"), new BigDecimal("1.5"))).isTrue();
        assertThat(JdbcFoundationTarget.valuesEqual(new BigDecimal("1.5000000000"), new BigDecimal("1.5000000001")))
                .isFalse();
        assertThat(JdbcFoundationTarget.valuesEqual("abc", "ABC")).isFalse();
        assertThat(JdbcFoundationTarget.valuesEqual("abc", "abc ")).isFalse();

        var d1 = Date.valueOf(LocalDate.of(2026, 9, 1));
        var d2 = Date.valueOf(LocalDate.of(2026, 9, 2));
        assertThat(JdbcFoundationTarget.valuesEqual(d1, Date.valueOf(LocalDate.of(2026, 9, 1)))).isTrue();
        assertThat(JdbcFoundationTarget.valuesEqual(d1, d2)).isFalse();
        assertThat(JdbcFoundationTarget.valuesEqual(d1, LocalDate.of(2026, 9, 1))).isTrue();
        assertThat(JdbcFoundationTarget.valuesEqual(d1, LocalDate.of(2026, 9, 2))).isFalse();
        assertThat(JdbcFoundationTarget.valuesEqual(d1, "2026-09-01")).isFalse();

        assertThat(JdbcFoundationTarget.valuesEqual((short) 2, 2)).isTrue();
        assertThat(JdbcFoundationTarget.valuesEqual((short) 2, 3)).isFalse();
        assertThat(JdbcFoundationTarget.valuesEqual(Boolean.TRUE, 1)).isTrue();
        assertThat(JdbcFoundationTarget.valuesEqual(Boolean.FALSE, 0)).isTrue();
        assertThat(JdbcFoundationTarget.valuesEqual(Boolean.FALSE, Boolean.TRUE)).isFalse();
        assertThat(JdbcFoundationTarget.valuesEqual(Boolean.TRUE, 2)).isFalse();
    }

    @Test
    void markAbsentGuardsAgainstZeroToZeroAndUpdatesSyncTimestampOnOneToZero() throws Exception {
        var executedSql = new ArrayList<String>();
        Connection conn = mockConnection(executedSql, (sql, rs) -> {});

        new JdbcFoundationTarget("ethnicities").markAbsent(conn, 10L, 1001L);

        assertThat(executedSql).singleElement().satisfies(sql -> {
            assertThat(sql).contains("dang_hien_dien_nguon=0");
            assertThat(sql).contains("thoi_diem_dong_bo=SYSUTCDATETIME()");
            assertThat(sql).contains("thoi_diem_cap_nhat=SYSUTCDATETIME()");
            assertThat(sql).contains("AND dang_hien_dien_nguon=1")
                    .doesNotContain("dang_hien_dien_nguon IS NULL");
        });
    }

    @Test
    void unitTargetDetectsEveryFieldChangeAndSkipsRedundantWrites() throws Exception {
        var target = new JdbcFoundationTarget("units");
        var sql = new ArrayList<String>();
        var original = SyncTestSupport.unitData("DV01", "Khoa CNTT", "10", true);
        var conn = mockConnection(sql, (query, rs) -> {
            when(rs.next()).thenReturn(true, false);
            when(rs.getLong(1)).thenReturn(101L);
            when(rs.getObject(2)).thenReturn("DV01");
            when(rs.getObject(3)).thenReturn("Khoa CNTT");
            when(rs.getObject(4)).thenReturn("10");
            when(rs.getObject(5, OffsetDateTime.class))
                    .thenReturn(OffsetDateTime.parse("2026-11-12T07:00:00.1234567+07:00"));
            when(rs.getObject(6)).thenReturn(true);
            when(rs.getObject(8)).thenReturn("K");
            when(rs.getObject(9)).thenReturn("normalized");
        });
        assertThat(target.applyChange(conn, 10L, upsert("101", original))).isEqualTo(new SyncTarget.Applied(101L, true));
        assertThat(sql).noneMatch(q -> q.startsWith("UPDATE "));
        for (var mutated : List.of(
                original.deepCopy().put("unit_code", "DV02"),
                original.deepCopy().put("unit_name", "khoa cntt"),
                original.deepCopy().put("department_code", "20"),
                original.deepCopy().put("updated_at", "2026-11-11T00:00:00Z"),
                original.deepCopy().put("archive_status", "L"),
                original.deepCopy().put("unit_classification", "P"),
                original.deepCopy().put("is_active", false))) {
            sql.clear();
            var result = target.applyChange(conn, 10L, upsert("101", mutated));
            assertThat(result.present()).isEqualTo(mutated.path("is_active").booleanValue());
            assertThat(sql).as("Isolated mutation %s", mutated)
                    .anyMatch(q -> q.startsWith("UPDATE dbo.[don_vi] SET ") && q.contains("thoi_diem_dong_bo="));
        }
        sql.clear();
        target.markAbsent(conn, 10L, 101);
        assertThat(sql).singleElement().satisfies(query -> assertThat(query)
                .contains("dang_hien_dien_nguon=0", "thoi_diem_dong_bo=", "AND dang_hien_dien_nguon=1"));
        sql.clear();
        var missing = mockConnection(sql, (query, rs) -> when(rs.next()).thenReturn(false));
        assertThat(target.apply(missing, 10L, SyncTestSupport.deleteItem(999, 7))).isNull();
        assertThat(sql).noneMatch(q -> q.startsWith("UPDATE ") || q.startsWith("INSERT "));
    }

    @Test
    void verifyDagParentsReturnsFalseForUnregisteredResourceAndTrueForRootResource() throws Exception {
        var sql = new ArrayList<String>();
        Connection conn = mockConnection(sql, (q, rs) -> {});
        var epoch = UUID.randomUUID();
        assertThat(SyncStoreGuards.verifyDagParentsInTransaction(conn, 10L, "synthetic-unregistered", epoch)).isFalse();
        assertThat(SyncStoreGuards.verifyDagParentsInTransaction(conn, 10L, "units", epoch)).isTrue();
        assertThat(sql).isEmpty();
    }

    // ---- Helpers ----

    private static ObjectNode academicItem(String creditRatio) {
        var data = SyncTestSupport.emptyData("academic-results").put("credit_ratio", creditRatio);
        return upsert("1", data);
    }

    private static ObjectNode academicPage(String creditRatio) {
        var page = SyncTestSupport.JSON.createObjectNode()
                .put("mode", "full")
                .put("source_epoch", "11111111-1111-4111-8111-111111111111")
                .put("export_id", UUID.randomUUID().toString())
                .put("to_version", "12")
                .put("as_of", "2026-11-12T00:00:00Z");
        page.putNull("from_version");
        page.putNull("next_cursor");
        page.putArray("items").add(academicItem(creditRatio));
        return page;
    }

    private static ObjectNode tuitionRow(String money) {
        return SyncTestSupport.JSON.createObjectNode()
                .put("ID", "101")
                .put("MaHS", "202")
                .put("IDCode", "2510")
                .put("SoTien", money);
    }

    private static ObjectNode upsert(String sourceId, ObjectNode data) {
        var item = SyncTestSupport.JSON.createObjectNode()
                .put("source_id", sourceId)
                .put("operation", "upsert");
        item.putNull("change_version");
        item.set("data", data);
        return item;
    }

    private static Connection mockEmptyConnection() throws Exception {
        Connection conn = mock(Connection.class);
        when(conn.prepareStatement(anyString())).thenAnswer(invocation -> {
            PreparedStatement ps = mock(PreparedStatement.class);
            ResultSet rs = mock(ResultSet.class);
            when(rs.next()).thenReturn(false);
            when(ps.executeQuery()).thenReturn(rs);
            return ps;
        });
        return conn;
    }

    private interface ResultSetStub {
        void configure(String sql, ResultSet rs) throws Exception;
    }

    private static Connection mockConnection(List<String> executedSql, ResultSetStub stub) throws Exception {
        Connection conn = mock(Connection.class);
        when(conn.prepareStatement(anyString())).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0, String.class);
            executedSql.add(sql);
            PreparedStatement ps = mock(PreparedStatement.class);
            ResultSet rs = mock(ResultSet.class);
            stub.configure(sql, rs);
            when(ps.executeQuery()).thenReturn(rs);
            when(ps.executeUpdate()).thenReturn(1);
            return ps;
        });
        return conn;
    }
}
