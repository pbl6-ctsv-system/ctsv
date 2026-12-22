package pbl6.ctsv.mghp.configuration;
import pbl6.ctsv.mghp.authz.MghpActors;
import java.util.function.*;import org.springframework.transaction.PlatformTransactionManager;import org.springframework.transaction.support.TransactionTemplate;import pbl6.ctsv.auth.AuthAccess;import pbl6.ctsv.foundation.api.FoundationAccess;
final class ConfigurationAccess {
 final TransactionTemplate tx;final MghpActors access;final ConfigurationRepository repo;
 ConfigurationAccess(PlatformTransactionManager manager,MghpActors access,ConfigurationRepository repo){tx=new TransactionTemplate(manager);this.access=access;this.repo=repo;}
 <T>T manager(AuthAccess.Principal principal,boolean write,Function<Long,T> action){return tx.execute(s->{long user=access.management(principal).userId();if(write)repo.serializeWrites();return action.apply(user);});}
 <T>T reader(AuthAccess.Principal principal,BiFunction<Boolean,Long,T> action){return tx.execute(s->{var i=access.actor(principal);return action.apply(access.isManagement(),i.userId());});}
}
