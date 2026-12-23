package pbl6.ctsv.mghp.service.policy;

import java.util.function.BiFunction;
import java.util.function.Function;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.repository.configuration.ConfigurationRepository;
import pbl6.ctsv.mghp.service.authz.MghpActors;

public final class ConfigurationAccess {

    public final TransactionTemplate transactions;

    public final MghpActors access;

    public final ConfigurationRepository configurationRepository;

    public ConfigurationAccess(PlatformTransactionManager manager, MghpActors access,
            ConfigurationRepository configurationRepository) {
        transactions = new TransactionTemplate(manager);
        this.access = access;
        this.configurationRepository = configurationRepository;
    }

    public <T> T manager(AuthAccess.Principal principal, boolean write, Function<Long, T> action) {
        return transactions.execute(s -> {
            long user = access.management(principal).userId();
            if (write)
                configurationRepository.serializeWrites();
            return action.apply(user);
        });
    }

    public <T> T reader(AuthAccess.Principal principal, BiFunction<Boolean, Long, T> action) {
        return transactions.execute(s -> {
            var i = access.actor(principal);
            return action.apply(access.isManagement(), i.userId());
        });
    }

}
