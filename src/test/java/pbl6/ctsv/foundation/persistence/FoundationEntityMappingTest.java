package pbl6.ctsv.foundation.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class FoundationEntityMappingTest {
    @Test void authzDeltaPreservesLegacyWidthsAndUsesReadOnlyBinaryRowversions() throws Exception {
        var user = pbl6.ctsv.foundation.entity.NguoiDung.class;
        assertThat(user.getDeclaredField("authzVersion").getAnnotation(Column.class).nullable()).isFalse();
        for (Class<?> type : List.of(pbl6.ctsv.foundation.entity.VaiTro.class,
                pbl6.ctsv.foundation.entity.PhanQuyenNguoiDung.class)) {
            var field = type.getDeclaredField("rowversion");
            var column = field.getAnnotation(Column.class);
            assertThat(field.getType()).isEqualTo(byte[].class);
            assertThat(column.length()).isEqualTo(8);
            assertThat(column.insertable()).isFalse();
            assertThat(column.updatable()).isFalse();
            assertThat(field.getAnnotation(org.hibernate.annotations.JdbcTypeCode.class).value())
                    .isEqualTo(org.hibernate.type.SqlTypes.BINARY);
            assertThat(field.isAnnotationPresent(Version.class)).isFalse();
        }
        var role = pbl6.ctsv.foundation.entity.VaiTro.class;
        assertThat(role.getDeclaredField("ma").getAnnotation(Column.class).length()).isEqualTo(128);
        assertThat(role.getDeclaredField("ten").getAnnotation(Column.class).length()).isEqualTo(512);
        assertThat(role.getDeclaredField("ten").getAnnotation(Column.class).nullable()).isTrue();
        assertThat(role.getDeclaredField("cachGan").getAnnotation(Column.class).nullable()).isTrue();
        assertThat(pbl6.ctsv.foundation.entity.PhanQuyenNguoiDung.class.getDeclaredField("laGrantChuan")
                .getAnnotation(Column.class).updatable()).isFalse();
    }
    @Test void everyBoundResourceHasAnEntityWithLocalIdentityAndSafeRelations() throws Exception {
        var tables = new LinkedHashSet<String>();
        tables.add("don_vi");
        try (var in = getClass().getResourceAsStream("/contracts/foundation-resources.json")) {
            for (var resource : new ObjectMapper().readTree(in)) tables.add(resource.path("target").asText());
        }
        assertThat(tables).hasSize(26).contains("phan_cong_lop", "lop_hoc_phan").doesNotContain("diem_mien", "tien_do_sinh_vien");
        for (String table : tables) {
            String name = Arrays.stream(table.split("_")).map(s -> Character.toUpperCase(s.charAt(0)) + s.substring(1)).reduce("", String::concat);
            String pkg = table.equals("don_vi") ? "pbl6.ctsv.foundation.units.entity." : "pbl6.ctsv.foundation.entity.";
            Class<?> entity = Class.forName(pkg + name);
            assertThat(entity.isAnnotationPresent(Entity.class)).as(table).isTrue();
            assertThat(entity.getAnnotation(Table.class).name()).isEqualTo(table);
            assertThat(entity.getDeclaredField("id").getType()).isEqualTo(Long.class);
            assertThat(entity.getDeclaredField("id").getAnnotation(GeneratedValue.class).strategy()).isEqualTo(GenerationType.IDENTITY);
            assertThat(entity.getDeclaredField("maDinhDanhBenNgoai").getAnnotation(Column.class).name())
                    .as(table + ".ma_dinh_danh_ben_ngoai")
                    .isEqualTo("ma_dinh_danh_ben_ngoai");
            var presenceColumn = entity.getDeclaredField("dangHienDienNguon").getAnnotation(Column.class);
            assertThat(presenceColumn.name())
                    .as(table + ".dang_hien_dien_nguon")
                    .isEqualTo("dang_hien_dien_nguon");
            assertThat(presenceColumn.nullable())
                    .as(table + ".dang_hien_dien_nguon nullable=false")
                    .isFalse();
            for (var field : entity.getDeclaredFields()) {
                var relation = field.getAnnotation(ManyToOne.class);
                if (relation != null) {
                    assertThat(relation.fetch()).isEqualTo(FetchType.LAZY);
                    assertThat(relation.cascade()).isEmpty();
                    assertThat(field.getAnnotation(JoinColumn.class).insertable()).isFalse();
                    assertThat(field.getAnnotation(JoinColumn.class).updatable()).isFalse();
                }
            }
        }
    }

    @Test void representativeRelationsUseCtsvForeignKeysRatherThanSisIds() throws Exception {
        Class<?> student = Class.forName("pbl6.ctsv.foundation.entity.SinhVien");
        assertThat(student.getDeclaredField("lopHienTai").getAnnotation(JoinColumn.class).name()).isEqualTo("lop_hien_tai_id");
        Class<?> semester = Class.forName("pbl6.ctsv.foundation.entity.HocKy");
        var version = semester.getDeclaredField("phienBan").getAnnotation(Column.class);
        assertThat(version.insertable()).isFalse();
        assertThat(version.updatable()).isFalse();
        assertThat(semester.getDeclaredField("phienBan").isAnnotationPresent(Version.class)).isFalse();

        Class<?> unit = Class.forName("pbl6.ctsv.foundation.units.entity.DonVi");
        assertThat(unit.getDeclaredField("dangHienDienNguon").getAnnotation(Column.class).nullable()).isFalse();
        assertThat(Arrays.stream(unit.getDeclaredFields()).map(java.lang.reflect.Field::getName).toList())
                .doesNotContain("dangHoatDong", "dangHoatDongNguon");

        Class<?> staff = Class.forName("pbl6.ctsv.foundation.entity.CanBo");
        assertThat(staff.getDeclaredField("maCb").getAnnotation(Column.class).nullable()).isFalse();
        assertThat(staff.getDeclaredField("dangHienDienNguon").getAnnotation(Column.class).nullable()).isFalse();
        assertThat(staff.getDeclaredField("donViNguon").getAnnotation(JoinColumn.class).name())
                .isEqualTo("don_vi_nguon_id");
        assertThat(Arrays.stream(staff.getDeclaredFields()).map(java.lang.reflect.Field::getName).toList())
                .doesNotContain("canBoBenNgoaiId", "laGiangVien", "maGv", "hocHam", "soDienThoai");

        Class<?> program = Class.forName("pbl6.ctsv.foundation.entity.ChuongTrinhDaoTao");
        assertThat(program.getDeclaredField("khoaQuanLy").getAnnotation(JoinColumn.class).name())
                .isEqualTo("khoa_quan_ly_id");

        Class<?> courseSection = Class.forName("pbl6.ctsv.foundation.entity.LopHocPhan");
        assertThat(courseSection.getAnnotation(Entity.class).name()).isEqualTo("FoundationLopHocPhan");
        assertThat(courseSection.getDeclaredField("maLopHocPhan").getAnnotation(Column.class).nullable()).isFalse();
        assertThat(courseSection.getDeclaredField("hocKy").getAnnotation(JoinColumn.class).name()).isEqualTo("hoc_ky_id");
        assertThat(courseSection.getDeclaredField("canBo").getAnnotation(JoinColumn.class).name()).isEqualTo("can_bo_id");
        assertThat(courseSection.getDeclaredField("hocPhan").getAnnotation(JoinColumn.class).name()).isEqualTo("hoc_phan_id");

        Class<?> advisor = Class.forName("pbl6.ctsv.foundation.entity.PhanCongCoVanLop");
        assertThat(advisor.getDeclaredField("dangHienDienNguon").getAnnotation(Column.class).nullable()).isFalse();
        assertThat(advisor.getDeclaredField("canBo").getAnnotation(JoinColumn.class).name()).isEqualTo("can_bo_id");
        assertThat(advisor.getDeclaredField("canBoChuNhiem").getAnnotation(JoinColumn.class).name())
                .isEqualTo("can_bo_chu_nhiem_id");
        assertThat(Arrays.stream(advisor.getDeclaredFields()).map(java.lang.reflect.Field::getName).toList())
                .doesNotContain("vaiTroCoVan", "hieuLucTu", "hieuLucDen");
    }
}
