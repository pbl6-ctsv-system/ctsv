package pbl6.ctsv.shared.files;

import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.service.dossier.DrlDossierFilePolicy;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.shared.documents.ManagedDocuments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;

@Tag("drl-sql")
class DrlSupportingFileAccessIT {
    @Test
    void sharedDownloadDeniesEvenTheOwnerWithAStudentProfile() throws Exception {
        var source = DrlTestDatabase.migrateFresh();
        var manager = new JdbcTransactionManager(source);
        var jdbc = new JdbcTemplate(source);
        var tx = new TransactionTemplate(manager);
        var remote = mock(PrivateFileStorage.class);
        var beans = new StaticListableBeanFactory();
        beans.addBean("storage", remote);
        var storage = beans.getBeanProvider(PrivateFileStorage.class);
        var files = new ManagedFiles(jdbc, storage, manager);
        beans.addBean("drlPolicy", new DrlDossierFilePolicy(new DrlClassRepository(jdbc),
                new DrlDossierRepository(jdbc), new ManagedDocuments(jdbc, files),
                mock(FoundationAuthzPort.class), mock(StaffReferenceSource.class)));
        var metadata = new FileMetadata(jdbc);
        var auth = mock(AuthAccess.class);
        var access = mock(FoundationAccess.class);
        var service = new FileService(access, storage, tx, metadata, new UploadLedger(jdbc),
                beans.getBeanProvider(FileReadPolicy.class));
        var mvc = MockMvcBuilders.standaloneSetup(new FileController(auth, service))
                .setControllerAdvice(new FileErrors()).build();
        var principal = new AuthAccess.Principal("test", UUID.randomUUID(), 1);
        when(auth.verifyAccessToken("test")).thenReturn(principal);
        var transaction = manager.getTransaction(null);
        try {
            var fixture = DrlDossierFixture.create(jdbc);
            long actor = insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES(N'File owner')");
            when(access.identify(principal, true)).thenReturn(new FoundationAccess.Identity(actor, 1L, principal));
            long file = insert(jdbc, """
                    INSERT dbo.tep_dinh_kem(ten_tep,kieu_noi_dung,trang_thai_luu_tru,sha256,pham_vi_hien_thi,nguoi_so_huu_id)
                    VALUES (N'proposal.pdf',N'application/pdf',N'available',?,N'module:drl',?)
                    """, DrlDossierFixture.HASH, actor);
            assertThat(metadata.links(file, 1L).bound()).isFalse();
            jdbc.update("""
                    INSERT dbo.RLDieuChinhDiem(PhieuID,LanDieuChinh,TongDiemTruoc,TongDiemSau,XepLoaiTruocID,
                        XepLoaiSauID,LyDo,TepToTrinhID,NguoiDieuChinhID,PhienBanKetQuaSau,MaChongTrung,MaBamYeuCau)
                    SELECT ?,1,0,1,x.ID,x.ID,N'Test',?,?,1,NEWID(),REPLICATE('a',64)
                    FROM dbo.RLDot d JOIN dbo.RLXepLoai x ON x.BieuMauID=d.BieuMauID
                    WHERE d.ID=? AND x.DiemToiThieu=0
                    """, fixture.first(), file, actor, fixture.round());
            assertThat(metadata.links(file, 1L).bound()).isTrue();
            mvc.perform(get("/api/ctsv/tep/{id}/noi-dung", file).header("Authorization", "Bearer test"))
                    .andExpect(status().isNotFound());
            verifyNoInteractions(remote);
        } finally {
            manager.rollback(transaction);
        }
    }
}
