package pbl6.ctsv.hocbong.kkht.hoidong;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.kkht.hoidong.entity.PhienKetQuaHoiDong;
import pbl6.ctsv.hocbong.kkht.hoidong.repository.HoiDongRepository;
import pbl6.ctsv.hocbong.kkht.hoidong.service.HoiDongService;
import pbl6.ctsv.hocbong.kkht.xet.repository.LanXetRepository;
import pbl6.ctsv.hocbong.kkht.xet.entity.LanXet;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
class HoiDongOrderingTest {
 @Test void pageUsesTheVerifiedRevisionAndRejectsGenerationHashOrCountMismatch(){
  var repo=mock(HoiDongRepository.class);var runs=mock(LanXetRepository.class);var proofs=mock(KetQuaHoanTatService.class);var run=mock(LanXet.class);var header=mock(PhienKetQuaHoiDong.class);var json=new ObjectMapper();
  when(header.getDotXetId()).thenReturn(1L);when(header.getLanXetId()).thenReturn(2L);when(header.getId()).thenReturn(3L);when(repo.doc(3)).thenReturn(header);when(runs.doc(2)).thenReturn(run);when(run.getDotXetId()).thenReturn(1L);
  var first=new XepHangKetQua.Nhom(null,List.of(10L,11L),List.of(10L,11L),2,2,0,0,"0","0");var second=new XepHangKetQua.Nhom(null,List.of(12L),List.of(12L),1,1,0,0,"0","0");when(proofs.manifest(run)).thenReturn(new XepHangKetQua.Manifest(1,"hash",List.of(first,second)));
  var service=new HoiDongService(repo,runs,null,null,proofs,null,null,json,null);
  when(run.getPublishedGeneration()).thenReturn(7L);
  when(run.getResultHash()).thenReturn("verified");
  when(header.getResultHash()).thenReturn("verified");
  when(header.getGeneration()).thenReturn(7L);
  when(header.getSoSinhVien()).thenReturn(3);
  var page=new int[]{0,20};
  service.danhSach(1,2,3,page,null,null,null);
  verify(repo).trang(header,page,null,null,null);
  verify(proofs,times(1)).manifest(run);
  assertThat(service.selectionIds(1,2,null,12L).resultIds()).containsExactly("12");
  assertThat(service.selectionIds(1,2,null,11L).resultIds()).containsExactly("10","11");
  assertThat(service.selectionIds(1,2,null,null).resultIds()).containsExactly("10","11","12");
  when(repo.grantedIds(3)).thenReturn(Set.of(12L,10L));
  assertThat(service.selectionIds(1,2,3L,null).resultIds()).containsExactly("10","12");
  when(repo.grantedIds(3)).thenReturn(Set.of(100L));
  assertThatThrownBy(()->service.selectionIds(1,2,3L,null)).hasMessageContaining("RESULT_INTEGRITY_FAILED");
  assertThatThrownBy(()->service.selectionIds(1,2,null,500L)).isInstanceOf(pbl6.ctsv.hocbong.exception.HocBongFailure.class);
  when(header.getGeneration()).thenReturn(6L);
  assertThatThrownBy(()->service.danhSach(1,2,3,page,null,null,null)).hasMessageContaining("RESULT_INTEGRITY_FAILED");
  when(header.getGeneration()).thenReturn(7L);
  when(header.getResultHash()).thenReturn("stale");
  assertThatThrownBy(()->service.danhSach(1,2,3,page,null,null,null)).hasMessageContaining("RESULT_INTEGRITY_FAILED");
  when(header.getResultHash()).thenReturn("verified");
  when(header.getSoSinhVien()).thenReturn(2);
  assertThatThrownBy(()->service.danhSach(1,2,3,page,null,null,null)).hasMessageContaining("RESULT_INTEGRITY_FAILED");
  verify(repo,times(1)).trang(any(),any(),any(),any(),any());
 }
}
