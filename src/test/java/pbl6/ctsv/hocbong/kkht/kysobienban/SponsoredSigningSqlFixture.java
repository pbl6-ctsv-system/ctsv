package pbl6.ctsv.hocbong.kkht.kysobienban;
import java.util.*;
/** Constructs detached protocol state exactly as prepare does, for real SQL guard tests. */
public final class SponsoredSigningSqlFixture {
 public static long prepare(KyBienBanRepository repo,long id,long actor,boolean steps){var q=new KyBienBanState.Request();q.review=id;q.actor=actor;q.key=UUID.randomUUID();q.category=UUID.randomUUID();q.mode="TEST";q.created=repo.now();q.updated=q.created;repo.save(q);if(steps)for(int order=1;order<=repo.plan().size;order++){var step=new KyBienBanState.Step();step.request=q.id;step.order=order;step.role=repo.plan().role(order);step.phase="waiting";step.created=q.created;step.updated=q.created;repo.save(step);}return q.id;}
 public static List<String> roles(KyBienBanRepository repo,long request){return repo.steps(request).stream().map(x->x.role).toList();}
 /** Synthetic verified protocol evidence only; this does not contact CA or verify a real PDF signature. */
 public static long complete(KyBienBanRepository repo,long id,long actor,org.springframework.jdbc.core.JdbcTemplate jdbc,java.util.function.LongSupplier newFile,com.fasterxml.jackson.databind.ObjectMapper json){
  long request=prepare(repo,id,actor,true);long input=repo.source(id).file();
  for(var b:repo.steps(request)){
   b.actor=actor;b.roleId=jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma=?",Long.class,b.role);b.issuer="SYN";b.account=UUID.randomUUID();b.tokenVersion=0L;
   b.key=UUID.randomUUID();b.intent=new byte[32];b.operation=UUID.randomUUID();b.geometry="{\"page\":1,\"x\":10,\"y\":10,\"width\":100,\"height\":50}";
   b.input=input;b.inputHash="a".repeat(64);b.certificate=UUID.randomUUID();b.caUser=UUID.randomUUID();b.serial="SYN";b.name="SYN signer";b.document=UUID.randomUUID();b.receiptId=UUID.randomUUID();b.updated=repo.now();b.phase="receipt";
   // Persist the remote document binding before a receipt can reference it, as the worker does.
   b.email=jdbc.queryForObject("SELECT dia_chi_email FROM dbo.nguoi_dung WHERE id=?",String.class,actor);b.phase="queued";repo.saveStep(b);b.phase="uploaded";repo.saveStep(b);b.phase="receipt";
   try{b.receipt=json.writeValueAsString(new pbl6.ctsv.shared.ca.CaProviderDtos.Receipt(b.receiptId,b.document,b.certificate,b.serial,b.email,b.name,b.inputHash,"a".repeat(64),b.updated.toInstant(),"valid"));}catch(Exception e){throw new AssertionError(e);}
   repo.saveStep(b);b.output=newFile.getAsLong();b.outputHash="a".repeat(64);b.signedAt=repo.now();b.updated=b.signedAt;b.phase="completed";repo.saveStep(b);input=b.output;
  }
  repo.touch(repo.request(id).orElseThrow());return request;
 }
 private SponsoredSigningSqlFixture(){}
}
