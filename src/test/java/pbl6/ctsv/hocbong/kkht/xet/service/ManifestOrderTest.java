package pbl6.ctsv.hocbong.kkht.xet.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.xet.entity.LanXet;
import pbl6.ctsv.hocbong.kkht.xet.repository.KetQuaRepository;
import pbl6.ctsv.hocbong.kkht.xet.repository.LanXetRepository;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ManifestOrderTest {
 private final ObjectMapper json=new ObjectMapper();
 private final KetQuaHoanTatService proofs=new KetQuaHoanTatService(null,null,null,null,json);
 private XepHangKetQua.Nhom group(String id,List<Long> all,List<Long> eligible,String amount){
  var fund=new XepHangKetQua.QuyDaDung("1","2","3",id,"tag",all.size(),"0","0","0","100",null);
  return new XepHangKetQua.Nhom(fund,all,eligible,all.size(),eligible.size(),all.size()-eligible.size(),0,amount,null);
 }
 private LanXet saved(int version,List<XepHangKetQua.Nhom> groups)throws Exception{
  var value=new XepHangKetQua.Manifest(version,"fixture",groups);
  var r=mock(LanXet.class);
  when(r.getPipelineVersion()).thenReturn(version==1?HoanTatLanXetService.LEGACY_VERSION:HoanTatLanXetService.VERSION);
  when(r.getTrangThai()).thenReturn("succeeded");
  when(r.getCompletedAt()).thenReturn(OffsetDateTime.now());
  when(r.getPublishedGeneration()).thenReturn(2L);
  when(r.getGeneration()).thenReturn(2L);
  when(r.getTotal()).thenReturn(groups.stream().mapToInt(XepHangKetQua.Nhom::studentCount).sum());
  when(r.getKetQuaCongBoJson()).thenReturn(json.writeValueAsString(value));
  when(r.getResultHash()).thenReturn(HoanTatLanXetService.hash(json,value));
  return r;
 }
 @Test void legacyPageFiltersVietnameseNamesBeforeOffset(){
  class Capture extends org.springframework.jdbc.core.JdbcTemplate {
   String filter;
   @Override public <T> T queryForObject(String sql,Class<T> type,Object... args){
    if(type==Boolean.class)return type.cast(false);
    filter=sql.substring(sql.indexOf(" FROM"));
    assertThat(args).containsExactly(20L,2L,"KHONG_DAT","do thi %_");
    return type.cast(12L);
   }
   @Override public <T> List<T> query(String sql,org.springframework.jdbc.core.RowMapper<T> mapper,Object... args){
    assertThat(sql).contains(filter+" ORDER BY","$.resultIds","CHARINDEX(?","N'đ'","OFFSET ? ROWS").doesNotContain("do thi");
    assertThat(args).containsExactly(20L,2L,"KHONG_DAT","do thi %_",20,20);
    return List.of();
   }
  }
  var term=pbl6.ctsv.hocbong.kkht.xet.validation.KetQuaValidator.chuanHoaTen(" Đỗ    Thị %_ ");
  var slice=new KetQuaRepository(null,new Capture()).trangThuTu(20,2,new int[]{1,20},"KHONG_DAT",null,null,false,term);
  assertThat(slice.ids()).isEmpty();
  assertThat(slice.total()).isEqualTo(12);
 }
 @Test void indexedPageFiltersBeforePagingAndRetainsOriginalRank(){
  class Probe extends org.springframework.jdbc.core.JdbcTemplate {
   boolean indexed=true;
   String where;
   @Override public <T> T queryForObject(String sql,Class<T> type,Object... args){
    if(type==Boolean.class)return type.cast(indexed);
    where=sql.substring(sql.indexOf(" FROM"));
    assertThat(args).containsExactly(20L,2L,3L,4L);
    return type.cast(21L);
   }
   @Override public <T> List<T> query(String sql,org.springframework.jdbc.core.RowMapper<T> mapper,Object... args){
    assertThat(sql).contains(where+" ORDER BY khoa_hoc_id,nhom_ctdt_id,thu_hang OFFSET",
      "thu_hang IS NOT NULL","k.khoa_hoc_id=? AND k.nhom_ctdt_id=?","$.academic.issues")
      .doesNotContain("trang_thai=?","thu_tu_hien_thi");
    assertThat(args).containsExactly(20L,2L,3L,4L,20,20);
    try{
     var rs=mock(java.sql.ResultSet.class);
     when(rs.getLong(1)).thenReturn(88L);
     when(rs.getInt(2)).thenReturn(39);
     return List.of(mapper.mapRow(rs,0));
    }catch(java.sql.SQLException ex){throw new AssertionError(ex);}
   }
  }
  var jdbc=new Probe();
  var repo=new KetQuaRepository(null,jdbc);
  var page=repo.trangThuTu(20,2,new int[]{1,20},"DAT",3L,4L,true,null);
  assertThat(page.total()).isEqualTo(21);
  assertThat(page.ids()).containsExactly(88L);
  assertThat(page.ranks()).containsExactly(entry(88L,39));
 }
 @Test void keepsBothOrdersAndAmountsFromOldAndNewRuns()throws Exception{
  for(int version:List.of(1,2)){
   var groups=List.of(group("4",List.of(99L,88L,11L),List.of(88L,99L),version==1?"500":null),
                      group("5",List.of(12L),List.of(),"0"));
   var m=proofs.manifest(saved(version,groups));
   assertThat(m.groups()).isEqualTo(groups);
   assertThat(HoanTatLanXetService.positions(m)).containsExactly(
     new long[]{99,1,2},new long[]{88,2,1},new long[]{11,3,0},new long[]{12,1,0});
   assertThat(KetQuaService.pageRanks(m,List.of(99L,11L,12L))).containsExactly(entry(99L,2));
  }
 }
 @Test void rejectsDuplicatesAndRanksOutsideTheirGroupEvenWithMatchingHash()throws Exception{
  var a=group("4",List.of(1L,2L),List.of(1L),"100");
  for(var bad:List.of(group("5",List.of(3L,3L),List.of(),"0"),
      group("5",List.of(1L),List.of(),"0"),group("5",List.of(3L),List.of(2L),"0"),
      group("5",List.of(3L,4L),List.of(3L,3L),"0"),group("4",List.of(3L),List.of(),"0"))){
   var r=saved(2,List.of(a,bad));
   assertThatThrownBy(()->proofs.manifest(r)).isInstanceOf(HocBongFailure.class).hasMessageContaining("RESULT_INTEGRITY_FAILED");
  }
 }
 @Test void aRankRequiresTheStoredResultToBeEligibleAndViceVersa()throws Exception{
  var runs=mock(LanXetRepository.class);
  var results=mock(KetQuaRepository.class);
  var run=saved(2,List.of(group("4",List.of(1L,2L),List.of(1L),null)));
  when(run.getDotXetId()).thenReturn(10L);
  when(runs.doc(20L)).thenReturn(run);
  var service=new KetQuaService(runs,results,null,null,null,proofs,json,null,null);
  for(long id:List.of(1L,2L)){
   var row=mock(KetQuaRepository.Dong.class);
   when(row.sourceBasis()).thenReturn("{}");
   when(row.status()).thenReturn(id==1L?"KHONG_DAT":"DAT");
   when(results.cacDong(20L,2L,List.of(id))).thenReturn(List.of(row));
   assertThatThrownBy(()->service.doc(10L,20L,id)).hasMessageContaining("RESULT_INTEGRITY_FAILED");
  }
 }
 @Test void ignoresFailedAndSupersededAttemptsAndRejectsTampering()throws Exception{
  var r=saved(2,List.of(group("4",List.of(1L),List.of(1L),null)));
  when(r.getGeneration()).thenReturn(3L);
  assertThatThrownBy(()->proofs.manifest(r)).hasMessageContaining("RESULT_NOT_AVAILABLE");
  when(r.getGeneration()).thenReturn(2L);
  when(r.getTrangThai()).thenReturn("failed");
  assertThatThrownBy(()->proofs.manifest(r)).hasMessageContaining("RESULT_NOT_AVAILABLE");
  when(r.getTrangThai()).thenReturn("succeeded");
  when(r.getResultHash()).thenReturn("changed");
  assertThatThrownBy(()->proofs.manifest(r)).hasMessageContaining("RESULT_INTEGRITY_FAILED");
 }
}
