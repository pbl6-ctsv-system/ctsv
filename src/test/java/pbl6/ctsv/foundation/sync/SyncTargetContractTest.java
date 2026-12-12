package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Contract and catalog lockstep checks for SYNC-04 (23 CT-26 resources + units = 24). */
class SyncTargetContractTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void catalogExposesAll23Ct26ResourcesIncludingClassOfficers() {
        var resources = FoundationResourceCatalog.all();
        assertThat(resources).hasSize(23);
        assertThat(resources.stream().map(FoundationResourceCatalog.Resource::resource).toList())
                .doesNotHaveDuplicates()
                .contains("staff", "class-advisors", "class-officers", "students")
                .doesNotContain("units");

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
            ct26 = JSON.readTree(ct26Stream);
            defs = JSON.readTree(schemaStream).path("$defs");
        }

        var ct26Names = new LinkedHashSet<String>();
        for (JsonNode row : ct26) {
            ct26Names.add(row.path("resource").asText());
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
            if(resource.resource().equals("programs")) {
                assertThat(dataDef.path("properties").path("internal_major_source_id").path("deprecated").asBoolean()).isTrue();
                assertThat(schemaFields.remove("internal_major_source_id")).isTrue();
            }
            assertThat(schemaFields).as(resource.resource()).containsExactlyInAnyOrderElementsOf(expectedJsonFields);
        }

        // staff.staff_code is non-null string in schema.
        assertThat(defs.path("staff_ct_data").path("properties").path("staff_code").path("type").asText())
                .isEqualTo("string");
        assertThat(defs.path("students_ct_data").path("properties").has("position_code")).isFalse();
        assertThat(ct26Names).contains("class-officers").doesNotContain("recognized-course-results", "student-progress");
    }

    @Test
    void ctSyncTargetAndSchemaStrictlyRefuseScaleOver10AndPrecisionOver18() throws Exception {
        var target = new JdbcFoundationTarget("academic-results");
        var schema = new CtSchema("academic-results");

        // Layer 1 (CtSchema): accepts scale == 10, rejects scale == 11.
        schema.validate(academicPage("1.1234567890"));
        assertThatThrownBy(() -> schema.validate(academicPage("1.12345678901")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("CT response schema mismatch");

        // Layer 2 (JdbcFoundationTarget.apply directly, G7): refuses scale > 10 AND precision - scale > 18.
        Connection conn = mockEmptyConnection();
        assertThatThrownBy(() -> target.apply(conn, 10L, academicItem("1.12345678901")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Decimal outside baseline");
        assertThatThrownBy(() -> target.apply(conn, 10L, academicItem("1000000000000000000")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Decimal outside baseline");
    }

    private static ObjectNode academicItem(String creditRatio) {
        var data = JSON.createObjectNode();
        for (var field : FoundationResourceCatalog.resource("academic-results").fields()) {
            if (!"source_id".equals(field.json())) {
                data.putNull(field.json());
            }
        }
        data.put("credit_ratio", creditRatio);
        var item = JSON.createObjectNode()
                .put("source_id", "1")
                .put("operation", "upsert");
        item.putNull("change_version");
        item.set("data", data);
        return item;
    }

    private static ObjectNode academicPage(String creditRatio) {
        var page = JSON.createObjectNode()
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

    @Test
    void contractBytesArePinnedAcrossRepositories() throws Exception {
        var expected = Map.of(
                "ct26-resources.json", "99e9fc84a19e9b203ac249a5badd2160a7f8b7e2e4fc640b219df7db8b1ed3b4",
                "foundation-resources.json", "6c08f6871f55f0cb0c89f328cd0e708579f934aa94700020d0e4599ee476883d",
                "sis-ct26.schema.json", "0dd67b19ebc9803ca0346ef67891433b8664a33caa54ad009363c401e53c7880",
                "sis-units.schema.json", "d7438b307551469d5b804aaeebdf1cdc6d9cf23b2e0f6034d5f59c2fcba8ca8d");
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
}
