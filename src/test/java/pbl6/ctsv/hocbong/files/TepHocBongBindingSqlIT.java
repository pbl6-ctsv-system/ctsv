package pbl6.ctsv.hocbong.files;

import java.util.*;
import org.junit.jupiter.api.*;
import pbl6.ctsv.hocbong.kkht.round.ScholarshipTestDatabase;
import pbl6.ctsv.hocbong.api.TepHocBongReference;
import static org.assertj.core.api.Assertions.*;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TepHocBongBindingSqlIT {
 TepTestFixture f;javax.sql.DataSource ds;final String hash="a".repeat(64);
 @BeforeAll void setup()throws Exception{ds=ScholarshipTestDatabase.migrate();f=new TepTestFixture(ds);}
 void fixture(Runnable work){try{f=new TepTestFixture(ds);}catch(Exception e){throw new IllegalStateException(e);}f.tx.executeWithoutResult(s->{s.setRollbackOnly();f.seed();work.run();});}
 @Test void realRowBindingIsValidatedAndCallerRollbackPreservesNoLink(){long count=f.jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.phien_ban_van_ban",Long.class);fixture(()->{long id=f.metadata(TepHocBongService.SCOPE,f.owner,hash);assertThat(f.service.requireBindable(f.actor(),id,hash).id()).isEqualTo(Long.toString(id));f.bind(id);assertThatThrownBy(()->f.service.requireBindable(f.actor(),id,hash)).hasMessage("FILE_ALREADY_BOUND");assertThat(f.files.describeScoped(id).bound()).isTrue();});assertThat(f.jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.phien_ban_van_ban",Long.class)).isEqualTo(count);}
 @Test void wrongScopeOwnerHashOrUnavailableFileCannotBind(){fixture(()->{long wrong=f.metadata("module:other",f.owner,hash);assertThatThrownBy(()->f.service.requireBindable(f.actor(),wrong,hash)).hasMessage("NOT_FOUND");long own=f.metadata(TepHocBongService.SCOPE,f.owner,hash);assertThatThrownBy(()->f.service.requireBindable(f.actor(),own,"b".repeat(64))).hasMessage("FILE_INTEGRITY_FAILED");long missingOwner=f.metadata(TepHocBongService.SCOPE,null,hash);assertThatThrownBy(()->f.service.requireBindable(f.actor(),missingOwner,hash)).hasMessage("NOT_FOUND");long pending=f.metadata(TepHocBongService.SCOPE,f.owner,hash,"pending");assertThatThrownBy(()->f.service.requireBindable(f.actor(),pending,hash)).hasMessage("FILE_NOT_READY");});}
 @Test void realSharedReferenceDeniesUploaderWithoutAnObjectResolver(){fixture(()->{long id=f.metadata(TepHocBongService.SCOPE,f.owner,hash);f.bind(id);assertThat(f.service.canRead(id,new pbl6.ctsv.foundation.api.FoundationAccess.Identity(f.owner,null,f.principal))).isFalse();});}
 @Test void signingOutputAndPublicationReferencesAlsoBlockUploaderFallbackAndRebinding(){fixture(()->{
  long output=f.metadata(TepHocBongService.SCOPE,f.owner,hash);f.jdbc.update("INSERT dbo.lan_goi_dich_vu_ky(ma_lien_ket_yeu_cau,tep_dau_ra_id) VALUES(NEWID(),?)",output);
  assertThat(f.files.describeScoped(output).bound()).isTrue();assertThatThrownBy(()->f.service.requireBindable(f.actor(),output,hash)).hasMessage("FILE_ALREADY_BOUND");
  long minutes=f.metadata(TepHocBongService.SCOPE,f.owner,hash),decision=f.metadata(TepHocBongService.SCOPE,f.owner,hash);
  long root=f.jdbc.queryForObject("INSERT dbo.mghp_quyet_dinh(ma_qd) OUTPUT INSERTED.id VALUES(?)",Long.class,"SYN-HB-T071-"+UUID.randomUUID());
  long revision=f.jdbc.queryForObject("INSERT dbo.mghp_phien_ban_qd(quyet_dinh_id,lan_sua_doi) OUTPUT INSERTED.id VALUES(?,1)",Long.class,root);
  f.jdbc.update("INSERT dbo.mghp_cong_bo(phien_ban_qd_id,ma_cong_bo,tep_bb_da_ky_id,tep_qd_da_ky_id,sha256_pdf_bb,sha256_pdf_qd) VALUES(?,?,?,?,?,?)",revision,"SYN-HB-T071-"+UUID.randomUUID(),minutes,decision,hash,hash);
  for(long id:new long[]{output,minutes,decision}){assertThat(f.files.describeScoped(id).bound()).isTrue();assertThat(f.service.canRead(id,new pbl6.ctsv.foundation.api.FoundationAccess.Identity(f.owner,null,f.principal))).isFalse();assertThatThrownBy(()->f.service.requireBindable(f.actor(),id,hash)).hasMessage("FILE_ALREADY_BOUND");}
 });}
 @Test void actualConsumerReferenceCanGrantOrDenyWithoutUploaderFallback(){fixture(()->{long id=f.metadata(TepHocBongService.SCOPE,f.owner,hash);f.bind(id);f.beans.addBean("consumer",(TepHocBongReference)(file,actor)->Optional.of(f.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.phien_ban_van_ban WHERE tep_goc_id=?",Integer.class,file)>0));assertThat(f.service.canRead(id,new pbl6.ctsv.foundation.api.FoundationAccess.Identity(f.owner,null,f.principal))).isTrue();f.beans.addBean("denyConsumer",(TepHocBongReference)(file,actor)->Optional.of(false));assertThat(f.service.canRead(id,new pbl6.ctsv.foundation.api.FoundationAccess.Identity(f.owner,null,f.principal))).isFalse();});}
}
