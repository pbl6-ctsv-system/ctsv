package pbl6.ctsv.hocbong.kkht.dotxet;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.config.QuyConfiguration;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.entity.*;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.repository.QuyRepository;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.service.*;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.dto.QuyDtos.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real SQL Server migration/JPA/provider/CAS/audit. All business fixtures roll back. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class QuyNhomSqlIT {
    final HsiDuLieuSqlIT hsi=new HsiDuLieuSqlIT();AnnotationConfigApplicationContext wiring;QuyService service;QuyRepository repo;
    HocBongSqlFixture db(){return hsi.db();}
    @BeforeAll void setup()throws Exception{
        hsi.setup();wiring=new AnnotationConfigApplicationContext();wiring.setParent(hsi.wiring);
        wiring.getEnvironment().getPropertySources().addFirst(new MapPropertySource("fund",Map.of("ctsv.foundation.enabled","true")));
        wiring.register(QuyConfiguration.class);wiring.refresh();service=wiring.getBean(QuyService.class);repo=wiring.getBean(QuyRepository.class);
    }
    @AfterAll void close(){if(wiring!=null)wiring.close();hsi.close();}
    void fixture(java.util.function.Consumer<HsiDuLieuSqlIT.Fixture> work){hsi.fixture(f->{
        assertThat(db().jdbc.queryForObject("SELECT so_du_ky_truoc FROM dbo.kkht_nhom_quy WHERE hoc_ky_id=? AND nhom_ctdt_id=?",BigDecimal.class,f.base().source(),f.group().groupId())).isEqualByComparingTo("-100.000000000001");work.accept(f);
    });}
    XemTruoc preview(HsiDuLieuSqlIT.Fixture f){return service.xemTruoc(f.round(),f.group().cohort(),f.group().groupId(),f.tag());}
    DaLuu save(HsiDuLieuSqlIT.Fixture f,XemTruoc p){return service.luu(f.round(),f.group().cohort(),f.group().groupId(),f.tag(),p.fundEtag(),p.previewRevision(),f.base().actor());}
    long count(String table){return db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo."+table,Long.class);}
    @Test void previewReadsAllTuitionAndWritesNothingEvenWhenEligibilityFactsAreMissing(){fixture(f->{
        db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET diem_ren_luyen_nguon=NULL,du_dieu_kien_tot_nghiep=NULL WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
        long audit=count("hb_nhat_ky"),versions=count("kkht_phien_quy");var root=hsi.groups.writer.doc(f.round());
        var p=preview(f);assertThat(p.studentCount()).isEqualTo(2);assertThat(p.totalTuition()).isEqualTo("323.423456789");
        assertThat(p.generatedFund()).isEqualTo("25.87387654312");assertThat(p.budget()).isEqualTo("-74.126123456881");
        assertThat(preview(f)).isEqualTo(p);assertThat(count("hb_nhat_ky")).isEqualTo(audit);assertThat(count("kkht_phien_quy")).isEqualTo(versions);
        assertThat(hsi.groups.writer.doc(f.round())).isEqualTo(root);
    });}
    @Test void newGroupListRetainsItsExplicitCreationBalanceBeforeFirstFundVersion(){hsi.fixture(f->{
        var list=service.danhSach(f.round());assertThat(list.groups()).singleElement().satisfies(g->{assertThat(g.fund().sourceOpeningBalance()).isEqualTo("-100.000000000001");assertThat(g.fund().rootId()).isNotNull();assertThat(g.fund().current()).isNull();});
        assertThat(preview(f).openingBalance()).isEqualTo("-100.000000000001");
    });}
    @Test void missingBalanceValueIsNotDefaulted(){fixture(f->{db().jdbc.update("UPDATE dbo.kkht_nhom_quy SET so_du_ky_truoc=NULL WHERE hoc_ky_id=?",f.base().source());assertThatThrownBy(()->preview(f)).hasMessage("FUND_BALANCE_MISSING");});}
    @Test void appendPublishesExactVersionAndAuditAtomicallyAndNoOpKeepsTagPointerAuditAndRound(){fixture(f->{
        var p=preview(f);long audits=count("hb_nhat_ky");var before=hsi.groups.writer.doc(f.round());var saved=save(f,p);
        assertThat(saved.changed()).isTrue();assertThat(saved.fundEtag()).isNotEqualTo(p.fundEtag());assertThat(saved.fund().current().version()).isEqualTo(1);
        assertThat(saved.fund().current().budget()).isEqualTo(p.budget());assertThat(count("hb_nhat_ky")).isEqualTo(audits+1);
        var again=save(f,preview(f));assertThat(again.changed()).isFalse();assertThat(again.fundEtag()).isEqualTo(saved.fundEtag());assertThat(again.fund()).isEqualTo(saved.fund());
        assertThat(count("hb_nhat_ky")).isEqualTo(audits+1);assertThat(hsi.groups.writer.doc(f.round())).isEqualTo(before);
        assertThatThrownBy(()->save(f,p)).hasMessage("VERSION_CONFLICT");
    });}
    @Test void sourceChangeRequiresNewPreviewAndPreservesTheEarlierVersionAndItsBalance(){fixture(f->{
        var first=save(f,preview(f));var before=preview(f);
        db().jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET hoc_phi_da_nop=300 WHERE sinh_vien_id=? AND hoc_ky_id=?",f.b(),f.base().source());
        assertThatThrownBy(()->save(f,before)).hasMessage("FUND_SOURCE_CHANGED");var second=save(f,preview(f));
        assertThat(second.fund().current().version()).isEqualTo(2);assertThat(second.fund().current().previousVersionId()).isEqualTo(first.fund().current().id());
        assertThat(second.fund().current().totalTuition()).isEqualTo("423.123456789");
        var old=service.phien(f.round(),f.group().cohort(),f.group().groupId(),Long.parseLong(first.fund().current().id()));assertThat(old.body()).isEqualTo(first.fund().current());
        var history=service.lichSu(f.round(),f.group().cohort(),f.group().groupId(),new int[]{0,1});assertThat(history.totalElements()).isEqualTo(2);assertThat(history.items()).extracting(Phien::version).containsExactly(2);
    });}
    @Test void academicEligibilityChangesDoNotCreateAnotherFinancialVersion(){fixture(f->{var first=save(f,preview(f));
        db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET diem_tb_hoc_bong=NULL,diem_ren_luyen_nguon=NULL,du_dieu_kien_tot_nghiep=NULL WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
        var after=save(f,preview(f));assertThat(after.changed()).isFalse();assertThat(after.fundEtag()).isEqualTo(first.fundEtag());assertThat(after.fund()).isEqualTo(first.fund());
    });}
    @Test void ownerBalanceChangeInvalidatesTagAndAppendsWithExactNewBalance(){fixture(f->{var first=save(f,preview(f));var old=preview(f);
        db().jdbc.update("UPDATE dbo.kkht_nhom_quy SET so_du_ky_truoc=? WHERE hoc_ky_id=?",new BigDecimal("0.123456789012"),f.base().source());
        assertThatThrownBy(()->save(f,old)).hasMessage("VERSION_CONFLICT");var next=save(f,preview(f));assertThat(next.fund().current().version()).isEqualTo(2);
        assertThat(next.fund().current().openingBalance()).isEqualTo("0.123456789012");assertThat(next.fund().current().budget()).isEqualTo("25.997333332132");
        assertThat(service.phien(f.round(),f.group().cohort(),f.group().groupId(),Long.parseLong(first.fund().current().id())).body().openingBalance()).isEqualTo("-100.000000000001");
    });}
    @Test void twoRoundsShareOneBudgetAndDoNotAddItAgain(){fixture(f->{var first=save(f,preview(f));var command=hsi.groups.command(f.base(),f.group());
        // Persist the second valid draft as a fixture. Creating it through the public writer requires
        // a completed engine proof (outside T03.5); never fabricate that proof or relax its guard.
        var round=new pbl6.ctsv.hocbong.kkht.dotxet.entity.DotXet();round.setHocKyFoundationId(f.base().source());round.setNumber(2);
        round.setName("SYN second fund context");round.setStatus("draft");round.setCreatedBy(f.base().actor().userId());
        var rounds=db().context.getBean(pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository.class);rounds.persist(round);long id=round.getId();
        var selected=hsi.groups.scope.xacDinh(f.base().source(),command.catalogRevision(),command.scope(),id);
        long scope=hsi.groups.scope.luu(id,1,selected,f.base().actor(),OffsetDateTime.now(ZoneOffset.UTC));
        rounds.changeInputs(id,rounds.khoaDotXet(id),scope,f.base().rule(),false,"KHONG_LOC",1);
        var other=hsi.groups.writer.doc(id);
        var p=service.xemTruoc(id,f.group().cohort(),f.group().groupId(),other.etag());var second=service.luu(id,f.group().cohort(),f.group().groupId(),other.etag(),p.fundEtag(),p.previewRevision(),f.base().actor());
        assertThat(second.changed()).isFalse();assertThat(second.fund()).isEqualTo(first.fund());assertThat(second.fundEtag()).isEqualTo(first.fundEtag());
    });}
    @Test void groupAndVersionCannotBeReadAcrossAnotherScope(){fixture(f->{var saved=save(f,preview(f));
        assertThatThrownBy(()->service.phien(f.round(),f.group().cohort()+10000,f.group().groupId(),Long.parseLong(saved.fund().current().id()))).hasMessage("NOT_FOUND");
        assertThatThrownBy(()->service.phien(f.round(),f.group().cohort(),f.group().groupId(),Long.MAX_VALUE)).hasMessage("NOT_FOUND");
    });}
    @Test void existingVersionFromAnotherFundCannotBeReadUnderThisGroup(){fixture(f->{
        boolean retainedTarget=Boolean.getBoolean("hocbong.fund.exclusions.test.enabled");String otherCode=retainedTarget?"8920":"8820";
        assertThat(db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hoc_ky WHERE ma=?",Integer.class,otherCode)).isZero();
        long otherTerm=db().insert("INSERT dbo.hoc_ky(ma,ten,ngay_bat_dau) OUTPUT INSERTED.id VALUES(?,?,?)",otherCode,"SYN-NCTDT-FOREIGN-"+UUID.randomUUID(),retainedTarget?"2090-01-01":"2089-01-01");
        db().jdbc.update("INSERT dbo.kkht_nhom_quy(hoc_ky_id,khoa_hoc_id,nhom_ctdt_id,so_du_ky_truoc) VALUES(?,?,?,0)",otherTerm,f.group().cohort(),f.group().groupId());
        var foreign=repo.khoa(otherTerm,f.group().cohort(),f.group().groupId(),true);
        var version=new PhienQuy(foreign,null,0,TinhTienQuy.tinh(BigDecimal.ZERO,BigDecimal.ZERO),"a".repeat(43),"{}",f.base().actor().userId(),OffsetDateTime.now(ZoneOffset.UTC),UUID.randomUUID());repo.them(version);
        assertThat(db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_phien_quy WHERE id=?",Long.class,version.getId())).isEqualTo(1);
        assertThatThrownBy(()->service.phien(f.round(),f.group().cohort(),f.group().groupId(),version.getId())).hasMessage("NOT_FOUND");
    });}
    @Test void missingFeeIsSkippedInPreviewAndPersistedOnlyOnConfirmation(){fixture(f->{db().jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET dang_hien_dien_nguon=0 WHERE sinh_vien_id=? AND hoc_ky_id=?",f.b(),f.base().source());
        long versions=count("kkht_phien_quy"),audits=count("hb_nhat_ky");var p=preview(f);
        assertThat(p.studentCount()).isEqualTo(1);assertThat(p.totalTuition()).isEqualTo("123.123456789");
        assertThat(p.excludedStudents()).singleElement().satisfies(s->{assertThat(s.studentId()).isEqualTo(""+f.b());assertThat(s.reasons()).containsExactly("MISSING_TUITION");});
        assertThat(count("kkht_phien_quy")).isEqualTo(versions);assertThat(count("hb_nhat_ky")).isEqualTo(audits);
        var saved=save(f,p);var basis=saved.fund().current().basis();assertThat(basis.path("financialPolicy").asText()).isEqualTo("VALID_STUDENTS_ONLY_V1");
        assertThat(basis.path("excludedStudents").get(0).path("studentId").asText()).isEqualTo(""+f.b());assertThat(count("kkht_phien_quy")).isEqualTo(versions+1);
        assertThat(save(f,preview(f)).changed()).isFalse();
        db().jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET dang_hien_dien_nguon=1 WHERE sinh_vien_id=? AND hoc_ky_id=?",f.b(),f.base().source());
        assertThat(service.phien(f.round(),f.group().cohort(),f.group().groupId(),Long.parseLong(saved.fund().current().id())).body().basis()).isEqualTo(basis);
        var next=save(f,preview(f));assertThat(next.fund().current().basis().path("excludedStudents")).isEmpty();assertThat(next.fund().current().studentCount()).isEqualTo(2);
    });}
    @Test void duplicateAcademicAndAbsentStudentAreSkippedWithoutChangingSource(){fixture(f->{
        db().jdbc.update("INSERT dbo.du_lieu_hoc_vu_dong_bo(sinh_vien_id,hoc_ky_id,chuong_trinh_dao_tao_id) VALUES(?,?,?)",f.a(),f.base().source(),f.group().a());
        db().jdbc.update("UPDATE dbo.sinh_vien SET dang_hien_dien_nguon=0 WHERE id=?",f.b());
        var p=preview(f);assertThat(p.studentCount()).isZero();assertThat(p.totalTuition()).isEqualTo("0");assertThat(p.budget()).isEqualTo(p.openingBalance());
        assertThat(p.excludedStudents()).hasSize(2);assertThat(p.excludedStudents()).filteredOn(s->s.studentId().equals(""+f.a())).singleElement().satisfies(s->assertThat(s.reasons()).contains("AMBIGUOUS_ACADEMIC"));
        assertThat(p.excludedStudents()).filteredOn(s->s.studentId().equals(""+f.b())).singleElement().satisfies(s->assertThat(s.reasons()).contains("SOURCE_NOT_PRESENT"));
        var saved=save(f,p);assertThat(saved.fund().current().basis().path("excludedStudents")).hasSize(2);
        assertThat(db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.du_lieu_hoc_vu_dong_bo WHERE sinh_vien_id=? AND hoc_ky_id=?",Integer.class,f.a(),f.base().source())).isEqualTo(2);
    });}
    @Test void sameMoneyButChangedExclusionReasonStalesThePreviewAndCreatesAnotherAuditedVersion(){fixture(f->{
        db().jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET dang_hien_dien_nguon=0 WHERE sinh_vien_id=? AND hoc_ky_id=?",f.b(),f.base().source());
        var first=save(f,preview(f));var stale=preview(f);
        db().jdbc.update("UPDATE dbo.sinh_vien SET dang_hien_dien_nguon=0 WHERE id=?",f.b());
        assertThatThrownBy(()->save(f,stale)).hasMessage("FUND_SOURCE_CHANGED");var second=save(f,preview(f));
        assertThat(second.fund().current().totalTuition()).isEqualTo(first.fund().current().totalTuition());assertThat(second.changed()).isTrue();
        assertThat(second.fund().current().version()).isEqualTo(2);assertThat(second.fund().current().basis().path("excludedStudents").get(0).path("reasons").toString()).contains("SOURCE_NOT_PRESENT");
    });}
    @Test void staleRoundAndMissingFundPreconditionsAreEnforced(){fixture(f->{var p=preview(f);
        assertThatThrownBy(()->service.luu(f.round(),f.group().cohort(),f.group().groupId(),f.tag(),null,p.previewRevision(),f.base().actor())).hasMessage("PRECONDITION_REQUIRED");
        assertThatThrownBy(()->service.xemTruoc(f.round(),f.group().cohort(),f.group().groupId(),"\"old\"")).hasMessage("VERSION_CONFLICT");
    });}
    @Test void schemaRejectsVersionMutation(){fixture(f->{var saved=save(f,preview(f));long id=Long.parseLong(saved.fund().current().id());
        assertThatThrownBy(()->db().jdbc.update("UPDATE dbo.kkht_phien_quy SET so_sinh_vien=so_sinh_vien WHERE id=?",id)).hasStackTraceContaining("FUND_VERSION_IMMUTABLE");
    });}
    @Test void schemaRejectsPointerDowngrade(){fixture(f->{save(f,preview(f));assertThatThrownBy(()->db().jdbc.update("UPDATE dbo.kkht_nhom_quy SET phien_quy_hien_tai_id=NULL WHERE hoc_ky_id=?",f.base().source())).hasStackTraceContaining("FUND_POINTER_INVALID");});}
    @Test void schemaRejectsWrongArithmetic(){fixture(f->{var root=repo.khoa(f.base().source(),f.group().cohort(),f.group().groupId(),true);
        assertThatThrownBy(()->db().jdbc.update("""
            INSERT dbo.kkht_phien_quy(nhom_quy_id,phien_ban,so_sinh_vien,tong_hoc_phi,so_du_ky_truoc,quy_phat_sinh,quy_su_dung,phien_nguon,can_cu_json,nguoi_tao_id,tao_luc,correlation_id,phien_ban_goc)
            VALUES(?,1,0,0,-100,1,-99,REPLICATE('a',43),N'{}',?,SYSUTCDATETIME(),NEWID(),?)
            """,root.getId(),f.base().actor().userId(),root.getPhienBan())).hasStackTraceContaining("CK_hb_phien_quy_money");
    });}
    @Test void schemaRejectsStaleRowversionEvenWithFence(){fixture(f->{var root=repo.khoa(f.base().source(),f.group().cohort(),f.group().groupId(),true);
        db().jdbc.update("UPDATE dbo.kkht_nhom_quy SET can_cu_so_du=N'SYN changed' WHERE id=?",root.getId());
        var row=new PhienQuy(root,null,0,TinhTienQuy.tinh(BigDecimal.ZERO,root.getSoDuKyTruoc()),"a".repeat(43),"{}",f.base().actor().userId(),OffsetDateTime.now(),UUID.randomUUID());
        assertThatThrownBy(()->repo.them(row)).hasStackTraceContaining("FUND_VERSION_CONFLICT");
    });}
    @Test void schemaRequiresExclusiveFundFence(){fixture(f->{var root=repo.khoa(f.base().source(),f.group().cohort(),f.group().groupId(),false);
        var row=new PhienQuy(root,null,0,TinhTienQuy.tinh(BigDecimal.ZERO,root.getSoDuKyTruoc()),"a".repeat(43),"{}",f.base().actor().userId(),OffsetDateTime.now(),UUID.randomUUID());
        assertThatThrownBy(()->repo.them(row)).hasStackTraceContaining("FUND_FENCE_REQUIRED");
    });}
    @Test void twoConnectionsSerializeTheSameGroupFenceAndRollbackReleasesIt()throws Exception{
        try(var other=db().ds.getConnection()){
            other.setAutoCommit(false);var resource=new String[1];
            fixture(f->{save(f,preview(f));resource[0]="hocbong:configured-fund:"+f.base().source()+":"+f.group().cohort()+":"+f.group().groupId();
                assertThat(fence(other,resource[0])).isEqualTo(-1);
            });
            assertThat(fence(other,resource[0])).isGreaterThanOrEqualTo(0);other.rollback();
        }
    }
    int fence(java.sql.Connection connection,String resource){
        try(var s=connection.prepareStatement("IF @@TRANCOUNT=0 BEGIN TRANSACTION; DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=100;SELECT @r")){
            s.setString(1,resource);try(var r=s.executeQuery()){r.next();return r.getInt(1);}
        }catch(java.sql.SQLException e){throw new IllegalStateException("SYN second-connection fence check failed",e);}
    }
    @Test void auditFaultRollsBackVersionAndPointer(){
        long roots=count("kkht_nhom_quy"),versions=count("kkht_phien_quy"),audits=count("hb_nhat_ky");
        var broken=mock(NhatKyHocBongWriter.class);doThrow(new IllegalStateException("SYN audit fault")).when(broken).ghi(any());
        var faulty=new QuyService(repo,hsi.groups.writer,wiring.getBean(pbl6.ctsv.hocbong.api.NguCanhNhomDotXetAccess.class),hsi.groups.scope,
            wiring.getBean(pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource.class),db().json,broken,Clock.systemUTC(),List.of());
        assertThatThrownBy(()->fixture(f->{var p=faulty.xemTruoc(f.round(),f.group().cohort(),f.group().groupId(),f.tag());faulty.luu(f.round(),f.group().cohort(),f.group().groupId(),f.tag(),p.fundEtag(),p.previewRevision(),f.base().actor());})).hasMessage("SYN audit fault");
        assertThat(count("kkht_nhom_quy")).isEqualTo(roots);assertThat(count("kkht_phien_quy")).isEqualTo(versions);assertThat(count("hb_nhat_ky")).isEqualTo(audits);
    }
}
