package pbl6.ctsv.hocbong.kkht.hocphi;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiDtos.*;
import pbl6.ctsv.hocbong.kkht.hocphi.service.DoiChieuHocPhiService;
import static org.assertj.core.api.Assertions.*;

class DoiChieuHocPhiServiceTest {
    final DoiChieuHocPhiService service=new DoiChieuHocPhiService(new ObjectMapper());
    final NguCanh context=new NguCanh(3,"\"root-tag\"",4,101,21,"M".repeat(43),
        List.of(new SinhVien(1,"00123",30),new SinhVien(2,"00456",30)));
    final Map<String,Long> students=Map.of("00123",1L,"00456",2L,"ALIAS-00123",1L,"OUTSIDE",99L);
    final Map<String,Long> terms=Map.of("KY-TC-A",21L,"KY-TC-B",22L);
    DongNguon row(int line,String student,String term,String amount){return new DongNguon(line,student,term,amount==null?null:new BigDecimal(amount),"SYN-"+line);}
    LoNguon batch(DongNguon...rows){return new LoNguon("SYN-TC","canonical-test-v1",null,null,List.of(rows));}
    DoiChieu compare(LoNguon data){return service.doiChieu(context,data,students,terms);}

    @Test void resolvesExplicitMappingsAndPreservesExactDecimalAndAllStudents(){
        var data=batch(row(2,"00123","KY-TC-A","12345678.1234567890"),row(3,"00456","KY-TC-A","0"));
        var result=compare(data);
        assertThat(result.nguCanh()).isEqualTo(context);assertThat(result.loNguon()).isEqualTo(data);
        assertThat(result.dong()).extracting(DongDoiChieu::sinhVienId).containsExactly(1L,2L);
        assertThat(result.dong()).allSatisfy(r->assertThat(r.loi()).isEmpty());
        assertThat(result.dong().getFirst().nguon().hocPhiDaNop()).isEqualByComparingTo("12345678.1234567890");
        assertThat(result.sinhVienThieuHocPhi()).isEmpty();
    }
    @Test void keepsNullDifferentFromZeroAndDoesNotDropMissingStudents(){
        var result=compare(batch(row(2,"00123","KY-TC-A",null),row(3,"00456","KY-TC-A","0")));
        assertThat(result.dong().getFirst().nguon().hocPhiDaNop()).isNull();
        assertThat(result.sinhVienThieuHocPhi()).containsExactly(1L);
        assertThat(compare(batch()).sinhVienThieuHocPhi()).containsExactly(1L,2L);
        assertThat(result.nguCanh().sinhVien()).hasSize(2);
    }
    @Test void retainsUnresolvedAndOutOfScopeRowsWithExplicitReasons(){
        var result=compare(batch(row(2,"?","KY-TC-A","10"),row(3,"OUTSIDE","KY-TC-A","20"),row(4,null,null,"30")));
        assertThat(result.dong()).hasSize(3);
        assertThat(result.dong().get(0).loi()).containsExactly(LoiDoiChieu.KHONG_NHAN_DIEN_SINH_VIEN);
        assertThat(result.dong().get(1).loi()).containsExactly(LoiDoiChieu.SINH_VIEN_NGOAI_PHAM_VI);
        assertThat(result.dong().get(2).loi()).containsExactly(LoiDoiChieu.MA_SINH_VIEN_TRONG,LoiDoiChieu.MA_HOC_KY_TRONG);
        assertThat(result.sinhVienThieuHocPhi()).containsExactly(1L,2L);
    }
    @Test void neverAssumesLocalIdOrAcademicSemesterAliasFromRawCode(){
        var result=compare(batch(row(2,"1","21","10"),row(3,"00123","241","20"),row(4,"00456","KY-TC-B","30")));
        assertThat(result.dong().get(0).loi()).contains(LoiDoiChieu.KHONG_NHAN_DIEN_SINH_VIEN,LoiDoiChieu.KHONG_NHAN_DIEN_HOC_KY);
        assertThat(result.dong().get(1).loi()).containsExactly(LoiDoiChieu.KHONG_NHAN_DIEN_HOC_KY);
        assertThat(result.dong().get(2).loi()).containsExactly(LoiDoiChieu.HOC_KY_KHAC_NGU_CANH);
    }
    @Test void marksEveryDuplicateResolvedStudentTermEvenWhenRawAliasesDiffer(){
        var result=compare(batch(row(2,"00123","KY-TC-A","10"),row(3,"ALIAS-00123","KY-TC-A","20")));
        assertThat(result.dong()).hasSize(2).allSatisfy(r->assertThat(r.loi()).containsExactly(LoiDoiChieu.TRUNG_SINH_VIEN_HOC_KY));
        assertThat(result.dong()).extracting(r->r.nguon().hocPhiDaNop()).containsExactly(new BigDecimal("10"),new BigDecimal("20"));
        assertThat(result.sinhVienThieuHocPhi()).containsExactly(1L,2L);
    }
    @Test void wrongTermDoesNotContaminateTheSingleCurrentTermRow(){
        var result=compare(batch(row(2,"00123","KY-TC-A","10"),row(3,"00123","KY-TC-B","20")));
        assertThat(result.dong().getFirst().loi()).isEmpty();
        assertThat(result.dong().getLast().loi()).containsExactly(LoiDoiChieu.HOC_KY_KHAC_NGU_CANH);
        assertThat(result.sinhVienThieuHocPhi()).containsExactly(2L);
    }
    @Test void resolvedDuplicatesKeepTheirExistingScopeAndTermErrors(){
        var result=compare(batch(row(2,"OUTSIDE","KY-TC-A","10"),row(3,"OUTSIDE","KY-TC-A","20"),
            row(4,"00123","KY-TC-B","30"),row(5,"ALIAS-00123","KY-TC-B","40")));
        assertThat(result.dong().subList(0,2)).allSatisfy(r->assertThat(r.loi())
            .containsExactly(LoiDoiChieu.SINH_VIEN_NGOAI_PHAM_VI,LoiDoiChieu.TRUNG_SINH_VIEN_HOC_KY));
        assertThat(result.dong().subList(2,4)).allSatisfy(r->assertThat(r.loi())
            .containsExactly(LoiDoiChieu.HOC_KY_KHAC_NGU_CANH,LoiDoiChieu.TRUNG_SINH_VIEN_HOC_KY));
        assertThat(result.sinhVienThieuHocPhi()).containsExactly(1L,2L);
    }
    @Test void preservesCodesExactlyInsteadOfTrimmingOrRemovingLeadingZeroes(){
        var result=compare(batch(row(2," 00123","KY-TC-A","10"),row(3,"123","KY-TC-A","20")));
        assertThat(result.dong()).allSatisfy(r->assertThat(r.loi()).containsExactly(LoiDoiChieu.KHONG_NHAN_DIEN_SINH_VIEN));
        assertThat(result.dong().getFirst().nguon().maSinhVien()).isEqualTo(" 00123");
    }
    @Test void keepsNullableProvenanceWithoutInventingCurrentTime(){
        var result=compare(batch(row(2,"00123","KY-TC-A","10")));
        assertThat(result.loNguon().phienNguon()).isNull();assertThat(result.loNguon().mocDuLieu()).isNull();
        assertThat(result.dong().getFirst().nguon().khoaNguon()).isEqualTo("SYN-2");
    }
    @Test void revisionBindsContextProfileRawDataMappingAndSourceProvenance(){
        var data=batch(row(2,"00123","KY-TC-A","10"));var revision=compare(data).phienDoiChieu();
        assertThat(revision).matches("[A-Za-z0-9_-]{43}");assertThat(compare(data).phienDoiChieu()).isEqualTo(revision);
        assertThat(compare(batch(row(2,"00123","KY-TC-A","11"))).phienDoiChieu()).isNotEqualTo(revision);
        assertThat(compare(new LoNguon("SYN-TC","profile2",null,null,data.dong())).phienDoiChieu()).isNotEqualTo(revision);
        assertThat(compare(new LoNguon("SYN-TC","canonical-test-v1","v2",OffsetDateTime.parse("2026-12-01T00:00:00Z"),data.dong())).phienDoiChieu()).isNotEqualTo(revision);
        var changed=new NguCanh(3,"\"new-root-tag\"",4,101,21,context.phienThanhVien(),context.sinhVien());
        assertThat(service.doiChieu(changed,data,students,terms).phienDoiChieu()).isNotEqualTo(revision);
        var counterOnly=new NguCanh(3,context.roundEtag(),5,101,21,context.phienThanhVien(),context.sinhVien());
        assertThat(service.doiChieu(counterOnly,data,students,terms).phienDoiChieu()).isNotEqualTo(revision);
        assertThat(service.doiChieu(context,data,students,Map.of("KY-TC-A",22L)).phienDoiChieu()).isNotEqualTo(revision);
    }
    @Test void mappingInsertionOrderDoesNotChangeRevisionAndResultsAreImmutable(){
        var data=batch(row(2,"00123","KY-TC-A","10"));var reversed=new LinkedHashMap<String,Long>();
        students.entrySet().stream().sorted(Map.Entry.<String,Long>comparingByKey().reversed()).forEach(e->reversed.put(e.getKey(),e.getValue()));
        var result=compare(data);assertThat(service.doiChieu(context,data,reversed,terms)).isEqualTo(result);
        assertThatThrownBy(()->result.dong().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(()->result.nguCanh().sinhVien().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(()->result.dong().getFirst().loi().clear()).isInstanceOf(UnsupportedOperationException.class);
    }
    @Test void rejectsAmbiguousTrustedContextAndMalformedMappings(){
        var duplicate=new NguCanh(3,"tag",4,101,21,"M",List.of(new SinhVien(1,"a",30),new SinhVien(1,"b",30)));
        assertThatThrownBy(()->service.doiChieu(duplicate,batch(),students,terms)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->service.doiChieu(context,batch(),Map.of("bad",0L),terms)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void refusesUntraceableSourceInsteadOfInventingProfileOrRowPosition(){
        assertThatThrownBy(()->compare(new LoNguon("SYN-TC","",null,null,List.of()))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->compare(batch(row(0,"00123","KY-TC-A","10")))).isInstanceOf(IllegalArgumentException.class);
    }
}
