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
import pbl6.ctsv.shcn.baocaokhoa.entity.BaoCaoKhoa;
import pbl6.ctsv.shcn.kiennghi.entity.KienNghi;
import pbl6.ctsv.shcn.thongbaodot.entity.ThongBaoDot;
import pbl6.ctsv.shcn.bienbanlop.entity.BienBanLop;

import static org.assertj.core.api.Assertions.assertThat;

/** Offline ORM/constructor checks. These do not prove SQL Server schema validation or constraints. */
class ShcnPhase2EntityTest {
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
        migration = Files.readString(Path.of("src/main/resources/db/migration/V80__shcn_phase2_tables_and_triggers.sql"));
    }

    @AfterAll
    static void close() {
        if (registry != null) StandardServiceRegistryBuilder.destroy(registry);
    }

    static Stream<Class<?>> newEntities() {
        return Stream.of(ThongBaoDot.class, BienBanLop.class,
                BaoCaoKhoa.class, KienNghi.class);
    }

    @Test
    void allMonolithEntitiesStillBuildMetadataTogether() {
        assertThat(metadata.getEntityBindings()).extracting(binding -> binding.getClassName())
                .containsExactlyInAnyOrderElementsOf(scannedEntities);
        assertThat(scannedEntities).contains(ThongBaoDot.class.getName(),
                BienBanLop.class.getName(), BaoCaoKhoa.class.getName(), KienNghi.class.getName());
    }

    @ParameterizedTest
    @MethodSource("newEntities")
    void everyColumnMatchesV80TypeNullabilityAndIdentity(Class<?> type) {
        var annotation = type.getAnnotation(Table.class);
        var binding = metadata.getEntityBinding(type.getName());
        assertThat(annotation.schema()).isEqualTo("shcn");
        assertThat(binding.getTable().getSchema()).isEqualTo("shcn");
        assertThat(binding.getTable().getName()).isEqualTo(annotation.name());

        var table = Pattern.compile("(?s)CREATE TABLE shcn\\." + annotation.name() + " \\((.*?)\\n\\);")
                .matcher(migration);
        assertThat(table.find()).as("V80 table %s", annotation.name()).isTrue();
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
        long expected = type == BienBanLop.class || type == KienNghi.class ? 3 : 1;
        assertThat(Stream.of(type.getDeclaredFields()).filter(field -> field.isAnnotationPresent(ManyToOne.class)).count())
                .as("All V80 internal FKs have read-only associations").isEqualTo(expected);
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

    @ParameterizedTest
    @MethodSource("newEntities")
    void rowversionGetterDoesNotExposeMutableStorage(Class<?> type) throws Exception {
        var constructor = type.getDeclaredConstructor();
        constructor.setAccessible(true);
        var entity = constructor.newInstance();
        var getter = type.getMethod("getPhienBanGhi");
        assertThat(getter.invoke(entity)).isNull();
        var bytes = new byte[]{1,2,3,4,5,6,7,8};
        ReflectionTestUtils.setField(entity, "phienBanGhi", bytes);
        var returned = (byte[]) getter.invoke(entity);
        assertThat(returned).isEqualTo(bytes).isNotSameAs(bytes);
        returned[0] = 99;
        assertThat((byte[]) getter.invoke(entity)).containsExactly(1,2,3,4,5,6,7,8);
    }
}
