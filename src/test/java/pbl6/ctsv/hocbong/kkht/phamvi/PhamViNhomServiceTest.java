package pbl6.ctsv.hocbong.kkht.phamvi;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.*;
import pbl6.ctsv.hocbong.api.KetQuaXetHoanTatAccess;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.service.NhomCtdtService;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyHeThongDtos;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViNhomService;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViNhomValidator.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class PhamViNhomServiceTest {
 final NhomCtdtService config=mock(NhomCtdtService.class);final HocKyHeThongService terms=mock(HocKyHeThongService.class);final KetQuaXetHoanTatAccess completed=mock(KetQuaXetHoanTatAccess.class);final PhamViRepository repo=mock(PhamViRepository.class);
 PhamViNhomService service;
 @BeforeEach void setup(){when(terms.doc(21)).thenReturn(new HocKyHeThongDtos.HocKy("21","2510","SYN","2025-2026",1,null,null,true,null));when(completed.cacChuongTrinhDaXetHocKyFoundationNgoaiDot(21,null)).thenReturn(Set.of());when(config.danhMuc()).thenReturn(new NhomCtdtService.DanhMuc("A".repeat(43),List.of(NhomDanhMucMapperTest.configured(1,false))));service=new PhamViNhomService(config,terms,completed,new ObjectMapper(),repo);}
 @Test void selectsConfiguredGroupAndNeverReadsStudentData(){var c=service.khaDung(21,null);assertThat(service.xacDinh(21,c.revision(),new Selection(List.of(new Key(20,1))),null).groups().getFirst().programmes()).hasSize(2);verifyNoInteractions(repo);}
 @Test void completedProgrammeMakesItsWholeGroupUnavailable(){when(completed.cacChuongTrinhDaXetHocKyFoundationNgoaiDot(21,null)).thenReturn(Set.of(30L));assertThat(service.khaDung(21,null).items().getFirst().selectable()).isFalse();}
 @Test void staleMembershipCannotBeSelectedEvenWithFreshCatalogue(){var c=service.khaDung(21,null);assertThatThrownBy(()->service.xacDinh(21,c.revision(),new Selection(List.of(new Key(20,2))),null)).hasMessage("SCOPE_SOURCE_CHANGED");}
 @Test void pagesShareTheRevisionUsedForFullScopeValidation(){
  var row=NhomDanhMucMapperTest.configured(1,false);
  for(int page=0;page<2;page++){
   var slice=new pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.dto.NhomCtdtDtos.Trang(page==0?List.of(row):List.of(),page,20,1);
   when(config.page(eq(1L),eq(100L),eq(30L),isNull(),eq(new int[]{page,20}),eq(true)))
     .thenReturn(new NhomCtdtService.CatalogPage("A".repeat(43),slice));
   var response=service.catalog(21,1L,100L,30L,null,new int[]{page,20},null);
   assertThat(response.items()).hasSize(page==0?1:0);
   assertThat(response.totalElements()).isOne();
   verify(config,never()).danhMuc();
   assertThat(response.catalogRevision()).isEqualTo(service.khaDung(21,null).revision());
   clearInvocations(config);
  }
 }
}
