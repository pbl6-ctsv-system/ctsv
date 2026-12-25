package pbl6.ctsv.hocbong.kkht.dotxet;

import java.util.*;
import org.junit.jupiter.api.*;
import pbl6.ctsv.hocbong.kkht.thongke.*;
import pbl6.ctsv.hocbong.kkht.thongke.ThongKeDtos.*;
import static org.assertj.core.api.Assertions.*;

/** Existing guarded TEST only. Real worker/Council/confirmation/read projections; Auth/storage synthetic. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@org.junit.jupiter.api.parallel.Execution(org.junit.jupiter.api.parallel.ExecutionMode.SAME_THREAD)
class ThongKeSqlIT {
    final KiemTraSqlIT review=new KiemTraSqlIT();T103TestDatabase database;ThongKeService stats;
    HocBongSqlFixture db(){return review.db();}
    @BeforeAll void setup()throws Exception{
        if(!Boolean.getBoolean("hocbong.statistics.test.enabled"))throw new IllegalStateException("Statistics TEST opt-in required");
        database=T103TestDatabase.open();
        review.data.h().base.fund.hsi.groups.db=new HocBongSqlFixture(){
            @Override javax.sql.DataSource database(){return database.source;}
            @Override void configureContext(org.springframework.context.annotation.AnnotationConfigApplicationContext c){c.register(pbl6.ctsv.hocbong.kkht.hocky.config.HocKyHeThongConfiguration.class,ThongKeConfiguration.class);}
        };
        try{review.setup();stats=db().context.getBean(ThongKeService.class);}catch(Exception|AssertionError e){try{review.close();}catch(Exception suppressed){e.addSuppressed(suppressed);}database.close();database=null;throw e;}
    }
    @AfterAll void close()throws Exception{if(database==null)return;try{review.close();database.verifyUnchanged();}finally{database.close();}}
    @BeforeEach void label(TestInfo info){System.out.println("STATISTICS_SQL_CASE="+info.getDisplayName());}
    Filters query(KiemTraSqlIT.Context c){return new Filters("2088-2089",""+c.source().fixture().base().source(),""+c.round(),null,null,null,null);}
    @Test void submittedReturnedAndResubmittedReviewCountsOnceOnlyAfterConfirmationAndReadsDoNotWrite(){
        review.fixture(true,c->{
            var q=query(c);var before=stats.report(q);assertThat(before.progress().roundCount()).isEqualTo(1);assertThat(before.totals().awardCount()).isZero();assertThat(before.funds()).isNull();
            var sent=review.send(c);assertThat(stats.report(q).totals().awardCount()).isZero();
            review.service.ketLuan(review.id(sent),"changes_requested","SYN statistics return",UUID.randomUUID(),sent.view().etag(),c.pp());
            var second=review.send(c);var confirmed=review.service.ketLuan(review.id(second),"confirmed",null,UUID.randomUUID(),second.view().etag(),c.pp()).view().body();
            var snapshot=db().jdbc.queryForMap("SELECT result_hash,ket_qua_cong_bo_json FROM dbo.kkht_lan_xet WHERE id=?",c.run());
            long audit=db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky",Long.class);
            var catalogue=stats.catalogue("2088-2089");assertThat(catalogue.rounds()).anySatisfy(r->{assertThat(r.id()).isEqualTo(""+c.round());assertThat(r.confirmed()).isTrue();});
            var report=stats.report(q);assertThat(report.totals().finalAmount()).isEqualTo(confirmed.effectivity().totalAmount());assertThat(report.totals().awardCount()).isEqualTo(confirmed.effectivity().grantedCount());
            assertThat(report.progress().confirmedRoundCount()).isEqualTo(1);assertThat(report.progress().publishedRoundCount()).isZero();assertThat(report.groups()).hasSize(1);
            assertThat(report.totals().assessmentCount()).isEqualTo(report.totals().eligibleCount()+report.totals().failedCount()+report.totals().notAssessedCount());
            String faculty=report.groups().getFirst().group().facultyName();
            db().jdbc.update("UPDATE dbo.don_vi SET ten=N'SYN renamed after confirmation' WHERE id=?",c.source().fixture().group().faculty());
            assertThat(stats.report(q).groups().getFirst().group().facultyName()).isEqualTo(faculty);
            assertThat(db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky",Long.class)).isEqualTo(audit);
            assertThat(db().jdbc.queryForMap("SELECT result_hash,ket_qua_cong_bo_json FROM dbo.kkht_lan_xet WHERE id=?",c.run())).isEqualTo(snapshot);
        });
    }
    @Test void zeroEligibleConfirmedReviewKeepsActualFundAndNotAssessedStudentsWithoutInventingDecisions(){
        review.fixture(f->db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET diem_tb_hoc_bong=NULL WHERE hoc_ky_id=?",f.base().source()),false,c->{
            var sent=review.send(c);review.service.ketLuan(review.id(sent),"confirmed",null,UUID.randomUUID(),sent.view().etag(),c.pp());
            var r=stats.report(query(c));assertThat(r.totals().eligibleCount()).isZero();assertThat(r.totals().notAssessedCount()).isEqualTo(2);assertThat(r.totals().awardCount()).isZero();
            assertThat(r.totals().notGrantedCount()).isZero();assertThat(r.funds()).isNotNull();assertThat(r.groups()).hasSize(1);assertThat(review.effective(c.revision())).isZero();
        });
    }
    @Test void zeroStudentConfirmedManifestStillReturnsGroupAndMoney(){
        review.fixture(f->{
            db().jdbc.update("UPDATE dbo.sinh_vien SET chuong_trinh_hien_tai_id=NULL WHERE id IN(?,?)",f.a(),f.b());
            db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET dang_hien_dien_nguon=0 WHERE hoc_ky_id=?",f.base().source());
            review.data.h().base.fund.save(f,review.data.h().base.fund.preview(f));
        },false,c->{
            var sent=review.send(c);review.service.ketLuan(review.id(sent),"confirmed",null,UUID.randomUUID(),sent.view().etag(),c.pp());
            var r=stats.report(query(c));assertThat(r.totals().assessmentCount()).isZero();assertThat(r.groups()).hasSize(1);assertThat(r.groups().getFirst().funds()).isNotNull();assertThat(r.funds().grantedAmount()).isEqualTo("0");
        });
    }
}
