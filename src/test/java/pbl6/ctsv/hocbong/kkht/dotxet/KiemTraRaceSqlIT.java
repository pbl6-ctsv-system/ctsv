package pbl6.ctsv.hocbong.kkht.dotxet;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.repository.NhomCtdtRepository;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.validation.NhomCtdtValidator;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.kiemtra.dto.KiemTraDtos.*;
import pbl6.ctsv.hocbong.kkht.kiemtra.repository.KiemTraRepository;
import pbl6.ctsv.hocbong.kkht.kiemtra.service.KiemTraService;
import pbl6.ctsv.hocbong.kkht.xet.service.KetQuaHoanTatService;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.tailieu.repository.TaiLieuRepository;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Actual two-connection commit races on the approved UPGRADE target. Retains marked SYN history.
 * Does not delete/clean/reset. Auth/grants/storage remain explicit STUB. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class KiemTraRaceSqlIT {
    final HoiDongSqlIT data=new HoiDongSqlIT();
    final Map<Long,Set<String>> grants=new ConcurrentHashMap<>();
    final ExecutorService workers=Executors.newFixedThreadPool(2);
    KiemTraRepository repo;NhomCtdtRepository groups;KiemTraService service;
    HocBongSqlFixture db(){return data.h().db();}
    @BeforeAll void setup() throws Exception {
        data.data.h.base.fund.hsi.groups.db=new HocBongSqlFixture(){
            @Override DataSource database() throws Exception {
                var ds=Nctdt07TestDatabase.source(Nctdt07TestDatabase.Target.UPGRADE);
                assertThat(java.nio.file.Files.exists(java.nio.file.Path.of("target/t08-45-upgrade-preservation.json"))).isTrue();
                assertThat(new org.springframework.jdbc.core.JdbcTemplate(ds).queryForObject("SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1",Integer.class)).isEqualTo(97);
                return ds;
            }
            @Override String semesterCode() {
                for(int n=64;n<88;n++){String code=n+"10";if(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hoc_ky WHERE ma=?",Integer.class,code)==0)return code;}
                throw new IllegalStateException("No unused SYN race semester; do not erase existing history");
            }
            @Override Long bootstrapRule() {
                // The committed test target already owns its single approved bootstrap. Reuse, never replace it.
                var ids=jdbc.queryForList("SELECT id FROM dbo.kkht_phien_ban_quy_tac WHERE dinh_dang_quy_tac=2 AND ke_thua_tu_id IS NULL AND can_cu LIKE N'SYN%' ORDER BY id",Long.class);
                if(ids.size()!=1)throw new IllegalStateException("Expected one owned SYN bootstrap on race target");
                return ids.getFirst();
            }
        };
        data.setup();repo=new KiemTraRepository(db().em,db().jdbc);groups=new NhomCtdtRepository(db().em,db().jdbc);service=service(data.data.repo);
        when(data.data.authz.checkManagement(anyLong(),any(),anyString())).thenAnswer(i -> grants.getOrDefault((Long)i.getArgument(0),Set.of()).contains(i.getArgument(2))?FoundationAuthzPort.AuthorizationDecision.allow():FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
    }
    KiemTraService service(TaiLieuRepository documents) {
        return new KiemTraService(repo,data.repo,data.service,db().context.getBean(DotXetRepository.class),db().context.getBean(QuyTacApDungAccess.class),groups,
                documents,data.docs,(KetQuaHoanTatService)data.h().proofs(),data.h().read(),data.data.authz,db().json,data.h().base.fund.wiring.getBean(NhatKyHocBongWriter.class));
    }
    @AfterAll void close(){workers.shutdownNow();data.close();}
    record Context(HsiDuLieuSqlIT.Fixture f,long run,long review,String tag,HocBongAccess.Actor pp,HocBongAccess.Actor pp2){}
    Context seed() {
        return db().tx.execute(status -> {
            var base=db().seed();var f=data.h().base.fund.hsi.seed(base);data.h().eligible(f);
            data.h().base.fund.save(f,data.h().base.fund.preview(f));
            var principal=data.h().base.principal;
            when(data.h().base.auth.requireAcceptedWorkAccess(any(),any())).thenReturn(new AuthAccess.State(principal.accountId(),true,"1",true));
            when(db().identities.identify(any(),eq(false))).thenReturn(new FoundationAccess.Identity(base.actor().userId(),null,principal));
            when(db().roles.findActiveGlobalRole(base.actor().userId(),"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(base.actor().roleId())));
            long run=data.h().enqueue(f);data.h().worker.tinh(data.h().worker.nhan(run).orElseThrow());data.data.owner=base.actor().userId();
            grants.put(base.actor().userId(),Set.of(QuyenHocBong.DECISION,QuyenHocBong.READ,QuyenHocBong.UPLOAD));
            var c=new TaiLieuSqlIT.Context(f,run);var revision=data.save(c,data.all(c,null));
            var file=data.data.file("SYN-HB-T0845-RACE-"+UUID.randomUUID());var document=data.docs.taoChoHoiDong(f.round(),run,data.id(revision),data.data.command(file),UUID.randomUUID(),revision.view().etag(),base.actor()).view();
            var submitted=service.gui(f.round(),run,new Gui(data.id(revision),Long.parseLong(document.body().id()),Long.parseLong(document.body().version().id()),file.hash(),document.etag()),UUID.randomUUID(),service.nguCanh(f.round(),run,base.actor()).workflowEtag(),base.actor());
            long role=db().jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma=N'pho_truong_phong'",Long.class);
            var pp=new ArrayList<HocBongAccess.Actor>();for(int n=0;n<2;n++){long user=db().insert("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)","SYN-HB-T0845-RACE-PP-"+UUID.randomUUID()+"@example.invalid");grants.put(user,Set.of(QuyenHocBong.CONFIRM));pp.add(new HocBongAccess.Actor(user,null,role));}
            long review=Long.parseLong(submitted.view().body().review().id());
            System.out.println("T0845 SYN retained target=UPGRADE semester="+db().jdbc.queryForObject("SELECT ma FROM dbo.hoc_ky WHERE id=?",String.class,base.source())+" round="+f.round()+" run="+run+" review="+review);
            return new Context(f,run,review,submitted.view().etag(),pp.get(0),pp.get(1));
        });
    }
    record Outcome(String state,int session){}
    Outcome confirm(Context c,HocBongAccess.Actor actor,CountDownLatch start,CountDownLatch holding,CountDownLatch release) {
        AtomicInteger session=new AtomicInteger();
        try {
            return db().tx.execute(status -> {
                session.set(db().jdbc.queryForObject("SELECT @@SPID",Integer.class));await(start);
                var result=service.ketLuan(c.review(),"confirmed",null,UUID.randomUUID(),c.tag(),actor);
                if(holding!=null)holding.countDown();if(release!=null)await(release);
                return new Outcome(result.view().body().review().state(),session.get());
            });
        } catch(pbl6.ctsv.hocbong.exception.HocBongFailure e){return new Outcome(e.code(),session.get());}
    }
    static void await(CountDownLatch latch) {
        try{if(!latch.await(10,TimeUnit.SECONDS))throw new AssertionError("Race synchronization timed out");}catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError(e);}
    }
    @Test void twoAuthorizedPpProduceOneConfirmationAndOneStaleResponse() throws Exception {
        var c=seed();var start=new CountDownLatch(1);
        var a=workers.submit(() -> confirm(c,c.pp(),start,null,null));var b=workers.submit(() -> confirm(c,c.pp2(),start,null,null));start.countDown();
        var one=a.get(20,TimeUnit.SECONDS);var two=b.get(20,TimeUnit.SECONDS);
        assertThat(List.of(one.state(),two.state())).containsExactlyInAnyOrder("confirmed","VERSION_CONFLICT");assertThat(one.session()).isNotEqualTo(two.session());
        db().tx.executeWithoutResult(s -> {var view=service.doc(c.review(),c.pp()).body();assertThat(view.effectivity().rowCount()).isEqualTo(view.council().eligibleCount());assertThat(db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hb_nhat_ky WHERE loai_doi_tuong=N'hb_kiem_tra_ket_qua' AND doi_tuong_id=? AND hanh_dong=N'review.confirmed'",Integer.class,c.review())).isEqualTo(1);});
    }
    @ParameterizedTest @ValueSource(strings={"edit","delete"})
    void committedConfirmationBlocksConcurrentMemberMutation(String operation) throws Exception {
        var c=seed();var configured=data.h().base.fund.hsi.groups.configured;var f=c.f().group();
        var before=db().tx.execute(s -> {db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hoc_ky",Long.class);return configured.doc(f.groupId());});
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var start=new CountDownLatch(0);
        var confirmed=workers.submit(() -> confirm(c,c.pp(),start,entered,release));await(entered);
        var attempted=new CountDownLatch(1);AtomicInteger secondSession=new AtomicInteger();
        var mutation=workers.submit(() -> {
            try{return db().tx.execute(s -> {
                // Start a physical SQL transaction as the real identity/grant reads do at the HTTP boundary.
                secondSession.set(db().jdbc.queryForObject("SELECT TOP(1) @@SPID FROM dbo.hoc_ky",Integer.class));attempted.countDown();
                if(operation.equals("delete"))configured.xoa(f.groupId(),before.etag(),c.f().base().actor());
                else configured.sua(f.groupId(),new NhomCtdtValidator.Sua(List.of(f.a()),"stale-catalog"),before.etag(),c.f().base().actor());
                return "WRITTEN";
            });}catch(pbl6.ctsv.hocbong.exception.HocBongFailure e){return e.code();}
        });
        try{await(attempted);assertThat(mutation.isDone()).isFalse();}finally{release.countDown();}
        var winner=confirmed.get(20,TimeUnit.SECONDS);assertThat(winner.state()).isEqualTo("confirmed");assertThat(secondSession.get()).isNotEqualTo(winner.session());
        assertThat(mutation.get(20,TimeUnit.SECONDS)).isIn("VERSION_CONFLICT","GROUP_MEMBERSHIP_LOCKED");
        db().tx.executeWithoutResult(s -> {db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hoc_ky",Long.class);var after=configured.doc(f.groupId()).body();assertThat(after.membershipRevision()).isEqualTo(before.body().membershipRevision());assertThat(after.deleted()).isFalse();assertThat(after.editable()).isFalse();assertThat(after.programmes()).isEqualTo(before.body().programmes());});
    }
    @ParameterizedTest @ValueSource(strings={"edit","delete"})
    void memberMutationCommittedFirstMakesConfirmationStaleWithoutEffects(String operation) {
        var c=seed();var configured=data.h().base.fund.hsi.groups.configured;var f=c.f().group();
        db().tx.executeWithoutResult(s -> {
            db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hoc_ky",Long.class);
            var before=configured.doc(f.groupId());
            if(operation.equals("delete"))configured.xoa(f.groupId(),before.etag(),c.f().base().actor());
            else configured.sua(f.groupId(),new NhomCtdtValidator.Sua(List.of(f.a()),configured.nguon(f.cohort(),f.faculty(),f.national(),f.groupId()).catalogRevision()),before.etag(),c.f().base().actor());
        });
        assertThat(confirm(c,c.pp(),new CountDownLatch(0),null,null).state()).isEqualTo("PREPARED_DATA_CHANGED");
        db().tx.executeWithoutResult(s -> {assertThat(service.doc(c.review(),c.pp()).body().effectivity().rowCount()).isZero();assertThat(groups.doc(f.groupId()).getKhoaThanhVienLuc()).isNull();assertThat(repo.doc(c.review()).getTrangThai()).isEqualTo("submitted");});
    }
    @Test void detailRefreshAfterReadFenceCannotMixOldReviewWithEffectiveRows() throws Exception {
        var c=seed();var selected=new CountDownLatch(1);var resume=new CountDownLatch(1);var documentRows=spy(data.data.repo);var once=new AtomicBoolean();
        doAnswer(i -> {if(once.compareAndSet(false,true)){selected.countDown();await(resume);}return i.callRealMethod();}).when(documentRows).docNhatQuan(c.run());
        var reader=service(documentRows);
        var response=workers.submit(() -> db().tx.execute(s -> reader.doc(c.review(),c.pp())));await(selected);
        try{assertThat(confirm(c,c.pp2(),new CountDownLatch(0),null,null).state()).isEqualTo("confirmed");}finally{resume.countDown();}
        var after=response.get(20,TimeUnit.SECONDS).body();assertThat(after.review().state()).isEqualTo("confirmed");assertThat(after.effectivity().rowCount()).isEqualTo(after.council().eligibleCount());
    }
}
