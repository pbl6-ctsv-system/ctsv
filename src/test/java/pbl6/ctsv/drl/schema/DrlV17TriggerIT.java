package pbl6.ctsv.drl.schema;

import org.junit.jupiter.api.Tag;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlFormFixture;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import com.microsoft.sqlserver.jdbc.SQLServerException;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.config.DrlPhysicalNamingStrategy;
import pbl6.ctsv.drl.entity.DrlEntity;
import pbl6.ctsv.drl.entity.RlBieuMau;
import pbl6.ctsv.drl.entity.RlBieuMauCt;
import pbl6.ctsv.drl.entity.RlDot;
import pbl6.ctsv.drl.entity.RlKhoaDot;
import pbl6.ctsv.drl.entity.RlLopDot;
import pbl6.ctsv.drl.entity.RlNhomTieuChi;
import pbl6.ctsv.drl.entity.RlPhieu;
import pbl6.ctsv.drl.entity.RlPhieuDiemCt;
import pbl6.ctsv.drl.repository.DrlRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Tag("drl-sql")
class DrlV17TriggerIT {
    private static final OffsetDateTime TIME = OffsetDateTime.parse("2099-05-20T08:00:00+07:00");

    private LocalContainerEntityManagerFactoryBean factoryBean;
    private TransactionTemplate tx;
    private JdbcTemplate jdbc;
    private DrlRepository repo;

