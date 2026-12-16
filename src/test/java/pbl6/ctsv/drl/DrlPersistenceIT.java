package pbl6.ctsv.drl;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import org.hibernate.type.SqlTypes;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.data.jpa.JpaRepositoriesAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.annotation.Import;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.config.DrlConfiguration;
import pbl6.ctsv.drl.config.DrlPhysicalNamingStrategy;
import pbl6.ctsv.drl.entity.DrlAggregateVersion;
import pbl6.ctsv.drl.entity.DrlEntity;
import pbl6.ctsv.drl.entity.RlBieuMau;
import pbl6.ctsv.drl.entity.RlBieuMauCt;
import pbl6.ctsv.drl.entity.RlDieuChinhDiem;
import pbl6.ctsv.drl.entity.RlDot;
import pbl6.ctsv.drl.entity.RlDotPhienBan;
import pbl6.ctsv.drl.entity.RlDotPhienBanKetQua;
import pbl6.ctsv.drl.entity.RlHopLop;
import pbl6.ctsv.drl.entity.RlHopLopPhienBan;
import pbl6.ctsv.drl.entity.RlKetQuaSv;
import pbl6.ctsv.drl.entity.RlKhoaDot;
import pbl6.ctsv.drl.entity.RlKhoaDotPhienBan;
import pbl6.ctsv.drl.entity.RlLopDot;
import pbl6.ctsv.drl.entity.RlLopDotPhienBan;
import pbl6.ctsv.drl.entity.RlNhomTieuChi;
import pbl6.ctsv.drl.entity.RlPhieu;
import pbl6.ctsv.drl.entity.RlPhieuDiemCt;
import pbl6.ctsv.drl.entity.RlPhieuPhienBan;
import pbl6.ctsv.drl.entity.RlVanBanKy;
import pbl6.ctsv.drl.entity.RlXepLoai;
import pbl6.ctsv.drl.repository.DrlRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Full CTSV entity validation on SQL Server with Boot JPA and production DrlConfiguration.
 * Guarded DRL fresh DB only; fixtures roll back. DEV is verified separately.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DrlPersistenceIT {
    ConfigurableApplicationContext context;
    jakarta.persistence.EntityManagerFactory factory;
    EntityManager em;
    JdbcTemplate jdbc;
    TransactionTemplate tx;
    DrlRepository repo;
    static final OffsetDateTime TIME = OffsetDateTime.parse("2099-05-20T08:09:10.1234567+05:45");
    private static final OffsetDateTime HISTORICAL_START = TIME.minusYears(100);
    private static final String FORM_INSTRUCTIONS = "Hướng dẫn chung ấ ộ đ. ".repeat(500);
    private static final String CRITERION_CONTENT = "Tiêu chí chấm điểm ấ ộ đ. ".repeat(500);
    static final List<Class<? extends DrlEntity>> TABLES = List.of(
            RlBieuMau.class, RlNhomTieuChi.class, RlBieuMauCt.class, RlXepLoai.class,
            RlDot.class, RlKhoaDot.class, RlLopDot.class, RlPhieu.class,
            RlPhieuDiemCt.class, RlHopLop.class, RlVanBanKy.class);
    private static final List<Class<? extends DrlAggregateVersion>> COMPANIONS = List.of(
            RlDotPhienBan.class, RlKhoaDotPhienBan.class, RlLopDotPhienBan.class,
            RlPhieuPhienBan.class, RlHopLopPhienBan.class);

    @BeforeAll void validateRealSchema() throws Exception {
        var ds = DrlTestDatabase.migrateFresh();
        var application = new AnnotationConfigApplicationContext();
        context = application;
        TestPropertyValues.of("spring.jpa.hibernate.ddl-auto=validate", "spring.jpa.open-in-view=false")
                .applyTo(application);
        AutoConfigurationPackages.register(application, "pbl6.ctsv");
        application.registerBean(DataSource.class, () -> ds);
        application.register(SqlConfiguration.class);
        application.refresh();
        factory = application.getBean(jakarta.persistence.EntityManagerFactory.class);
        jdbc = application.getBean(JdbcTemplate.class);
        em = SharedEntityManagerCreator.createSharedEntityManager(factory);
        tx = new TransactionTemplate(application.getBean(JpaTransactionManager.class));
        assertThat(application.getBeanNamesForType(DrlRepository.class))
                .withFailMessage("DRL repository missing; EntityManagers=%s, JdbcTemplates=%s, conditions=%s",
                        Arrays.toString(application.getBeanNamesForType(EntityManager.class)),
                        Arrays.toString(application.getBeanNamesForType(JdbcTemplate.class)),
                        org.springframework.boot.autoconfigure.condition.ConditionEvaluationReport.get(application.getBeanFactory())
                                .getConditionAndOutcomesBySource().entrySet().stream()
                                .filter(entry -> entry.getKey().contains("drl.config"))
                                .flatMap(entry -> java.util.stream.StreamSupport.stream(entry.getValue().spliterator(), false)
                                        .map(outcome -> entry.getKey() + ": " + outcome.getOutcome().getMessage())).toList())
                .hasSize(1);
        repo = application.getBean(DrlRepository.class);
    }

    @TestConfiguration(proxyBeanMethods = false)
    @ImportAutoConfiguration({HibernateJpaAutoConfiguration.class, JdbcTemplateAutoConfiguration.class,
            JpaRepositoriesAutoConfiguration.class, TransactionAutoConfiguration.class})
    @Import(DrlConfiguration.class)
    static class SqlConfiguration {}

    @AfterAll void close() {
        if (context != null) context.close();
    }

    @Test void validatesAllMonolithEntitiesWithDrlNamingStrategy() {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Entity.class));
        var expected = scanner.findCandidateComponents("pbl6.ctsv").stream()
                .map(definition -> definition.getBeanClassName()).toList();
        var actual = factory.getMetamodel().getEntities().stream()
                .map(entity -> entity.getJavaType().getName()).toList();
        assertThat(actual).as("All CTSV @Entity classes in Hibernate's validated metamodel")
                .containsExactlyInAnyOrderElementsOf(expected);
        var moduleCounts = actual.stream().collect(Collectors.groupingBy(
                name -> name.split("\\.")[2], TreeMap::new, Collectors.counting()));
        assertThat(moduleCounts.keySet())
                .contains("drl", "foundation", "mghp", "hocbong", "shcn");
        assertThat(factory.getProperties()).containsEntry("hibernate.hbm2ddl.auto", "validate")
                .containsEntry("hibernate.hbm2ddl.jdbc_metadata_extraction_strategy", "individually");
        assertThat(context.getBean(org.hibernate.boot.model.naming.PhysicalNamingStrategy.class))
                .isInstanceOf(DrlPhysicalNamingStrategy.class);
        System.out.printf("CTSV schema validated on %s: %d entities %s%n",
                jdbc.queryForObject("SELECT DB_NAME()", String.class), actual.size(), moduleCounts);
    }

    @Test void registersBusinessTablesCompanionsRevisionAndReadModels() {
        var expected = new ArrayList<Class<?>>(TABLES);
        expected.addAll(COMPANIONS);
        expected.add(RlDotPhienBanKetQua.class);
        expected.add(RlDieuChinhDiem.class);
        expected.add(RlKetQuaSv.class);
        var drlEntities = factory.getMetamodel().getEntities().stream()
                .<Class<?>>map(entity -> entity.getJavaType())
                .filter(type -> type.getPackageName().startsWith("pbl6.ctsv.drl."))
                .toList();
        assertThat(drlEntities).containsExactlyInAnyOrderElementsOf(expected);
        for (var readModel : List.of(RlKetQuaSv.class, RlDieuChinhDiem.class)) {
            assertThat(readModel).hasAnnotation(Immutable.class);
            assertThat(DrlEntity.class.isAssignableFrom(readModel)).isFalse();
            assertThat(Arrays.stream(readModel.getMethods()).map(java.lang.reflect.Method::getName))
                    .noneMatch(name -> name.startsWith("set"));
        }
    }

    @Test void matchesAll116TableColumnsFourteenViewColumnsAnd33ScalarForeignKeys() {
        var types = new ArrayList<Class<?>>(TABLES);
        types.addAll(COMPANIONS);
        types.add(RlDotPhienBanKetQua.class);
        types.add(RlDieuChinhDiem.class);
        types.add(RlKetQuaSv.class);
        int columns = 0;
        for (var type : types) {
            String table = table(type);
            var metadata = jdbc.queryForList("""
                    SELECT c.name, t.name AS sql_type, c.is_nullable, c.max_length, c.precision, c.scale, c.collation_name,
                           c.is_identity, CONVERT(bigint, i.seed_value) AS seed_value,
                           CONVERT(bigint, i.increment_value) AS increment_value
                    FROM sys.columns c JOIN sys.types t ON t.user_type_id=c.user_type_id
                    LEFT JOIN sys.identity_columns i ON i.object_id=c.object_id AND i.column_id=c.column_id
                    WHERE c.object_id=OBJECT_ID(?) ORDER BY c.column_id
                    """, "dbo." + table);
            var fields = fields(type);
            assertThat(fields).as(table).hasSize(metadata.size());
            if (type == RlKetQuaSv.class) assertThat(fields).hasSize(14);
            else columns += fields.size();
            for (var column : metadata) {
                String name = (String) column.get("name");
                var field = fields.stream().filter(f -> unquote(f.getAnnotation(Column.class).name()).equals(name))
                        .findFirst().orElseThrow(() -> new AssertionError(table + "." + name));
                var mapping = field.getAnnotation(Column.class);
                assertThat(mapping.nullable()).as(table + "." + name).isEqualTo(column.get("is_nullable"));
                switch ((String) column.get("sql_type")) {
                    case "bigint" -> assertThat(field.getType()).isEqualTo(Long.class);
                    case "int" -> assertThat(field.getType()).isEqualTo(Integer.class);
                    case "tinyint" -> {
                        assertThat(field.getType()).isEqualTo(Short.class);
                        assertThat(field.getAnnotation(JdbcTypeCode.class).value()).isEqualTo(SqlTypes.TINYINT);
                    }
                    case "bit" -> {
                        Class<?> expectedType = type == RlBieuMau.class && name.equals("DaNiemPhong")
                                ? boolean.class : Boolean.class;
                        assertThat(field.getType()).isEqualTo(expectedType);
                    }
                    case "decimal" -> {
                        assertThat(field.getType()).isEqualTo(BigDecimal.class);
                        assertThat(mapping.precision()).isEqualTo(((Number) column.get("precision")).intValue()).isEqualTo(5);
                        assertThat(mapping.scale()).isEqualTo(((Number) column.get("scale")).intValue()).isEqualTo(2);
                    }
                    case "nvarchar" -> {
                        assertThat(field.getType()).isEqualTo(String.class);
                        assertThat(field.isAnnotationPresent(Nationalized.class)).isTrue();
                        int length = ((Number) column.get("max_length")).intValue();
                        if (length == -1) assertThat(mapping.columnDefinition()).isEqualTo("nvarchar(max)");
                        else assertThat(mapping.length()).isEqualTo(length / 2);
                    }
                    case "char" -> {
                        assertThat(field.getType()).isEqualTo(String.class);
                        assertThat(field.getAnnotation(JdbcTypeCode.class).value()).isEqualTo(SqlTypes.CHAR);
                        assertThat(mapping.length()).isEqualTo(((Number) column.get("max_length")).intValue()).isEqualTo(64);
                        assertThat(mapping.columnDefinition()).isEqualTo("char(64)");
                        assertThat(column.get("collation_name")).isEqualTo("Latin1_General_100_BIN2");
                    }
                    case "uniqueidentifier" -> {
                        assertThat(field.getType()).isEqualTo(UUID.class);
                        assertThat(field.getAnnotation(JdbcTypeCode.class).value()).isEqualTo(SqlTypes.UUID);
                        assertThat(mapping.columnDefinition()).isEqualTo("uniqueidentifier");
                    }
                    case "datetimeoffset" -> {
                        assertThat(field.getType()).isEqualTo(OffsetDateTime.class);
                        assertThat(field.getAnnotation(TimeZoneStorage.class).value()).isEqualTo(TimeZoneStorageType.NATIVE);
                        assertThat(mapping.columnDefinition()).isEqualTo("datetimeoffset(7)");
                    }
                    case "timestamp", "rowversion" -> {
                        assertThat(field.getType()).isEqualTo(byte[].class);
                        assertThat(mapping.length()).isEqualTo(8);
                        assertThat(((Number) column.get("max_length")).intValue()).isEqualTo(8);
                        assertThat(mapping.insertable()).isFalse();
                        assertThat(mapping.updatable()).isFalse();
                    }
                    default -> throw new AssertionError("Unexpected SQL type: " + column);
                }
                if (Boolean.TRUE.equals(column.get("is_identity"))) {
                    assertThat(field.getAnnotation(GeneratedValue.class).strategy()).isEqualTo(GenerationType.IDENTITY);
                    assertThat(column.get("seed_value")).isEqualTo(1L);
                    assertThat(column.get("increment_value")).isEqualTo(1L);
                } else if ((COMPANIONS.contains(type) || type == RlDotPhienBanKetQua.class)
                        && field.isAnnotationPresent(Id.class)) {
                    assertThat(field.getAnnotation(GeneratedValue.class)).isNull();
                }
            }
            assertThat(factory.getMetamodel().entity(type).getAttributes())
                    .noneMatch(jakarta.persistence.metamodel.Attribute::isAssociation);
        }
        assertThat(columns).isEqualTo(116);
        var fks = jdbc.queryForList("""
                SELECT OBJECT_NAME(f.parent_object_id) AS table_name, c.name AS column_name
                FROM sys.foreign_key_columns f JOIN sys.columns c
                  ON c.object_id=f.parent_object_id AND c.column_id=f.parent_column_id
                WHERE OBJECT_NAME(f.parent_object_id) LIKE 'RL%'
                  AND f.parent_object_id NOT IN (OBJECT_ID('dbo.RLBieuMauBienNhan'), OBJECT_ID('dbo.RLDotBienNhan'),
                                                 OBJECT_ID('dbo.RLDanhSachXetBienNhan'))
                """);
        assertThat(fks).hasSize(33);
        for (var fk : fks) {
            var type = types.stream().filter(t -> table(t).equals(fk.get("table_name"))).findFirst().orElseThrow();
            assertThat(fields(type).stream().filter(f -> unquote(f.getAnnotation(Column.class).name())
                    .equals(fk.get("column_name"))).findFirst().orElseThrow().getType()).isEqualTo(Long.class);
        }
    }

    @Test void readsGeneratedVersionsForAssignedKeysFromTheLiveDatabase() {
        rollback(f -> {
            assertCompanion(RlDotPhienBan.class, f.round().getId());
            assertCompanion(RlKhoaDotPhienBan.class, f.faculty().getId());
            assertCompanion(RlLopDotPhienBan.class, f.root().getId());
            assertCompanion(RlPhieuPhienBan.class, f.ballot().getId());
            assertCompanion(RlHopLopPhienBan.class, f.meeting().getId());
        });
    }

    @Test void persistsResultRevisionZeroUsingTheAssignedRoundId() {
        rollback(f -> {
            long roundId = f.round().getId();
            em.persist(new RlDotPhienBanKetQua(roundId));
            em.flush();
            em.clear();
            assertThat(em.find(RlDotPhienBanKetQua.class, roundId).getPhienBanKetQua()).isZero();
            assertThat(em.find(RlDot.class, roundId).getPhienBanKetQuaCongBo()).isNull();
        });
    }

    private void assertCompanion(Class<? extends DrlAggregateVersion> type, long id) {
        var companion = em.find(type, id);
        var idColumn = fields(type).stream().filter(field -> field.isAnnotationPresent(Id.class))
                .findFirst().orElseThrow().getAnnotation(Column.class).name();
        var raw = jdbc.queryForMap("SELECT LanGhi, PhienBan FROM dbo." + table(type)
                + " WHERE " + unquote(idColumn) + "=?", id);
        assertThat(companion.getLanGhi()).isEqualTo(raw.get("LanGhi"));
        assertThat(companion.getPhienBan()).hasSize(8).containsExactly((byte[]) raw.get("PhienBan"));
    }

    @Test void roundTripsOptionalLegacyDatesAndPersonalDeadlineWithSqlPrecision() {
        rollback(f -> {
            f.round().setBatDauKhoa(null);
            f.round().setKetThucKhoa(null);
            var deadline = TIME.plusDays(2).plusNanos(100);
            f.ballot().setHanGiaHanSv(deadline);
            repo.flushAndClear();
            var round = repo.find(RlDot.class, f.round().getId()).orElseThrow();
            assertThat(round.getBatDauKhoa()).isNull();
            assertThat(round.getKetThucKhoa()).isNull();
            var ballot = repo.find(RlPhieu.class, f.ballot().getId()).orElseThrow();
            assertThat(ballot.getHanGiaHanSv()).isEqualTo(deadline);
            OffsetDateTime storedDeadline = jdbc.queryForObject("SELECT HanGiaHanSV FROM dbo.RLPhieu WHERE ID=?",
                    (row, n) -> row.getObject(1, OffsetDateTime.class), ballot.getId());
            assertThat(storedDeadline).isEqualTo(deadline);
        });
    }

    @Test void roundTripsAllElevenEntitiesEveryColumnAndDossierTimestamp() {
        rollback(f -> {
            assertNullDraft(f);
            assertThat(f.form().isDaNiemPhong()).isTrue();
            assertThat(f.form().getPhienBanGocId()).isEqualTo(f.baseFormId());
            assertThat(f.form().getSoPhienBan()).isEqualTo(2);
            assertThat(f.form().getHuongDanChung()).isEqualTo(FORM_INSTRUCTIONS);
            assertThat(f.group().getDiemToiDa()).isEqualByComparingTo("99.99");
            assertThat(f.criterion().getNoiDung()).isEqualTo(CRITERION_CONTENT);
            assertThat(f.criterion().getDiemToiDa()).isEqualByComparingTo("80.25");
            assertThat(f.guidance().getTieuChiChaId()).isEqualTo(f.criterion().getId());
            assertThat(f.guidance().getDiemToiDa()).isNull();
            completeValues(f);
            var expected = new LinkedHashMap<DrlEntity, Map<String, Object>>();
            for (var entity : f.entities()) expected.put(entity, values(entity));
            repo.flushAndClear();
            for (var entry : expected.entrySet()) {
                var entity = entry.getKey();
                var reloaded = repo.find(entity.getClass(), entity.getId()).orElseThrow();
                assertThat(values(reloaded)).as(entity.getClass().getSimpleName()).isEqualTo(entry.getValue());
                // Independent native column check catches swapped mappings as well as a symmetric JPA round-trip.
                var raw = jdbc.queryForMap("SELECT * FROM dbo." + table(entity.getClass()) + " WHERE ID=?", entity.getId());
                for (var field : fields(entity.getClass())) {
                    String column = unquote(field.getAnnotation(Column.class).name());
                    Object actual = raw.get(column);
                    if (actual instanceof microsoft.sql.DateTimeOffset) {
                        actual = jdbc.queryForObject("SELECT [" + column + "] FROM dbo." + table(entity.getClass()) + " WHERE ID=?",
                                (row, n) -> row.getObject(1, OffsetDateTime.class), entity.getId());
                    } else if (field.getType() == Short.class && actual instanceof Number number) actual = number.shortValue();
                    assertThat(actual).as(table(entity.getClass()) + "." + column).isEqualTo(entry.getValue().get(field.getName()));
                }
            }
            assertThat(repo.find(RlLopDot.class, f.root().getId()).orElseThrow().getNgayLapHoSo())
                    .isEqualTo(HISTORICAL_START.plusDays(8));
        });
    }

    @Test void typedQueriesCoverAllTablesAndStayWithinTheirForeignKeyScope() {
        rollback(f -> {
            assertThat(repo.formsByCode(f.form().getMaBieuMau())).extracting(DrlEntity::getId)
                    .containsExactly(f.baseFormId(), f.form().getId());
            assertThat(repo.groupsForForm(f.form().getId())).extracting(DrlEntity::getId)
                    .containsExactly(f.group().getId(), f.extraGroup().getId());
            assertThat(repo.criteriaForGroup(f.group().getId())).extracting(DrlEntity::getId)
                    .containsExactly(f.criterion().getId(), f.guidance().getId());
            assertThat(repo.ratingsForForm(f.form().getId())).extracting(RlXepLoai::getDiemToiThieu)
                    .containsExactly(new BigDecimal("0.00"), new BigDecimal("20.10"));
            assertThat(repo.roundsForSemester(f.round().getHocKyId())).extracting(DrlEntity::getId).containsExactly(f.round().getId());
            assertThat(repo.facultiesForRound(f.round().getId())).extracting(DrlEntity::getId).containsExactly(f.faculty().getId());
            assertThat(repo.classesForFacultyRound(f.faculty().getId())).extracting(DrlEntity::getId).containsExactly(f.root().getId());
            assertThat(repo.ballotsForClass(f.root().getId())).extracting(DrlEntity::getId).containsExactly(f.ballot().getId());
            assertThat(repo.scoresForBallot(f.ballot().getId())).extracting(DrlEntity::getId).containsExactly(f.score().getId());
            assertThat(repo.meetingForClass(f.root().getId())).contains(f.meeting());
            assertThat(repo.documentsForClass(f.root().getId())).extracting(RlVanBanKy::getLoaiVanBan).containsExactly((short) 1, (short) 2);
            assertThat(repo.find(RlDot.class, -1)).isEmpty();
            assertThat(repo.groupsForForm(-1)).isEmpty();
            assertThat(repo.criteriaForGroup(-1)).isEmpty();
            assertThat(repo.ratingsForForm(-1)).isEmpty();
            assertThat(repo.roundsForSemester(-1)).isEmpty();
            assertThat(repo.facultiesForRound(-1)).isEmpty();
            assertThat(repo.classesForFacultyRound(-1)).isEmpty();
            assertThat(repo.ballotsForClass(-1)).isEmpty();
            assertThat(repo.scoresForBallot(-1)).isEmpty();
            assertThat(repo.meetingForClass(-1)).isEmpty();
            assertThat(repo.documentsForClass(-1)).isEmpty();
        });
    }

    @Test void viewReadsAllFourteenColumnsAndRecomputesAfterFlushWithoutStaleManagedResults() {
        rollback(f -> {
            var draft = repo.resultForBallot(f.ballot().getId()).orElseThrow();
            assertThat(draft.getPhieuId()).isEqualTo(f.ballot().getId());
            assertThat(draft.getSinhVienId()).isEqualTo(f.ballot().getSinhVienId());
            assertThat(draft.getLopDotId()).isEqualTo(f.root().getId());
            assertThat(draft.getDotId()).isEqualTo(f.round().getId());
            assertThat(draft.getHocKyId()).isEqualTo(f.round().getHocKyId());
            assertThat(draft.getTongDiemCn()).isNull();
            assertThat(draft.getTongDiemLop()).isNull();
            assertThat(draft.getTongDiemLopChot()).isNull();
            assertThat(draft.getNguonDiemLopChot()).isNull();
            assertThat(draft.getTongDiemCtsv()).isNull();
            assertThat(draft.getDiemCuoi()).isNull();
            assertThat(draft.getXepLoaiLop()).isNull();
            assertThat(draft.getXepLoai()).isNull();
            assertThat(draft.getDaCongBo()).isFalse();
            assertThat(em.contains(draft)).isFalse();
            completeValues(f);
            var confirmed = repo.resultForBallot(f.ballot().getId()).orElseThrow();
            assertThat(confirmed.getTongDiemCn()).isEqualByComparingTo("12.34");
            assertThat(confirmed.getTongDiemLop()).isEqualByComparingTo("23.45");
            assertThat(confirmed.getTongDiemLopChot()).isEqualByComparingTo("23.45");
            assertThat(confirmed.getNguonDiemLopChot()).isEqualTo("LT_CHAM");
            assertThat(confirmed.getTongDiemCtsv()).isNull();
            assertThat(confirmed.getDiemCuoi()).isEqualByComparingTo("23.45");
            assertThat(confirmed.getXepLoaiLop()).isEqualTo("Đạt yêu cầu");
            assertThat(confirmed.getXepLoai()).isEqualTo("Đạt yêu cầu");
            assertThat(confirmed.getDaCongBo()).isFalse();
            f.round().setTrangThai((short) 1);
            repo.flush();
            em.persist(new RlDotPhienBanKetQua(f.round().getId()));
            f.round().setPhienBanKetQuaCongBo(0L);
            f.round().setTrangThai((short) 2);
            assertThat(repo.resultForBallot(f.ballot().getId()).orElseThrow().getDaCongBo()).isTrue();
            assertThat(repo.resultsForClass(f.root().getId())).hasSize(1);
            assertThat(repo.resultsForRound(f.round().getId())).hasSize(1);
            assertThat(repo.resultForBallot(-1)).isEmpty();
            assertThat(repo.resultsForClass(-1)).isEmpty();
            assertThat(repo.resultsForRound(-1)).isEmpty();
            assertThat(draft.getTongDiemCn()).isNull(); // detached snapshot is stable
        });
    }

    @Test void readsTypedLedgerEntryWithoutChangingTheFrozenClassResult() {
        rollback(f -> {
            completeValues(f);
            long beforeRating = jdbc.queryForObject("SELECT ID FROM dbo.RLXepLoai WHERE BieuMauID=? AND DiemToiThieu=20.10",
                    Long.class, f.form().getId());
            long afterRating = jdbc.queryForObject("SELECT ID FROM dbo.RLXepLoai WHERE BieuMauID=? AND DiemToiThieu=0",
                    Long.class, f.form().getId());
            long file = insert("""
                    INSERT dbo.tep_dinh_kem(ten_tep,kieu_noi_dung,trang_thai_luu_tru,sha256)
                    VALUES (N'adjustment-fixture.pdf',N'application/pdf',N'available',?)
                    """, DrlDossierFixture.HASH);
            var recordedAt = HISTORICAL_START.plusDays(12).withOffsetSameInstant(ZoneOffset.UTC);
            var requestKey = UUID.randomUUID();
            jdbc.update("INSERT dbo.RLDotPhienBanKetQua (DotID,PhienBanKetQua) VALUES (?,1)", f.round().getId());
            long adjustmentId = insert("""
                    INSERT dbo.RLDieuChinhDiem
                        (PhieuID,LanDieuChinh,TongDiemTruoc,TongDiemSau,XepLoaiTruocID,XepLoaiSauID,LyDo,
                         TepToTrinhID,NguoiDieuChinhID,ThoiDiemDieuChinh,PhienBanKetQuaSau,MaChongTrung,MaBamYeuCau)
                    VALUES (?,1,23.45,0.00,?,?,N'Điều chỉnh tổng điểm',?,?,CONVERT(datetimeoffset(7),?),
                            1,CONVERT(uniqueidentifier,?),?)
                    """, f.ballot().getId(), beforeRating, afterRating, file, f.user(), recordedAt.toString(),
                    requestKey.toString(), DrlDossierFixture.HASH);

            var adjustment = em.find(RlDieuChinhDiem.class, adjustmentId);
            assertThat(adjustment.getId()).isEqualTo(adjustmentId);
            assertThat(adjustment.getPhieuId()).isEqualTo(f.ballot().getId());
            assertThat(adjustment.getLanDieuChinh()).isOne();
            assertThat(adjustment.getTongDiemTruoc()).isEqualByComparingTo("23.45");
            assertThat(adjustment.getTongDiemSau()).isEqualByComparingTo("0.00");
            assertThat(adjustment.getXepLoaiTruocId()).isEqualTo(beforeRating);
            assertThat(adjustment.getXepLoaiSauId()).isEqualTo(afterRating);
            assertThat(adjustment.getLyDo()).isEqualTo("Điều chỉnh tổng điểm");
            assertThat(adjustment.getTepToTrinhId()).isEqualTo(file);
            assertThat(adjustment.getNguoiDieuChinhId()).isEqualTo(f.user());
            assertThat(adjustment.getThoiDiemDieuChinh()).isEqualTo(recordedAt);
            assertThat(adjustment.getPhienBanKetQuaSau()).isOne();
            assertThat(adjustment.getMaChongTrung()).isEqualTo(requestKey);
            assertThat(adjustment.getMaBamYeuCau()).isEqualTo(DrlDossierFixture.HASH);

            var result = repo.resultForBallot(f.ballot().getId()).orElseThrow();
            assertThat(result.getTongDiemLop()).isEqualByComparingTo("23.45");
            assertThat(result.getXepLoaiLop()).isEqualTo("Đạt yêu cầu");
            assertThat(result.getTongDiemCtsv()).isEqualByComparingTo("0.00");
            assertThat(result.getDiemCuoi()).isEqualByComparingTo("0.00");
            assertThat(result.getXepLoai()).isEqualTo("Chưa đạt");
        });
    }

    @Test void nativeClassLockRefreshesCachedRootWithoutFlushingPendingWrites() {
        rollback(f -> {
            String meetingLocationSql = "SELECT DiaDiem FROM dbo.RLHopLop WHERE ID=?";
            long meetingId = f.meeting().getId();
            String originalLocation = jdbc.queryForObject(meetingLocationSql, String.class, meetingId);
            String updatedLocation = "Ghi sau khi lấy khóa lớp";
            f.meeting().setDiaDiem(updatedLocation);
            jdbc.update("UPDATE dbo.RLLopDot SET GVCNID=? WHERE ID=?", f.staff(), f.root().getId());
            assertThat(f.root().getGvcnId()).isNull();
            assertThat(repo.lockLopDot(f.root().getId()).orElseThrow()).isSameAs(f.root());
            assertThat(f.root().getGvcnId()).isEqualTo(f.staff());
            assertThat(jdbc.queryForObject(meetingLocationSql, String.class, meetingId))
                    .as("the meeting update must stay pending until an explicit flush")
                    .isEqualTo(originalLocation);
            repo.flush();
            assertThat(jdbc.queryForObject(meetingLocationSql, String.class, meetingId)).isEqualTo(updatedLocation);
            assertThat(repo.lockLopDot(-1)).isEmpty();
        });
    }

    @Test void jpaAndJdbcShareRollbackAndManagedDeletesDoNotMergeDetachedGraphs() {
        String code = "D22-" + UUID.randomUUID();
        String countMeetings = "SELECT COUNT(*) FROM dbo.RLHopLop WHERE ID=?";
        long rolledBackMeeting = tx.execute(status -> {
            var f = fixture(code);
            var meeting = f.meeting();
            long term = f.round().getHocKyId();
            assertThat(jdbc.queryForObject(countMeetings, Integer.class, meeting.getId())).isEqualTo(1);
            repo.remove(meeting);
            repo.flush();
            assertThat(repo.find(RlHopLop.class, meeting.getId())).isEmpty();
            assertThat(jdbc.queryForObject(countMeetings, Integer.class, meeting.getId())).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hoc_ky WHERE id=?", Integer.class, term)).isEqualTo(1);
            var other = new RlHopLop();
            other.setLopDotId(f.root().getId());
            other.setNoiDung("Rollback");
            repo.persist(other);
            repo.flushAndClear();
            assertThat(jdbc.queryForObject(countMeetings, Integer.class, other.getId())).isEqualTo(1);
            assertThatThrownBy(() -> repo.remove(other)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> repo.persist(other)).isInstanceOf(IllegalArgumentException.class);
            status.setRollbackOnly();
            return other.getId();
        });
        assertThat(jdbc.queryForObject(countMeetings, Integer.class, rolledBackMeeting)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hoc_ky WHERE ma=?", Integer.class, code)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLBieuMau WHERE MaBieuMau=?", Integer.class, code)).isZero();
    }

    @Test void requiresCallerTransactionAndCannotWriteTheReadModelThroughRepository() {
        assertThatThrownBy(() -> repo.find(RlDot.class, -1)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> repo.lockLopDot(-1)).isInstanceOf(IllegalStateException.class);
        // Even erased/raw calls cannot admit the view to generic persistence operations.
        tx.executeWithoutResult(status -> {
            assertThatThrownBy(() -> repo.find((Class) RlKetQuaSv.class, -1)).isInstanceOf(IllegalArgumentException.class);
            status.setRollbackOnly();
        });
    }

    @Test void dossierFreezeStillRaises51716ThroughManagedEntityFlush() {
        assertThatThrownBy(() -> rollback(f -> {
            completeValues(f);
            repo.flush();
            f.ballot().setNgayXnSv(TIME.plusDays(20));
            repo.flush();
        })).satisfies(error -> {
            Throwable cause = error;
            while (cause != null && !(cause instanceof SQLException)) cause = cause.getCause();
            assertThat(cause).isInstanceOf(SQLException.class);
            assertThat(((SQLException) cause).getErrorCode()).isEqualTo(51716);
        });
    }

    private void assertNullDraft(Fixture f) {
        for (var entity : f.entities()) repo.refresh(entity);
        assertThat(repo.find(RlLopDot.class, f.root().getId()).orElseThrow().getNgayLapHoSo()).isNull();
        var ballot = repo.find(RlPhieu.class, f.ballot().getId()).orElseThrow();
        assertThat(ballot.getThamDuHop()).isNull();
        assertThat(ballot.getXacNhanSv()).isFalse();
        assertThat(ballot.getXacNhanLop()).isFalse();
        assertThat(ballot.getKhongDanhGia()).isFalse();
        assertThat(ballot.getHanGiaHanSv()).isNull();
        assertThat(ballot.getTongDiemLopChot()).isNull();
        assertThat(ballot.getNguonDiemLopChot()).isNull();
        assertThat(f.root().getNgayChotLop()).isNull();
        assertThat(f.root().getXacNhanGvcn()).isFalse();
        assertThat(f.root().getNgayXnGvcn()).isNull();
        assertThat(f.root().getNgayKhoaKy()).isNull();
        assertThat(repo.find(RlPhieuDiemCt.class, f.score().getId()).orElseThrow().getDiemCn()).isNull();
        assertThat(repo.find(RlPhieuDiemCt.class, f.score().getId()).orElseThrow().getDiemLop()).isNull();
        assertThat(repo.find(RlHopLop.class, f.meeting().getId()).orElseThrow().getNoiDung()).isNull();
    }

    private void completeValues(Fixture f) {
        // The draft fixture starts in the future so the result remains NULL until confirmation.
        var pastStart = HISTORICAL_START;
        f.round().setBatDauSv(pastStart);
        f.round().setKetThucSv(pastStart.plusDays(1));
        f.round().setBatDauLop(pastStart.plusDays(2));
        f.round().setKetThucLop(pastStart.plusDays(4));
        f.score().setDiemCn(new BigDecimal("12.34"));
        repo.flush();
        f.ballot().setXacNhanSv(true); f.ballot().setNgayXnSv(pastStart.plusDays(1));
        repo.flush(); // the class score follows individual confirmation

        f.score().setDiemLop(new BigDecimal("23.45"));
        var extraScore = new RlPhieuDiemCt();
        extraScore.setPhieuId(f.ballot().getId());
        extraScore.setBieuMauCtId(f.extraCriterion().getId());
        extraScore.setDiemLop(new BigDecimal("0.00"));
        add(f.entities(), extraScore);
        f.ballot().setXacNhanLop(true); f.ballot().setNgayXnLop(pastStart.plusDays(2));
        f.ballot().setThamDuHop((short) 2);
        f.ballot().setTongDiemLopChot(new BigDecimal("23.45"));
        f.ballot().setNguonDiemLopChot("LT_CHAM");
        f.faculty().setDaiDienKhoaId(f.staff());
        f.root().setLopTruongId(f.ballot().getSinhVienId()); f.root().setGvcnId(f.staff());
        f.meeting().setBatDauHop(pastStart.plusDays(2)); f.meeting().setKetThucHop(pastStart.plusDays(2).plusHours(1));
        f.meeting().setDiaDiem("Phòng Đào tạo – Đà Nẵng"); f.meeting().setNoiDung("Nội dung họp\n" + "Tiếng Việt ấ ộ đ. ".repeat(500));
        f.meeting().setKienNghi("Kiến nghị: hỗ trợ sinh viên\n" + "Đề nghị xác nhận. ".repeat(500));
        repo.flush();
        jdbc.update("""
                INSERT dbo.nhat_ky_thao_tac(su_kien_id, hanh_dong, loai_doi_tuong, doi_tuong_id)
                VALUES (NEWID(), N'RL_CHOT_LOP', N'RLLopDot', CONVERT(nvarchar(128), ?))
                """, f.root().getId());
        f.root().setNgayChotLop(pastStart.plusDays(3));
        repo.flush();
        f.root().setNgayLapHoSo(pastStart.plusDays(8));
        repo.flush();
        f.root().setXacNhanGvcn(true);
        f.root().setNgayXnGvcn(pastStart.plusDays(9));
        f.root().setNgayGuiKhoa(pastStart.plusDays(9));
        f.root().setNgayKhoaKy(pastStart.plusDays(10));
        f.faculty().setNgayGuiCtsv(pastStart.plusDays(10));
        f.root().setNguoiXnCtsvId(f.user());
        f.root().setNgayXnCtsv(pastStart.plusDays(11));
        repo.flush();
    }

    private record Fixture(RlBieuMau form, long baseFormId, RlNhomTieuChi group, RlNhomTieuChi extraGroup,
                           RlBieuMauCt criterion, RlBieuMauCt guidance, RlBieuMauCt extraCriterion,
                           RlDot round, RlKhoaDot faculty, RlLopDot root, RlPhieu ballot, RlPhieuDiemCt score,
                           RlHopLop meeting, List<DrlEntity> entities, long staff, long user) {}

    private void rollback(Consumer<Fixture> action) {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            action.accept(fixture());
        });
    }

    private Fixture fixture() {
        return fixture("D22-" + UUID.randomUUID());
    }

    private Fixture fixture(String code) {
        long term = insert("INSERT dbo.hoc_ky(ma) VALUES (?)", code);
        long facultyId = insert("INSERT dbo.don_vi(ma) VALUES (?)", code);
        long classroom = insert("INSERT dbo.lop_sinh_hoat(ma,khoa_quan_ly_id) VALUES (?,?)", code, facultyId);
        long student = insert("INSERT dbo.sinh_vien(mssv,lop_hien_tai_id) VALUES (?,?)", code, classroom);
        long staff = insert("INSERT dbo.can_bo(ma_cb) VALUES (?)", code);
        long user = insert("INSERT dbo.nguoi_dung(dia_chi_email) VALUES (?)", code + "@example.invalid");
        var entities = new ArrayList<DrlEntity>();
        long baseFormId = DrlFormFixture.call(jdbc, null, DrlFormFixture.createPayload(code)).id();
        long formId = DrlFormFixture.call(jdbc, baseFormId, """
                {"title":"Biểu mẫu rèn luyện tiếng Việt Đà Nẵng","generalInstructions":"%s","maxScore":"100.00","groups":[
                  {"displayOrder":7,"name":"Ý thức học tập","maxScore":"99.99","criteria":[
                    {"criterionCode":"ĐRL.1","kind":"SCORING","displayOrder":3,"content":"%s","outlineLabel":"I.1.a","maxScore":"80.25"},
                    {"criterionCode":"HD.1","kind":"GUIDANCE","displayOrder":4,"content":"Hướng dẫn chấm","parentCriterionCode":"ĐRL.1"}
                  ]},
                  {"displayOrder":8,"name":"Nhóm bổ sung","maxScore":"0.01","criteria":[
                    {"criterionCode":"ĐRL.2","kind":"SCORING","displayOrder":1,"content":"Tiêu chí bổ sung","maxScore":"0.01"}
                  ]}
                ],"ratingThresholds":[{"minScore":"0.00","label":"Chưa đạt"},{"minScore":"20.10","label":"Đạt yêu cầu"}]}
                """.formatted(FORM_INSTRUCTIONS, CRITERION_CONTENT)).id();
        var form = repo.find(RlBieuMau.class, formId).orElseThrow();
        var criterion = loadCriterion(formId, 7, "ĐRL.1");
        var guidance = loadCriterion(formId, 7, "HD.1");
        var extraCriterion = loadCriterion(formId, 8, "ĐRL.2");
        var group = repo.find(RlNhomTieuChi.class, criterion.getNhomTieuChiId()).orElseThrow();
        var extraGroup = repo.find(RlNhomTieuChi.class, extraCriterion.getNhomTieuChiId()).orElseThrow();
        entities.addAll(List.of(form, group, extraGroup, criterion, guidance, extraCriterion));
        var ratingIds = jdbc.queryForList("SELECT ID FROM dbo.RLXepLoai WHERE BieuMauID=?", Long.class, formId);
        for (long ratingId : ratingIds) {
            entities.add(repo.find(RlXepLoai.class, ratingId).orElseThrow());
        }
        var round = new RlDot(); round.setMaDot(code); round.setTenDot("Đợt kiểm chứng SQL thật");
        round.setHocKyId(term); round.setBieuMauId(form.getId());
        round.setBatDauSv(TIME); round.setKetThucSv(TIME.plusDays(1)); round.setBatDauLop(TIME.plusDays(2));
        round.setKetThucLop(TIME.plusDays(3)); round.setBatDauKhoa(TIME.plusDays(4)); round.setKetThucKhoa(TIME.plusDays(5)); add(entities, round);
        var faculty = new RlKhoaDot(); faculty.setDotId(round.getId()); faculty.setKhoaId(facultyId); add(entities, faculty);
        var root = new RlLopDot(); root.setKhoaDotId(faculty.getId()); root.setLopId(classroom); add(entities, root);
        var ballot = new RlPhieu(); ballot.setLopDotId(root.getId()); ballot.setSinhVienId(student); add(entities, ballot);
        var score = new RlPhieuDiemCt(); score.setPhieuId(ballot.getId()); score.setBieuMauCtId(criterion.getId()); add(entities, score);
        var meeting = new RlHopLop(); meeting.setLopDotId(root.getId()); add(entities, meeting);
        for (short type = 1; type <= 2; type++) {
            long document = insert("INSERT dbo.van_ban(ma_van_ban) VALUES (?)", UUID.randomUUID().toString());
            long file = insert("INSERT dbo.tep_dinh_kem(ten_tep,kieu_noi_dung,trang_thai_luu_tru,sha256) VALUES (N'synthetic.pdf',N'application/pdf',N'available',?)", DrlDossierFixture.HASH);
            long version = insert("INSERT dbo.phien_ban_van_ban(van_ban_id,so_phien_ban,tep_goc_id,sha256_tap_du_lieu,thoi_diem_chot) VALUES (?,1,?,?,?)",
                    document, file, DrlDossierFixture.HASH, TIME);
            var link = new RlVanBanKy(); link.setLopDotId(root.getId()); link.setLoaiVanBan(type); link.setPhienBanVanBanId(version); add(entities, link);
        }
        repo.flush();
        return new Fixture(form, baseFormId, group, extraGroup, criterion, guidance, extraCriterion,
                round, faculty, root, ballot, score, meeting, entities, staff, user);
    }

    private RlBieuMauCt loadCriterion(long formId, int groupOrder, String criterionCode) {
        long id = DrlFormFixture.criterionId(jdbc, formId, groupOrder, criterionCode);
        return repo.find(RlBieuMauCt.class, id).orElseThrow();
    }

    private void add(List<DrlEntity> entities, DrlEntity entity) { repo.persist(entity); entities.add(entity); }
    private long insert(String sql, Object... args) { return DrlDossierFixture.insert(jdbc, sql, args); }
    private static String unquote(String name) { return name.replace("`", ""); }
    private static String table(Class<?> type) { return unquote(type.getAnnotation(Table.class).name()); }
    private static List<Field> fields(Class<?> type) {
        var result = new ArrayList<Field>();
        for (Class<?> current = type; current != Object.class; current = current.getSuperclass()) {
            for (var field : current.getDeclaredFields()) if (field.isAnnotationPresent(Column.class)) result.add(field);
        }
        return result;
    }
    private static Map<String, Object> values(DrlEntity entity) {
        var values = new LinkedHashMap<String, Object>();
        try {
            for (var field : fields(entity.getClass())) { field.setAccessible(true); values.put(field.getName(), field.get(entity)); }
        } catch (IllegalAccessException error) { throw new AssertionError(error); }
        return values;
    }
}
