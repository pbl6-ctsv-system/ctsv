package pbl6.ctsv.mghp.service.policy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import pbl6.ctsv.mghp.HandlerException.ConfigFailure;
import pbl6.ctsv.mghp.dto.policy.ConfigurationView;
import pbl6.ctsv.mghp.repository.configuration.ConfigurationRepository;
import pbl6.ctsv.mghp.validator.intake.ConfigRules;
import pbl6.ctsv.mghp.validator.policy.PolicyRules;

public final class PolicyService {

    public final ConfigurationRepository configurationRepository;

    public final ObjectMapper json;

    public final Clock clock;

    public PolicyService(ConfigurationRepository configurationRepository, ObjectMapper json, Clock clock) {
        this.configurationRepository = configurationRepository;
        this.json = json;
        this.clock = clock;
    }

    public ConfigurationView detail(long id) {
        var f = configurationRepository.fence("mghp_phien_ban_chinh_sach", id);
        var b = configurationRepository.policyView(id);
        return new ConfigurationView(b, ConfigRules.tag("policy:" + id + ":manager", f, b, json));
    }

    public Object list() {
        return configurationRepository.policies();
    }

    public ConfigurationView create(long policy, JsonNode n, long actor) {
        PolicyRules.validate(n);
        configurationRepository.policy(policy);
        int next = configurationRepository.nextVersion(policy);
        var v = ConfigurationRepository.values(n, ConfigurationRepository.POLICY);
        v.put("chinh_sach_id", policy);
        v.put("phien_ban", next);
        v.put("trang_thai", "draft");
        v.put("nguoi_tao_id", actor);
        v.put("thoi_diem_tao", OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
        long id = configurationRepository.insertRecordsForPolicyCreate(v);
        configurationRepository.children(id, n, false);
        configurationRepository.audit(actor, "POLICY_CREATE", "mghp_phien_ban_chinh_sach", id, null);
        return detail(id);
    }

    public ConfigurationView update(long id, JsonNode n, String tag, long actor) {
        var f = configurationRepository.fence("mghp_phien_ban_chinh_sach", id);
        var old = detail(id);
        ConfigRules.match(old.tag(), tag);
        mutable(id);
        PolicyRules.validate(n);
        configurationRepository.cas("mghp_phien_ban_chinh_sach", id, f,
                ConfigurationRepository.values(n, ConfigurationRepository.POLICY));
        configurationRepository.children(id, n, true);
        configurationRepository.audit(actor, "POLICY_UPDATE", "mghp_phien_ban_chinh_sach", id, null);
        return detail(id);
    }

    public void mutable(long id) {
        var b = configurationRepository.policyView(id);
        if (!"draft".equals(b.get("status")) || b.get("lockedAt") != null || configurationRepository.usedPolicy(id))
            throw new ConfigFailure(409, "POLICY_IMMUTABLE");
    }

    public ConfigurationView confirm(long id, JsonNode n, String tag, long actor) {
        ConfigRules.shape(n, "evidence");
        String evidence = ConfigRules.text(n, "evidence", 16000, true);
        var f = configurationRepository.fence("mghp_phien_ban_chinh_sach", id);
        var old = detail(id);
        ConfigRules.match(old.tag(), tag);
        var b = configurationRepository.policyView(id);
        if ("locked".equals(b.get("status"))) {
            if (evidence.equals(configurationRepository.lastConfirmation(id)))
                return old;
            throw new ConfigFailure(409, "POLICY_IMMUTABLE");
        }
        mutable(id);
        var content = json.createObjectNode();
        for (var k : PolicyRules.FIELDS.split(","))
            content.set(k, json.valueToTree(b.get(k)));
        for (var c : content.path("criteria"))
            ((ObjectNode) c).remove("id");
        for (var g : content.path("documentGroups")) {
            ((ObjectNode) g).remove("id");
            for (var d : g.path("documents"))
                ((ObjectNode) d).remove("id");
        }
        String code = configurationRepository.policyCode(id);
        PolicyRules.confirm(content, code);
        var v = new LinkedHashMap<String, Object>();
        v.put("trang_thai", "locked");
        v.put("thoi_diem_khoa", OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
        v.put("tinh_trang_xac_nhan_quy_tac", code.equals("M9") ? "quy_uoc_do_an" : "da_doi_chieu_nguon");
        configurationRepository.cas("mghp_phien_ban_chinh_sach", id, f, v);
        configurationRepository.audit(actor, "POLICY_CONFIRM", "mghp_phien_ban_chinh_sach", id, evidence);
        return detail(id);
    }

}
