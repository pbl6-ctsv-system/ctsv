package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.node.ArrayNode;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.foundation.repository.NhomHocBongRepository;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.kkht.dotxet.config.DotXetNhomConfiguration;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.*;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.service.*;
import pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoNhomValidator.*;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViNhomService;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViNhomValidator.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** V67 SQL/JPA/real source/wiring/write/audit. Synthetic fixtures roll back; no business commits. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class NhomPhamViSqlIT {
    final ChuanBiDotXetSqlIT db=new ChuanBiDotXetSqlIT();
    AnnotationConfigApplicationContext child;
    DotXetNhomService writer;PhamViNhomService scope;DotXetFoundationService canonical;
    @BeforeAll void setup()throws Exception {
        db.setup();child=new AnnotationConfigApplicationContext();child.setParent(db.context);
        child.getEnvironment().getPropertySources().addFirst(new MapPropertySource("groups",Map.of("ctsv.foundation.enabled","true")));
        child.registerBean(NhomHocBongSource.class,()->new NhomHocBongRepository(db.jdbc,db.context.getBean(AcademicSemesterSource.class),db.json));
        child.registerBean(AuthAccess.class,()->mock(AuthAccess.class));child.register(DotXetNhomConfiguration.class);child.refresh();
        writer=child.getBean(DotXetNhomService.class);scope=child.getBean(PhamViNhomService.class);canonical=child.getBean(DotXetFoundationService.class);
    }
    @AfterAll void close(){if(child!=null)child.close();db.close();}
    record Group(long cohort,long major,long national,long faculty,long a,long b){}
    Group group(ChuanBiDotXetSqlIT.Fixture f) {
        String marker="SYN-HGS-"+UUID.randomUUID();
        long a=db.jdbc.queryForObject("SELECT id FROM dbo.chuong_trinh_dao_tao WHERE hoc_ky_bat_dau_id=?",Long.class,f.source());
        long national=db.jdbc.queryForObject("SELECT nganh_quoc_gia_id FROM dbo.chuong_trinh_dao_tao WHERE id=?",Long.class,a);
        long faculty=db.insert("INSERT dbo.don_vi(ma,ten,loai_don_vi) OUTPUT INSERTED.id VALUES(?,N'SYN Khoa HGS',N'KHOA')",marker);
        db.jdbc.update("UPDATE dbo.nganh_quoc_gia SET don_vi_id=? WHERE id=?",faculty,national);
        long major=db.insert("INSERT dbo.nganh_noi_bo(ma,ten,nganh_quoc_gia_id) OUTPUT INSERTED.id VALUES(?,N'SYN ngành nội bộ HGS',?)",marker,national);
        long cohort=db.insert("INSERT dbo.khoa_hoc(ma,nam_tuyen_sinh_nguon) OUTPUT INSERTED.id VALUES(?,N'2088')",marker);
        db.jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET nganh_noi_bo_id=?,bat_dau_nguon=N'2088' WHERE id=?",major,a);
        long b=db.insert("INSERT dbo.chuong_trinh_dao_tao(ma,ten,nganh_noi_bo_id,nganh_quoc_gia_id,bat_dau_nguon,hoc_ky_bat_dau_id,loai_ctdt_nguon) OUTPUT INSERTED.id VALUES(?,N'SYN CTĐT B',?,?,N'2088',?,N'KS')",marker+"-B",major,national,f.source());
        return new Group(cohort,major,national,faculty,a,b);
    }
    Tao command(ChuanBiDotXetSqlIT.Fixture f,Group g) {return new Tao(f.source(),scope.khaDung(f.source(),null).revision(),new Selection(List.of(new Key(g.cohort(),g.major()))),f.rule(),false,"KHONG_LOC");}
    Sua update(Tao c){return new Sua(c.catalogRevision(),c.scope(),c.ruleVersionId(),c.applyGraduationEligibility(),c.programTypeFilter());}
    DotXetNhomDtos.DotXet body(DotXetNhomDtos.View view){return (DotXetNhomDtos.DotXet)view.body();}
    long count(String table){return db.jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo."+table,Long.class);}
    @Test void hierarchyAndCatalogueUseNationalParentButGroupIdentityIsInternalMajor(){db.fixture(f->{
        var g=group(f);var c=scope.catalog(f.source(),g.cohort(),g.faculty(),g.major(),null,new int[]{0,20},null);
        assertThat(c.items()).singleElement().satisfies(i->{assertThat(i.selectable()).isTrue();assertThat(i.group().internalMajorId()).isEqualTo(""+g.major());assertThat(i.group().nationalMajorId()).isEqualTo(""+g.national());
            assertThat(i.group().programmes()).extracting(p->p.id()).containsExactly(""+g.a(),""+g.b());});
        var entity=db.em.find(pbl6.ctsv.foundation.entity.NganhQuocGia.class,g.national());assertThat(entity.getDonViId()).isEqualTo(g.faculty());assertThat(entity.getDonVi().getId()).isEqualTo(g.faculty());
    });}
    @Test void createStoresOneCompleteGroupAndNoStudentAcademicFeeOrPreparedInputCopy(){db.fixture(f->{
        var g=group(f);long students=count("sinh_vien"),academic=count("du_lieu_hoc_vu_dong_bo"),fees=count("hoc_phi_sinh_vien_ky"),batches=count("hb_lan_dong_bo");
        var created=writer.tao(command(f,g),f.key(),f.actor());var body=body(created.view());
        assertThat(body.scope().formatVersion()).isEqualTo(5);assertThat(body.scope().groups()).hasSize(1);assertThat(body.scope().groups().getFirst().programmes()).hasSize(2);
        assertThat(body.scope().studentCount()).isNull();assertThat(body.scope().membershipRevision()).isNull();assertThat(body.inputRevision()).isEqualTo(1);
        assertThat(count("sinh_vien")).isEqualTo(students);assertThat(count("du_lieu_hoc_vu_dong_bo")).isEqualTo(academic);assertThat(count("hoc_phi_sinh_vien_ky")).isEqualTo(fees);assertThat(count("hb_lan_dong_bo")).isEqualTo(batches);
        assertThatThrownBy(()->canonical.doc(Long.parseLong(body.id()))).hasMessage("CONTRACT_UPGRADE_REQUIRED");
        assertThat(db.jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky WHERE hanh_dong=N'round.created' AND doi_tuong_id=?",Long.class,Long.parseLong(body.id()))).isEqualTo(1);
    });}
    @Test void replayUsesSavedMetadataBeforeCurrentCatalogueAndRejectsChangedIntent(){db.fixture(f->{
        var g=group(f);var c=command(f,g);var first=writer.tao(c,f.key(),f.actor());long audit=count("hb_nhat_ky");
        db.jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET dang_hien_dien_nguon=0 WHERE id IN(?,?)",g.a(),g.b());
        var replay=writer.tao(c,f.key(),f.actor());assertThat(replay.replayed()).isTrue();assertThat(replay.view()).isEqualTo(first.view());assertThat(count("hb_nhat_ky")).isEqualTo(audit);
        assertThatThrownBy(()->writer.tao(new Tao(c.semesterId(),c.catalogRevision(),c.scope(),c.ruleVersionId(),true,c.programTypeFilter()),f.key(),f.actor())).hasMessage("IDEMPOTENCY_KEY_REUSED");
    });}
    @Test void noOpAndConfigurationUpdatePreserveScopeAndUseRootCas(){db.fixture(f->{
        var g=group(f);var c=command(f,g);var first=writer.tao(c,f.key(),f.actor()).view();long id=Long.parseLong(first.body().id()),audits=count("hb_nhat_ky"),scopes=count("kkht_pham_vi_dot");
        assertThat(writer.capNhat(id,update(c),first.etag(),f.actor())).isEqualTo(first);assertThat(count("hb_nhat_ky")).isEqualTo(audits);
        var changed=new Sua(c.catalogRevision(),c.scope(),c.ruleVersionId(),true,c.programTypeFilter());var after=writer.capNhat(id,changed,first.etag(),f.actor());
        assertThat(after.etag()).isNotEqualTo(first.etag());assertThat(body(after).inputRevision()).isEqualTo(2);assertThat(body(after).scope().id()).isEqualTo(body(first).scope().id());assertThat(count("kkht_pham_vi_dot")).isEqualTo(scopes);
        assertThatThrownBy(()->writer.capNhat(id,update(c),first.etag(),f.actor())).hasMessage("VERSION_CONFLICT");
    });}
    @Test void metadataChangeAppendsScopeAndKeepsTheEarlierScopeReadable(){db.fixture(f->{
        var g=group(f);var c=command(f,g);var first=writer.tao(c,f.key(),f.actor()).view();long id=Long.parseLong(first.body().id());var old=body(first).scope();
        db.jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET ten=N'SYN changed metadata' WHERE id=?",g.a());
        var revision=scope.khaDung(f.source(),id).revision();var next=writer.capNhat(id,new Sua(revision,c.scope(),c.ruleVersionId(),false,"KHONG_LOC"),first.etag(),f.actor());
        assertThat(body(next).scope().revision()).isEqualTo(2);assertThat(body(next).inputRevision()).isEqualTo(2);assertThat(scope.doc(Long.parseLong(old.id()))).isEqualTo(old);
    });}
    @Test void canonicalScopeFourCanBeExplicitlyReselectedWithoutChangingItsOldHashOrScope(){db.fixture(f->{
        var g=group(f);var oldScope=child.getBean(pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViFoundationService.class);
        var c=new pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoDotXetValidator.CreateV3(f.source(),oldScope.khaDung(f.source()).revision(),new pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViValidator.ProgramSelection("all",List.of()),f.rule(),false,"KHONG_LOC");
        var old=canonical.tao(c,f.key(),f.actor()).view();long id=Long.parseLong(old.body().id());var hash=db.jdbc.queryForObject("SELECT bam_lenh_khoi_tao FROM dbo.kkht_dot_xet WHERE id=?",byte[].class,id);
        var legacy=writer.doc(id);assertThat(legacy.body()).isInstanceOf(DotXetNhomDtos.Legacy.class);
        var grouped=command(f,g);var after=writer.capNhat(id,update(grouped),legacy.etag(),f.actor());assertThat(body(after).scope().formatVersion()).isEqualTo(5);
        assertThat(db.jdbc.queryForObject("SELECT bam_lenh_khoi_tao FROM dbo.kkht_dot_xet WHERE id=?",byte[].class,id)).containsExactly(hash);
        var oldBody=(DotXetFoundationDtos.DotXet)old.body();assertThat(oldScope.doc(Long.parseLong(oldBody.scope().id()))).isEqualTo(oldBody.scope());
    });}
    @Test void sequenceNeedsARealFullPipelineProofBeforeCheckingNewScope(){db.fixture(f->{
        var g=group(f);var c=command(f,g);writer.tao(c,f.key(),f.actor());
        assertThatThrownBy(()->writer.tao(new Tao(c.semesterId(),"B".repeat(43),c.scope(),c.ruleVersionId(),false,"KHONG_LOC"),UUID.randomUUID(),f.actor())).hasMessage("ROUND_SEQUENCE_NOT_READY");
    });}
    @Test void auditFailureRollsBackTheEntireGroupCreateAndFirstUse(){
        long roots=count("kkht_dot_xet"),groups=count("kkht_nhom_pham_vi"),headers=count("kkht_pham_vi_dot"),audits=count("hb_nhat_ky");
        var failing=mock(NhatKyHocBongWriter.class);doThrow(new IllegalStateException("SYN group audit fault")).when(failing).ghi(any());
        var broken=new DotXetNhomService(db.context.getBean(DotXetRepository.class),db.context.getBean(PhamViRepository.class),canonical,child.getBean(pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService.class),scope,db.context.getBean(QuyTacApDungAccess.class),List.of(),failing,db.json,java.time.Clock.systemUTC());
        assertThatThrownBy(()->db.fixture(f->{var g=group(f);broken.tao(command(f,g),f.key(),f.actor());})).hasMessage("SYN group audit fault");
        assertThat(count("kkht_dot_xet")).isEqualTo(roots);assertThat(count("kkht_nhom_pham_vi")).isEqualTo(groups);assertThat(count("kkht_pham_vi_dot")).isEqualTo(headers);assertThat(count("hb_nhat_ky")).isEqualTo(audits);
    }
    long appendRaw(DotXetNhomDtos.DotXet body,String metadata,long actor){
        long parent=db.insert("INSERT dbo.kkht_pham_vi_dot(dot_xet_id,phien_ban,cach_chon,phien_nguon,tao_boi,tao_luc,dinh_dang_pham_vi) OUTPUT INSERTED.id VALUES(?,2,N'groups',?,?,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),5)",Long.parseLong(body.id()),body.scope().catalogRevision(),actor);
        cloneRaw(parent,metadata,Long.parseLong(body.scope().id()));return parent;
    }
    void cloneRaw(long parent,String metadata,long sourceScope){
        db.jdbc.update("""
            INSERT dbo.kkht_nhom_pham_vi(pham_vi_id,dinh_dang_pham_vi,khoa_hoc_id,nganh_noi_bo_id,nganh_quoc_gia_id,ma_khoa_snapshot,ma_nganh_snapshot,ten_nganh_snapshot,
              don_vi_id,ma_don_vi_snapshot,ten_don_vi_snapshot,ma_nganh_quoc_gia_snapshot,ten_nganh_quoc_gia_snapshot,nam_tuyen_sinh_snapshot,ctdt_json)
            SELECT ?,5,khoa_hoc_id,nganh_noi_bo_id,nganh_quoc_gia_id,ma_khoa_snapshot,ma_nganh_snapshot,ten_nganh_snapshot,
              don_vi_id,ma_don_vi_snapshot,ten_don_vi_snapshot,ma_nganh_quoc_gia_snapshot,ten_nganh_quoc_gia_snapshot,nam_tuyen_sinh_snapshot,?
            FROM dbo.kkht_nhom_pham_vi WHERE pham_vi_id=?
            """,parent,metadata,sourceScope);
    }
    @Test void sqlRejectsRepeatingTheSameCohortAndInternalMajorWithinOneScope(){
        long roots=count("kkht_dot_xet"),headers=count("kkht_pham_vi_dot"),groups=count("kkht_nhom_pham_vi");
        assertThatThrownBy(()->db.fixture(f->{var g=group(f);var b=body(writer.tao(command(f,g),f.key(),f.actor()).view());
            String metadata=db.json.valueToTree(b.scope().groups().getFirst().programmes()).toString();
            cloneRaw(Long.parseLong(b.scope().id()),metadata,Long.parseLong(b.scope().id()));
        })).satisfies(e->{Throwable cause=e;while(cause!=null&&!(cause instanceof SQLException))cause=cause.getCause();
            assertThat(cause).isInstanceOf(SQLException.class);assertThat(((SQLException)cause).getErrorCode()).isEqualTo(2601);});
        assertThat(count("kkht_dot_xet")).isEqualTo(roots);assertThat(count("kkht_pham_vi_dot")).isEqualTo(headers);assertThat(count("kkht_nhom_pham_vi")).isEqualTo(groups);
    }
    @ParameterizedTest @ValueSource(strings={"subset","duplicate-id","duplicate-key","wrong-type","future-substitution","padded-id","padded-start-id"})
    void sqlRejectsIncompleteUnrecoverableOrWrongPeriodProgrammeMetadata(String kind){
        assertThatThrownBy(()->db.fixture(f->{
            var g=group(f);var c=command(f,g);var body=body(writer.tao(c,f.key(),f.actor()).view());
            ArrayNode values=db.json.valueToTree(body.scope().groups().getFirst().programmes());String raw;
            if("subset".equals(kind))values.remove(1);
            if("duplicate-id".equals(kind))((com.fasterxml.jackson.databind.node.ObjectNode)values.get(1)).put("id",Long.toString(g.a()));
            if("wrong-type".equals(kind))((com.fasterxml.jackson.databind.node.ObjectNode)values.get(0)).putArray("name").add("invalid");
            if("padded-id".equals(kind))((com.fasterxml.jackson.databind.node.ObjectNode)values.get(0)).put("id",g.a()+" ");
            if("padded-start-id".equals(kind))((com.fasterxml.jackson.databind.node.ObjectNode)values.get(0)).put("startSemesterId",f.source()+" ");
            if("future-substitution".equals(kind)){
                long term=db.insert("INSERT dbo.hoc_ky(ma,ngay_bat_dau) OUTPUT INSERTED.id VALUES(N'8820','2089-01-01')");
                long future=db.insert("INSERT dbo.chuong_trinh_dao_tao(ma,nganh_noi_bo_id,nganh_quoc_gia_id,bat_dau_nguon,hoc_ky_bat_dau_id) OUTPUT INSERTED.id VALUES(?,?,?,N'2088',?)","SYN-HGS-"+UUID.randomUUID(),g.major(),g.national(),term);
                var replacement=(com.fasterxml.jackson.databind.node.ObjectNode)values.get(1);replacement.put("id",Long.toString(future));replacement.put("startSemesterId",Long.toString(term));replacement.put("startSemesterCode","8820");
            }
            raw=values.toString();if("duplicate-key".equals(kind))raw=raw.replaceFirst("\"startSemesterCode\":\"8810\"","\"startSemesterId\":\""+f.source()+"\"");
            appendRaw(body,raw,f.actor().userId());
        })).satisfies(e->{Throwable cause=e;while(cause!=null&&!(cause instanceof SQLException))cause=cause.getCause();assertThat(cause).isInstanceOf(SQLException.class);assertThat(((SQLException)cause).getErrorCode()).isEqualTo(51962);});
    }
    @Test void sourcePeriodCodeCannotBeNullBeforeGroupMetadataIsWritten(){
        // V1 hoc_ky.ma is NOT NULL: malformed source is rejected before the V67 insert trigger.
        assertThatThrownBy(()->db.fixture(f->db.jdbc.update("INSERT dbo.hoc_ky(ma) VALUES(NULL)")))
            .satisfies(e->{Throwable cause=e;while(cause!=null&&!(cause instanceof SQLException))cause=cause.getCause();
                assertThat(cause).isInstanceOf(SQLException.class);assertThat(((SQLException)cause).getErrorCode()).isEqualTo(515);
                assertThat(cause.getMessage()).contains("ma");});
    }
    @Test void savedGroupMetadataIsAppendOnly(){
        assertThatThrownBy(()->db.fixture(f->{var g=group(f);var b=body(writer.tao(command(f,g),f.key(),f.actor()).view());db.jdbc.update("UPDATE dbo.kkht_nhom_pham_vi SET ctdt_json=N'[]' WHERE pham_vi_id=?",Long.parseLong(b.scope().id()));})).isInstanceOf(org.springframework.dao.DataAccessException.class);
    }
    @Test void roundFenceSerializesIndependentConnectionsWithoutCommittingBusinessFixtures()throws Exception{
        try(var first=db.ds.getConnection();var second=db.ds.getConnection()){
            first.setAutoCommit(false);second.setAutoCommit(false);
            try{assertThat(lock(first)).isGreaterThanOrEqualTo(0);assertThat(lock(second)).isNegative();first.rollback();assertThat(lock(second)).isGreaterThanOrEqualTo(0);}
            finally{first.rollback();second.rollback();}
        }
    }
    int lock(Connection c)throws SQLException{try(var s=c.prepareStatement("IF @@TRANCOUNT=0 BEGIN TRAN; DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=N'ctsv.hocbong.kkht.rounds',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=0;SELECT @r");var r=s.executeQuery()){r.next();return r.getInt(1);}}
}
