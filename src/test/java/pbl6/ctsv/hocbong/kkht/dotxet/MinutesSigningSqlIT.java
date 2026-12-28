package pbl6.ctsv.hocbong.kkht.dotxet;

import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;
import org.apache.pdfbox.pdmodel.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.kkht.kiemtra.dto.KiemTraDtos;
import pbl6.ctsv.hocbong.kkht.kysobienban.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shared.ca.CaProviderDtos.*;
import pbl6.ctsv.shared.files.ManagedFiles;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real SQL/JPA/Hibernate/CAS/triggers/audit, synthetic rollback. Auth/CA/private storage are doubles.
 * These SQL-only fixtures share a rollback transaction; separate worker unit tests assert HTTP outside TX. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MinutesSigningSqlIT {
    final KiemTraSqlIT reviews=new KiemTraSqlIT();
    @TempDir Path checkpoint;
    Map<String,String> commonBefore;
    long requestsBefore;
    @BeforeAll void setup()throws Exception{
        reviews.setup();commonBefore=SharedMinutesSigningMigrationSqlIT.common(reviews.db().jdbc);
        requestsBefore=reviews.db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.yeu_cau_ky WHERE phien_ban_adapter=?",Long.class,KyBienBanRepository.ADAPTER);
    }
    @AfterAll void close()throws Exception{
        try {
            assertThat(SharedMinutesSigningMigrationSqlIT.common(reviews.db().jdbc)).isEqualTo(commonBefore);
            assertThat(reviews.db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.yeu_cau_ky WHERE phien_ban_adapter=?",Long.class,KyBienBanRepository.ADAPTER)).isEqualTo(requestsBefore);
        }finally{reviews.close();}
    }
    record Context(long review,KyBienBanService service,KyBienBanWorker worker,Map<Integer,HocBongAccess.Caller> callers,CaDutClient ca,long original,Map<UUID,byte[]> remote,java.util.function.Function<KyHoSoPlan,KyBienBanService> engines,ManagedFiles files,Map<Long,ManagedFiles.Pdf> pdfs,FoundationAuthzPort authz,FoundationAccess identities,AuthAccess auth) {}
    void fixture(Consumer<Context> action) {
        reviews.fixture(true,c->{
            var db=reviews.db();byte[] bytes;
            try(var doc=new PDDocument();var out=new ByteArrayOutputStream()){doc.addPage(new PDPage());doc.save(out);bytes=out.toByteArray();}catch(Exception e){throw new AssertionError(e);}
            var original=newFile(bytes,c.cv().userId(),"original.pdf");String hash=original.hash();
            var d=reviews.data.docs.taoChoHoiDong(c.round(),c.run(),c.revision(),reviews.data.data.command(new TaiLieuSqlIT.File(original.id(),hash)),UUID.randomUUID(),reviews.data.service.doc(c.round(),c.run(),c.revision()).etag(),c.cv()).view();
            var gui=new KiemTraDtos.Gui(c.revision(),Long.parseLong(d.body().id()),Long.parseLong(d.body().version().id()),hash,d.etag());
            var sent=reviews.service.gui(c.round(),c.run(),gui,UUID.randomUUID(),reviews.service.nguCanh(c.round(),c.run(),c.cv()).workflowEtag(),c.cv());long review=Long.parseLong(sent.view().body().review().id());
            reviews.service.ketLuan(review,"confirmed",null,UUID.randomUUID(),sent.view().etag(),c.pp());
            long pht=db.insert("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)","SYN-MINUTES-PHT-"+UUID.randomUUID()+"@example.invalid");
            var identities=mock(FoundationAccess.class);var roles=mock(FoundationRoleAccess.class);var authz=mock(FoundationAuthzPort.class);var auth=mock(AuthAccess.class);
            Map<Integer,HocBongAccess.Caller> callers=new HashMap<>();long[] users={c.cv().userId(),c.pp().userId(),pht};
            pbl6.ctsv.foundation.api.SigningIdentityPort signing=(user,account)->java.util.Optional.of(
                    new pbl6.ctsv.foundation.api.SigningIdentityPort.SigningIdentity(
                            new FoundationAuthzPort.UserIdentity(user,null,null),account,"Synthetic",
                            db.jdbc.queryForObject("SELECT LOWER(dia_chi_email) FROM dbo.nguoi_dung WHERE id=?",String.class,user)));
            String reviewerEmail=db.jdbc.queryForObject("SELECT LOWER(dia_chi_email) FROM dbo.nguoi_dung WHERE id=?",String.class,users[1]);
            for(int order=1;order<=3;order++){
                long user=users[order-1];var principal=new AuthAccess.Principal("SYN-MINUTES",UUID.randomUUID(),0);callers.put(order,new HocBongAccess.Caller(principal,null));
                when(identities.identify(principal,false)).thenReturn(new FoundationAccess.Identity(user,null,principal));
                long role=db.jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma=?",Long.class,KyBienBanPolicy.role(order));
                when(roles.findActiveGlobalRole(user,"HOC_BONG",KyBienBanPolicy.role(order))).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(role)));
            }
            when(authz.checkManagement(anyLong(),any(),eq(QuyenHocBong.SIGN))).thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
            var storage=mock(ManagedFiles.class);var ca=mock(CaDutClient.class);var providers=new StaticListableBeanFactory(Map.of("files",storage,"ca",ca));
            Map<Long,ManagedFiles.Pdf> pdfs=new HashMap<>();pdfs.put(original.id(),new ManagedFiles.Pdf(original.id(),"original.pdf",hash,bytes));Map<UUID,byte[]> remote=new HashMap<>();
            when(storage.describeScoped(anyLong())).thenAnswer(i->reviews.data.data.files.describeScoped(i.getArgument(0)));
            when(storage.read(anyLong())).thenAnswer(i->pdfs.get((Long)i.getArgument(0)));
            when(storage.committed(any(),anyLong(),anyString())).thenReturn(Optional.empty());
            when(storage.store(anyString(),any(),anyLong(),any(),anyString())).thenAnswer(i->{
                byte[] output=i.getArgument(3);String sha=CaPdfPreflight.sha256(output);long owner=i.getArgument(2);var file=newFile(output,owner,i.getArgument(4));
                pdfs.put(file.id(),new ManagedFiles.Pdf(file.id(),i.getArgument(4),sha,output));return new ManagedFiles.Info(file.id(),owner,i.getArgument(4),output.length,sha,true);
            });
            UUID category=UUID.randomUUID(),e=UUID.randomUUID(),cc=UUID.randomUUID();Instant now=Instant.now();
            when(ca.certificates(anyString())).thenAnswer(i->{String email=i.getArgument(0);UUID cert=email.equals(reviewerEmail)?cc:e;return new Certificates(email,List.of(new Certificate(cert,cert,"SYN CA "+email,cert.toString(),"active",now.minusSeconds(1000),now.plusSeconds(86400),true,true)));});
            when(ca.upload(any(),anyString(),any())).thenAnswer(i->{CaPdfPreflight.Input input=i.getArgument(0);var id=UUID.randomUUID();remote.put(id,input.bytes());return new Uploaded(id,input.sha256(),category,1,"draft",false);});
            when(ca.sign(any(),any(),anyString(),anyString(),any())).thenAnswer(i->{UUID doc=i.getArgument(0),cert=i.getArgument(1);byte[] input=remote.get(doc),output=pbl6.ctsv.ca.CaPdfSignatureVerifierTest.signed(input,cert.equals(e)?101:202);remote.put(doc,output);return new Receipt(UUID.randomUUID(),doc,cert,cert.toString(),i.getArgument(2),i.getArgument(3),CaPdfPreflight.sha256(input),CaPdfPreflight.sha256(output),now,"valid");});
            when(ca.download(any())).thenAnswer(i->remote.get((UUID)i.getArgument(0)));
            var options=new KyBienBanOptions(new MockEnvironment().withProperty("ctsv.hocbong.signing.category-id",category.toString()));
            var access=new KyBienBanAccess(identities,roles,authz,auth,signing);var repo=new KyBienBanRepository(db.em,db.jdbc);
            var service=new KyBienBanService(repo,access,options,providers.getBeanProvider(ManagedFiles.class),providers.getBeanProvider(CaDutClient.class),db.json,reviews.data.h().base.fund.wiring.getBean(NhatKyHocBongWriter.class),db.context.getBean(PlatformTransactionManager.class));
            action.accept(new Context(review,service,new KyBienBanWorker(service,new CaSigningCheckpoint(checkpoint,db.json),Clock.systemUTC()),callers,ca,original.id(),remote,plan->new KyBienBanService(new KyBienBanRepository(db.em,db.jdbc,plan),new KyBienBanAccess(identities,roles,authz,auth,signing,plan),options,providers.getBeanProvider(ManagedFiles.class),providers.getBeanProvider(CaDutClient.class),db.json,reviews.data.h().base.fund.wiring.getBean(NhatKyHocBongWriter.class),db.context.getBean(PlatformTransactionManager.class)),storage,pdfs,authz,identities,auth));
        });
    }
    TaiLieuSqlIT.File newFile(byte[] bytes,long owner,String name) {
        String hash=CaPdfPreflight.sha256(bytes),key="SYN-MINUTES-FILE-"+UUID.randomUUID();
        long id=reviews.db().insert("""
            DECLARE @ids TABLE(id bigint);
            INSERT dbo.tep_dinh_kem(ten_cloud,ma_tai_nguyen,ma_cong_khai,ten_tep,kich_thuoc_tep,sha256,trang_thai_luu_tru,nguoi_so_huu_id,loai_tai_nguyen,kieu_phan_phoi,pham_vi_hien_thi,kieu_noi_dung)
            OUTPUT inserted.id INTO @ids VALUES(?,?,?,?,?,?,'available',?,'raw','authenticated','module:hoc_bong','application/pdf');SELECT id FROM @ids
            """,reviews.data.data.remote.cloud(),key,key,name,bytes.length,hash,owner);
        return new TaiLieuSqlIT.File(id,hash);
    }
    KyBienBanDtos.Detail read(Context c,int order){return c.service().read(c.callers().get(order),c::review);}
    void prepare(Context c){var detail=read(c,1);c.service().prepare(c.callers().get(1),()->new KyBienBanService.Prepare(c.review(),UUID.randomUUID(),detail.etag()));}
    void sign(Context c,int order){var detail=read(c,order);c.service().sign(c.callers().get(order),()->new KyBienBanService.Sign(c.review(),order,new KyBienBanDtos.Command(new CaPdfPreflight.Box(1,0.0001,50+order*80,150,50)),UUID.randomUUID(),detail.etag()));}
    @Test void orderedThreeSignatureFlowPersistsExactFilesRoleAuditAndPrivateBindings(){fixture(c->{
        long versions=reviews.db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.phien_ban_van_ban p JOIN dbo.hb_kiem_tra_ket_qua r ON r.phien_van_ban_id=p.id WHERE r.id=?",Long.class,c.review());
        prepare(c);assertThat(read(c,1).steps()).hasSize(3);assertThatThrownBy(()->read(c,3)).hasMessage("NOT_FOUND");
        assertThat(c.service().list(c.callers().get(1),()->new int[]{0,20}).totalElements()).isEqualTo(1);
        for(int order=1;order<=3;order++){sign(c,order);assertThat(c.worker().run(c.review())).isTrue();assertThat(read(c,order).steps().get(order-1).state()).isEqualTo("completed");}
        var result=read(c,1);assertThat(result.state()).isEqualTo("completed");assertThat(result.original().id()).isEqualTo(""+c.original());assertThat(result.input().id()).isEqualTo(result.steps().getLast().output().id());
        assertThat(reviews.db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.buoc_ky b JOIN dbo.yeu_cau_ky q ON q.id=b.yeu_cau_ky_id WHERE q.phien_ban_adapter='ctsv-hocbong-minutes-v1' AND b.trang_thai='completed'",Integer.class)).isEqualTo(3);
        for(String table:List.of("lan_goi_dich_vu_ky","bien_nhan_ky","tep_ket_qua_ky"))
            assertThat(reviews.db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo."+table+" x JOIN dbo.yeu_cau_ky q ON q.id=x.yeu_cau_ky_id WHERE q.phien_ban_adapter='ctsv-hocbong-minutes-v1'",Integer.class)).as(table).isEqualTo(3);
        assertThat(reviews.db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hb_nhat_ky WHERE doi_tuong_id=? AND hanh_dong=N'minutes-signing.completed' AND vai_tro_id IS NOT NULL",Integer.class,c.review())).isEqualTo(3);
        assertThat(reviews.db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.buoc_ky b JOIN dbo.yeu_cau_ky q ON q.id=b.yeu_cau_ky_id JOIN dbo.nguoi_dung u ON u.id=b.nguoi_dung_noi_bo_id WHERE q.phien_ban_adapter='ctsv-hocbong-minutes-v1' AND b.email_nguoi_ky=LOWER(u.dia_chi_email)",Integer.class)).isEqualTo(3);
        assertThat(c.service().list(c.callers().get(3),()->new int[]{0,20}).totalElements()).isEqualTo(1);
        assertThat(reviews.data.data.files.describeScoped(Long.parseLong(result.input().id())).bound()).isTrue();
        assertThat(reviews.db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.yeu_cau_ky q JOIN dbo.hb_kiem_tra_ket_qua r ON r.phien_van_ban_id=q.phien_ban_van_ban_id WHERE r.id=? AND q.phien_ban_adapter=?",Long.class,c.review(),KyBienBanRepository.ADAPTER)).isEqualTo(versions);
        verify(c.ca(),times(3)).sign(any(),any(),anyString(),anyString(),any());
    });}
    @Test void uncertainUploadStaysInSharedLedgerAndNeverAutomaticallyPostsAgain(){fixture(c->{
        prepare(c);sign(c,1);
        doThrow(new CaFailure("CA_NETWORK_UNCERTAIN",0,true)).when(c.ca()).upload(any(),anyString(),any());
        assertThat(c.worker().run(c.review())).isTrue();
        assertThat(read(c,1).steps().getFirst().state()).isEqualTo("unknown");
        assertThat(c.worker().run(c.review())).isFalse();
        var detail=read(c,1);
        assertThatThrownBy(()->c.service().recover(c.callers().get(1),()->new KyBienBanService.Recover(c.review(),detail.etag()))).hasMessage("SIGNING_RECONCILIATION_REQUIRED");
        verify(c.ca(),times(1)).upload(any(),anyString(),any());verify(c.ca(),never()).sign(any(),any(),anyString(),anyString(),any());
    });}
    @Test void knownReceiptSurvivesDownloadFailureAndRecoveryDoesNotSignAgain(){fixture(c->{
        prepare(c);sign(c,1);
        doThrow(new CaFailure("CA_DOWNLOAD_FAILED")).when(c.ca()).download(any());
        assertThat(c.worker().run(c.review())).isTrue();var detail=read(c,1);
        assertThat(detail.steps().getFirst().state()).isEqualTo("receipt");assertThat(detail.canRecover()).isTrue();
        assertThat(reviews.db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.bien_nhan_ky n JOIN dbo.yeu_cau_ky q ON q.id=n.yeu_cau_ky_id WHERE q.phien_ban_adapter=?",Integer.class,KyBienBanRepository.ADAPTER)).isEqualTo(1);
        doAnswer(i->c.remote().get((UUID)i.getArgument(0))).when(c.ca()).download(any());
        c.service().recover(c.callers().get(1),()->new KyBienBanService.Recover(c.review(),detail.etag()));
        assertThat(c.worker().run(c.review())).isTrue();assertThat(read(c,1).steps().getFirst().state()).isEqualTo("completed");
        verify(c.ca(),times(1)).sign(any(),any(),anyString(),anyString(),any());verify(c.ca(),times(1)).upload(any(),anyString(),any());
    });}
    @Test void replayUsesOneStepOperationAndStaleTagCannotOverwriteIt(){fixture(c->{
        prepare(c);var detail=read(c,1);UUID key=UUID.randomUUID();var command=new KyBienBanService.Sign(c.review(),1,new KyBienBanDtos.Command(new CaPdfPreflight.Box(1,50,50,150,50)),key,detail.etag());
        var first=c.service().sign(c.callers().get(1),()->command);var replay=c.service().sign(c.callers().get(1),()->command);assertThat(replay.replayed()).isTrue();assertThat(replay.detail().etag()).isEqualTo(first.detail().etag());
        assertThat(reviews.db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.lan_goi_dich_vu_ky WHERE phien_ban_adapter='ctsv-hocbong-minutes-v1' AND ma_lenh_noi_bo=?",Integer.class,key)).isEqualTo(1);
        assertThat(c.service().receipt(c.callers().get(1),()->key).order()).isEqualTo(1);assertThatThrownBy(()->c.service().receipt(c.callers().get(2),()->key)).hasMessage("NOT_FOUND");
    });}
}
