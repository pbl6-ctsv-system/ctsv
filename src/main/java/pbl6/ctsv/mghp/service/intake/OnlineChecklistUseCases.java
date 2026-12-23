package pbl6.ctsv.mghp.service.intake;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.service.authz.MghpActors;
import pbl6.ctsv.mghp.validator.intake.IntakeRules;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class OnlineChecklistUseCases {

    private final MghpActors access;

    private final OnlineChecklistService service;

    private final TransactionTemplate transactions;

    public OnlineChecklistUseCases(MghpActors access, OnlineChecklistService service,
            PlatformTransactionManager manager) {

        this.access = access;
        this.service = service;
        this.transactions = new TransactionTemplate(manager);
    }

    public ApplicationDetail save(AuthAccess.Principal principal, String idHoSo, JsonNode body, String ifMatch) {
        return transactions
            .execute(s -> service.save(access.management(principal), IntakeRules.id(idHoSo, "idHoSo"), body, ifMatch));
    }

}
