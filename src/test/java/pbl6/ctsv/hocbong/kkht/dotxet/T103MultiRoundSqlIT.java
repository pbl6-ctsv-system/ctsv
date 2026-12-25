package pbl6.ctsv.hocbong.kkht.dotxet;

import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.validation.NhomCtdtValidator;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoNhomValidator;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViNhomValidator;
import pbl6.ctsv.hocbong.kkht.xet.dto.LanXetDtos.Lenh;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import static org.assertj.core.api.Assertions.*;

/** Public writers/full pipeline/SQL guards, with synthetic Auth only; every business fixture rolls back. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@org.junit.jupiter.api.parallel.Execution(org.junit.jupiter.api.parallel.ExecutionMode.SAME_THREAD)
class T103MultiRoundSqlIT {
    final HoanTatLanXetSqlIT engine=new HoanTatLanXetSqlIT();
    T103TestDatabase database;
    @BeforeEach void reportCase(TestInfo info){System.out.println("T103_CASE_BEGIN="+info.getDisplayName());}
    HocBongSqlFixture db(){return engine.db();}
    NhomPhamViSqlIT groups(){return engine.base.fund.hsi.groups;}
    @BeforeAll void setup()throws Exception{
        database=T103TestDatabase.open();
        engine.base.fund.hsi.groups.db=new HocBongSqlFixture(){@Override javax.sql.DataSource database(){return database.source;}};
        try{engine.setup();}catch(Exception|AssertionError e){try{engine.close();}catch(Exception cleanup){e.addSuppressed(cleanup);}database.close();database=null;throw e;}
    }
    @AfterAll void close()throws Exception{
        if(database==null)return;
        try{engine.close();database.verifyUnchanged();}finally{if(database!=null)database.close();}
    }
    record Group(long id,long programme,long student){}
    Group group(HsiDuLieuSqlIT.Fixture f,String name,boolean withStudent){
        long programme=db().insert("""
            INSERT dbo.chuong_trinh_dao_tao(ma,ten,nganh_quoc_gia_id,khoa_quan_ly_id,bat_dau_nguon,hoc_ky_bat_dau_id,loai_ctdt_nguon)
            OUTPUT INSERTED.id VALUES(?,N'SYN T103 programme',?,?,?,?, 'CN')
            ""","SYN-T103-"+UUID.randomUUID(),f.group().national(),f.group().faculty(),
            "20"+db().jdbc.queryForObject("SELECT LEFT(ma,2) FROM dbo.hoc_ky WHERE id=?",String.class,f.base().source()),f.base().source());
        var created=groups().configured.tao(new NhomCtdtValidator.Tao("SYN T103 "+name,f.group().cohort(),f.group().faculty(),List.of(programme),f.base().source(),BigDecimal.ZERO,
            groups().configured.nguon(f.group().cohort(),f.group().faculty(),null,null).catalogRevision()),UUID.randomUUID(),f.base().actor());
        long student=0;
        if(withStudent){
            student=db().insert("INSERT dbo.sinh_vien(mssv,ho_ten,chuong_trinh_hien_tai_id) OUTPUT INSERTED.id VALUES(?,N'SYN T103 Student',?)","SYN-T103-"+UUID.randomUUID(),programme);
            db().jdbc.update("INSERT dbo.du_lieu_hoc_vu_dong_bo(sinh_vien_id,hoc_ky_id,chuong_trinh_dao_tao_id,diem_tb_hoc_bong,diem_ren_luyen_nguon,du_dieu_kien_tot_nghiep) VALUES(?,?,?,9,N'90',1)",student,f.base().source(),programme);
            engine.base.fund.hsi.fee(f.external(),student,f.base().source(),"20");
        }
        return new Group(Long.parseLong(created.view().body().id()),programme,student);
    }
    DauVaoNhomValidator.Tao command(HsiDuLieuSqlIT.Fixture f,long term,long group){
        return new DauVaoNhomValidator.Tao(term,groups().scope.khaDung(term,null).revision(),new PhamViNhomValidator.Selection(List.of(new PhamViNhomValidator.Key(group,1))),f.base().rule(),true,"KHONG_LOC");
    }
    DotXetNhomDtos.Created create(HsiDuLieuSqlIT.Fixture f,long group){return groups().writer.tao(command(f,f.base().source(),group),UUID.randomUUID(),f.base().actor());}
    long id(DotXetNhomDtos.Created round){return Long.parseLong(round.view().body().id());}
    void confirmFund(HsiDuLieuSqlIT.Fixture f,long round,long group){
        var preview=engine.base.fund.service.xemTruoc(round,f.group().cohort(),group,groups().writer.doc(round).etag());
        engine.base.fund.service.luu(round,f.group().cohort(),group,preview.roundEtag(),preview.fundEtag(),preview.previewRevision(),f.base().actor());
    }
    long finish(HsiDuLieuSqlIT.Fixture f,long round){
        var context=engine.service.nguCanh(round);assertThat(context.canStart()).as(context.blockingReasons().toString()).isTrue();
        long run=Long.parseLong(engine.service.gui(round,context.roundEtag(),new Lenh(UUID.randomUUID(),context.contextRevision(),context.fundRevision()),f.base().actor(),engine.base.principal).body().id());
        engine.worker.tinh(engine.worker.nhan(run).orElseThrow());assertThat(engine.base.repo.doc(run).getTrangThai()).isEqualTo("succeeded");return run;
    }
    void unavailable(HsiDuLieuSqlIT.Fixture f,long programme){
        assertThat(groups().scope.khaDung(f.base().source(),null).items().stream().filter(i->i.group().programmes().stream().anyMatch(p->p.id().equals(""+programme))).toList())
            .isNotEmpty().allSatisfy(i->{assertThat(i.selectable()).isFalse();assertThat(i.unavailableReason()).isEqualTo("SCOPE_GROUP_UNAVAILABLE");});
    }
    @Test void roundsOneTwoThreeUsePublicWritersBeforeCouncilAndPreserveOldMoneyAndHistory(){engine.base.fixture(f->{
        engine.eligible(f);long first=finish(f,f.round());
        var firstRows=db().jdbc.queryForList("SELECT id,so_tien_tu_dong,can_cu_json FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=? ORDER BY id",first);
        var originalFunds=engine.base.fund.service.danhSach(f.round());
        var b=group(f,"B",true);var c=group(f,"C",true);
        var cmd=command(f,f.base().source(),b.id());var key=UUID.randomUUID();var second=groups().writer.tao(cmd,key,f.base().actor());
        assertThat(((DotXetNhomDtos.DotXet)second.view().body()).number()).isEqualTo(2);confirmFund(f,id(second),b.id());long secondRun=finish(f,id(second));
        var third=create(f,c.id());assertThat(((DotXetNhomDtos.DotXet)third.view().body()).number()).isEqualTo(3);confirmFund(f,id(third),c.id());finish(f,id(third));
        assertThat(groups().writer.tao(cmd,key,f.base().actor()).replayed()).isTrue();
        assertThat(db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.kkht_dot_xet WHERE hoc_ky_foundation_id=?",Integer.class,f.base().source())).isEqualTo(3);
        assertThat(db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.kkht_phien_quy v JOIN dbo.kkht_nhom_quy g ON g.id=v.nhom_quy_id WHERE g.hoc_ky_id=?",Integer.class,f.base().source())).isEqualTo(3);
        assertThat(engine.base.fund.service.danhSach(f.round())).isEqualTo(originalFunds);
        assertThat(db().jdbc.queryForList("SELECT id,so_tien_tu_dong,can_cu_json FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=? ORDER BY id",first)).isEqualTo(firstRows);
        assertThat(engine.proofs().lanHoanTatMoiNhat(id(second)).orElseThrow().runId()).isEqualTo(secondRun);
        assertThat(db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hb_kiem_tra_ket_qua WHERE dot_xet_id IN(?,?,?)",Integer.class,f.round(),id(second),id(third))).isZero();
        assertThat(db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hb_cong_bo p JOIN dbo.hb_kiem_tra_ket_qua r ON r.id=p.kiem_tra_id WHERE r.dot_xet_id IN(?,?,?)",Integer.class,f.round(),id(second),id(third))).isZero();
        unavailable(f,f.group().a());unavailable(f,b.programme());unavailable(f,c.programme());
    });}
    @Test void draftAndOnlyStagedWorkCannotOpenTheNextRound(){engine.base.fixture(f->{
        var b=group(f,"B",false);long count=engine.base.fund.count("kkht_dot_xet");
        assertThatThrownBy(()->create(f,b.id())).hasMessage("ROUND_SEQUENCE_NOT_READY");
        long run=engine.enqueue(f);engine.stage(f,run);assertThat(engine.proofs().lanHoanTatMoiNhat(f.round())).isEmpty();
        assertThatThrownBy(()->create(f,b.id())).hasMessage("ROUND_SEQUENCE_NOT_READY");assertThat(engine.base.fund.count("kkht_dot_xet")).isEqualTo(count);
    });}
    @Test void failedNewerRunKeepsReservationsButCannotOpenTheNextRound(){engine.base.fixture(f->{
        long first=finish(f,f.round());var b=group(f,"B",false);long run=engine.enqueue(f);var claim=engine.worker.nhan(run).orElseThrow();engine.worker.thatBai(claim,new HocBongFailure(409,"PREPARED_DATA_CHANGED"));
        assertThat(engine.proofs().lanHoanTatMoiNhat(f.round())).isEmpty();assertThat(engine.base.repo.doc(first).getResultHash()).isNotNull();unavailable(f,f.group().a());
        assertThatThrownBy(()->create(f,b.id())).hasMessage("ROUND_SEQUENCE_NOT_READY");
    });}
    @Test void rerunningTheSameRoundIsAllowedWithoutAnotherFundVersion(){engine.base.fixture(f->{
        long first=finish(f,f.round());var hash=engine.base.repo.doc(first).getResultHash();long funds=engine.base.fund.count("kkht_phien_quy");
        long second=finish(f,f.round());assertThat(second).isNotEqualTo(first);assertThat(engine.proofs().lanHoanTatMoiNhat(f.round()).orElseThrow().runId()).isEqualTo(second);
        assertThat(engine.base.repo.doc(first).getResultHash()).isEqualTo(hash);assertThat(engine.base.fund.count("kkht_phien_quy")).isEqualTo(funds);
    });}
    @ParameterizedTest @ValueSource(strings={"DAT","KHONG_DAT","KHONG_XET"})
    void everyAssessedStatusReservesTheStudentWithinTheSameFoundationTerm(String status){engine.base.fixture(f->{
        engine.eligible(f);if(status.equals("KHONG_DAT"))db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET diem_tb_hoc_bong=2,diem_ren_luyen_nguon=N'20' WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
        if(status.equals("KHONG_XET"))db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET diem_tb_hoc_bong=NULL WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
        long first=finish(f,f.round());assertThat(db().jdbc.queryForObject("SELECT ket_qua_dieu_kien FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=? AND sinh_vien_id=?",String.class,first,f.a())).isEqualTo(status);
        var b=group(f,"B",false);db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET chuong_trinh_dao_tao_id=? WHERE sinh_vien_id=? AND hoc_ky_id=?",b.programme(),f.a(),f.base().source());
        var second=create(f,b.id());confirmFund(f,id(second),b.id());var ctx=engine.service.nguCanh(id(second));
        assertThatThrownBy(()->engine.service.gui(id(second),ctx.roundEtag(),new Lenh(UUID.randomUUID(),ctx.contextRevision(),ctx.fundRevision()),f.base().actor(),engine.base.principal)).hasMessage("SCOPE_GROUP_UNAVAILABLE");
        assertThat(engine.base.repo.dem(id(second))).isZero();
    });}
    @ParameterizedTest @ValueSource(booleans={false,true})
    void emptyOrZeroEligibleScopesReserveEveryProgramme(boolean empty){engine.base.fixture(f->{
        if(empty){db().jdbc.update("UPDATE dbo.sinh_vien SET chuong_trinh_hien_tai_id=NULL WHERE id IN(?,?)",f.a(),f.b());db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET dang_hien_dien_nguon=0 WHERE hoc_ky_id=?",f.base().source());}
        else db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET diem_tb_hoc_bong=NULL WHERE hoc_ky_id=?",f.base().source());
        engine.base.fund.save(f,engine.base.fund.preview(f));finish(f,f.round());assertThat(engine.proofs().lanHoanTatMoiNhat(f.round())).isPresent();
        unavailable(f,f.group().a());unavailable(f,f.group().b());assertThatThrownBy(()->create(f,f.group().groupId())).hasMessage("SCOPE_SOURCE_CHANGED");
    });}
    @Test void staleCatalogueDoesNotConsumeTheCreationKey(){engine.base.fixture(f->{
        finish(f,f.round());var b=group(f,"B",false);var old=command(f,f.base().source(),b.id());var key=UUID.randomUUID();group(f,"C",false);long afterConfig=engine.base.fund.count("hb_nhat_ky");
        assertThatThrownBy(()->groups().writer.tao(old,key,f.base().actor())).hasMessage("SCOPE_SOURCE_CHANGED");assertThat(engine.base.fund.count("hb_nhat_ky")).isEqualTo(afterConfig);
        assertThat(((DotXetNhomDtos.DotXet)groups().writer.tao(command(f,f.base().source(),b.id()),key,f.base().actor()).view().body()).number()).isEqualTo(2);
    });}
    @Test void anotherFoundationTermDoesNotInheritProgrammeOrStudentReservations(){engine.base.fixture(f->{
        finish(f,f.round());long other=db().insert("INSERT dbo.hoc_ky(ma,ten) OUTPUT INSERTED.id VALUES(N'8820',N'SYN T103 other term')");
        assertThat(engine.base.repo.sinhVienDaXet(other,f.round(),Set.of(f.a(),f.b()))).isFalse();
        assertThat(groups().scope.khaDung(other,null).items().stream().filter(i->i.group().groupId().equals(""+f.group().groupId())).findFirst().orElseThrow().selectable()).isTrue();
        var round=groups().writer.tao(command(f,other,f.group().groupId()),UUID.randomUUID(),f.base().actor());assertThat(((DotXetNhomDtos.DotXet)round.view().body()).number()).isEqualTo(1);
    });}
    @Test void deletingAndSplittingACompletedGroupCannotReleaseItsImmutableProgrammeReservations(){engine.base.fixture(f->{
        long run=finish(f,f.round());var before=db().jdbc.queryForMap("SELECT result_hash,can_cu_du_lieu,ket_qua_cong_bo_json FROM dbo.kkht_lan_xet WHERE id=?",run);
        var current=groups().configured.doc(f.group().groupId());groups().configured.xoa(f.group().groupId(),current.etag(),f.base().actor());
        var replacements=new ArrayList<Long>();
        for(long programme:List.of(f.group().a(),f.group().b())){
            var created=groups().configured.tao(new NhomCtdtValidator.Tao("SYN T103 split "+programme,f.group().cohort(),f.group().faculty(),List.of(programme),f.base().source(),BigDecimal.ZERO,
                groups().configured.nguon(f.group().cohort(),f.group().faculty(),null,null).catalogRevision()),UUID.randomUUID(),f.base().actor());
            replacements.add(Long.parseLong(created.view().body().id()));
        }
        unavailable(f,f.group().a());unavailable(f,f.group().b());var catalogue=groups().scope.khaDung(f.base().source(),null);
        for(long group:replacements)assertThatThrownBy(()->groups().scope.xacDinh(f.base().source(),catalogue.revision(),new PhamViNhomValidator.Selection(List.of(new PhamViNhomValidator.Key(group,1))),null)).hasMessage("SCOPE_SOURCE_CHANGED");
        assertThat(engine.proofs().lanHoanTatMoiNhat(f.round())).isEmpty();
        assertThatThrownBy(()->create(f,replacements.getFirst())).hasMessage("ROUND_SEQUENCE_NOT_READY");
        assertThat(db().jdbc.queryForMap("SELECT result_hash,can_cu_du_lieu,ket_qua_cong_bo_json FROM dbo.kkht_lan_xet WHERE id=?",run)).isEqualTo(before);
    });}
    private int fence(java.sql.Connection connection)throws java.sql.SQLException{
        try(var statement=connection.createStatement();var rows=statement.executeQuery("""
            DECLARE @result int,@unused bigint;
            IF @@TRANCOUNT=0 SELECT TOP(0) @unused=id FROM dbo.kkht_dot_xet;
            EXEC @result=sys.sp_getapplock @Resource=N'ctsv.hocbong.kkht.rounds',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=0;
            SELECT @result
            """)){assertThat(rows.next()).isTrue();return rows.getInt(1);}
    }
    @Test void twoConnectionsSerializeTheRoundWriterFenceAndReleaseItOnRollback()throws Exception{
        try(var second=database.independentConnection()){
            second.setAutoCommit(false);
            engine.base.fixture(f->{
                db().context.getBean(pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository.class).khoaGhi();
                try{assertThat(fence(second)).isEqualTo(-1);second.rollback();}catch(java.sql.SQLException e){throw new AssertionError(e);}
            });
            try{assertThat(fence(second)).isGreaterThanOrEqualTo(0);}finally{second.rollback();}
        }
    }
}
