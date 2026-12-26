package pbl6.ctsv.drl.service.adjustment;

import java.util.Map;
import pbl6.ctsv.drl.authz.DrlContextualRoleContributor;
import pbl6.ctsv.drl.repository.publication.DrlPublicationRepository;
import pbl6.ctsv.drl.service.publication.DrlPublicationService;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import pbl6.ctsv.drl.fixture.DrlSqlTestSupport;
import pbl6.ctsv.drl.repository.adjustment.DrlAdjustmentRepository;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.repository.review.DrlReviewRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.service.dossier.DrlDossierFilePolicy;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.drl.service.adjustment.DrlAdjustmentService.Command;
import pbl6.ctsv.drl.service.adjustment.DrlAdjustmentService.Target;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shared.files.PrivateFileStorage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.*;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

@Tag("drl-sql")
class DrlAdjustmentServiceSqlIT {
    private static JdbcTemplate jdbc;
    private static JdbcTransactionManager manager;
    private final FoundationAuthzPort authz = mock(FoundationAuthzPort.class);
    private final StudentReferenceSource students = mock(StudentReferenceSource.class);

    @BeforeAll
    static void migrate() throws Exception {
        var source = DrlTestDatabase.migrateFresh();
        jdbc = new JdbcTemplate(source);
        manager = new JdbcTransactionManager(source);
    }

    private DrlAdjustmentService service(DrlAdjustmentRepository store) {
        var files = new ManagedFiles(jdbc, new StaticListableBeanFactory().getBeanProvider(PrivateFileStorage.class), manager);
        return new DrlAdjustmentService(store, new DrlReviewRepository(jdbc), new DrlClassRepository(jdbc),
                new DrlFormRepository(jdbc), authz, students, files, manager);
    }

    private record Fixture(Target target, long actor, long file, long second) {}

    private final DrlContextualRoleContributor roles = spy(new DrlContextualRoleContributor(
            jdbc.getDataSource(), java.time.Clock.systemUTC()));

    private DrlPublicationService publication() {
        return new DrlPublicationService(new DrlPublicationRepository(jdbc), new DrlReviewRepository(jdbc),
                authz, students, manager, roles);
    }

    private void ready(Fixture f) {
        when(authz.checkManagement(f.actor(), DRL, "drl.round.approve"))
                .thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
        jdbc.update("UPDATE dbo.RLKhoaDot SET NgayGuiCTSV=TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00') WHERE DotID=?",
                f.target().round());
    }

