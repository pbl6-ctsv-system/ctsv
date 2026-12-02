package pbl6.ctsv.hocbong.kkht.dotxet;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.kkht.snapshot.config.SnapshotConfiguration;
import pbl6.ctsv.hocbong.kkht.snapshot.repository.SnapshotHocVuRepository;
import pbl6.ctsv.hocbong.kkht.snapshot.service.LegacyAcademicFixture;
import pbl6.ctsv.hocbong.kkht.snapshot.validation.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Legacy V56 fixture/schema/read/replay regression. Fixture writes roll back; production fresh writes are retired. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SnapshotHocVuSqlIT {
    final HocVuNguonSqlIT source=new HocVuNguonSqlIT();
    AnnotationConfigApplicationContext wiring;LegacyAcademicFixture service;
    @BeforeAll void setup() throws Exception {
        source.setup();wiring=new AnnotationConfigApplicationContext();wiring.setParent(source.db.context);
        wiring.getEnvironment().getPropertySources().addFirst(new MapPropertySource("fixture",Map.of("ctsv.foundation.enabled","true")));
        wiring.registerBean(pbl6.ctsv.hocbong.kkht.hocvu.service.HocVuService.class,()->source.service);
        wiring.register(SnapshotConfiguration.class);wiring.refresh();service=new LegacyAcademicFixture(wiring.getBean(SnapshotHocVuRepository.class),source.db.context.getBean(pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository.class),source.db.query,source.service,source.db.context.getBean(QuyTacApDungAccess.class),source.db.context.getBean(NhatKyHocBongWriter.class),source.db.json,Clock.systemUTC());
    }
    @AfterAll void close(){if(wiring!=null)wiring.close();source.close();}
    void graduation(HocVuNguonSqlIT.Fixture f){source.db.jdbc.update("INSERT dbo.kkht_ho_so_ky(sinh_vien_id,hoc_ky_id,du_dieu_kien_tot_nghiep,nguon_tot_nghiep,moc_tot_nghiep) VALUES(?,?,0,N'SYN-data-owner','2026-12-01T00:00:00+00:00')",f.student(),Long.parseLong(source.db.query.detail(f.round()).body().hocKy().id()));}
    @Test void publishesExactImmutableComponentAndReadbackIncludingNotAssessedAndRetakes(){source.fixture(f->{
        graduation(f);int revision=source.db.query.detail(f.round()).body().inputRevision();
        var made=service.chup(f.round(),f.tag(),UUID.randomUUID(),f.base().actor());var b=made.body();long batch=Long.parseLong(b.id());
        assertThat(made.replayed()).isFalse();assertThat(b.studentCount()).isEqualTo(2);assertThat(b.courseCount()).isEqualTo(2);assertThat(b.notAssessedCount()).isEqualTo(1);
        assertThat(b.preparedRevision()).matches("[A-Za-z0-9_-]{43}");assertThat(b.roundEtag()).isNotEqualTo(f.tag());
        assertThat(source.db.query.detail(f.round()).body().inputRevision()).isEqualTo(revision);assertThat(service.doc(f.round(),batch)).isEqualTo(b);
        var students=service.sinhVien(f.round(),batch,null,new int[]{0,20});assertThat(students.totalElements()).isEqualTo(2);
        assertThat(students.items().getFirst().academicAverage()).isEqualTo("9.123456789");assertThat(students.items().getFirst().graduationEligible()).isFalse();
        var skipped=service.sinhVien(f.round(),batch,true,new int[]{0,20});assertThat(skipped.items()).hasSize(1);assertThat(skipped.items().getFirst().academicAverage()).isNull();
        assertThat(skipped.items().getFirst().notAssessedReason()).isEqualTo(HocVuSnapshotValidator.KHONG_XET);
        assertThat(service.hocPhan(f.round(),batch,f.student(),new int[]{0,20}).items()).extracting(h->h.grade()).containsExactly("4.5","8.5");
        String raw=source.db.jdbc.queryForObject("SELECT nguon_json FROM dbo.kkht_snapshot_sinh_vien WHERE lan_dong_bo_id=? AND sinh_vien_id=?",String.class,batch,f.student());assertThat(raw).contains("SYN-data-owner","SYN-map-v1");
        source.db.jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET diem_tb_hoc_bong=7 WHERE sinh_vien_id=?",f.student());
        assertThat(service.sinhVien(f.round(),batch,false,new int[]{0,20}).items().getFirst().academicAverage()).isEqualTo("9.123456789");
    });}
    @Test void replaysReceiptAfterSourceChangeAndRejectsSameKeyDifferentIntent(){source.fixture(f->{
        graduation(f);var key=UUID.randomUUID();var made=service.chup(f.round(),f.tag(),key,f.base().actor());
        source.db.jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET diem_tb_hoc_bong=6 WHERE sinh_vien_id=?",f.student());
        assertThat(service.chup(f.round(),f.tag(),key,f.base().actor()).body()).isEqualTo(made.body());
        assertThat(service.chup(f.round(),f.tag(),key,f.base().actor()).replayed()).isTrue();assertThat(service.receipt(f.round(),key,f.base().actor())).isEqualTo(made.body());
        assertThatThrownBy(()->service.chup(f.round(),made.body().roundEtag(),key,f.base().actor())).hasMessage("IDEMPOTENCY_KEY_REUSED");
        assertThatThrownBy(()->service.receipt(f.round(),key,new HocBongAccess.Actor(f.base().actor().userId()+1,null,f.base().actor().roleId()))).hasMessage("NOT_FOUND");
        assertThat(source.db.jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_lan_dong_bo",Long.class)).isEqualTo(1);
    });}
    @Test void missingGraduationBlocksBeforeAnySnapshotProfileAuditOrRootMutation(){source.fixture(f->{
        long audit=source.db.jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky",Long.class);
        assertThatThrownBy(()->service.chup(f.round(),f.tag(),UUID.randomUUID(),f.base().actor())).isInstanceOfSatisfying(DuLieuHocVuFailure.class,e->assertThat(e.errors()).anySatisfy(x->assertThat(x.field()).isEqualTo("graduationEligible")));
        for(String table:List.of("hb_lan_dong_bo","kkht_ho_so_ky","kkht_snapshot_sinh_vien","kkht_snapshot_hoc_phan"))assertThat(source.db.jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo."+table,Long.class)).isZero();
        assertThat(source.db.query.detail(f.round()).etag()).isEqualTo(f.tag());assertThat(source.db.jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky",Long.class)).isEqualTo(audit);
    });}
    @Test void oldTagRejectsBeforeValidationAndChangedMembershipCannotBeSilentlyIgnored(){source.fixture(f->{
        assertThatThrownBy(()->service.chup(f.round(),"\"old\"",UUID.randomUUID(),f.base().actor())).hasMessage("VERSION_CONFLICT");
        source.db.jdbc.update("INSERT dbo.sinh_vien(mssv,chuong_trinh_hien_tai_id) VALUES(?,?)","SYN-HB-T043-"+UUID.randomUUID(),f.program());
        assertThatThrownBy(()->service.chup(f.round(),f.tag(),UUID.randomUUID(),f.base().actor())).hasMessage("SCOPE_SOURCE_CHANGED");
    });}
    @Test void snapshotStudentsRejectUpdate(){source.fixture(f->{graduation(f);service.chup(f.round(),f.tag(),UUID.randomUUID(),f.base().actor());assertThatThrownBy(()->source.db.jdbc.update("UPDATE dbo.kkht_snapshot_sinh_vien SET diem_tb_hb=10 WHERE sinh_vien_id=?",f.student())).hasStackTraceContaining("51960");});}
    @Test void snapshotCoursesRejectDelete(){source.fixture(f->{graduation(f);service.chup(f.round(),f.tag(),UUID.randomUUID(),f.base().actor());assertThatThrownBy(()->source.db.jdbc.update("DELETE FROM dbo.kkht_snapshot_hoc_phan WHERE diem_ky_hoc_nguon_id=?",f.mark())).hasStackTraceContaining("51960");});}
    @Test void publishedBatchRejectsMutation(){source.fixture(f->{graduation(f);var b=service.chup(f.round(),f.tag(),UUID.randomUUID(),f.base().actor()).body();assertThatThrownBy(()->source.db.jdbc.update("UPDATE dbo.hb_lan_dong_bo SET so_sinh_vien=0 WHERE id=?",Long.parseLong(b.id()))).isInstanceOf(org.springframework.dao.DataAccessException.class);});}
    @Test void auditFailureRollsBackAllPublishedContentAndRoot(){
        long before=source.db.jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_lan_dong_bo",Long.class);
        source.fixture(f->{graduation(f);var audit=mock(NhatKyHocBongWriter.class);doThrow(new IllegalStateException("SYN-audit-fault")).when(audit).ghi(any());
            var failing=new LegacyAcademicFixture(wiring.getBean(SnapshotHocVuRepository.class),source.db.context.getBean(pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository.class),source.db.query,source.service,source.db.context.getBean(QuyTacApDungAccess.class),audit,source.db.json,Clock.systemUTC());
            assertThatThrownBy(()->source.db.tx.execute(s->failing.chup(f.round(),f.tag(),UUID.randomUUID(),f.base().actor()))).hasMessage("SYN-audit-fault");
        });
        assertThat(source.db.jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_lan_dong_bo",Long.class)).isEqualTo(before);
        for(String table:List.of("kkht_ho_so_ky","kkht_snapshot_sinh_vien","kkht_snapshot_hoc_phan"))assertThat(source.db.jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo."+table,Long.class)).isZero();
    }
    @Test void realMvcReplaysStoredHistoryReadsAndDeniesStudent() {source.fixture(f->{
        graduation(f);var key=UUID.randomUUID();service.chup(f.round(),f.tag(),key,f.base().actor());
        var production=wiring.getBean("snapshotHocVuService",pbl6.ctsv.hocbong.kkht.snapshot.service.SnapshotHocVuService.class);
        var auth=mock(pbl6.ctsv.auth.AuthAccess.class);
        var principal=new pbl6.ctsv.auth.AuthAccess.Principal("SYN-http",UUID.randomUUID(),0);
        var denied=new pbl6.ctsv.auth.AuthAccess.Principal("SYN-student",UUID.randomUUID(),0);
        when(auth.verifyAccessToken("cv")).thenReturn(principal);when(auth.verifyAccessToken("student")).thenReturn(denied);
        when(source.db.identities.identify(principal,true)).thenReturn(new pbl6.ctsv.foundation.api.FoundationAccess.Identity(f.base().actor().userId(),null,principal));
        when(source.db.identities.identify(denied,true)).thenReturn(new pbl6.ctsv.foundation.api.FoundationAccess.Identity(999999,null,denied));
        when(source.db.roles.findActiveGlobalRole(f.base().actor().userId(),"HOC_BONG","hoc_bong_chuyen_vien")).thenReturn(Optional.of(new pbl6.ctsv.foundation.api.FoundationRoleAccess.ActiveRole(f.base().actor().roleId())));
        when(source.db.roles.findActiveGlobalRole(999999,"HOC_BONG","hoc_bong_chuyen_vien")).thenReturn(Optional.empty());
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(new pbl6.ctsv.hocbong.kkht.snapshot.controller.SnapshotHocVuController(auth,source.db.context.getBean(HocBongAccess.class),source.db.json,production)).setControllerAdvice(new pbl6.ctsv.hocbong.web.HocBongErrors()).build();
        String path="/api/ctsv/hoc-bong/kkht/dot-xet/"+f.round()+"/snapshot-hoc-vu";
        try{
            var response=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path).header("Authorization","Bearer cv").header("If-Match",f.tag()).header("Idempotency-Key",key.toString()).contentType("application/json").content("{}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()).andReturn().getResponse();
            String id=source.db.json.readTree(response.getContentAsByteArray()).path("id").asText();
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path).header("Authorization","Bearer cv").header("If-Match",f.tag()).header("Idempotency-Key",key.toString()).contentType("application/json").content("{}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.id").value(id));
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path+"/"+id+"/sinh-vien?khongXet=true").header("Authorization","Bearer cv"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.items[0].notAssessedReason").value(HocVuSnapshotValidator.KHONG_XET));
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path+"/bad").header("Authorization","Bearer student")).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
        }catch(Exception e){throw new AssertionError(e);}
    });}
    @Test void secondConnectionTimesOutOnExistingFenceWithoutCreatingDuplicateContent(){source.fixture(f->{
        var executor=java.util.concurrent.Executors.newSingleThreadExecutor();
        try{
            var result=executor.submit(()->{try{return source.db.tx.execute(s->{service.chup(f.round(),f.tag(),UUID.randomUUID(),f.base().actor());return "unexpected";});}catch(pbl6.ctsv.hocbong.exception.HocBongFailure e){return e.status()+":"+e.code();}});
            assertThat(result.get(12,java.util.concurrent.TimeUnit.SECONDS)).isEqualTo("503:DEPENDENCY_UNAVAILABLE");
            assertThat(source.db.jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_lan_dong_bo",Long.class)).isZero();
        }catch(Exception e){throw new AssertionError(e);}finally{executor.shutdownNow();}
    });}
    @Test void publishedBatchCannotAcceptExtraCourseRows(){source.fixture(f->{
        graduation(f);service.chup(f.round(),f.tag(),UUID.randomUUID(),f.base().actor());
        long newGrade=source.grade(f.student(),f.base().source(),f.external(),f.course(),BigDecimal.TEN,"0");
        assertThatThrownBy(()->source.db.jdbc.update("INSERT dbo.kkht_snapshot_hoc_phan(snapshot_id,diem_ky_hoc_nguon_id,hoc_phan_id,nguon_json) SELECT TOP(1) snapshot_id,?,hoc_phan_id,N'{}' FROM dbo.kkht_snapshot_hoc_phan",newGrade))
            .isInstanceOf(org.springframework.dao.DataAccessException.class);
    });}
    @Test void notAssessedStudentRetainsFullSourceGradePrecisionWithoutRequiringIt(){source.fixture(f->{
        graduation(f);source.grade(f.nullStudent(),f.base().source(),f.external(),f.course(),new BigDecimal("10000000000.1234567890"),"0");
        var made=service.chup(f.round(),f.tag(),UUID.randomUUID(),f.base().actor()).body();
        assertThat(service.hocPhan(f.round(),Long.parseLong(made.id()),f.nullStudent(),new int[]{0,20}).items().getFirst().grade()).isEqualTo("10000000000.123456789");
    });}
    @Test void refreshedComponentCapturesNewGraduationValueWithoutRewritingHistory(){source.fixture(f->{
        graduation(f);var first=service.chup(f.round(),f.tag(),UUID.randomUUID(),f.base().actor()).body();
        source.db.jdbc.update("UPDATE dbo.kkht_ho_so_ky SET du_dieu_kien_tot_nghiep=1,nguon_tot_nghiep=N'SYN-owner-v2' WHERE sinh_vien_id=?",f.student());
        var second=service.chup(f.round(),first.roundEtag(),UUID.randomUUID(),f.base().actor()).body();
        assertThat(second.preparedRevision()).isNotEqualTo(first.preparedRevision());
        assertThat(service.sinhVien(f.round(),Long.parseLong(first.id()),false,new int[]{0,20}).items().getFirst().graduationEligible()).isFalse();
        assertThat(service.sinhVien(f.round(),Long.parseLong(second.id()),false,new int[]{0,20}).items().getFirst().graduationEligible()).isTrue();
    });}
    @Test void preparingIsHiddenAndProfileIdentityCannotBeCrossed(){source.fixture(f->{
        graduation(f);long original=Long.parseLong(service.chup(f.round(),f.tag(),UUID.randomUUID(),f.base().actor()).body().id());
        long preparing=source.db.insert("""
            DECLARE @ids TABLE(id bigint);
            INSERT dbo.hb_lan_dong_bo(dot_xet_id,hoc_ky_id,hoc_ky_nguon_id,pham_vi_id,quy_tac_id,phien_ban_dau_vao,loai,trang_thai,phien_thanh_vien,phien_nguon,ngu_canh_json,quy_tac_json,nguoi_tao_id,ma_yeu_cau,bam_yeu_cau,so_sinh_vien,so_hoc_phan,so_khong_xet,tao_luc)
            OUTPUT INSERTED.id INTO @ids SELECT dot_xet_id,hoc_ky_id,hoc_ky_nguon_id,pham_vi_id,quy_tac_id,phien_ban_dau_vao,loai,N'PREPARING',phien_thanh_vien,phien_nguon,ngu_canh_json,quy_tac_json,nguoi_tao_id,NEWID(),bam_yeu_cau,so_sinh_vien,so_hoc_phan,so_khong_xet,tao_luc FROM dbo.hb_lan_dong_bo WHERE id=?;
            SELECT id FROM @ids;
            """,original);
        assertThatThrownBy(()->service.doc(f.round(),preparing)).hasMessage("NOT_FOUND");
        long wrongProfile=source.db.jdbc.queryForObject("SELECT id FROM dbo.kkht_ho_so_ky WHERE sinh_vien_id=?",Long.class,f.nullStudent());
        assertThatThrownBy(()->source.db.jdbc.update("""
            INSERT dbo.kkht_snapshot_sinh_vien(lan_dong_bo_id,ho_so_ky_id,sinh_vien_id,hoc_ky_id,chuong_trinh_dao_tao_id,nganh_quoc_gia_id,diem_tb_hb,drl,nguon_json)
            SELECT ?,?,sinh_vien_id,hoc_ky_id,chuong_trinh_dao_tao_id,nganh_quoc_gia_id,diem_tb_hb,drl,nguon_json FROM dbo.kkht_snapshot_sinh_vien WHERE lan_dong_bo_id=? AND sinh_vien_id=?
            """,preparing,wrongProfile,original,f.student())).hasStackTraceContaining("fk_kkht_snapshot_ho_so");
    });}
    @Test void profileUniquenessRejectsDuplicateStudentSemester(){source.fixture(f->{
        graduation(f);assertThatThrownBy(()->graduation(f)).hasStackTraceContaining("uq_kkht_ho_so_sv_ky");
    });}
    @Test void databaseCheckRequiresExplicitReasonForNullAverage(){source.fixture(f->{
        graduation(f);service.chup(f.round(),f.tag(),UUID.randomUUID(),f.base().actor());
        assertThatThrownBy(()->source.db.jdbc.update("UPDATE dbo.kkht_snapshot_sinh_vien SET diem_tb_hb=NULL WHERE sinh_vien_id=?",f.student())).hasStackTraceContaining("ck_kkht_snapshot_no_average");
    });}
}
