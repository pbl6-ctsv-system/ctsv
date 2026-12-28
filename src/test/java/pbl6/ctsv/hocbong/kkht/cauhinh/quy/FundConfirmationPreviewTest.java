package pbl6.ctsv.hocbong.kkht.cauhinh.quy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.NguCanhNhomDotXetAccess;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.dto.QuyDtos.*;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.entity.*;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.repository.QuyRepository;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.service.QuyService;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.ChuanBiNhomDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.service.DotXetNhomService;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos.*;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViNhomService;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real preview/save/hash policy with an in-memory repository double; no SQL connection. */
class FundConfirmationPreviewTest {
 final ObjectMapper json=new ObjectMapper();
 final QuyRepository repo=mock(QuyRepository.class);
 final NguCanhNhomDotXetAccess contexts=mock(NguCanhNhomDotXetAccess.class);
 final PhamViNhomService catalogue=mock(PhamViNhomService.class);
 final HocVuHocBongTheoKySource facts=mock(HocVuHocBongTheoKySource.class);
 final NhatKyHocBongWriter audit=mock(NhatKyHocBongWriter.class);
 final NhomQuy root=new NhomQuy(21,8,9,new BigDecimal("100"),"SYN initial basis");
 final Map<Long,PhienQuy> versions=new LinkedHashMap<>();
 final Nhom group=new Nhom("8","K25",2025,"3","F","SYN Khoa",null,null,null,"9","SYN Group",1,1,false,false,List.of(new ChuongTrinh("10","P","SYN CTDT","CN","21","2520")));
 final QuyService service=new QuyService(repo,mock(DotXetNhomService.class),contexts,catalogue,facts,json,audit,Clock.systemUTC(),List.of());
 @BeforeEach void setup(){
  TransactionSynchronizationManager.setActualTransactionActive(true);
  ReflectionTestUtils.setField(root,"id",71L);ReflectionTestUtils.setField(root,"phienBan",new byte[8]);
  var context=mock(ChuanBiNhomDtos.NguCanh.class,RETURNS_DEEP_STUBS);
  when(context.dotXet().semester().id()).thenReturn("21");when(context.phamVi().groups()).thenReturn(List.of(group));
  when(contexts.yeuCauHienHanh(7,"\"round\"")).thenReturn(context);
  when(catalogue.khaDung(21,7L)).thenReturn(new PhamViNhomService.DanhMuc("SYN",List.of(new LuaChon(group,true,null))));
  when(repo.khoa(eq(21L),eq(8L),eq(9L),anyBoolean())).thenReturn(root);
  when(repo.phien(eq(71L),anyLong())).thenAnswer(i->versions.get(i.getArgument(1)));
  doAnswer(i->{PhienQuy value=i.getArgument(0);long id=72L+versions.size();ReflectionTestUtils.setField(value,"id",id);versions.put(id,value);ReflectionTestUtils.setField(root,"phienHienTaiId",id);ReflectionTestUtils.setField(root,"phienBan",new byte[]{0,0,0,0,0,0,0,(byte)versions.size()});return null;}).when(repo).them(any());
  source("A",100,200);
 }
 @AfterEach void cleanup(){TransactionSynchronizationManager.clear();}
 void source(String revision,int first,int second){
  var students=List.of(new HocVuHocBongTheoKySource.SinhVien(7,"SYN7","A",true,null),new HocVuHocBongTheoKySource.SinhVien(8,"SYN8","B",true,null));
  var academic=List.of(new HocVuHocBongTheoKySource.HocVu(new HocVuHocBongSource.HocVu(30,7,10L,null,null,null,null),null),new HocVuHocBongTheoKySource.HocVu(new HocVuHocBongSource.HocVu(31,8,10L,null,null,null,null),null));
  var fees=List.of(new HocVuHocBongTheoKySource.HocPhi(40,7,BigDecimal.valueOf(first),null),new HocVuHocBongTheoKySource.HocPhi(41,8,BigDecimal.valueOf(second),null));
  when(facts.doc(21,List.of(10L))).thenReturn(new HocVuHocBongTheoKySource.DuLieu(21,revision.repeat(43),List.of(),students,List.of(new HocVuHocBongSource.ChuongTrinh(10,null,"CN")),academic,fees,List.of()));
 }
 XemTruoc preview(){return service.xemTruoc(7,8,9,"\"round\"");}
 DaLuu save(XemTruoc p){return service.luu(7,8,9,p.roundEtag(),p.fundEtag(),p.previewRevision(),new HocBongAccess.Actor(301,null,74L));}
 boolean required(XemTruoc p){var wire=json.valueToTree(p);assertThat(wire.has("confirmationRequired")).isTrue();return wire.path("confirmationRequired").asBoolean();}
 @Test void snapshotQueriesAreBoundedAndLockInStableOrder(){
  var em=mock(jakarta.persistence.EntityManager.class);
  var query=mock(jakarta.persistence.Query.class);
  var jdbc=mock(org.springframework.jdbc.core.JdbcTemplate.class);
  when(em.createNativeQuery(anyString(),eq(NhomQuy.class))).thenReturn(query);
  when(query.setParameter(eq(1),anyString())).thenReturn(query);
  when(query.getResultList()).thenReturn(List.of(root),List.of());
  when(jdbc.queryForObject(anyString(),eq(Integer.class),anyString())).thenReturn(0);
  var keys=new ArrayList<QuyRepository.Key>();
  for(int i=201;i>0;i--)keys.add(new QuyRepository.Key(21,8,i));
  keys.add(new QuyRepository.Key(21,8,9));
  var rows=new QuyRepository(em,jdbc).snapshots(keys,true);
  assertThat(rows.get(new QuyRepository.Key(21,8,9)).root()).isSameAs(root);
  verify(jdbc,times(2)).queryForObject(contains("sp_getapplock"),eq(Integer.class),anyString());
  verify(query).setParameter(eq(1),startsWith("[[21,8,1],[21,8,2],"));
  verify(query).setParameter(1,"[[21,8,201]]");
  verify(query,times(2)).getResultList();
 }
 @Test void firstPreviewRequiresConfirmationWithoutWriting(){assertThat(required(preview())).isTrue();verify(repo,never()).them(any());verifyNoInteractions(audit);}
 @Test void repeatedPreviewAfterConfirmationIsNotRequiredAndLegacyPutRemainsNoOp(){
  var first=save(preview());assertThat(first.changed()).isTrue();
  for(int n=0;n<3;n++){var p=preview();assertThat(required(p)).isFalse();assertThat(p.currentVersionId()).isEqualTo(first.fund().current().id());}
  var again=save(preview());assertThat(again.changed()).isFalse();assertThat(again.fundEtag()).isEqualTo(first.fundEtag());assertThat(again.fund()).isEqualTo(first.fund());verify(repo,times(1)).them(any());
 }
 @Test void sameMoneyWithChangedOpeningBasisStillRequiresConfirmation(){
  var first=save(preview());ReflectionTestUtils.setField(root,"canCuSoDu","SYN edited basis");var p=preview();assertThat(p.budget()).isEqualTo(first.fund().current().budget());assertThat(required(p)).isTrue();assertThat(save(p).changed()).isTrue();
 }
 @Test void sameTotalWithChangedStudentContributionsStillRequiresConfirmation(){
  var first=save(preview());source("B",150,150);var p=preview();assertThat(p.budget()).isEqualTo(first.fund().current().budget());assertThat(required(p)).isTrue();
 }
 @Test void sourceGenerationAloneDoesNotRequireANewVersion(){save(preview());source("B",100,200);assertThat(required(preview())).isFalse();}
}
