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
 @Test void pageRetainsGlobalSequenceButDisplayRankRestartsForEachGroup()throws Exception{
  var repo=mock(HoiDongRepository.class);var runs=mock(LanXetRepository.class);var proofs=mock(KetQuaHoanTatService.class);var run=mock(LanXet.class);var header=mock(PhienKetQuaHoiDong.class);var json=new ObjectMapper();
  when(header.getDotXetId()).thenReturn(1L);when(header.getLanXetId()).thenReturn(2L);when(header.getId()).thenReturn(3L);when(repo.doc(3)).thenReturn(header);when(runs.doc(2)).thenReturn(run);when(run.getDotXetId()).thenReturn(1L);
  var first=new XepHangKetQua.Nhom(null,List.of(10L,11L),List.of(10L,11L),2,2,0,0,"0","0");var second=new XepHangKetQua.Nhom(null,List.of(12L),List.of(12L),1,1,0,0,"0","0");when(proofs.manifest(run)).thenReturn(new XepHangKetQua.Manifest(1,"hash",List.of(first,second)));
  var service=new HoiDongService(repo,runs,null,null,proofs,null,null,json,null);service.danhSach(1,2,3,new int[]{0,20},null,null,null);
  var order=org.mockito.ArgumentCaptor.forClass(String.class);verify(repo).trang(eq(3L),order.capture(),any(),isNull(),isNull(),isNull());var tree=json.readTree(order.getValue());assertThat(tree.findValuesAsText("id")).containsExactly("10","11","12");assertThat(tree.findValuesAsText("rank")).containsExactly("1","2","1");
 }
}
