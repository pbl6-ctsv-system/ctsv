package pbl6.ctsv.hocbong.kkht.xet;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.kkht.xet.service.DuLieuLanXetReader;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class DuLieuLanXetReaderTest {
 final HocVuHocBongTheoKySource source=mock(HocVuHocBongTheoKySource.class);final DuLieuLanXetReader reader=new DuLieuLanXetReader(source,new ObjectMapper());
 HocVuHocBongTheoKySource.DuLieu data(long first,int count){
  var students=new ArrayList<HocVuHocBongTheoKySource.SinhVien>();var academic=new ArrayList<HocVuHocBongTheoKySource.HocVu>();var fees=new ArrayList<HocVuHocBongTheoKySource.HocPhi>();
  for(long id=first;id<first+count;id++){students.add(new HocVuHocBongTheoKySource.SinhVien(id,"SYN-"+id,"SYN",true,null));academic.add(new HocVuHocBongTheoKySource.HocVu(new HocVuHocBongSource.HocVu(1000+id,id,2L,null,null,null,null),null));fees.add(new HocVuHocBongTheoKySource.HocPhi(2000+id,id,new BigDecimal("10.1234567890"),null));}
  return new HocVuHocBongTheoKySource.DuLieu(1,"A".repeat(43),List.of(),students,List.of(new HocVuHocBongSource.ChuongTrinh(2,null,null)),academic,fees,List.of());
 }
 @Test void fundMembershipIgnoresProfileOnlyStudentsAndKeepsCrossGroupAmbiguity(){
  var d=data(1,3);
  var duplicate=new HocVuHocBongTheoKySource.HocVu(new HocVuHocBongSource.HocVu(99,1,3L,null,null,null,null),null);
  var page=new HocVuHocBongTheoKySource.DuLieu(1,d.phienDuLieu(),List.of(),d.sinhVien(),
   List.of(d.chuongTrinh().getFirst(),new HocVuHocBongSource.ChuongTrinh(3,null,null)),
   List.of(d.hocVu().getFirst(),duplicate,d.hocVu().get(1)),d.hocPhi(),List.of());
  var results=new pbl6.ctsv.hocbong.kkht.cauhinh.quy.validation.CanCuQuyValidator().theoNhom(page,
    Map.of(7L,Set.of(2L),8L,Set.of(3L)),Map.of(2L,7L,3L,8L));
  assertThat(results.get(7L).rows()).hasSize(1);
  assertThat(results.get(7L).rows().getFirst().studentId()).isEqualTo(2);
  assertThat(results.get(8L).rows()).isEmpty();
  for(var result:results.values()){
   assertThat(result.excludedStudents()).hasSize(1);
   assertThat(result.excludedStudents().getFirst().reasons()).contains("AMBIGUOUS_ACADEMIC","INVALID_PERIOD_PROGRAMME");
  }
 }
 @Test void streamsTwoPagesAndNeverCallsUnboundedSource(){
  when(source.docTrang(1,List.of(2L),0,200)).thenReturn(new HocVuHocBongTheoKySource.Trang(data(1,200),java.util.stream.LongStream.rangeClosed(1,200).boxed().toList(),200L));
  when(source.docTrang(1,List.of(2L),200,200)).thenReturn(new HocVuHocBongTheoKySource.Trang(data(201,1),List.of(201L),null));
  var result=reader.lap(1,List.of(2L),true,true,"CN");assertThat(result.total()).isEqualTo(201);assertThat(result.pages()).hasSize(2);assertThat(result.financial()).hasSize(201);
  verify(source,never()).doc(anyLong(),anyList());
 }
 @Test void duplicateCursorCannotLoopForever(){when(source.docTrang(1,List.of(2L),0,200)).thenReturn(new HocVuHocBongTheoKySource.Trang(data(1,1),List.of(1L,1L),1L));assertThatThrownBy(()->reader.lap(1,List.of(2L),false,false,"KHONG_LOC")).hasMessage("DEPENDENCY_UNAVAILABLE");}
 @Test void missingTuitionForNullAverageStillBlocks(){var d=data(1,1);d=new HocVuHocBongTheoKySource.DuLieu(d.hocKyId(),d.phienDuLieu(),d.thanhVien(),d.sinhVien(),d.chuongTrinh(),d.hocVu(),List.of(),d.diemHocPhan());when(source.docTrang(1,List.of(2L),0,200)).thenReturn(new HocVuHocBongTheoKySource.Trang(d,List.of(1L),null));assertThatThrownBy(()->reader.lap(1,List.of(2L),false,false,"KHONG_LOC")).hasMessage("PREPARED_DATA_NOT_READY");}
 @Test void emptyRosterIsAValidZeroRunInput(){when(source.docTrang(1,List.of(2L),0,200)).thenReturn(new HocVuHocBongTheoKySource.Trang(data(1,0),List.of(),null));var r=reader.lap(1,List.of(2L),true,true,"CN");assertThat(r.total()).isZero();assertThat(r.pages()).hasSize(1);assertThat(r.financial()).isEmpty();}
 @Test void unsupportedPagingNeverFallsBackToLoadingEverything(){when(source.docTrang(1,List.of(2L),0,200)).thenThrow(new UnsupportedOperationException());assertThatThrownBy(()->reader.lap(1,List.of(2L),false,false,"KHONG_LOC")).hasMessage("ENGINE_VERSION_UNAVAILABLE");verify(source,never()).doc(anyLong(),anyList());}
}
