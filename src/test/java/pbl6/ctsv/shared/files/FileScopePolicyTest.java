package pbl6.ctsv.shared.files;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class FileScopePolicyTest {
 private final byte[] pdf="verified PDF bytes".getBytes(java.nio.charset.StandardCharsets.UTF_8);
 private final AtomicInteger downloads=new AtomicInteger();
 private Runnable afterDownload=()->{};
 private final AuthAccess.Principal principal=mock(AuthAccess.Principal.class);
 private final FoundationAccess identity=mock(FoundationAccess.class);
 @SuppressWarnings("unchecked") private FileService service(String scope,Map<String,FileReadPolicy> policies)throws Exception{
  String hash=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(pdf));
  var jdbc=new JdbcTemplate(){
   @Override public <T> List<T> query(String sql,RowMapper<T> mapper,Object... args){return (List<T>)List.of(new FileMetadata.Stored(1L,10L,pdf.length,hash,"test.pdf","available","stub","asset","raw","authenticated",false));}
   @Override public <T>T queryForObject(String sql,RowMapper<T> mapper,Object...args){return (T)new FileMetadata.Links(false,false,false,false,false);}
   @Override public <T>T queryForObject(String sql,Class<T> type,Object...args){return (T)scope;}
  };
  var remote=new PrivateFileStorage(){
   public String cloud(){return "stub";}public Asset upload(String key,Path path,long size){throw new AssertionError("No upload expected");}
   public void download(String id,Path destination,long max){downloads.incrementAndGet();try{Files.write(destination,pdf);}catch(Exception e){throw new IllegalStateException(e);}afterDownload.run();}
   public Optional<Asset> find(String key){return Optional.empty();}
  };
  var manager=new org.springframework.transaction.support.AbstractPlatformTransactionManager(){
   protected Object doGetTransaction(){return new Object();}protected void doBegin(Object t,org.springframework.transaction.TransactionDefinition d){}
   protected void doCommit(org.springframework.transaction.support.DefaultTransactionStatus s){}protected void doRollback(org.springframework.transaction.support.DefaultTransactionStatus s){}
  };
  var tx=new TransactionTemplate(manager);
  var actor=new FoundationAccess.Identity(10L,null,principal);when(identity.identify(principal,true)).thenReturn(actor);when(identity.authorize(principal,false,null)).thenReturn(actor);
  return new FileService(identity,new StaticListableBeanFactory(Map.of("remote",remote)).getBeanProvider(PrivateFileStorage.class),tx,new FileMetadata(jdbc),new UploadLedger(jdbc),new StaticListableBeanFactory(new java.util.HashMap<String,Object>(policies)).getBeanProvider(FileReadPolicy.class));
 }
 private FileReadPolicy policy(String scope,boolean allow){return new FileReadPolicy(){public String scope(){return scope;}public boolean canRead(long id,FoundationAccess.Identity actor){return allow;}};}
 @Test void scopedFileCannotFallBackToUploaderWhenModulePolicyIsMissing()throws Exception{
  var service=service("module:hoc_bong",Map.of());
  assertThatThrownBy(()->service.download(principal,1,(f,path)->{})).isInstanceOf(FoundationAccess.Failure.class).hasMessage("DEPENDENCY_UNAVAILABLE");assertThat(downloads).hasValue(0);
 }
 @Test void moduleDenyCannotFallBackToOwnerOrAnotherModulesGrant()throws Exception{
  var service=service("module:hoc_bong",Map.of("hb",policy("module:hoc_bong",false),"other",policy(null,true)));
  assertThatThrownBy(()->service.download(principal,1,(f,path)->{})).hasMessage("NOT_FOUND");assertThat(downloads).hasValue(0);
 }
 @Test void multiplePoliciesForTheClaimedScopeAreAConfigurationFailure()throws Exception{
  var service=service("module:hoc_bong",Map.of("allow",policy("module:hoc_bong",true),"deny",policy("module:hoc_bong",false)));
  assertThatThrownBy(()->service.download(principal,1,(f,path)->{})).isInstanceOf(FoundationAccess.Failure.class).hasMessage("DEPENDENCY_UNAVAILABLE");assertThat(downloads).hasValue(0);
 }
 @Test void twoAllowingPoliciesStillCannotClaimTheSameScope()throws Exception{
  var service=service("module:drl",Map.of("first",policy("module:drl",true),"second",policy("module:drl",true)));
  assertThatThrownBy(()->service.download(principal,1,(f,path)->{})).isInstanceOf(FoundationAccess.Failure.class).hasMessage("DEPENDENCY_UNAVAILABLE");assertThat(downloads).hasValue(0);
 }
 @Test void correctScopePolicyAllowsVerifiedDownload()throws Exception{
  service("module:hoc_bong",Map.of("hb",policy("module:hoc_bong",true))).download(principal,1,(f,path)->assertThat(Files.readAllBytes(path)).containsExactly(pdf));assertThat(downloads).hasValue(1);
 }
 @Test void failedScopedPolicyIsUnavailableWithoutFallingBackToUploader()throws Exception{
  var broken=new FileReadPolicy(){public String scope(){return "module:drl";}public boolean canRead(long id,FoundationAccess.Identity actor){throw new IllegalStateException("DEPENDENCY_FAILED");}};
  var service=service("module:drl",Map.of("drl",broken));
  assertThatThrownBy(()->service.download(principal,1,(f,path)->{})).isInstanceOfSatisfying(FoundationAccess.Failure.class,error->{assertThat(error.status()).isEqualTo(503);assertThat(error.code()).isEqualTo("DEPENDENCY_UNAVAILABLE");});assertThat(downloads).hasValue(0);
 }
 @Test void scopedFoundationDenialKeepsItsSecurityStatusAndCode()throws Exception{
  var denied=new FileReadPolicy(){public String scope(){return "module:drl";}public boolean canRead(long id,FoundationAccess.Identity actor){throw new FoundationAccess.Failure(403,"PERMISSION_REVOKED_OR_CHANGED",null);}};
  var service=service("module:drl",Map.of("drl",denied));
  assertThatThrownBy(()->service.download(principal,1,(f,path)->{})).isInstanceOfSatisfying(FoundationAccess.Failure.class,error->{assertThat(error.status()).isEqualTo(403);assertThat(error.code()).isEqualTo("PERMISSION_REVOKED_OR_CHANGED");});assertThat(downloads).hasValue(0);
 }
 @Test void legacyUnscopedUploaderAccessIsRetained()throws Exception{
  service(null,Map.of()).download(principal,1,(f,path)->assertThat(Files.readAllBytes(path)).containsExactly(pdf));assertThat(downloads).hasValue(1);
 }
 @Test void modulePermissionRevokedDuringProviderReadIsRecheckedBeforeStreaming()throws Exception{
  var allow=new java.util.concurrent.atomic.AtomicBoolean(true);var streamed=new AtomicInteger();
  var policy=new FileReadPolicy(){public String scope(){return "module:hoc_bong";}public boolean canRead(long id,FoundationAccess.Identity a){return allow.get();}};
  afterDownload=()->allow.set(false);var service=service("module:hoc_bong",Map.of("hb",policy));
  assertThatThrownBy(()->service.download(principal,1,(f,path)->streamed.incrementAndGet())).hasMessage("NOT_FOUND");assertThat(streamed).hasValue(0);
 }
 @Test void scopedPoliciesDoNotBecomeDependenciesOfLegacyOwnerReads()throws Exception{
  var policy=new FileReadPolicy(){public String scope(){return "module:hoc_bong";}public boolean canRead(long id,FoundationAccess.Identity a){throw new AssertionError("Unrelated module must not run");}};
  service(null,Map.of("hb",policy)).download(principal,1,(f,path)->{});assertThat(downloads).hasValue(1);
 }
 @Test void authoritativeLegacyBindingDenyCannotFallBackToUploader()throws Exception{
  var module=new FileReadPolicy(){public String scope(){return "module:mghp";}public boolean canRead(long id,FoundationAccess.Identity a){return false;}public Optional<Boolean> legacyDecision(long id,FoundationAccess.Identity a){return Optional.of(false);}};
  assertThatThrownBy(()->service(null,Map.of("mghp",module)).download(principal,1,(f,path)->{})).hasMessage("NOT_FOUND");assertThat(downloads).hasValue(0);
 }
 @Test void legacyBindingRevocationIsRecheckedBeforeStreaming()throws Exception{
  var allow=new java.util.concurrent.atomic.AtomicBoolean(true);var streamed=new AtomicInteger();
  var module=new FileReadPolicy(){public String scope(){return "module:mghp";}public boolean canRead(long id,FoundationAccess.Identity a){return allow.get();}public Optional<Boolean> legacyDecision(long id,FoundationAccess.Identity a){return Optional.of(allow.get());}};
  afterDownload=()->allow.set(false);
  assertThatThrownBy(()->service(null,Map.of("mghp",module)).download(principal,1,(f,path)->streamed.incrementAndGet())).hasMessage("NOT_FOUND");assertThat(streamed).hasValue(0);
 }
}
