package pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.entity.NhomCtdt;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.repository.NhomCtdtRepository;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.service.NhomCtdtService;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.validation.NhomCtdtValidator.LegacyTao;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Service receipt boundary with real entity/value objects; SQL receipt persistence is checked separately. */
class Nctdt08LegacyReplayTest {
 final NhomCtdtRepository repo=mock(NhomCtdtRepository.class);
 final NhomCtdtDanhMucSource source=mock(NhomCtdtDanhMucSource.class);
 final NhatKyHocBongWriter audit=mock(NhatKyHocBongWriter.class);
 final AcademicSemesterSource semesters=mock(AcademicSemesterSource.class);
 final NhomCtdtService service=new NhomCtdtService(repo,source,semesters,new ObjectMapper(),audit,Clock.systemUTC());
 final UUID key=UUID.fromString("b0000000-0000-4000-8000-000000000008");
 final HocBongAccess.Actor actor=new HocBongAccess.Actor(301,null,9L);
 LegacyTao command(long national){return new LegacyTao("SYN",1,2,national,List.of(4L),5,new BigDecimal("-10.123456789012"),"A".repeat(43));}
 @Test void exactCreateOneGoldenHashReplaysWithoutCreatingOrAuditing(){
  // Golden SHA256 of the original create:1 namespace + actor + exact eight-field normalized JSON.
  var row=new NhomCtdt("SYN",1,2,301,key,"hUnRhddCqG3n61IvcxgBGf_OugSnuK5smN-QdLlggKo",OffsetDateTime.parse("2026-12-01T00:00:00Z"));
  ReflectionTestUtils.setField(row,"id",7L);ReflectionTestUtils.setField(row,"nganhQuocGiaId",3L);
  when(repo.lenh(301,key)).thenReturn(Optional.of(row));when(repo.doc(7)).thenReturn(row);when(repo.tatCa()).thenReturn(List.of(row));
  when(source.doc()).thenReturn(new NhomCtdtDanhMucSource.DanhMuc("old-source",List.of(),List.of(),List.of(),List.of()));
  assertThat(service.replayLegacy(command(3),key,actor).replayed()).isTrue();
  assertThatThrownBy(()->service.replayLegacy(command(8),key,actor)).hasMessage("IDEMPOTENCY_KEY_REUSED");
  verifyNoInteractions(audit,semesters);verify(repo,never()).them(any(),any(),anyLong(),any(),any());
 }
 @Test void missingLegacyReceiptCannotCreateANewGroupOrReadNewCatalogue(){
  assertThatThrownBy(()->service.replayLegacy(command(3),key,actor)).hasMessage("CONTRACT_UPGRADE_REQUIRED");
  verify(repo).lenh(301,key);verifyNoInteractions(source,audit,semesters);
 }
}
