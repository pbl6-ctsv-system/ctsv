package pbl6.ctsv.drl.dossier;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.dto.dossier.DrlDossierCommands.AttendanceChange;
import pbl6.ctsv.drl.dto.dossier.DrlDossierCommands.AttendanceStatus;
import pbl6.ctsv.drl.dto.dossier.DrlDossierCommands.Field;
import pbl6.ctsv.drl.dto.dossier.DrlDossierCommands.MeetingPatch;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.service.dossier.DrlDossierService;
import pbl6.ctsv.drl.service.dossier.pdf.DrlDossierPdfRenderer;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StaffReferenceSource.FacultyPosition;
import pbl6.ctsv.foundation.api.StaffReferenceSource.Staff;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterIdentity;
import pbl6.ctsv.foundation.api.StudentReferenceSource.StudentIdentity;
import pbl6.ctsv.foundation.api.StudentReferenceSource.TrainingClass;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.files.FileProblem;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shared.files.PrivateFileStorage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;

/** SQL/TX/audit/PDF and Shared metadata REAL; Foundation ports MOCK, private storage STUB. */
@Tag("drl-sql")
class DrlDossierServiceSqlIT {
    private static DataSource source;
    private static JdbcTemplate jdbc;
    private static JdbcTransactionManager manager;

    @BeforeAll
    static void start() throws Exception {
        source = DrlTestDatabase.migrateFresh();
        jdbc = new JdbcTemplate(source);
        manager = new JdbcTransactionManager(source);
    }

    @Test
    void repeatingTheSameMeetingTimeAtNanosecondPrecisionDoesNotAuditAnotherChange() {
        var f = fixture(false);
        var start = Instant.parse("2026-12-21T07:00:00.123456789Z");
        var patch = new MeetingPatch(new Field<>(true, start), new Field<>(false, null),
                new Field<>(false, null), new Field<>(false, null), new Field<>(false, null));
        f.service().saveMeeting(f.actor(), f.root(), () -> patch);
        f.service().saveMeeting(f.actor(), f.root(), () -> patch);
        assertThat(f.service().meeting(f.actor(), f.root()).meeting().startedAt())
                .isEqualTo("2026-12-21T07:00:00.1234567Z");
        assertThat(audit(f.root(), "DRL_MEETING_SAVED")).isOne();
    }

    @Test
    void anAuditForeignKeyFailureRollsBackTheWholeMeetingOrAttendancePatch() {
        var f = fixture(false);
        var invalidActor = new UserIdentity(-1, f.actor().studentId(), null);
        assertThatThrownBy(() -> f.service().saveMeeting(invalidActor, f.root(), () -> location("Not committed")))
                .isInstanceOf(RuntimeException.class);
        assertThat(jdbc.queryForObject("SELECT DiaDiem FROM dbo.RLHopLop WHERE LopDotID=?", String.class, f.root())).isNull();
        assertThatThrownBy(() -> f.service().saveAttendance(invalidActor, f.root(), () -> List.of(
                new AttendanceChange(f.first(), AttendanceStatus.UNEXCUSED_ABSENCE),
                new AttendanceChange(f.second(), AttendanceStatus.PRESENT)))).isInstanceOf(RuntimeException.class);
        assertThat(jdbc.queryForList("SELECT ThamDuHop FROM dbo.RLPhieu WHERE LopDotID=? ORDER BY ID",
                Integer.class, f.root())).containsExactly(0, 1);
        assertThat(audit(f.root(), "DRL_MEETING_SAVED")).isZero();
        assertThat(audit(f.root(), "DRL_ATTENDANCE_SAVED")).isZero();
    }

    @Test
    void createsTheOriginalPairWithFiveSlotsAndReplaysWithoutAnotherUpload() throws Exception {
        var f = fixture(true);
        var result = f.service().generate(f.actor(), f.root(), () -> {});
        assertThat(result.created()).isTrue();
        assertThat(result.dossier().documents()).hasSize(2);
        assertThat(result.dossier().documents().stream().mapToInt(document -> document.signingSlots().size()).sum()).isEqualTo(5);
        assertThat(f.storage().uploads.get()).isEqualTo(2);
        assertComplete(f);
        var replay = f.service().generate(f.actor(), f.root(), () -> {});
        assertThat(replay.created()).isFalse();
        assertThat(replay.dossier().documents()).isEqualTo(result.dossier().documents());
        assertThat(f.storage().uploads.get()).isEqualTo(2);
        for (var document : result.dossier().documents()) {
            var bytes = f.files().read(Long.parseLong(document.file().fileId()));
            assertThat(bytes.sha256()).isEqualTo(document.file().sha256());
            try (var pdf = Loader.loadPDF(bytes.bytes())) {
                String text = new PDFTextStripper().getText(pdf);
                assertThat(text).contains("00001", "00002").doesNotContain("91,1");
                if (document.documentType().equals("BANG_TONG_HOP")) {
                    assertThat(text).contains("Lớp đào tạo đã chụp").doesNotContain("Lớp hiện tại sai");
                }
            }
        }
        rejects("DRL_DOSSIER_STATE_CONFLICT",
                () -> f.service().saveMeeting(f.actor(), f.root(), () -> location("Locked")));
    }