    @BeforeAll
    void openValidatedRepository() throws Exception {
        var source = DrlTestDatabase.migrateFresh();

        factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setDataSource(source);
        factoryBean.setPackagesToScan("pbl6.ctsv.drl.entity");
        factoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factoryBean.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "validate",
                "hibernate.hbm2ddl.jdbc_metadata_extraction_strategy", "individually",
                "hibernate.physical_naming_strategy", new DrlPhysicalNamingStrategy()));
        factoryBean.afterPropertiesSet();

        var factory = factoryBean.getObject();
        jdbc = new JdbcTemplate(source);
        var transactionManager = new JpaTransactionManager(factory);
        assertThat(transactionManager.getDataSource()).isSameAs(source);
        tx = new TransactionTemplate(transactionManager);
        repo = new DrlRepository(SharedEntityManagerCreator.createSharedEntityManager(factory), jdbc);
    }

    @AfterAll
    void closeRepository() {
        if (factoryBean != null) {
            factoryBean.destroy();
        }
    }

    @Test
    void rejectsSkippingFromDraftToPublished() {
        rejectForOpenDossier(51701, "TR_RLDot_PhienBan", data -> {
            var round = find(RlDot.class, data.round());
            return () -> {
                round.setPhienBanKetQuaCongBo(0L);
                round.setTrangThai((short) 2);
            };
        });
    }

    @Test
    void rejectsRoundWithNoZeroRating() {
        rejects(51702, "TR_RLDot_PhienBan", () -> {
            long form = legacyFormWithoutZeroRating();
            long term = insert("INSERT dbo.hoc_ky (ma) VALUES (?)", code());
            var round = newRound(term, form);
            return () -> repo.persist(round);
        });
    }

    @Test
    void rejectsPublicationWithoutCtsvConfirmation() {
        rejectForOpenDossier(51703, "TR_RLDot_PhienBan", data -> {
            var round = find(RlDot.class, data.round());
            round.setTrangThai((short) 1);
            return () -> {
                round.setPhienBanKetQuaCongBo(0L);
                round.setTrangThai((short) 2);
            };
        });
    }

    @Test
    void rejectsChangingPinnedForm() {
        rejectForPinnedForm("TR_RLBieuMau_DaGhim", data -> {
            var form = find(RlBieuMau.class, data.form());
            return () -> form.setTenBieuMau("Changed pinned form");
        });
    }

    @Test
    void rejectsChangingPinnedCriterionGroup() {
        rejectForPinnedForm("TR_RLNhomTieuChi_DaGhim", data -> {
            var group = find(RlNhomTieuChi.class, data.group());
            return () -> group.setTenNhom("Changed pinned group");
        });
    }

    @Test
    void rejectsChangingPinnedCriterion() {
        rejectForPinnedForm("TR_RLBieuMauCT_Nhom", data -> {
            var criterion = find(RlBieuMauCt.class, data.criterion());
            return () -> criterion.setNoiDung("Changed pinned criterion");
        });
    }

    @Test
    void rejectsDeletingPinnedRating() {
        rejectForPinnedForm("TR_RLXepLoai_DaGhim", data -> {
            var rating = repo.ratingsForForm(data.form()).getFirst();
            return () -> repo.remove(rating);
        });
    }

    @Test
    void rejectsGuidanceWithParentFromDifferentGroup() {
        rejects(51705, "TR_RLBieuMauCT_Nhom", () -> {
            long form = createFormWithTwoGroups();
            long criterion = DrlFormFixture.criterionId(jdbc, form, 1, "SCORE-1");
            long otherCriterion = DrlFormFixture.criterionId(jdbc, form, 2, "OTHER");

            var guidance = new RlBieuMauCt();
            guidance.setNhomTieuChiId(find(RlBieuMauCt.class, otherCriterion).getNhomTieuChiId());
            guidance.setMaNoiDung("GUIDANCE");
            guidance.setLoaiDong((short) 1);
            guidance.setTieuChiChaId(criterion);
            guidance.setNoiDung("Synthetic guidance");
            guidance.setThuTu(2);
            return () -> repo.persist(guidance);
        });
    }

    @Test
    void rejectsMovingFacultyWithAssignedClass() {
        rejectForOpenDossier(51706, "TR_RLKhoaDot_PhamVi", data -> {
            var faculty = find(RlKhoaDot.class, data.facultyRound());
            long replacement = insert("INSERT dbo.don_vi (ma) VALUES (?)", code());
            return () -> faculty.setKhoaId(replacement);
        });
    }

    @Test
    void rejectsMovingClassWithAssignedBallots() {
        rejectForOpenDossier(51707, "TR_RLLopDot_PhamVi", data -> {
            var root = find(RlLopDot.class, data.root());
            long destination = anotherFacultyRound(data.round());
            return () -> root.setKhoaDotId(destination);
        });
    }

    @Test
    void rejectsSameClassUnderTwoFacultiesInOneRound() {
        rejectForOpenDossier(51708, "TR_RLLopDot_PhamVi", data -> {
            long destination = anotherFacultyRound(data.round());
            long classroom = find(RlLopDot.class, data.root()).getLopId();
            var duplicate = new RlLopDot();
            duplicate.setKhoaDotId(destination);
            duplicate.setLopId(classroom);
            return () -> repo.persist(duplicate);
        });
    }

    @Test
    void rejectsChangingPublishedFacultyRoster() {
        rejectForOpenDossier(51709, "TR_RLKhoaDot_PhamVi", data -> {
            publish(data);
            var faculty = find(RlKhoaDot.class, data.facultyRound());
            return () -> faculty.setNgayGuiCtsv(TIME.plusDays(1));
        });
    }

    @Test
    void rejectsChangingPublishedClassRoster() {
        rejectForOpenDossier(51709, "TR_RLLopDot_PhamVi", data -> {
            publish(data);
            var root = find(RlLopDot.class, data.root());
            long advisor = insert("INSERT dbo.can_bo (ma_cb) VALUES (?)", code());
            return () -> root.setGvcnId(advisor);
        });
    }

    @Test
    void rejectsDeletingPublishedBallot() {
        // A newly published ballot is also frozen by V26. Either AFTER guard can run first.
        rejects(Map.of(51709, "TR_RLPhieu_PhamVi", 51716, "TR_RLPhieu_HoSo"), () -> {
            var data = DrlDossierFixture.create(jdbc);
            publish(data);
            var ballot = find(RlPhieu.class, data.first());
            return () -> repo.remove(ballot);
        });
    }

    @Test
    void rejectsClearingIndividualConfirmation() {
        rejectForOpenDossier(51710, "TR_RLPhieu_PhamVi", data -> {
            var ballot = confirmIndividual(data.first());
            return () -> {
                ballot.setXacNhanSv(false);
                ballot.setNgayXnSv(null);
            };
        });
    }

    @Test
    void rejectsSecondBallotForSameStudentAndSemester() {
        rejectForOpenDossier(51711, "TR_RLPhieu_PhamVi", data -> {
            var duplicate = new RlPhieu();
            duplicate.setLopDotId(DrlDossierFixture.anotherRoot(jdbc, data));
            duplicate.setSinhVienId(find(RlPhieu.class, data.first()).getSinhVienId());
            return () -> repo.persist(duplicate);
        });
    }

    @Test
    void rejectsDeletingScoreAfterClassAuditClose() {
        rejectForOpenDossier(51712, "TR_RLPhieuDiemCT_Diem", data -> {
            var existing = repo.persist(score(data.first(), data.criterion(), 1));
            jdbc.update("""
                    INSERT dbo.nhat_ky_thao_tac (su_kien_id, hanh_dong, loai_doi_tuong, doi_tuong_id)
                    VALUES (NEWID(), N'RL_CHOT_LOP', N'RLLopDot', CONVERT(nvarchar(128), ?))
                    """, data.root());
            return () -> repo.remove(existing);
        });
    }

    @Test
    void rejectsChangingConfirmedIndividualScore() {
        rejectForOpenDossier(51713, "TR_RLPhieuDiemCT_Diem", data -> {
            var existing = repo.persist(score(data.first(), data.criterion(), 1));
            confirmIndividual(data.first());
            return () -> existing.setDiemCn(BigDecimal.valueOf(2));
        });
    }

    @Test
    void rejectsScoreAboveCriterionMaximum() {
        rejectForOpenDossier(51714, "TR_RLPhieuDiemCT_Diem", data -> {
            var aboveMaximum = score(data.first(), data.criterion(), 101);
            return () -> repo.persist(aboveMaximum);
        });
    }

    @Test
    void rejectsTotalAboveGroupMaximum() {
        rejects(51715, "TR_RLPhieuDiemCT_Diem", () -> {
            long form = createFormWithTwoGroups();
            long firstCriterion = DrlFormFixture.criterionId(jdbc, form, 1, "SCORE-1");
            long secondCriterion = DrlFormFixture.criterionId(jdbc, form, 1, "SCORE-2");
            long facultyRound = anotherFacultyRound(pinForm(form));
            long classroom = insert("INSERT dbo.lop_sinh_hoat (ma) VALUES (?)", code());
            long root = insert("INSERT dbo.RLLopDot (KhoaDotID, LopID) VALUES (?, ?)", facultyRound, classroom);
            long student = insert("INSERT dbo.sinh_vien (mssv, lop_hien_tai_id) VALUES (?, ?)", code(), classroom);
            long ballot = insert("INSERT dbo.RLPhieu (LopDotID, SinhVienID) VALUES (?, ?)", root, student);
            repo.persist(score(ballot, firstCriterion, 4));

            var secondScore = score(ballot, secondCriterion, 4);
            return () -> repo.persist(secondScore);
        });
    }

    private record PinnedForm(long form, long group, long criterion) {}

    private void rejectForPinnedForm(String trigger, Function<PinnedForm, Runnable> arrange) {
        rejects(51704, trigger, () -> {
            long form = DrlFormFixture.call(jdbc, null, DrlFormFixture.createPayload(code())).id();
            long criterion = DrlFormFixture.criterionId(jdbc, form, 3, "ONE");
            long group = find(RlBieuMauCt.class, criterion).getNhomTieuChiId();
            pinForm(form);
            return arrange.apply(new PinnedForm(form, group, criterion));
        });
    }

    private void rejectForOpenDossier(int code, String trigger, Function<DrlDossierFixture.ClassData, Runnable> arrange) {
        rejects(code, trigger, () -> {
            var data = DrlDossierFixture.create(jdbc);
            assertThat(find(RlLopDot.class, data.root()).getNgayLapHoSo()).isNull();
            return arrange.apply(data);
        });
    }

    private void rejects(int code, String trigger, Supplier<Runnable> arrange) {
        rejects(Map.of(code, trigger), arrange);
    }

    private void rejects(Map<Integer, String> guards, Supplier<Runnable> arrange) {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            Runnable mutation = arrange.get();
            repo.flush();

            // IDENTITY inserts can reach SQL Server at persist(), while updates/deletes reach it at flush().
            Throwable error = catchThrowable(() -> {
                mutation.run();
                repo.flush();
            });
            assertThat(error).as("repository mutation rejected by %s", guards.values()).isNotNull();
            Throwable cause = error;
            while (cause != null && !(cause instanceof SQLServerException)) {
                cause = cause.getCause();
            }
            assertThat(cause).as("SQL Server exception for %s", guards.values()).isInstanceOf(SQLServerException.class);
            var sql = (SQLServerException) cause;
            assertThat(guards).as(sql.getMessage()).containsKey(sql.getErrorCode());
            String trigger = guards.get(sql.getErrorCode());
            var serverError = sql.getSQLServerError();
            assertThat(serverError.getProcedureName()).isIn(trigger, "dbo." + trigger);
            assertThat(serverError.getErrorMessage()).isNotBlank();
            System.out.printf("DRL_TRIGGER %d %s | %s%n",
                    sql.getErrorCode(), serverError.getProcedureName(), serverError.getErrorMessage());
        });
    }

    private void publish(DrlDossierFixture.ClassData data) {
        DrlDossierFixture.closeClass(jdbc, data.root());
        DrlDossierFixture.pair(jdbc, data.root());
        DrlDossierFixture.complete(jdbc, data.root());
        var round = find(RlDot.class, data.round());
        var faculty = find(RlKhoaDot.class, data.facultyRound());
        var root = find(RlLopDot.class, data.root());
        long user = insert("INSERT dbo.nguoi_dung (dia_chi_email) VALUES (?)", code() + "@example.invalid");

        faculty.setNgayGuiCtsv(TIME);
        root.setNgayGuiKhoa(TIME);
        root.setNguoiXnCtsvId(user);
        root.setNgayXnCtsv(TIME);
        round.setTrangThai((short) 1);
        repo.flush();
        jdbc.update("INSERT dbo.RLDotPhienBanKetQua (DotID) VALUES (?)", data.round());
        round.setPhienBanKetQuaCongBo(0L);
        round.setTrangThai((short) 2);
        repo.flush();
    }

    private RlPhieu confirmIndividual(long id) {
        var ballot = find(RlPhieu.class, id);
        ballot.setXacNhanSv(true);
        ballot.setNgayXnSv(TIME);
        return ballot;
    }

    private long anotherFacultyRound(long round) {
        long faculty = insert("INSERT dbo.don_vi (ma) VALUES (?)", code());
        return insert("INSERT dbo.RLKhoaDot (DotID, KhoaID) VALUES (?, ?)", round, faculty);
    }

    private long pinForm(long form) {
        long term = insert("INSERT dbo.hoc_ky (ma) VALUES (?)", code());
        return repo.persist(newRound(term, form)).getId();
    }

    private long legacyFormWithoutZeroRating() {
        // Recreate the legacy state that the migration marks sealed. The owner
        // can arrange it under the procedure's database user in this rollback-only test.
        jdbc.execute("EXECUTE AS USER = 'drl_form_executor'");
        try {
            long form = insert("""
                    INSERT dbo.RLBieuMau (MaBieuMau, SoPhienBan, TenBieuMau, DiemToiDa, DaNiemPhong)
                    VALUES (?, 1, N'Synthetic legacy V17 form', 100, 0)
                    """, code());
            jdbc.update("UPDATE dbo.RLBieuMau SET DaNiemPhong=1 WHERE ID=?", form);
            return form;
        } finally {
            jdbc.execute("REVERT");
        }
    }

    private long createFormWithTwoGroups() {
        return DrlFormFixture.call(jdbc, null, """
                {"formCode":"%s","title":"Synthetic V17 form","maxScore":"10","groups":[
                  {"displayOrder":1,"name":"First group","maxScore":"6","criteria":[
                    {"criterionCode":"SCORE-1","kind":"SCORING","displayOrder":1,"content":"First score","maxScore":"6"},
                    {"criterionCode":"SCORE-2","kind":"SCORING","displayOrder":2,"content":"Second score","maxScore":"6"}
                  ]},
                  {"displayOrder":2,"name":"Second group","maxScore":"4","criteria":[
                    {"criterionCode":"OTHER","kind":"SCORING","displayOrder":1,"content":"Other score","maxScore":"4"}
                  ]}
                ],"ratingThresholds":[{"minScore":"0","label":"Test"}]}
                """.formatted(code())).id();
    }

    private RlDot newRound(long term, long form) {
        String code = code();
        var round = new RlDot();
        round.setMaDot(code);
        round.setTenDot(code);
        round.setHocKyId(term);
        round.setBieuMauId(form);
        round.setBatDauSv(TIME);
        round.setKetThucSv(TIME.plusDays(1));
        round.setBatDauLop(TIME.plusDays(2));
        round.setKetThucLop(TIME.plusDays(3));
        round.setBatDauKhoa(TIME.plusDays(4));
        round.setKetThucKhoa(TIME.plusDays(5));
        return round;
    }

    private static RlPhieuDiemCt score(long ballot, long criterion, int value) {
        var score = new RlPhieuDiemCt();
        score.setPhieuId(ballot);
        score.setBieuMauCtId(criterion);
        score.setDiemCn(BigDecimal.valueOf(value));
        return score;
    }

    private <T extends DrlEntity> T find(Class<T> type, long id) {
        return repo.find(type, id).orElseThrow();
    }

    private long insert(String sql, Object... args) {
        return DrlDossierFixture.insert(jdbc, sql, args);
    }

    private static String code() {
        return "D26-" + UUID.randomUUID();
    }
}
