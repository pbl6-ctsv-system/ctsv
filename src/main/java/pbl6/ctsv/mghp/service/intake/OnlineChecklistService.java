package pbl6.ctsv.mghp.service.intake;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.repository.intake.OnlineChecklistRepository;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;
import pbl6.ctsv.mghp.validator.intake.ApplicationDispositionRules;
import pbl6.ctsv.mghp.validator.intake.OnlineChecklistDefinition;

import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class OnlineChecklistService {

    private final IntakeRepository intakeRepository;

    private final ApplicationReads reads;

    private final IntakeConfiguration config;

    private final OnlineChecklistRepository snapshots;

    private final Clock clock;

    public OnlineChecklistService(IntakeRepository intakeRepository, ApplicationReads reads, IntakeConfiguration config,
            OnlineChecklistRepository snapshots, Clock clock) {
        this.intakeRepository = intakeRepository;
        this.reads = reads;
        this.config = config;
        this.snapshots = snapshots;
        this.clock = clock;
    }

    public ApplicationDetail save(Identity actor, long id, JsonNode input, String tag) {
        shape(input, List.of("submissionId", "policyVersionId", "definitionVersion", "checkedKeys"));
        long sourceId = id(input.get("submissionId"), "submissionId"),
                policyId = id(input.get("policyVersionId"), "policyVersionId");
        String version = text(input.get("definitionVersion"), "definitionVersion", 128, true);
        config.lockWrites();
        long round = ((Number) intakeRepository.findHoSoForOnlineChecklistSave(id).get("roundId")).longValue();
        config.lock(round);
        var root = reads.scoped(actor, id);
        config.requireIntakeOpen(round);
        reads.match(root, tag);
        if (!ApplicationDispositionRules.accepts(root.status) || "approved".equals(root.status)
                || intakeRepository.confirmed(root))
            throw IntakeProblem.conflict("APPLICATION_NOT_REVIEWABLE");
        var source = intakeRepository.versions(id).getFirst();
        if (source.id != sourceId || source.policyVersionId != policyId
                || !OnlineChecklistDefinition.VERSION.equals(version))
            throw IntakeProblem.conflict("ONLINE_CHECKLIST_SOURCE_CONFLICT");
        String code = config.policyCode(policyId);
        if (!input.get("checkedKeys").isArray() || input.get("checkedKeys").size() > 1000)
            throw IntakeProblem.invalid("checkedKeys");
        var keys = new ArrayList<String>();
        for (var key : input.get("checkedKeys")) {
            if (!key.isTextual())
                throw IntakeProblem.invalid("checkedKeys");
            keys.add(key.asText());
        }
        List<String> checked;
        try {
            checked = OnlineChecklistDefinition.normalize(code, config.policy(policyId), keys);
        }
        catch (IllegalArgumentException e) {
            throw IntakeProblem.invalid("checkedKeys");
        }
        var old = snapshots.latest(id, sourceId, policyId, false);
        var row = old != null && "draft".equals(old.status) && version.equals(old.definitionVersion)
                && snapshots.checked(old).equals(checked) ? old
                        : snapshots.append(id, sourceId, policyId, code, checked, "draft", actor.userId(),
                                clock.instant().atOffset(ZoneOffset.UTC));
        if (row != old)
            intakeRepository.change(root, root.status, clock.instant().atOffset(ZoneOffset.UTC), null);
        return new ApplicationDetail(snapshots.view(row), reads.detail(root).tag());
    }

}