    @Test
    void publicationRequiresFacultyAndUsesLatestRevisionWithoutInvalidatingReplay() {
        var f = new TransactionTemplate(manager).execute(status -> fixture());
        var publish = publication();
        long round = f.target().round();
        when(authz.checkManagement(f.actor(), DRL, "drl.round.read"))
                .thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
        assertThat(publish.progress(f.actor(), round).allowedActions()).isEmpty();
        assertThatThrownBy(() -> publish.publish(f.actor(), round))
                .isInstanceOfSatisfying(DrlProblem.class, problem -> assertThat(problem.status().value()).isEqualTo(403));
        when(authz.checkManagement(f.actor(), DRL, "drl.round.approve"))
                .thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
        assertThatThrownBy(() -> publish.publish(f.actor(), round))
                .isInstanceOfSatisfying(DrlProblem.class, problem -> assertThat(problem.status().value()).isEqualTo(409));
        ready(f);
        assertThat(publish.progress(f.actor(), round).allowedActions()).containsExactly("publish");
        var adjust = service(new DrlAdjustmentRepository(jdbc));
        var command = new Command("80", "Điều chỉnh trước công bố", f.file(), false, UUID.randomUUID());
        adjust.save(f.actor(), f.target(), command);
        assertThat(publish.publish(f.actor(), round).resultRevision()).isEqualTo("1");
        assertThat(publish.progress(f.actor(), round).published()).isTrue();
        verify(roles).invalidateAfterCommit();
        verify(roles).invalidate();
        assertThat(adjust.detail(f.actor(), f.target()).finalScore()).isEqualTo("80.0");
        assertThat(adjust.save(f.actor(), f.target(), command).replayed()).isTrue();
        assertThatThrownBy(() -> adjust.save(f.actor(), f.target(),
                new Command("80", "Đính chính muộn", f.file(), true, UUID.randomUUID()))).isInstanceOf(DrlProblem.class);
        assertThatThrownBy(() -> publish.publish(f.actor(), round)).isInstanceOf(DrlProblem.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLKetQuaSV WHERE DotID=? AND DaCongBo=1",
                Integer.class, round)).isEqualTo(2);
    }

    @Test
    void publicationRollsBackAuditAndRechecksRevocationAfterLock() {
        var f = new TransactionTemplate(manager).execute(status -> fixture());
        ready(f);
        var repository = spy(new DrlPublicationRepository(jdbc));
        var publisher = new DrlPublicationService(repository, new DrlReviewRepository(jdbc), authz, students, manager, roles);
        long round = f.target().round();
        when(authz.checkManagement(f.actor(), DRL, "drl.round.approve"))
                .thenReturn(FoundationAuthzPort.AuthorizationDecision.allow(),
                        FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
        assertThatThrownBy(() -> publisher.publish(f.actor(), round))
                .isInstanceOfSatisfying(DrlProblem.class, p -> assertThat(p.status().value()).isEqualTo(403));
        verify(repository).lock(round);
        when(authz.checkManagement(f.actor(), DRL, "drl.round.approve"))
                .thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
        doAnswer(call -> {
            call.callRealMethod();
            throw new IllegalStateException("SIMULATED after publication audit");
        }).when(repository).publish(round, f.actor(), 0L);
        assertThatThrownBy(() -> publisher.publish(f.actor(), round)).isInstanceOf(IllegalStateException.class);
        assertThat(publisher.progress(f.actor(), round).allowedActions()).containsExactly("publish");
        assertThat(publicationAudits(f)).isZero();
        verifyNoInteractions(roles);
    }

    private int publicationAudits(Fixture f) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE nguoi_dung_id=? AND hanh_dong='RL_CONG_BO'
                """, Integer.class, f.actor());
    }

    @Test
    void twoPublishersCommitOnlyOnce() throws Exception {
        race(true, true, false);
    }

    @Test
    void committedPublicationRejectsWaitingAdjustment() throws Exception {
        race(true, false, false);
    }

    @Test
    void rolledBackPublicationAllowsWaitingAdjustment() throws Exception {
        race(true, false, true);
    }

    @Test
    void publicationIncludesCommittedAdjustment() throws Exception {
        race(false, true, false);
    }

    @Test
    void publicationExcludesRolledBackAdjustment() throws Exception {
        race(false, true, true);
    }

    private void race(boolean publishFirst, boolean publishSecond, boolean rollback) throws Exception {
        var tx = new TransactionTemplate(manager);
        var f = tx.execute(status -> fixture());
        ready(f);
        var publisher = publication();
        var adjust = service(new DrlAdjustmentRepository(jdbc));
        long round = f.target().round();
        var command = new Command("55", "Cạnh tranh công bố", f.file(), false, UUID.randomUUID());
        var owner = new CompletableFuture<Integer>();
        var waiter = new CompletableFuture<Integer>();
        var release = new CompletableFuture<Void>();
        try (var workers = Executors.newFixedThreadPool(2)) {
            var one = workers.submit(() -> tx.executeWithoutResult(status -> {
                if (publishFirst) {
                    publisher.publish(f.actor(), round);
                } else {
                    adjust.save(f.actor(), f.target(), command);
                }
                if (rollback) {
                    status.setRollbackOnly();
                }
                owner.complete(jdbc.queryForObject("SELECT @@SPID", Integer.class));
                release.orTimeout(20, TimeUnit.SECONDS).join();
            }));
            try {
                int holder = owner.get(15, TimeUnit.SECONDS);
                var two = workers.submit(() -> tx.executeWithoutResult(status -> {
                    waiter.complete(jdbc.queryForObject("SELECT @@SPID", Integer.class));
                    if (publishSecond) {
                        publisher.publish(f.actor(), round);
                    } else {
                        adjust.save(f.actor(), f.target(), command);
                    }
                }));
                DrlSqlTestSupport.awaitSqlBlock(jdbc, waiter.get(10, TimeUnit.SECONDS), holder);
                release.complete(null);
                one.get(10, TimeUnit.SECONDS);
                if (publishFirst && !rollback) {
                    assertThatThrownBy(() -> two.get(10, TimeUnit.SECONDS)).cause()
                            .isInstanceOfSatisfying(DrlProblem.class, p -> assertThat(p.status().value()).isEqualTo(409));
                } else {
                    two.get(10, TimeUnit.SECONDS);
                }
            } finally {
                release.complete(null);
            }
        }
        boolean published = publishSecond || !rollback;
        boolean adjusted = publishFirst ? rollback : !rollback;
        assertThat(publicationAudits(f)).isEqualTo(published ? 1 : 0);
        verify(roles, times(published ? 1 : 0)).invalidate();
        assertThat(publisher.progress(f.actor(), round).published()).isEqualTo(published);
        assertThat(adjust.detail(f.actor(), f.target()).officeTotal()).isEqualTo(adjusted ? "55.0" : null);
        if (published) {
            assertThat(jdbc.queryForObject("SELECT PhienBanKetQuaCongBo FROM dbo.RLDot WHERE ID=?", Long.class, round))
                    .isEqualTo(adjusted ? 1L : 0L);
        }
    }

    @Test
    void approvalOnlyCannotDiscoverRoundsBeforeFirstFacultySignature() {
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            status.setRollbackOnly();
            var data = DrlDossierFixture.createWithRevision(jdbc);
            long round = data.round();
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", round);
            when(authz.checkManagement(11L, DRL, "drl.round.approve"))
                    .thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
            var publisher = publication();
            assertThatThrownBy(() -> publisher.progress(11, round))
                    .isInstanceOfSatisfying(DrlProblem.class, p -> assertThat(p.status().value()).isEqualTo(404));
            assertThatThrownBy(() -> publisher.classes(11, round, 0, 20))
                    .isInstanceOfSatisfying(DrlProblem.class, p -> assertThat(p.status().value()).isEqualTo(404));
            when(authz.checkManagement(11L, DRL, "drl.round.read"))
                    .thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
            var progress = publisher.progress(11, round);
            assertThat(progress.confirmedCount()).isZero();
            assertThat(progress.allowedActions()).isEmpty();
            assertThatThrownBy(() -> publisher.classes(11, Long.MAX_VALUE, 0, 20))
                    .isInstanceOfSatisfying(DrlProblem.class, p -> assertThat(p.status().value()).isEqualTo(404));
        });
    }

    @Test
    void lookupUsesSignedClassScopeAndCountsEachBallotOnceEvenWhenRestoredToZero() {
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            status.setRollbackOnly();
            var unsigned = fixture(false);
            var f = fixture();
            long round = f.target().round();
            var service = service(new DrlAdjustmentRepository(jdbc));
            long first = jdbc.queryForObject("SELECT SinhVienID FROM dbo.RLPhieu WHERE ID=?", Long.class, f.target().ballot());
            when(students.studentIdentities(anySet())).thenAnswer(call ->
                    call.<java.util.Set<Long>>getArgument(0).stream().collect(java.util.stream.Collectors.toMap(
                            id -> id, id -> new StudentReferenceSource.StudentIdentity(id,
                                id == first ? "0001" : "00012", "Đặng An", null))));
            when(students.classIdentities(anySet())).thenAnswer(call ->
                    call.<java.util.Set<Long>>getArgument(0).stream().collect(java.util.stream.Collectors.toMap(
                            id -> id, id -> new StudentReferenceSource.TrainingClass(id, "A1", "Lớp A1"))));
            when(students.unitIdentities(anySet())).thenAnswer(call ->
                    call.<java.util.Set<Long>>getArgument(0).stream().collect(java.util.stream.Collectors.toMap(
                            id -> id, id -> new StudentReferenceSource.ManagingUnit(id, "K", "Khoa"))));
            var exact = new DrlAdjustmentService.Filter("0001", null, -1L, true);
            long deputy = -99L;
            when(authz.checkManagement(deputy, DRL, "drl.round.approve"))
                    .thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
            var confirmed = service.lookup(deputy, round, exact, 0, 1);
            assertThat(confirmed.items().getFirst().allowedActions()).isEmpty();
            assertThat(publication().classes(deputy, round, 0, 20).meta().get("faculties").toString())
                    .contains("facultyName=Khoa", "facultyRoundId=");
            assertThatThrownBy(() -> service.requirePermission(deputy, true)).isInstanceOf(DrlProblem.class);
            jdbc.update("UPDATE dbo.RLLopDot SET NgayXNCTSV=NULL,NguoiXNCTSVID=NULL WHERE ID=?", f.target().root());
            assertThat(service.lookup(deputy, round, exact, 0, 1).items()).hasSize(1);
            long hiddenRound = unsigned.target().round();
            assertThatThrownBy(() -> service.lookup(deputy, hiddenRound, exact, 0, 1))
                    .isInstanceOfSatisfying(DrlProblem.class, problem -> assertThat(problem.status().value()).isEqualTo(404));
            when(authz.checkManagement(deputy, DRL, "drl.round.read"))
                    .thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
            var hidden = service.lookup(deputy, hiddenRound, exact, 0, 1);
            assertThat(hidden.items()).isEmpty();
            assertThat(hidden.meta().classes()).isEmpty();
            assertThat(hidden.meta().eligibleCount()).isZero();
            assertThat(hidden.meta().adjustedCount()).isZero();
            assertThat(service.lookup(unsigned.actor(), hiddenRound, exact, 0, 1).items()).isEmpty();
            jdbc.update("UPDATE dbo.RLLopDot SET NgayXNCTSV=SYSDATETIMEOFFSET(),NguoiXNCTSVID=? WHERE ID=?",
                    f.actor(), f.target().root());
            var page = service.lookup(f.actor(), round, exact, 0, 1);
            assertThat(page.items().getFirst().studentCode()).isEqualTo("0001");
            assertThat(page.page().totalElements()).isGreaterThan(1);
            assertThat(page.meta().adjustedCount()).isZero();
            assertThat(service.lookup(f.actor(), round, new DrlAdjustmentService.Filter(null, null, -1L, null),
                    0, 20).items()).isEmpty();
            service.save(f.actor(), f.target(), new Command("80", "Tăng", f.file(), false, UUID.randomUUID()));
            service.save(f.actor(), f.target(), new Command("0", "Giảm", f.file(), false, UUID.randomUUID()));
            var scope = page.meta().classes().getFirst();
            var adjusted = new DrlAdjustmentService.Filter("", Long.valueOf(scope.facultyRoundId()), f.target().root(), true);
            var result = service.lookup(f.actor(), round, adjusted, 0, 20);
            assertThat(result.meta().adjustedCount()).isOne();
            assertThat(result.items()).singleElement().satisfies(item -> assertThat(item.officeTotal()).isEqualTo("0.0"));
            assertThat(service.lookup(f.actor(), round, new DrlAdjustmentService.Filter("dang an", null, null, null),
                    1, 1).items()).hasSize(1);
            assertThat(result.meta().published()).isFalse();
            ready(f);
            publication().publish(f.actor(), round);
            var official = service.lookup(f.actor(), round, adjusted, 0, 20);
            assertThat(official.meta().published()).isTrue();
            assertThat(official.items()).singleElement().satisfies(item -> {
                assertThat(item.published()).isTrue();
                assertThat(item.allowedActions()).isEmpty();
                assertThat(item.finalScore()).isEqualTo("0.0");
            });
            assertThat(service.lookup(f.actor(), round, adjusted, 1, 20).meta().published()).isTrue();
        });
    }

    private Fixture fixture() {
        return fixture(true);
    }

    private Fixture fixture(boolean signed) {
        var data = DrlDossierFixture.createWithRevision(jdbc);
        long actor = insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES(N'DRL115')");
        when(authz.checkManagement(actor, DRL, "drl.record.adjust"))
                .thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
        long student = jdbc.queryForObject("SELECT SinhVienID FROM dbo.RLPhieu WHERE ID=?", Long.class, data.first());
        when(students.studentIdentities(anySet())).thenReturn(Map.of(student,
                new StudentReferenceSource.StudentIdentity(student, "TEST", "Sinh viên", null)));
        jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", data.round());
        DrlDossierFixture.closeClass(jdbc, data.root());
        DrlDossierFixture.pair(jdbc, data.root());
        DrlDossierFixture.complete(jdbc, data.root());
        if (signed) jdbc.update("""
                UPDATE dbo.RLLopDot SET NgayGuiKhoa=TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'),
                    NgayKhoaKy=TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'),
                    NgayXNCTSV=TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'),NguoiXNCTSVID=? WHERE ID=?
                """, actor, data.root());
        long file = insert(jdbc, """
                INSERT dbo.tep_dinh_kem(ten_tep,kieu_noi_dung,trang_thai_luu_tru,sha256,pham_vi_hien_thi,
                    nguoi_so_huu_id,kieu_phan_phoi,loai_tai_nguyen)
                VALUES (N'request.pdf',N'application/pdf',N'available',?,N'module:drl',?,N'authenticated',N'raw')
                """, DrlDossierFixture.HASH, actor);
        return new Fixture(new Target(data.round(), data.root(), data.first()), actor, file, data.second());
    }

    @Test
    void changeCorrectAndRestoreZeroLeaveReviewAndOriginalScoresIntact() {
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            status.setRollbackOnly();
            var f = fixture();
            var store = new DrlAdjustmentRepository(jdbc);
            var service = service(store);
            var reviews = new DrlReviewRepository(jdbc);
            var original = reviews.require(f.target().round(), f.target().root());
            var first = new Command("79.96", "Đổi điểm", f.file(), false, UUID.randomUUID());
            var saved = service.save(f.actor(), f.target(), first);
            assertThat(saved.replayed()).isFalse();
            assertThat(saved.entry().finalScore()).isEqualTo("80.0");
            var correction = new Command("80", "Đính chính", f.file(), true, UUID.randomUUID());
            assertThat(service.save(f.actor(), f.target(), correction).entry().adjustmentNumber()).isEqualTo(2);
            var zero = new Command("0", "Khôi phục", f.file(), false, UUID.randomUUID());
            assertThat(service.save(f.actor(), f.target(), zero).entry().adjustmentNumber()).isEqualTo(3);
            var replay = service.save(f.actor(), f.target(), first);
            assertThat(replay.replayed()).isTrue();
            assertThat(replay.entry()).isEqualTo(saved.entry());
            var detail = service.detail(f.actor(), f.target());
            assertThat(detail.officeTotal()).isEqualTo("0.0");
            assertThat(detail.lockedClassTotal()).isEqualTo("0.0");
            assertThat(service.history(f.actor(), f.target(), 0, 2).page().totalElements()).isEqualTo(3);
            assertThat(reviews.require(f.target().round(), f.target().root())).isEqualTo(original);
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE nguoi_dung_id=?
                    AND hanh_dong IN ('DIEU_CHINH_DIEM','DINH_CHINH_DIEM')
                    """, Integer.class, f.actor())).isEqualTo(3);
            var second = new Target(f.target().round(), f.target().root(), f.second());
            assertThat(service.save(f.actor(), second, new Command("5", "Cùng lớp", f.file(), false, UUID.randomUUID()))
                    .entry().adjustmentNumber()).isOne();
        });
    }

    @Test
    void readOnlyReviewCanInspectHistoryButCannotAdjustOrUseTheSharedFileRoute() {
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            status.setRollbackOnly();
            var f = fixture();
            var service = service(new DrlAdjustmentRepository(jdbc));
            var change = new Command("45", "Đề nghị", f.file(), false, UUID.randomUUID());
            service.save(f.actor(), f.target(), change);
            var files = new ManagedFiles(jdbc, new StaticListableBeanFactory().getBeanProvider(PrivateFileStorage.class), manager);
            var policy = new DrlDossierFilePolicy(new DrlClassRepository(jdbc), new DrlDossierRepository(jdbc),
                    new ManagedDocuments(jdbc, files), authz, mock(StaffReferenceSource.class));
            assertThat(policy.canRead(f.file(), new FoundationAccess.Identity(f.actor(), null, null))).isFalse();
            when(authz.checkManagement(f.actor(), DRL, "drl.record.adjust")).thenReturn(
                    FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
            when(authz.checkManagement(f.actor(), DRL, "drl.record.review")).thenReturn(
                    FoundationAuthzPort.AuthorizationDecision.allow());
            assertThat(service.detail(f.actor(), f.target()).allowedActions()).isEmpty();
            assertThat(service.history(f.actor(), f.target(), 0, 20).items()).hasSize(1);
            assertThatThrownBy(() -> service.save(f.actor(), f.target(), change))
                    .isInstanceOfSatisfying(DrlProblem.class, p -> assertThat(p.status().value()).isEqualTo(403));
        });
    }

    @Test
    void failureAfterAuditRollsBackRevisionHistoryAndAuditTogether() {
        var f = new TransactionTemplate(manager).execute(status -> fixture());
        var repository = spy(new DrlAdjustmentRepository(jdbc));
        doAnswer(call -> {
            call.callRealMethod();
            throw new IllegalStateException("SIMULATED post-audit failure");
        }).when(repository).append(anyLong(), any());
        var service = service(repository);
        var change = new Command("65", "Đề nghị", f.file(), false, UUID.randomUUID());
        assertThatThrownBy(() -> service.save(f.actor(), f.target(), change))
                .isInstanceOf(IllegalStateException.class).hasMessage("SIMULATED post-audit failure");
        assertThat(repository.historyCount(f.target().ballot())).isZero();
        assertThat(jdbc.queryForObject("SELECT PhienBanKetQua FROM dbo.RLDotPhienBanKetQua WHERE DotID=?",
                Long.class, f.target().round())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE nguoi_dung_id=?",
                Integer.class, f.actor())).isZero();
    }

    private enum WaitPoint { FILE, REPLAY_FILE, REVISION }

    @ParameterizedTest
    @EnumSource(WaitPoint.class)
    void revocationWhileWaitingPreventsCommitOrReplay(WaitPoint point) throws Exception {
        var tx = new TransactionTemplate(manager);
        var f = tx.execute(status -> fixture());
        var repository = new DrlAdjustmentRepository(jdbc);
        var service = service(repository);
        var change = new Command("55", "Đề nghị", f.file(), false, UUID.randomUUID());
        var revoked = new AtomicBoolean();
        when(authz.checkManagement(f.actor(), DRL, "drl.record.adjust")).thenAnswer(call -> revoked.get()
                ? FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_REVOKED_OR_CHANGED)
                : FoundationAuthzPort.AuthorizationDecision.allow());
        if (point == WaitPoint.REPLAY_FILE) {
            service.save(f.actor(), f.target(), change);
        }

        var waiter = new CompletableFuture<Integer>();
        try (var worker = Executors.newSingleThreadExecutor()) {
            var holder = manager.getTransaction(null);
            Future<?> saving;
            try {
                int owner = point == WaitPoint.REVISION
                        ? jdbc.queryForObject("SELECT @@SPID FROM dbo.RLDotPhienBanKetQua WITH(UPDLOCK,HOLDLOCK) WHERE DotID=?",
                                Integer.class, f.target().round())
                        : jdbc.queryForObject("SELECT @@SPID FROM dbo.tep_dinh_kem WITH(UPDLOCK,HOLDLOCK) WHERE id=?",
                                Integer.class, f.file());
                saving = worker.submit(() -> tx.execute(status -> {
                    waiter.complete(jdbc.queryForObject("SELECT @@SPID", Integer.class));
                    return service.save(f.actor(), f.target(), change);
                }));
                DrlSqlTestSupport.awaitSqlBlock(jdbc, waiter.get(10, TimeUnit.SECONDS), owner);
                revoked.set(true);
            } finally {
                manager.rollback(holder);
            }
            assertThatThrownBy(() -> saving.get(10, TimeUnit.SECONDS)).cause()
                    .isInstanceOfSatisfying(DrlProblem.class, problem -> {
                        assertThat(problem.status().value()).isEqualTo(403);
                        assertThat(problem.errorCode()).isEqualTo("PERMISSION_REVOKED_OR_CHANGED");
                        assertThat(problem.authzAction()).isEqualTo("RELOAD_CAPABILITIES");
                    });
        }
        int expected = point == WaitPoint.REPLAY_FILE ? 1 : 0;
        assertThat(repository.historyCount(f.target().ballot())).isEqualTo(expected);
        assertThat(jdbc.queryForObject("SELECT PhienBanKetQua FROM dbo.RLDotPhienBanKetQua WHERE DotID=?",
                Long.class, f.target().round())).isEqualTo(expected);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE nguoi_dung_id=? AND hanh_dong='DIEU_CHINH_DIEM'
                """, Integer.class, f.actor())).isEqualTo(expected);
    }

    @Test
    void twoClassesCompetingForAnUnboundFileSerializeAtTheFileLock() throws Exception {
        var tx = new TransactionTemplate(manager);
        var first = tx.execute(status -> fixture());
        var other = tx.execute(status -> fixture());
        var service = service(new DrlAdjustmentRepository(jdbc));
        var owner = new CompletableFuture<Integer>();
        var waiter = new CompletableFuture<Integer>();
        var release = new CompletableFuture<Void>();
        try (var workers = Executors.newFixedThreadPool(2)) {
            var one = workers.submit(() -> tx.execute(status -> {
                var result = service.save(first.actor(), first.target(),
                        new Command("55", "Lớp thứ nhất", first.file(), false, UUID.randomUUID()));
                owner.complete(jdbc.queryForObject("SELECT @@SPID", Integer.class));
                release.orTimeout(15, TimeUnit.SECONDS).join();
                return result;
            }));
            try {
                int holder = owner.get(12, TimeUnit.SECONDS);
                var two = workers.submit(() -> tx.execute(status -> {
                    waiter.complete(jdbc.queryForObject("SELECT @@SPID", Integer.class));
                    return service.save(first.actor(), other.target(),
                            new Command("56", "Lớp thứ hai", first.file(), false, UUID.randomUUID()));
                }));
                DrlSqlTestSupport.awaitSqlBlock(jdbc, waiter.get(10, TimeUnit.SECONDS), holder);
                release.complete(null);
                assertThat(one.get(10, TimeUnit.SECONDS).replayed()).isFalse();
                assertThatThrownBy(() -> two.get(10, TimeUnit.SECONDS)).cause()
                        .isInstanceOfSatisfying(DrlProblem.class, p ->
                                assertThat(p.errorCode()).isEqualTo("DRL_SUPPORTING_DOCUMENT_SCOPE_CONFLICT"));
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLDieuChinhDiem WHERE TepToTrinhID=?",
                        Integer.class, first.file())).isOne();
            } finally {
                release.complete(null);
            }
        }
    }

    @Test
    void changedPayloadAndRevokedPermissionCannotReplay() {
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            status.setRollbackOnly();
            var f = fixture();
            var service = service(new DrlAdjustmentRepository(jdbc));
            var first = new Command("60", "Lý do", f.file(), false, UUID.randomUUID());
            service.save(f.actor(), f.target(), first);
            var changed = new Command("61", first.reason(), f.file(), false, first.key());
            assertThatThrownBy(() -> service.save(f.actor(), f.target(), changed))
                    .isInstanceOfSatisfying(DrlProblem.class, p -> assertThat(p.errorCode()).isEqualTo("IDEMPOTENCY_KEY_REUSED"));
            when(authz.checkManagement(f.actor(), DRL, "drl.record.adjust")).thenReturn(
                    FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
            assertThatThrownBy(() -> service.save(f.actor(), f.target(), first))
                    .isInstanceOfSatisfying(DrlProblem.class, p -> assertThat(p.status().value()).isEqualTo(403));
        });
    }
}
