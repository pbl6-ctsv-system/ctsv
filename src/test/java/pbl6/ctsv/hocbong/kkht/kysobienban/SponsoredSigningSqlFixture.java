package pbl6.ctsv.hocbong.kkht.kysobienban;
import java.util.*;
/** Constructs detached protocol state exactly as prepare does, for real SQL guard tests. */
public final class SponsoredSigningSqlFixture {
 public static long prepare(KyBienBanRepository repo,long id,long actor,boolean steps){var q=new KyBienBanState.Request();q.review=id;q.actor=actor;q.key=UUID.randomUUID();q.category=UUID.randomUUID();q.mode="TEST";q.created=repo.now();q.updated=q.created;repo.save(q);if(steps)for(int order=1;order<=repo.plan().size;order++){var step=new KyBienBanState.Step();step.request=q.id;step.order=order;step.role=repo.plan().role(order);step.email=repo.plan().email(order);step.phase="waiting";step.created=q.created;step.updated=q.created;repo.save(step);}return q.id;}
 public static List<String> roles(KyBienBanRepository repo,long request){return repo.steps(request).stream().map(x->x.role).toList();}
 private SponsoredSigningSqlFixture(){}
}
