package pbl6.ctsv.shcn;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.hibernate.boot.Metadata;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.test.util.ReflectionTestUtils;
import pbl6.ctsv.drl.config.DrlPhysicalNamingStrategy;
import pbl6.ctsv.shcn.lichhop.entity.LichHopLop;
import pbl6.ctsv.shcn.lichhop.entity.LopHocPhan;
import pbl6.ctsv.shcn.phancongtonghop.entity.DanhSachPhanCongTongHop;
import pbl6.ctsv.shcn.phancongtonghop.entity.TongHopNguonKhoa;

import static org.assertj.core.api.Assertions.assertThat;

/** Offline ORM/constructor checks. These do not prove SQL Server schema validation or constraints. */
class ShcnPhase1EntityTest {
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-02T08:00:00Z");
    private static StandardServiceRegistry registry;
    private static Metadata metadata;
    private static String migration;
    private static List<String> scannedEntities;

    @BeforeAll
    static void buildAllEntityMetadataWithoutDatabase() throws Exception {
        registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.SQLServerDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", false)
                .applySetting("hibernate.physical_naming_strategy", new DrlPhysicalNamingStrategy())
                .build();
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Entity.class));
        scannedEntities = scanner.findCandidateComponents("pbl6.ctsv").stream()
                .map(definition -> definition.getBeanClassName()).toList();
        var sources = new MetadataSources(registry);
        for (String name : scannedEntities) sources.addAnnotatedClass(Class.forName(name));
        metadata = sources.buildMetadata();
        migration = Files.readString(Path.of("src/main/resources/db/migration/V68__shcn_phase1_new_tables.sql"));
    }

    @AfterAll
    static void close() {
        if (registry != null) StandardServiceRegistryBuilder.destroy(registry);
    }

    static Stream<Class<?>> newEntities() {
        return Stream.of(DanhSachPhanCongTongHop.class, TongHopNguonKhoa.class,
                LichHopLop.class, LopHocPhan.class);
    }

    @Test
    void allMonolithEntitiesStillBuildMetadataTogether() {
        assertThat(metadata.getEntityBindings()).extracting(binding -> binding.getClassName())
                .containsExactlyInAnyOrderElementsOf(scannedEntities);
        assertThat(scannedEntities).contains(DanhSachPhanCongTongHop.class.getName(),
                TongHopNguonKhoa.class.getName(), LichHopLop.class.getName(), LopHocPhan.class.getName());
    }

    @ParameterizedTest
    @MethodSource("newEntities")
    void everyColumnMatchesV68TypeNullabilityAndIdentity(Class<?> type) {
        var annotation = type.getAnnotation(Table.class);
        var binding = metadata.getEntityBinding(type.getName());
        assertThat(annotation.schema()).isEqualTo("shcn");
        assertThat(binding.getTable().getSchema()).isEqualTo("shcn");
        assertThat(binding.getTable().getName()).isEqualTo(annotation.name());

        var table = Pattern.compile("(?s)CREATE TABLE shcn\\." + annotation.name() + " \\((.*?)\\n\\);")
                .matcher(migration);
        assertThat(table.find()).as("V68 table %s", annotation.name()).isTrue();
        var columns = Pattern.compile("(?m)^    (\\w+) ([a-z]+(?:\\([^)]+\\))?) "
                + "(IDENTITY\\(1,1\\) )?(NOT NULL|NULL),?$").matcher(table.group(1));
        int count = 0;
        while (columns.find()) {
            String name = columns.group(1);
            var column = binding.getTable().getColumns().stream()
                    .filter(candidate -> candidate.getName().equals(name)).findFirst().orElseThrow();
            assertThat(column.getSqlType(metadata)).as("%s.%s type", annotation.name(), name)
                    .isEqualTo(columns.group(2));
            assertThat(column.isNullable()).as("%s.%s nullable", annotation.name(), name)
                    .isEqualTo(columns.group(4).equals("NULL"));
            assertThat(column.isIdentity()).as("%s.%s identity", annotation.name(), name)
                    .isEqualTo(columns.group(3) != null);
            var field = Stream.of(type.getDeclaredFields()).filter(candidate -> {
                var scalar = candidate.getAnnotation(jakarta.persistence.Column.class);
                return scalar != null && scalar.name().equals(name);
            }).findFirst().orElseThrow();
            if (columns.group(2).startsWith("nvarchar"))
                assertThat(field.isAnnotationPresent(org.hibernate.annotations.Nationalized.class)).isTrue();
            if (columns.group(2).startsWith("datetimeoffset"))
                assertThat(field.getAnnotation(org.hibernate.annotations.TimeZoneStorage.class).value())
                        .isEqualTo(org.hibernate.annotations.TimeZoneStorageType.NATIVE);
            if (columns.group(2).equals("rowversion")) {
                assertThat(field.getType()).isEqualTo(byte[].class);
                assertThat(field.getAnnotation(org.hibernate.annotations.JdbcTypeCode.class).value())
                        .isEqualTo(org.hibernate.type.SqlTypes.BINARY);
                var scalar = field.getAnnotation(jakarta.persistence.Column.class);
                assertThat(scalar.insertable()).isFalse();
                assertThat(scalar.updatable()).isFalse();
            }
            count++;
        }
        assertThat(count).isPositive().isEqualTo(binding.getTable().getColumnSpan());
    }

    @ParameterizedTest
    @MethodSource("newEntities")
    void associationsOnlyReadInternalScalarForeignKeysWithLazyLoading(Class<?> type) {
        long expected = type == DanhSachPhanCongTongHop.class ? 1
                : type == TongHopNguonKhoa.class ? 2 : type == LichHopLop.class ? 3 : 0;
        assertThat(Stream.of(type.getDeclaredFields()).filter(field -> field.isAnnotationPresent(ManyToOne.class)).count())
                .as("All V68 internal FKs have read-only associations").isEqualTo(expected);
        for (var field : type.getDeclaredFields()) {
            assertThat(field.isAnnotationPresent(Version.class)).isFalse();
            var relation = field.getAnnotation(ManyToOne.class);
            if (relation == null) continue;
            assertThat(relation.fetch()).isEqualTo(FetchType.LAZY);
            assertThat(relation.cascade()).isEmpty();
            assertThat(field.getType().getPackageName()).startsWith("pbl6.ctsv.shcn.");
            var join = field.getAnnotation(JoinColumn.class);
            assertThat(join.insertable()).isFalse();
            assertThat(join.updatable()).isFalse();
            assertThat(Stream.of(type.getDeclaredFields()).anyMatch(candidate -> {
                var column = candidate.getAnnotation(jakarta.persistence.Column.class);
                return column != null && column.name().equals(join.name()) && column.insertable();
            })).as("Writable scalar for %s", join.name()).isTrue();
        }
    }

    @Test
    void createsDraftAggregateWithOptionalSemesterAndPredecessor() {
        var row = DanhSachPhanCongTongHop.nhap("2026-2027", "2610", 2, 10L,
                "synthetic-cv", "Tổng hợp phân công — dữ liệu giả", NOW);
        assertThat(row.getId()).isNull();
        assertThat(row.getNamHoc()).isEqualTo("2026-2027");
        assertThat(row.getMaHocKy()).isEqualTo("2610");
        assertThat(row.getPhienBan()).isEqualTo(2);
        assertThat(row.getMaDanhSachTruoc()).isEqualTo(10L);
        assertThat(row.getMaNguoiTongHop()).isEqualTo("synthetic-cv");
        assertThat(row.getGhiChu()).isEqualTo("Tổng hợp phân công — dữ liệu giả");
        assertThat(row.getTrangThai()).isEqualTo("NHAP");
        assertThat(row.getNgayTao()).isEqualTo(NOW);
        assertThat(row.getNgayCapNhat()).isEqualTo(NOW);
        assertThat(row.getMaNguoiXacNhan()).isNull();
        assertThat(row.getNgayXacNhan()).isNull();
        assertThat(row.getLyDoTraLai()).isNull();
        assertThat(row.getMaHoSoTaiLieu()).isNull();
        assertThat(row.getNgayCoHieuLuc()).isNull();
        assertThat(row.getPhienBanGhi()).isNull();
        var initial = DanhSachPhanCongTongHop.nhap("2026-2027", null, 1, null, "synthetic-cv", null, NOW);
        assertThat(initial.getMaHocKy()).isNull();
        assertThat(initial.getMaDanhSachTruoc()).isNull();
        assertThat(initial.getGhiChu()).isNull();
    }

    @Test
    void createsFacultySourceWithScalarReferences() {
        var row = new TongHopNguonKhoa(10L, 20L, "102");
        assertThat(row.getId()).isNull();
        assertThat(row.getMaDanhSachTongHop()).isEqualTo(10L);
        assertThat(row.getMaDanhSachKhoa()).isEqualTo(20L);
        assertThat(row.getMaKhoa()).isEqualTo("102");
    }

    @Test
    void createsUnscheduledClassWithoutInventingTimeOrReservation() {
        var row = new LichHopLop(10L, 20L, 30L, "26T1", "GV001", "102", "ONLINE", NOW);
        assertThat(row.getId()).isNull();
        assertThat(row.getMaDot()).isEqualTo(10L);
        assertThat(row.getMaPhanCongKhoa()).isEqualTo(20L);
        assertThat(row.getMaDoiTuongApDung()).isEqualTo(30L);
        assertThat(row.getMaLop()).isEqualTo("26T1");
        assertThat(row.getMaGiaoVien()).isEqualTo("GV001");
        assertThat(row.getMaKhoa()).isEqualTo("102");
        assertThat(row.getHinhThuc()).isEqualTo("ONLINE");
        assertThat(row.getTrangThaiXepLich()).isEqualTo("CHUA_XEP_LICH");
        assertThat(row.getNgayHop()).isNull();
        assertThat(row.getTietDau()).isNull();
        assertThat(row.getTietCuoi()).isNull();
        assertThat(row.getMaPhong()).isNull();
        assertThat(row.getMaDatPhong()).isNull();
        assertThat(row.getMaYeuCauXepLich()).isNull();
        assertThat(row.getLoiXepLich()).isNull();
        assertThat(row.getNgayTao()).isEqualTo(NOW);
        assertThat(row.getNgayCapNhat()).isEqualTo(NOW);
        assertThat(row.getPhienBanGhi()).isNull();
    }

    @Test
    void courseReferencePreservesNullableTeacherAndUnicodeName() {
        var row = new LopHocPhan("12345672610-01", "2610", "Lập trình hướng đối tượng", null, NOW);
        assertThat(row.getId()).isNull();
        assertThat(row.getMaLopHocPhan()).isEqualTo("12345672610-01");
        assertThat(row.getMaHocKy()).isEqualTo("2610");
        assertThat(row.getTenLopHocPhan()).isEqualTo("Lập trình hướng đối tượng");
        assertThat(row.getMaGiaoVien()).isNull();
        assertThat(row.getNgayCapNhat()).isEqualTo(NOW);
        assertThat(new LopHocPhan("12345672610-02", "2610", null, "GV001", NOW).getTenLopHocPhan()).isNull();
    }

    @Test
    void aggregateTokenGetterDefensivelyCopiesDatabaseValue() {
        var row = DanhSachPhanCongTongHop.nhap("2026-2027", null, 1, null, "synthetic-cv", null, NOW);
        byte[] token = {1, 2, 3, 4, 5, 6, 7, 8};
        ReflectionTestUtils.setField(row, "phienBanGhi", token);
        byte[] copy = row.getPhienBanGhi();
        assertThat(copy).containsExactly(token).isNotSameAs(token);
        copy[0] = 99;
        assertThat(row.getPhienBanGhi()).containsExactly(token).isNotSameAs(copy);
    }

    @Test
    void scheduleTokenGetterDefensivelyCopiesDatabaseValue() {
        var row = new LichHopLop(10L, 20L, 30L, "26T1", "GV001", "102", "OFFLINE", NOW);
        byte[] token = {1, 2, 3, 4, 5, 6, 7, 8};
        ReflectionTestUtils.setField(row, "phienBanGhi", token);
        byte[] copy = row.getPhienBanGhi();
        assertThat(copy).containsExactly(token).isNotSameAs(token);
        copy[0] = 99;
        assertThat(row.getPhienBanGhi()).containsExactly(token).isNotSameAs(copy);
    }
}
