package pbl6.ctsv.hocbong.kkht.dotxet;

import java.util.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.MockHttpServletRequest;
import pbl6.ctsv.hocbong.kkht.kysobienban.*;
import pbl6.ctsv.hocbong.files.TepHocBongService;
import pbl6.ctsv.hocbong.api.TepHocBongAccess;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.shared.files.ManagedFiles;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real SQL/JPA/trigger/freeze/ledger/PDF verification/audit; providers and identity grants are doubles.
 * Synthetic business transactions always roll back. CA/storage-outside-TX is covered by worker unit tests. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FinalListPublicationSqlIT {
    final MinutesSigningSqlIT minutes=new MinutesSigningSqlIT();
    @org.junit.jupiter.api.io.TempDir java.nio.file.Path checkpoint;
    com.zaxxer.hikari.HikariDataSource pool;
    @BeforeAll void setup()throws Exception{
        // Reuse guarded TEST connections for the deep JPA fixture instead of native-logon per metadata query.
        minutes.reviews.data.h().base.fund.hsi.groups.db=new HocBongSqlFixture(){
            @Override javax.sql.DataSource database()throws Exception{
                var verified=Nctdt07TestDatabase.source(Nctdt07TestDatabase.Target.FRESH);
                // Same verified loopback TEST database, encrypted TLS1.2; avoid localhost address probing.
                var local=(org.springframework.jdbc.datasource.SimpleDriverDataSource)verified;
                local.setUrl(local.getUrl().replace("localhost:","127.0.0.1:")+";sslProtocol=TLSv1.2;transparentNetworkIPResolution=false");
                var config=new com.zaxxer.hikari.HikariConfig();config.setDataSource(verified);config.setMaximumPoolSize(2);config.setMinimumIdle(1);config.setPoolName("HB-Final-TEST");
                pool=new com.zaxxer.hikari.HikariDataSource(config);
                org.flywaydb.core.Flyway.configure().dataSource(pool).cleanDisabled(true).load().validate();return pool;
            }
        };
        minutes.setup();
    }
    @AfterAll void close()throws Exception{try{minutes.close();}finally{if(pool!=null)pool.close();}}
    record Context(MinutesSigningSqlIT.Context source,KyBienBanService signing,KyDanhSachService lists,KyBienBanWorker worker){}
    void fixture(boolean completedMinutes,Consumer<Context> work){minutes.checkpoint=checkpoint;minutes.fixture(c->{
        if(completedMinutes){minutes.prepare(c);for(int n=1;n<=3;n++){minutes.sign(c,n);assertThat(c.worker().run(c.review())).isTrue();}}
        long cv=minutes.reviews.db().jdbc.queryForObject("SELECT nguoi_gui_id FROM dbo.hb_kiem_tra_ket_qua WHERE id=?",Long.class,c.review());
        when(c.authz().checkManagement(anyLong(),any(),anyString())).thenAnswer(i->{String permission=i.getArgument(2);return permission.equals(QuyenHocBong.SIGN)||((Long)i.getArgument(0))==cv&&Set.of(QuyenHocBong.DECISION,QuyenHocBong.UPLOAD,KyDanhSachService.PUBLISH,KyDanhSachService.READ).contains(permission)?FoundationAuthzPort.AuthorizationDecision.allow():FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED);});
        var engine=c.engines().apply(KyHoSoPlan.AWARDS);var upload=mock(TepHocBongService.class);var operations=new HashMap<UUID,ManagedFiles.Info>();
        when(c.files().operation(anyString(),any(),anyLong())).thenAnswer(i->new ManagedFiles.Operation(i.getArgument(1),operations.containsKey(i.getArgument(1))?"ready":"missing",operations.get(i.getArgument(1))));
        try{when(upload.taiLen(any(),any())).thenAnswer(i->{
            @SuppressWarnings("unchecked") var command=((java.util.function.Supplier<TepHocBongService.LenhTai>)i.getArgument(1)).get();long actor=minutes.reviews.db().jdbc.queryForObject("SELECT nguoi_gui_id FROM dbo.hb_kiem_tra_ket_qua WHERE id=?",Long.class,c.review());
            byte[] bytes=c.pdfs().get(c.original()).bytes();var file=minutes.newFile(bytes,actor,"SYN-final-list.pdf");
            c.pdfs().put(file.id(),new ManagedFiles.Pdf(file.id(),"SYN-final-list.pdf",file.hash(),bytes));operations.put(command.requestId(),new ManagedFiles.Info(file.id(),actor,"SYN-final-list.pdf",bytes.length,file.hash(),true));
            return new TepHocBongService.DaTai(new TepHocBongAccess.Tep(""+file.id(),"SYN-final-list.pdf","application/pdf",""+bytes.length,file.hash(),"ready"),false);
        });}catch(java.io.IOException impossible){throw new AssertionError(impossible);}
        var lists=new KyDanhSachService(engine,minutes.reviews.db().jdbc,minutes.reviews.data.docs,upload,c.authz(),c.identities(),c.auth(),minutes.reviews.data.service);
        work.accept(new Context(c,engine,lists,new KyBienBanWorker(engine,new pbl6.ctsv.shared.ca.CaSigningCheckpoint(minutes.checkpoint,minutes.reviews.db().json),java.time.Clock.systemUTC())));
    });}
    KyBienBanDtos.Detail read(Context c,int role){return c.signing().read(c.source().callers().get(role),()->c.source().review());}
    KyBienBanDtos.Detail upload(Context c){var before=read(c,1);try{return c.lists().upload(c.source().callers().get(1),()->new KyDanhSachService.Upload(c.source().review(),UUID.randomUUID(),before.etag(),new MockHttpServletRequest()));}catch(java.io.IOException e){throw new AssertionError(e);}}
    void prepare(Context c){var d=read(c,1);c.signing().prepare(c.source().callers().get(1),()->new KyBienBanService.Prepare(c.source().review(),UUID.randomUUID(),d.etag()));}
    void sign(Context c,int order){int role=order+1;var d=read(c,role);c.signing().sign(c.source().callers().get(role),()->new KyBienBanService.Sign(c.source().review(),order,new KyBienBanDtos.Command(new pbl6.ctsv.shared.ca.CaPdfPreflight.Box(1,40,60+order*100,150,50)),UUID.randomUUID(),d.etag()));assertThat(c.worker().run(c.source().review())).isTrue();}
    @Test void unsignedMinutesBlockUploadBeforeAnyFileBinding(){fixture(false,c->{
        assertThat(c.lists().completion(c.source().callers().get(1),()->c.source().review()).canUpload()).isFalse();
        assertThatThrownBy(()->upload(c)).hasMessage("MINUTES_NOT_SIGNED");assertThat(read(c,1).original()).isNull();
    });}
    @Test void uploadReplaceFreezeTwoSignaturesAndPublishOncePreserveMoneyAndResults(){fixture(true,c->{
        var j=minutes.reviews.db().jdbc;var tables=j.queryForList("SELECT name FROM sys.tables WHERE name IN('hb_ket_qua_cuoi','hb_phien_ket_qua_hoi_dong','kkht_quy_nhom')",String.class);
        Map<String,String> before;try{before=Nctdt08MigrationSqlIT.fingerprints(j,tables);}catch(Exception e){throw new AssertionError(e);}
        assertThat(c.lists().completion(c.source().callers().get(1),()->c.source().review()).canUpload()).isTrue();
        var first=upload(c);var second=upload(c);assertThat(second.original().id()).isNotEqualTo(first.original().id());assertThat(second.etag()).isNotEqualTo(first.etag());
        prepare(c);assertThat(read(c,1).steps()).hasSize(2);assertThat(read(c,1).canSign()).isFalse();
        assertThat(c.lists().completion(c.source().callers().get(1),()->c.source().review()).canUpload()).isFalse();
        var notReady=read(c,1);assertThatThrownBy(()->c.lists().publish(c.source().callers().get(1),()->new KyDanhSachService.Publish(c.source().review(),UUID.randomUUID(),notReady.etag()))).hasMessage("SIGNING_NOT_READY");
        sign(c,1);assertThat(read(c,3).input()).isEqualTo(read(c,2).steps().getFirst().output());sign(c,2);
        assertThat(c.lists().completion(c.source().callers().get(1),()->c.source().review()).canPublish()).isTrue();
        var key=UUID.randomUUID();var tag=read(c,1).etag();var command=new KyDanhSachService.Publish(c.source().review(),key,tag);
        var published=c.lists().publish(c.source().callers().get(1),()->command);var replay=c.lists().publish(c.source().callers().get(1),()->command);
        assertThat(replay).isEqualTo(published);assertThat(published.file()).isEqualTo(read(c,1).steps().getLast().output());
        assertThat(j.queryForObject("SELECT COUNT(*) FROM dbo.hb_cong_bo WHERE kiem_tra_id=?",Long.class,c.source().review())).isEqualTo(1);
        assertThat(c.lists().publishedList(c.source().callers().get(1),()->new int[]{0,20}).items()).contains(published);
        assertThat(c.lists().publishedPdf(c.source().callers().get(1),()->Long.parseLong(published.id())).sha256()).isEqualTo(published.file().sha256());
        try{assertThat(Nctdt08MigrationSqlIT.fingerprints(j,tables)).isEqualTo(before);}catch(Exception e){throw new AssertionError(e);}
        assertThat(c.lists().completion(c.source().callers().get(1),()->c.source().review()).canPublish()).isFalse();
    });}
    @Test void databaseRejectsPublishingAnUnsignedListEvenIfApplicationIsBypassed(){fixture(true,c->{
        var uploaded=upload(c);prepare(c);long request=Long.parseLong(read(c,1).requestId());long cv=minutes.reviews.db().jdbc.queryForObject("SELECT nguoi_gui_id FROM dbo.hb_kiem_tra_ket_qua WHERE id=?",Long.class,c.source().review());
        assertThatThrownBy(()->minutes.reviews.db().jdbc.update("INSERT dbo.hb_cong_bo(kiem_tra_id,yeu_cau_ky_danh_sach_id,tep_danh_sach_id,nguoi_cong_bo_id,ma_lenh,cong_bo_luc) VALUES(?,?,?,?,?,SYSDATETIMEOFFSET())",c.source().review(),request,Long.parseLong(uploaded.original().id()),cv,UUID.randomUUID())).hasStackTraceContaining("HB_PUBLICATION_REQUIRES_EXACT_SIGNED_LIST");
    });}
    @Test void aStoredUploadIntentFromAnotherReviewCannotBeAdopted(){fixture(true,c->{
        var j=minutes.reviews.db().jdbc;long cv=j.queryForObject("SELECT nguoi_gui_id FROM dbo.hb_kiem_tra_ket_qua WHERE id=?",Long.class,c.source().review());
        long role=j.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma='cv_ctsv'",Long.class);var key=UUID.randomUUID();var tag=read(c,1).etag();
        j.update("INSERT dbo.hb_nhat_ky(nguoi_dung_id,vai_tro_id,loai_doi_tuong,doi_tuong_id,pham_vi,hanh_dong,du_lieu_sau,thoi_diem,correlation_id) VALUES(?,?,N'hb_danh_sach_ky',?,N'HOC_BONG',N'awards-upload.intent',?,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),?)",cv,role,c.source().review()+1,"{\"etag\":\"other-review-tag\"}",key);
        assertThatThrownBy(()->c.lists().bindStored(c.source().callers().get(1),()->new KyDanhSachService.Publish(c.source().review(),key,tag))).hasMessage("KEY_REUSED");
        verify(c.source().files(),never()).operation(anyString(),eq(key),anyLong());
    });}
}
