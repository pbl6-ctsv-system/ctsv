package pbl6.ctsv.mghp.repository.intake;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.entity.intake.IntakeApplication;
import pbl6.ctsv.mghp.entity.intake.IntakeSubmission;
import pbl6.ctsv.mghp.entity.intake.OnlineChecklistSnapshot;
import pbl6.ctsv.mghp.repository.configuration.ConfigurationRepository;
import pbl6.ctsv.mghp.validator.intake.OnlineChecklistDefinition;

import static pbl6.ctsv.mghp.mapper.intake.IntakeMapping.*;

@Repository
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class OnlineChecklistRepository {

    @PersistenceContext
    private EntityManager em;

    private final ObjectMapper json;

    private final JdbcTemplate jdbc;

    private final ConfigurationRepository config;

    public OnlineChecklistRepository(ObjectMapper json, JdbcTemplate jdbc, ConfigurationRepository config) {
        this.json = json;
        this.jdbc = jdbc;
        this.config = config;
    }

    public OnlineChecklistSnapshot latest(long application, long submission, long policy, boolean approved) {
        return em
            .createQuery(
                    "from MghpOnlineChecklist where applicationId=:a and submissionId=:s and policyVersionId=:p"
                            + (approved ? " and status='approved'" : "") + " order by id desc",
                    OnlineChecklistSnapshot.class)
            .setParameter("a", application)
            .setParameter("s", submission)
            .setParameter("p", policy)
            .setMaxResults(1)
            .getResultStream()
            .findFirst()
            .orElse(null);
    }

    public Map<String, Object> context(IntakeApplication root, IntakeSubmission source) {
        if (source == null)
            return null;
        var stored = latest(root.id, source.id, source.policyVersionId, false);
        if (stored != null)
            return view(stored);
        String code = config.policyCode(source.policyVersionId);
        return map("applicationId", root.id, "submissionId", source.id, "policyVersionId", source.policyVersionId,
                "policyCode", config.policyDisplayCode(source.policyVersionId), "definitionVersion",
                OnlineChecklistDefinition.VERSION, "items",
                OnlineChecklistDefinition.items(code, config.policyView(source.policyVersionId)), "checkedKeys",
                List.of(), "snapshotId", null, "status", "draft", "actorUserId", null, "recordedAt", null, "complete",
                false);
    }

    public List<String> checked(OnlineChecklistSnapshot row) {
        try {
            return json.readValue(row.checked, new TypeReference<List<String>>() {
            });
        }
        catch (Exception e) {
            throw new IllegalStateException("Invalid stored checklist", e);
        }
    }

    public List<OnlineChecklistDefinition.Item> items(OnlineChecklistSnapshot row) {
        try {
            return json.readValue(row.items, new TypeReference<List<OnlineChecklistDefinition.Item>>() {
            });
        }
        catch (Exception e) {
            throw new IllegalStateException("Invalid stored checklist definition", e);
        }
    }

    public boolean complete(OnlineChecklistSnapshot row) {
        if (row == null)
            return false;
        var expected = items(row).stream().map(OnlineChecklistDefinition.Item::key).toList();
        var checked = checked(row);
        return !expected.isEmpty() && new HashSet<>(expected).size() == expected.size()
                && checked.size() == expected.size() && new HashSet<>(checked).equals(new HashSet<>(expected));
    }

    public Map<String, Object> view(OnlineChecklistSnapshot row) {
        return map("applicationId", row.applicationId, "submissionId", row.submissionId, "policyVersionId",
                row.policyVersionId, "policyCode", config.policyDisplayCode(row.policyVersionId), "definitionVersion",
                row.definitionVersion, "items", items(row), "checkedKeys", checked(row), "snapshotId", row.id, "status",
                row.status, "actorUserId", row.actor, "recordedAt", row.at, "complete", complete(row));
    }

    public Map<String, Object> view(Long id) {
        var row = id == null ? null : em.find(OnlineChecklistSnapshot.class, id);
        return row == null ? null : view(row);
    }

    public OnlineChecklistSnapshot append(long application, long source, long policy, String code, List<String> keys,
            String status, long actor, OffsetDateTime at) {
        var row = new OnlineChecklistSnapshot();
        row.applicationId = application;
        row.submissionId = source;
        row.policyVersionId = policy;
        row.policyCode = code;
        row.definitionVersion = OnlineChecklistDefinition.VERSION;
        row.items = encode(OnlineChecklistDefinition.items(config.policyCode(policy), config.policyView(policy)));
        row.checked = encode(
                OnlineChecklistDefinition.normalize(config.policyCode(policy), config.policyView(policy), keys));
        row.status = status;
        row.actor = actor;
        row.at = at;
        em.persist(row);
        em.flush();
        jdbc.update(
                "INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,ly_do,thoi_diem_tao) VALUES(NEWID(),N'user',?,?,N'online_checklist',?,NULL,?)",
                actor, "approved".equals(status) ? "approve_online_checklist" : "save_online_checklist",
                row.id.toString(), at);
        return row;
    }

    public OnlineChecklistSnapshot approve(IntakeApplication root, IntakeSubmission source, long actor,
            OffsetDateTime at) {
        var current = latest(root.id, source.id, source.policyVersionId, false);
        if (!complete(current))
            throw IntakeProblem.conflict("ONLINE_CHECKLIST_INCOMPLETE");
        if (!OnlineChecklistDefinition.VERSION.equals(current.definitionVersion))
            throw IntakeProblem.conflict("ONLINE_CHECKLIST_SOURCE_CONFLICT");
        if ("approved".equals(current.status))
            return current;
        return append(root.id, source.id, source.policyVersionId, current.policyCode, checked(current), "approved",
                actor, at);
    }

    public OnlineChecklistSnapshot approved(long application, long source, long policy) {
        var row = latest(application, source, policy, true);
        if (!complete(row))
            throw IntakeProblem.conflict("ONLINE_CHECKLIST_INCOMPLETE");
        return row;
    }

    public void requireApproved(Long id, long application, long source, long policy) {
        var row = id == null ? null : em.find(OnlineChecklistSnapshot.class, id);
        if (row == null || !"approved".equals(row.status) || !complete(row))
            throw IntakeProblem.conflict("ONLINE_CHECKLIST_INCOMPLETE");
        if (row.applicationId != application || row.submissionId != source || row.policyVersionId != policy)
            throw IntakeProblem.conflict("ONLINE_CHECKLIST_SOURCE_CONFLICT");
    }

    public List<Map<String, Object>> history(long application, Collection<Long> sources) {
        if (sources.isEmpty())
            return List.of();
        return em
            .createQuery("from MghpOnlineChecklist where applicationId=:a and submissionId in :s order by id",
                    OnlineChecklistSnapshot.class)
            .setParameter("a", application)
            .setParameter("s", sources)
            .getResultStream()
            .map(this::view)
            .toList();
    }

    private String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        }
        catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

}
