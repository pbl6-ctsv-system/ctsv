package pbl6.ctsv.hocbong.kkht.cauhinh.quy;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.entity.*;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.mapper.QuyMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class OpeningBalanceReadinessTest {
 private final ObjectMapper json=new ObjectMapper();
 @Test void unconfirmedOpeningBalanceIsExplicitlyNotReady(){
  var root=new NhomQuy(1,2,3,new java.math.BigDecimal("12.5"),"first");
  assertThat(json.valueToTree(new QuyMapper(json).quy(1,2,3,root,null)).path("needsConfirmation").asBoolean()).isTrue();
 }
 @Test void returningToSameNumberWithAnotherBasisStillRequiresConfirmation(){
  var root=mock(NhomQuy.class);when(root.getId()).thenReturn(7L);when(root.getSoDuKyTruoc()).thenReturn(new java.math.BigDecimal("12.5"));when(root.getCanCuSoDu()).thenReturn("edit-2");
  var version=mock(PhienQuy.class);when(version.getId()).thenReturn(8L);when(version.getSoDuKyTruoc()).thenReturn(new java.math.BigDecimal("12.5"));
  when(version.getCanCuJson()).thenReturn("{\"openingBalanceRootId\":\"7\",\"openingBalanceBasis\":\"edit-1\"}");
  assertThat(json.valueToTree(new QuyMapper(json).quy(1,2,3,root,version)).path("needsConfirmation").asBoolean()).isTrue();
 }
 @Test void liveReadinessDoesNotChangeAcceptedGroupsOneFundFingerprint()throws Exception{
  var fund=new pbl6.ctsv.hocbong.kkht.cauhinh.quy.dto.QuyDtos.Quy("7","1","2","3","12.5",null,true);
  var saved=new pbl6.ctsv.hocbong.kkht.cauhinh.quy.dto.QuyDtos.DanhSach("\"r\"","1",java.util.List.of(new pbl6.ctsv.hocbong.kkht.cauhinh.quy.dto.QuyDtos.ChiTietNhom(null,fund,"\"f\"")));
  assertThat(json.writeValueAsString(QuyMapper.duLieuBam(saved))).isEqualTo("[{\"group\":null,\"fund\":{\"rootId\":\"7\",\"semesterId\":\"1\",\"cohortId\":\"2\",\"groupId\":\"3\",\"sourceOpeningBalance\":\"12.5\",\"current\":null},\"fundEtag\":\"\\\"f\\\"\"}]");
 }
}
