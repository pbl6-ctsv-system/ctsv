package pbl6.ctsv.hocbong.kkht.kysobienban;

import java.util.*;import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.params.ParameterizedTest;import org.junit.jupiter.params.provider.EnumSource;import org.springframework.jdbc.core.JdbcTemplate;import jakarta.persistence.EntityManager;
import pbl6.ctsv.hocbong.sponsorship.council.*;import pbl6.ctsv.shared.files.ManagedFiles;
import static org.assertj.core.api.Assertions.*;import static org.mockito.Mockito.*;import static org.mockito.ArgumentMatchers.*;

/** Real TT upload orchestration/common engine, explicit SQL ledger/storage/Auth doubles; no provider call. */
class SponsoredPdfUploadTest {
 @ParameterizedTest @EnumSource(value=KyHoSoPlan.class,names={"SPONSORED_MINUTES","SPONSORED_AWARDS"})
 void persistsExactIntentBeforeNetworkAndRebindsCommittedFileWithoutReupload(KyHoSoPlan plan)throws Exception{
  var f=new MinutesSigningFixture(plan);var jdbc=mock(JdbcTemplate.class);var councils=new CouncilRepository(jdbc,mock(EntityManager.class),f.json);
  var repo=spy(new SponsoredSigningRepository(mock(EntityManager.class),jdbc,plan,councils));
  var context=new KyBienBanRepository.Context(8,20,8,11,null,new byte[8]);var source=new AtomicReference<>(new KyBienBanRepository.Source(context,8,"SYN TT",900));
  doAnswer(i->source.get()).when(repo).source(8);doNothing().when(repo).lock(8);doNothing().when(repo).commandFence(anyLong(),any());doReturn(Optional.empty()).when(repo).request(8);doReturn(true).when(repo).minutesCompleted(8);
  doAnswer(i->{byte[] version=new byte[8];version[7]=(byte)(source.get().file()==901?1:0);return version;}).when(repo).contextVersion(any());
  doAnswer(i->{source.set(new KyBienBanRepository.Source(context,8,"SYN TT",901));return null;}).when(repo).bind(eq(8L),eq(11L),any(),anyString(),eq(901L));
  var service=new SponsoredSigningService(repo,f.access,f.service.options,f.service.storage,f.service.ca,f.json,f.audit,f.manager,f.authz);
  var original=f.pdfs.get(900L);f.pdfs.put(901L,new ManagedFiles.Pdf(901,"SYN replacement.pdf",original.sha256(),original.bytes()));var info=new ManagedFiles.Info(901,11L,"SYN replacement.pdf",original.bytes().length,original.sha256(),true);
  String etag=service.read(f.caller(11),()->8L).etag();UUID key=UUID.randomUUID();
  when(jdbc.queryForList(startsWith("SELECT doi_tuong_id"),eq(11L),eq(key),eq(plan.event+".upload-intent"))).thenAnswer(i->f.events.stream().anyMatch(e->e.hanhDong().equals(plan.event+".upload-intent"))?List.of(Map.of("doi_tuong_id",8L,"etag",etag)):List.of());
  when(f.files.uploadOrRetryMissing(eq(KyBienBanService.SCOPE),eq(key),eq(11L),any())).thenAnswer(i->{
   MinutesSigningFixture.outside();
   assertThat(f.events).anyMatch(e->e.hanhDong().equals(plan.event+".upload-intent"));
   return new ManagedFiles.Uploaded(info,false);
  });
  when(f.files.operation(KyBienBanService.SCOPE,key,11)).thenReturn(new ManagedFiles.Operation(key,"committed",info));
  var command=new SponsoredSigningService.Upload(8,key,etag,mock(jakarta.servlet.http.HttpServletRequest.class));
  var result=service.upload(f.caller(11),()->command);assertThat(result.original().id()).isEqualTo("901");assertThat(result.etag()).isNotEqualTo(etag);
  assertThat(service.bind(f.caller(11),()->command).original().id()).isEqualTo("901");
  verify(f.files,times(1)).uploadOrRetryMissing(anyString(),any(),anyLong(),any());
  verify(f.files).uploadOrRetryMissing(KyBienBanService.SCOPE,key,11L,command.request());
  verify(f.files,never()).upload(anyString(),any(),anyLong(),any());
  verify(repo,times(1)).bind(anyLong(),anyLong(),any(),anyString(),anyLong());
  verifyNoInteractions(f.ca);
 }
}
