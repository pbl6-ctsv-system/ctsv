package pbl6.ctsv.hocbong.kkht.hocphi;

import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiChuanBiDtos.*;
import pbl6.ctsv.hocbong.kkht.hocphi.nhapfile.*;
import pbl6.ctsv.hocbong.kkht.hocphi.service.HocPhiPreviewService;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.*;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyDtos;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViDtos;
import static org.assertj.core.api.Assertions.*;

class HocPhiPreviewServiceTest {
    final HocPhiPreviewService service=new HocPhiPreviewService(new com.fasterxml.jackson.databind.ObjectMapper());
    NguCanh context(Map<Long,Phien> fees){
        var round=new DotXetDtos.ChiTietDotXet("7","21",1,"SYN","draft","301",new HocKyDtos.HocKyDto("10","2025-2026",1,"2025-09-01",null,"draft"),null,null,null,"12",false,"KHONG_LOC",1);
        var scope=new PhamViDtos.ProgramVersion(3,"17",1,"groups","A".repeat(43),"B".repeat(43),List.of(),"2026-12-01T00:00Z","301");
        return new NguCanh(new ChuanBiDotXetDtos.NguCanh(round,"\"tag\"",scope),41,"C".repeat(43),"D".repeat(43),"{}","2520",3,
            List.of(new SinhVien(51,61,1,10,30,20,"001","SYN1","CN",BigDecimal.TEN,BigDecimal.TEN,true,null,"[]"),
                new SinhVien(52,62,2,10,30,20,"002","SYN2","CN",null,null,null,"Không xét: chưa có điểm trung bình học bổng","[]")),fees);
    }
    HocPhiExcelDtos.KetQua file(String... values){var rows=new ArrayList<HocPhiExcelDtos.Dong>();for(int i=0;i<values.length;i++){
        var v=values[i].split(":");rows.add(new HocPhiExcelDtos.Dong(i+2,v[0],v[1],v[2],v[0],v[1],new BigDecimal(v[2]),List.of()));}
        return new HocPhiExcelDtos.KetQua("Sheet1",HocPhiExcelParser.PROFILE,"a".repeat(64),rows);
    }
    @Test void includesNullAveragePersonAndDirectExactMoney(){
        var plan=service.xem(context(Map.of()),file("001:2520:123.1234567890","002:2520:0"),new int[]{0,20});
        assertThat(plan.body().canConfirm()).isTrue();assertThat(plan.body().studentCount()).isEqualTo(2);assertThat(plan.body().coveredCount()).isEqualTo(2);
        assertThat(plan.luaChon().getFirst().soTien()).isEqualByComparingTo("123.1234567890");assertThat(plan.luaChon().getLast().soTien()).isEqualByComparingTo("0");
    }
    @Test void existingZeroIsPresentAndSameAmountReusesExactVersionWithoutFile(){
        var fees=Map.of(1L,new Phien(101,1,10,1,BigDecimal.ZERO,"SYSTEM","p","E".repeat(43),"{}"),2L,new Phien(102,2,10,1,BigDecimal.TEN,"EXCEL_HOC_PHI","p","F".repeat(43),"{}"));
        var noFile=service.xem(context(fees),null,new int[]{0,20});assertThat(noFile.body().canConfirm()).isTrue();assertThat(noFile.luaChon()).extracting(LuaChon::phienId).containsExactly(101L,102L);
        assertThat(service.xem(context(fees),file("001:2520:0","002:2520:10"),new int[]{0,20}).semanticRevision()).isEqualTo(noFile.semanticRevision());
        assertThat(service.xem(context(fees),file("001:2520:1"),new int[]{0,20}).body().diagnostics()).anySatisfy(e->assertThat(e.code()).isEqualTo("HOC_PHI_DA_CO"));
    }
    @Test void missingMoneyDoesNotBecomeZeroAndWrongRowsDoNotBecomePartialSuccess(){
        assertThat(service.xem(context(Map.of()),null,new int[]{0,20}).body().missingCount()).isEqualTo(2);
        for(var f:List.of(file("001:2520:1","001:2520:2"),file("OUT:2520:1"),file("001:2510:1")))assertThat(service.xem(context(Map.of()),f,new int[]{0,20}).body().canConfirm()).isFalse();
    }
    @Test void pagingDoesNotChangeRevisionButStoredVersionAndFileBytesDo(){
        var c=context(Map.of());var f=file("001:2520:1","002:2520:2");var a=service.xem(c,f,new int[]{0,1});var b=service.xem(c,f,new int[]{1,1});
        assertThat(a.body().previewRevision()).isEqualTo(b.body().previewRevision());assertThat(a.body().items()).hasSize(1);assertThat(b.body().items().getFirst().studentId()).isEqualTo("2");
        var other=new HocPhiExcelDtos.KetQua(f.sheet(),f.profile(),"b".repeat(64),f.dong());assertThat(service.xem(c,other,new int[]{0,20}).body().previewRevision()).isNotEqualTo(a.body().previewRevision());
    }
    @Test void anyParserRowErrorBlocksFileWithoutDiscardingRoster(){
        var invalid=new HocPhiExcelDtos.KetQua("Sheet1",HocPhiExcelParser.PROFILE,"a".repeat(64),List.of(new HocPhiExcelDtos.Dong(2,"001","252",null,"001","2520",null,List.of(new HocPhiExcelDtos.Loi("HocPhiDaNop","THIEU_HOC_PHI")))));
        var p=service.xem(context(Map.of()),invalid,new int[]{0,20}).body();assertThat(p.canConfirm()).isFalse();assertThat(p.totalElements()).isEqualTo(2);assertThat(p.diagnostics()).isNotEmpty();
    }
    @Test void provenanceKeysAreCanonicalIndependentOfJvmMapOrder() throws Exception {
        var plan=service.xem(context(Map.of()),file("001:2520:1","002:2520:2"),new int[]{0,20});
        var data=new com.fasterxml.jackson.databind.ObjectMapper().readTree(plan.luaChon().getFirst().nguonJson());
        assertThat(data.properties()).extracting(Map.Entry::getKey).containsExactly("fileHash","profile","row","sheet");
    }
    @Test void missingTuitionAfterFirstPageStillHasAnActionableDiagnostic(){
        var rows=new ArrayList<SinhVien>();var fees=new HashMap<Long,Phien>();
        for(long id=1;id<=101;id++){
            rows.add(new SinhVien(id+1000,id+2000,id,10,30,20,"SYN-"+id,null,"CN",null,null,null,"Không xét: chưa có điểm trung bình học bổng","[]"));
            if(id<=100)fees.put(id,new Phien(id+3000,id,10,1,BigDecimal.ZERO,"SYSTEM","p","E".repeat(43),"{}"));
        }
        var old=context(fees);var c=new NguCanh(old.dot(),old.academicId(),old.academicRevision(),old.sourceRevision(),old.quyTacJson(),old.maHocKy(),0,rows,fees);
        var p=service.xem(c,null,new int[]{0,100}).body();assertThat(p.missingCount()).isEqualTo(1);assertThat(p.items()).allSatisfy(r->assertThat(r.paidTuition()).isEqualTo("0"));
        var failure=new pbl6.ctsv.hocbong.kkht.snapshot.validation.DuLieuHocPhiFailure(p);
        assertThat(failure.errors()).anySatisfy(e->{assertThat(e.studentId()).isEqualTo("101");assertThat(e.code()).isEqualTo("THIEU_HOC_PHI");});
    }
}