    @Test
    void aSecondFileFailureKeepsTheClassLockedButTheMeetingEditableAndAllowsANewAttempt() {
        var f = fixture(true);
        f.storage().failUpload = 2;
        rejects("STORAGE_UNAVAILABLE", () -> f.service().generate(f.actor(), f.root(), () -> {}));
        assertUncreated(f);
        assertThat(audit(f.root(), "DRL_DOSSIER_PREPARED")).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.luot_tai_tep WHERE nguoi_dung_id=? AND trang_thai='unknown'",
                Integer.class, f.actor().userId())).isOne();
        f.service().saveMeeting(f.actor(), f.root(), () -> location("Corrected room"));
        f.storage().failUpload = 0;
        assertThat(f.service().generate(f.actor(), f.root(), () -> {}).created()).isTrue();
        assertThat(f.storage().uploads.get()).isEqualTo(4);
        assertThat(audit(f.root(), "DRL_DOSSIER_PREPARED")).isEqualTo(2);
        assertComplete(f);
    }

    @Test
    void aRealMeetingCommitDuringUploadMakesTheOldSnapshotIneligible() {
        var f = fixture(true);
        f.storage().onFirstUpload = () -> f.service().saveMeeting(f.actor(), f.root(), () -> location("Concurrent room"));
        rejects("DRL_DOSSIER_STATE_CONFLICT", () -> f.service().generate(f.actor(), f.root(), () -> {}));
        assertUncreated(f);
        assertThat(jdbc.queryForObject("SELECT DiaDiem FROM dbo.RLHopLop WHERE LopDotID=?", String.class, f.root()))
                .isEqualTo("Concurrent room");
        assertThat(f.service().generate(f.actor(), f.root(), () -> {}).created()).isTrue();
        assertComplete(f);
    }

    @Test
    void revocationAfterSharedInsertsRollsBackTheVersionsAndSlotsAsWellAsTheClassLinks() {
        var f = fixture(true);
        when(f.access().checkDynamic(any(), any(), anyString())).thenAnswer(call -> {
            boolean inserted = call.<String>getArgument(2).equals("drl.class.manage")
                    && jdbc.queryForObject("SELECT COUNT(*) FROM dbo.phien_ban_van_ban WHERE ma_tham_chieu_nghiep_vu=?",
                    Integer.class, "DRL:CLASS_ROUND:" + f.root()) > 0;
            return inserted ? AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED) : AuthorizationDecision.allow();
        });
        rejects("PERMISSION_REVOKED_OR_CHANGED", () -> f.service().generate(f.actor(), f.root(), () -> {}));
        assertUncreated(f);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.phien_ban_van_ban WHERE ma_tham_chieu_nghiep_vu=?",
                Integer.class, "DRL:CLASS_ROUND:" + f.root())).isZero();
        assertThat(f.storage().uploads.get()).isEqualTo(2);
        when(f.access().checkDynamic(any(), any(), anyString())).thenReturn(AuthorizationDecision.allow());
        assertThat(f.service().generate(f.actor(), f.root(), () -> {}).created()).isTrue();
        assertComplete(f);
    }

    @Test
    @Timeout(40)
    void twoIndependentGenerationsRecognizeOnlyOnePairAndOneSuccessAudit() throws Exception {
        var f = fixture(true);
        f.storage().firstUploadBarrier = new CyclicBarrier(2);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var one = workers.submit(() -> f.service().generate(f.actor(), f.root(), () -> {}));
            var two = workers.submit(() -> f.service().generate(f.actor(), f.root(), () -> {}));
            var first = one.get(30, TimeUnit.SECONDS);
            var second = two.get(30, TimeUnit.SECONDS);
            assertThat(List.of(first.created(), second.created())).containsExactlyInAnyOrder(true, false);
            assertThat(first.dossier().documents()).isEqualTo(second.dossier().documents());
        }
        assertThat(f.storage().uploads.get()).isEqualTo(4);
        assertThat(audit(f.root(), "DRL_DOSSIER_PREPARED")).isEqualTo(2);
        assertComplete(f);
    }

    private record Fixture(long root, long first, long second, UserIdentity actor, DrlDossierService service,
                           FoundationAuthzPort access, MemoryStorage storage, ManagedFiles files) {}

    private static Fixture fixture(boolean locked) {
        var tx = new TransactionTemplate(manager);
        var data = tx.execute(status -> {
            var base = DrlDossierFixture.createWithRevision(jdbc);
            long classroom = jdbc.queryForObject("SELECT LopID FROM dbo.RLLopDot WHERE ID=?", Long.class, base.root());
            long faculty = jdbc.queryForObject("SELECT KhoaID FROM dbo.RLKhoaDot WHERE ID=?", Long.class, base.facultyRound());
            long leader = jdbc.queryForObject("SELECT SinhVienID FROM dbo.RLPhieu WHERE ID=?", Long.class, base.first());
            long student = jdbc.queryForObject("SELECT SinhVienID FROM dbo.RLPhieu WHERE ID=?", Long.class, base.second());
            long actor = insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES(N'DRL110 SQL actor')");
            long advisorUser = insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES(N'DRL110 SQL advisor')");
            long advisor = insert(jdbc, "INSERT dbo.can_bo(ma_cb) VALUES(?)", "D110-" + UUID.randomUUID());
            long training = insert(jdbc, "INSERT dbo.lop_sinh_hoat(ma,khoa_quan_ly_id) VALUES(?,?)",
                    "D110-" + UUID.randomUUID(), faculty);
            jdbc.update("DELETE dbo.RLPhieu WHERE LopDotID=?", base.root());
            long first = insert(jdbc, "INSERT dbo.RLPhieu(LopDotID,SinhVienID,HocKyID,LopDaoTaoID,ThamDuHop) VALUES(?,?,?,?,0)",
                    base.root(), leader, base.term(), training);
            long second = insert(jdbc, "INSERT dbo.RLPhieu(LopDotID,SinhVienID,HocKyID,LopDaoTaoID,ThamDuHop) VALUES(?,?,?,?,1)",
                    base.root(), student, base.term(), training);
            jdbc.update("UPDATE dbo.RLLopDot SET LopTruongID=?,GVCNID=? WHERE ID=?", leader, advisor, base.root());
            jdbc.update("UPDATE dbo.RLKhoaDot SET DaiDienKhoaID=? WHERE ID=?", advisor, base.facultyRound());
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", base.round());
            if (locked) {
                jdbc.update("INSERT dbo.RLPhieuDiemCT(PhieuID,BieuMauCTID,DiemCN) VALUES(?,?,91.1)", first, base.criterion());
                DrlDossierFixture.closeClass(jdbc, base.root());
                jdbc.update("""
                        UPDATE dbo.RLHopLop SET BatDauHop='2026-12-20T18:30:00Z',KetThucHop='2026-12-20T19:30:00Z',
                            DiaDiem=N'Original room',NoiDung=N'Đối chiếu kết quả rèn luyện' WHERE LopDotID=?
                        """, base.root());
            }
            return new long[]{base.root(),first,second,actor,leader,student,advisor,advisorUser,classroom,training,base.term(),faculty};
        });
        var access = mock(FoundationAuthzPort.class);
        var students = mock(StudentReferenceSource.class);
        var staff = mock(StaffReferenceSource.class);
        var gate = mock(FoundationSyncReadPort.class);
        when(access.checkDynamic(any(), any(), anyString())).thenReturn(AuthorizationDecision.allow());
        when(gate.acquireVerifiedSnapshotGate(anySet())).thenReturn(
                new FoundationSyncReadPort.VerifiedSourceContext(1, UUID.randomUUID(), OffsetDateTime.now()));
        when(students.studentIdentities(anySet())).thenReturn(Map.of(
                data[4],new StudentIdentity(data[4],"00001","Nguyễn Văn Một",999L),
                data[5],new StudentIdentity(data[5],"00002","Trần Văn Hai",999L)));
        when(students.classIdentities(anySet())).thenReturn(Map.of(
                data[8],new TrainingClass(data[8],"LĐG","Lớp đánh giá"),
                data[9],new TrainingClass(data[9],"LĐT","Lớp đào tạo đã chụp"),
                999L,new TrainingClass(999,"SAI","Lớp hiện tại sai")));
        when(students.unitIdentities(java.util.Set.of(data[11]))).thenReturn(Map.of(data[11],
                new StudentReferenceSource.ManagingUnit(data[11], "K110", "Khoa kiểm chứng hồ sơ")));
        when(students.semesterIdentities(anySet())).thenReturn(Map.of(data[10],new SemesterIdentity(data[10],"2510","Học kỳ I")));
        when(staff.staffIdentities(anySet())).thenReturn(Map.of(data[6],
                new Staff(data[6],"GV110","Giáo viên Chủ nhiệm",data[7],null,FacultyPosition.NONE,true)));
        var storage = new MemoryStorage();
        var beans = new StaticListableBeanFactory();
        beans.addBean("storage", storage);
        var files = new ManagedFiles(jdbc, beans.getBeanProvider(PrivateFileStorage.class), manager);
        var documents = new ManagedDocuments(jdbc, files);
        beans.addBean("files", files);
        beans.addBean("documents", documents);
        var service = new DrlDossierService(new DrlClassRepository(jdbc),new DrlDossierRepository(jdbc),
                new DrlFormRepository(jdbc),manager,access,students,staff,new DrlReferenceData(students,staff,gate),
                beans.getBeanProvider(ManagedFiles.class),beans.getBeanProvider(ManagedDocuments.class),new DrlDossierPdfRenderer());
        return new Fixture(data[0],data[1],data[2],new UserIdentity(data[3],data[4],null),service,access,storage,files);
    }

    private static MeetingPatch location(String value) {
        return new MeetingPatch(new Field<>(false,null),new Field<>(false,null),new Field<>(true,value),
                new Field<>(false,null),new Field<>(false,null));
    }

    private static void assertUncreated(Fixture f) {
        assertThat(jdbc.queryForObject("SELECT NgayChotLop FROM dbo.RLLopDot WHERE ID=?",Object.class,f.root())).isNotNull();
        assertThat(jdbc.queryForObject("SELECT NgayLapHoSo FROM dbo.RLLopDot WHERE ID=?",Object.class,f.root())).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLVanBanKy WHERE LopDotID=?",Integer.class,f.root())).isZero();
        assertThat(audit(f.root(),"DRL_DOSSIER_CREATED")).isZero();
    }

    private static void assertComplete(Fixture f) {
        assertThat(jdbc.queryForObject("SELECT NgayLapHoSo FROM dbo.RLLopDot WHERE ID=?",Object.class,f.root())).isNotNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLVanBanKy WHERE LopDotID=?",Integer.class,f.root())).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.RLVanBanKy k JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=k.PhienBanVanBanID
                JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id WHERE k.LopDotID=?
                """,Integer.class,f.root())).isEqualTo(5);
        assertThat(audit(f.root(),"DRL_DOSSIER_CREATED")).isOne();
    }

    private static int audit(long root,String action) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac
                WHERE loai_doi_tuong='RLLopDot' AND doi_tuong_id=? AND hanh_dong=?
                """,Integer.class,Long.toString(root),action);
    }

    private static void rejects(String code,Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(DrlProblem.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(code));
    }

    private static final class MemoryStorage implements PrivateFileStorage {
        private record Stored(Asset asset,byte[] bytes) {}
        final AtomicInteger uploads = new AtomicInteger();
        final Map<String,Stored> byKey = new ConcurrentHashMap<>();
        final Map<String,Stored> byId = new ConcurrentHashMap<>();
        final ThreadLocal<Boolean> firstUpload = ThreadLocal.withInitial(() -> true);
        volatile int failUpload;
        volatile Runnable onFirstUpload;
        volatile CyclicBarrier firstUploadBarrier;
        @Override public String cloud() { return "drl-sql-stub"; }
        @Override public Asset upload(String key,Path path,long size) {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).as("storage I/O outside SQL TX").isFalse();
            int number = uploads.incrementAndGet();
            if (number == failUpload) { throw FileProblem.unavailable(); }
            try {
                if (firstUpload.get() && firstUploadBarrier != null) {
                    firstUpload.set(false);
                    firstUploadBarrier.await(15,TimeUnit.SECONDS);
                }
                if (number == 1 && onFirstUpload != null) { onFirstUpload.run(); }
                var stored = new Stored(new Asset(UUID.randomUUID().toString(),1),Files.readAllBytes(path));
                byKey.put(key,stored);
                byId.put(stored.asset().id(),stored);
                return stored.asset();
            } catch (Exception failure) { throw new IllegalStateException(failure); }
        }
        @Override public void download(String asset,Path destination,long limit) {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            try { Files.write(destination,byId.get(asset).bytes()); }
            catch (java.io.IOException failure) { throw new IllegalStateException(failure); }
        }
        @Override public Optional<Asset> find(String key) {
            return Optional.ofNullable(byKey.get(key)).map(Stored::asset);
        }
    }
}
