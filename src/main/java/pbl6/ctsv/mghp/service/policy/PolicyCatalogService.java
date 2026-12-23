package pbl6.ctsv.mghp.service.policy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import pbl6.ctsv.mghp.HandlerException.ConfigFailure;
import pbl6.ctsv.mghp.dto.policy.ConfigurationView;
import pbl6.ctsv.mghp.entity.policy.MghpChinhSach;
import pbl6.ctsv.mghp.entity.policy.PolicyCatalogRevision;
import pbl6.ctsv.mghp.entity.policy.PolicyCatalogRoot;
import pbl6.ctsv.mghp.entity.policy.PolicyCatalogVersion;
import pbl6.ctsv.mghp.repository.configuration.ConfigurationRepository;
import pbl6.ctsv.mghp.repository.configuration.PolicyCatalogRepository;
import pbl6.ctsv.mghp.validator.intake.ConfigRules;
import pbl6.ctsv.mghp.validator.policy.PolicyCatalogRules;
import pbl6.ctsv.mghp.validator.policy.PolicyRules;

public final class PolicyCatalogService {

    public final ConfigurationRepository configurationRepository;

    public final PolicyCatalogRepository policyCatalogRepository;

    public final ObjectMapper json;

    public final Clock clock;

    public PolicyCatalogService(ConfigurationRepository configurationRepository, ObjectMapper json, Clock clock) {
        this.configurationRepository = configurationRepository;
        this.policyCatalogRepository = new PolicyCatalogRepository(configurationRepository);
        this.json = json;
        this.clock = clock;
    }

    public List<Map<String, Object>> list() {
        return configurationRepository.policies()
            .stream()
            .map(p -> rootBody(Long.parseLong(p.get("id").toString())))
            .toList();
    }

    public Map<String, Object> rootBody(long id) {
        policyCatalogRepository.root(id);
        var p = configurationRepository.find(MghpChinhSach.class, id);
        var b = new LinkedHashMap<String, Object>();
        b.put("id", Long.toString(id));
        b.put("code", p.getMa());
        b.put("name", p.getTen());
        b.put("group", p.getNhomChinhSach());
        b.put("active", Boolean.TRUE.equals(p.getDangHoatDong()));
        b.put("versionCount", policyCatalogRepository.versions(id).size());
        var refs = policyCatalogRepository.rounds(id, null, true);
        b.put("unfinishedRounds", refs);
        b.put("canEdit", refs.isEmpty());
        b.put("canDelete", !policyCatalogRepository.rootUsed(id));
        return b;
    }

    public ConfigurationView root(long id) {
        policyCatalogRepository.root(id);
        var fence = policyCatalogRepository.rootFence(id);
        var b = rootBody(id);
        return new ConfigurationView(b, ConfigRules.tag("policy-root:" + id, fence, b, json));
    }

    public List<Map<String, Object>> versions(long policy) {
        policyCatalogRepository.root(policy);
        return policyCatalogRepository.versions(policy).stream().map(v -> {
            var b = versionBody(v);
            var content = (Map<?, ?>) b.remove("content");
            b.put("id", b.get("policyVersionId"));
            for (var key : List.of("name", "rate", "scopeCode", "effectiveFrom", "effectiveUntil", "status",
                    "ruleVerificationStatus"))
                b.put(key, key.equals("status") ? "locked" : content.get(key));
            return b;
        }).toList();
    }

    public Map<String, Object> versionBody(PolicyCatalogVersion v) {
        var content = content(v.physicalId);
        var b = new LinkedHashMap<String, Object>();
        b.put("configurationId", v.id.toString());
        b.put("policyId", v.policyId.toString());
        b.put("version", v.number);
        b.put("revision", v.revision);
        b.put("policyVersionId", v.physicalId.toString());
        b.put("active", v.active);
        var raw = configurationRepository.policyView(v.physicalId);
        boolean ready = "locked".equals(raw.get("status")) && raw.get("lockedAt") != null
                && raw.get("ruleVerificationStatus") != null;
        b.put("selectable", v.active
                && Boolean.TRUE.equals(configurationRepository.find(MghpChinhSach.class, v.policyId).getDangHoatDong())
                && ready);
        var refs = policyCatalogRepository.rounds(v.policyId, v.id, true);
        b.put("unfinishedRounds", refs);
        b.put("referencedRounds", policyCatalogRepository.rounds(v.policyId, v.id, false));
        b.put("canEdit", refs.isEmpty());
        b.put("canDelete", !policyCatalogRepository.versionUsed(v.id));
        b.put("content", json.convertValue(content, LinkedHashMap.class));
        return b;
    }

    public ConfigurationView version(long policy, int number) {
        var v = policyCatalogRepository.version(policy, number);
        var f = policyCatalogRepository.versionFence(v.id);
        var b = versionBody(v);
        return new ConfigurationView(b, ConfigRules.tag("policy-config:" + v.id, f, b, json));
    }

    public ObjectNode content(long physical) {
        var old = configurationRepository.policyView(physical);
        var n = json.createObjectNode();
        for (String k : PolicyRules.FIELDS.split(","))
            n.set(k, json.valueToTree(old.get(k)));
        for (var item : n.path("criteria"))
            ((ObjectNode) item).remove("id");
        for (var group : n.path("documentGroups")) {
            ((ObjectNode) group).remove("id");
            for (var d : group.path("documents"))
                ((ObjectNode) d).remove("id");
        }
        return n;
    }

    public ConfigurationView createRoot(JsonNode n, long actor) {
        ConfigRules.shape(n, "code,name");
        String code = PolicyCatalogRules.rootCode(ConfigRules.text(n, "code", 128, true)),
                name = PolicyCatalogRules.rootName(ConfigRules.text(n, "name", 512, true));
        if (policyCatalogRepository.codeTaken(code, 0))
            throw new ConfigFailure(409, "POLICY_CODE_CONFLICT");
        var p = new MghpChinhSach();
        p.setMa(code);
        p.setTen(name);
        p.setNhomChinhSach("CAU_HINH");
        p.setDangHoatDong(true);
        p.setThoiDiemTao(now());
        configurationRepository.persist(p);
        configurationRepository.flush();
        var meta = new PolicyCatalogRoot();
        meta.id = p.getId();
        meta.ruleCode = "STANDARD";
        meta.nextBusiness = 1;
        meta.nextPhysical = 1;
        configurationRepository.persist(meta);
        configurationRepository.flush();
        var result = root(p.getId());
        audit(actor, "POLICY_ROOT_CREATE", p.getId(), null, result.body());
        return result;
    }

    public ConfigurationView updateRoot(long id, JsonNode n, String tag, long actor) {
        var old = root(id);
        ConfigRules.match(old.tag(), tag);
        ensureEditable(policyCatalogRepository.rounds(id, null, true));
        ConfigRules.shape(n, "code,name");
        String code = PolicyCatalogRules.rootCode(ConfigRules.text(n, "code", 128, true)),
                name = PolicyCatalogRules.rootName(ConfigRules.text(n, "name", 512, true));
        if (policyCatalogRepository.codeTaken(code, id))
            throw new ConfigFailure(409, "POLICY_CODE_CONFLICT");
        var p = configurationRepository.find(MghpChinhSach.class, id);
        boolean rename = !code.equals(p.getMa());
        p.setMa(code);
        p.setTen(name);
        configurationRepository.flush();
        // A label change also appends current content snapshots; previously applied
        // revisions keep their old labels.
        if (rename)
            for (var v : new ArrayList<>(policyCatalogRepository.versions(id))) {
                var original = configurationRepository.policyView(v.physicalId);
                var body = content(v.physicalId);
                var f = policyCatalogRepository.versionFence(v.id);
                long next = physical(id, body, actor, false, false);
                policyCatalogRepository.restorePhysicalState(original.get("status"), original.get("lockedAt"),
                        original.get("ruleVerificationStatus"), next);
                configurationRepository.clear();
                append(v.id, next, v.revision + 1, id);
                policyCatalogRepository.updateCurrent(v.id, next, v.revision + 1, f);
            }
        policyCatalogRepository.touchRoot(id);
        configurationRepository.clear();
        var result = root(id);
        audit(actor, "POLICY_ROOT_UPDATE", id, old.body(), result.body());
        return result;
    }

    public ConfigurationView createVersion(long policy, JsonNode n, String tag, long actor) {
        ConfigRules.match(root(policy).tag(), tag);
        var meta = policyCatalogRepository.root(policy);
        if (!Boolean.TRUE.equals(configurationRepository.find(MghpChinhSach.class, policy).getDangHoatDong()))
            throw new ConfigFailure(409, "POLICY_INACTIVE");
        PolicyRules.confirm(n, meta.ruleCode);
        int number = policyCatalogRepository.allocate(policy, true);
        long physical = physical(policy, n, actor, true, true);
        var v = new PolicyCatalogVersion();
        v.policyId = policy;
        v.number = number;
        v.physicalId = physical;
        v.revision = 1;
        v.active = true;
        configurationRepository.persist(v);
        configurationRepository.flush();
        append(v.id, physical, 1, policy);
        var result = version(policy, number);
        audit(actor, "POLICY_VERSION_CREATE", v.id, null, result.body());
        return result;
    }

    public ConfigurationView updateVersion(long policy, int number, JsonNode n, String tag, long actor) {
        var old = version(policy, number);
        ConfigRules.match(old.tag(), tag);
        var v = policyCatalogRepository.version(policy, number);
        ensureEditable(policyCatalogRepository.rounds(policy, v.id, true));
        PolicyRules.confirm(n, policyCatalogRepository.root(policy).ruleCode);
        byte[] fence = policyCatalogRepository.versionFence(v.id);
        long next = physical(policy, n, actor, true, true);
        append(v.id, next, v.revision + 1, policy);
        policyCatalogRepository.updateCurrent(v.id, next, v.revision + 1, fence);
        var result = version(policy, number);
        audit(actor, "POLICY_VERSION_UPDATE", v.id, old.body(), result.body());
        return result;
    }

    public long physical(long policy, JsonNode n, long actor, boolean locked, boolean validate) {
        if (validate)
            PolicyRules.confirm(n, policyCatalogRepository.root(policy).ruleCode);
        int number = policyCatalogRepository.allocate(policy, false);
        var values = ConfigurationRepository.values(n, ConfigurationRepository.POLICY);
        values.put("chinh_sach_id", policy);
        values.put("phien_ban", number);
        values.put("trang_thai", "draft");
        values.put("nguoi_tao_id", actor);
        values.put("thoi_diem_tao", now());
        long id = configurationRepository.insertRecordsForPolicyCatalogPhysical(values);
        configurationRepository.children(id, n, false);
        if (locked) {
            policyCatalogRepository.lockPhysicalVersion(now(),
                    "M9".equals(policyCatalogRepository.root(policy).ruleCode) ? "quy_uoc_do_an" : "da_doi_chieu_nguon",
                    id);
            configurationRepository.clear();
        }
        return id;
    }

    public void append(long config, long physical, int revision, long policy) {
        var s = new PolicyCatalogRevision();
        s.physicalId = physical;
        s.configurationId = config;
        s.revision = revision;
        s.code = configurationRepository.find(MghpChinhSach.class, policy).getMa();
        s.ruleCode = policyCatalogRepository.root(policy).ruleCode;
        configurationRepository.persist(s);
        configurationRepository.flush();
    }

    public void deleteVersion(long policy, int number, String tag, long actor) {
        var old = version(policy, number);
        ConfigRules.match(old.tag(), tag);
        var v = policyCatalogRepository.version(policy, number);
        policyCatalogRepository.deleteVersion(v.id);
        audit(actor, "POLICY_VERSION_DELETE", v.id, old.body(), null);
    }

    public void deleteRoot(long policy, String tag, long actor) {
        var old = root(policy);
        ConfigRules.match(old.tag(), tag);
        if (policyCatalogRepository.rootUsed(policy))
            throw new ConfigFailure(409, "POLICY_REFERENCED");
        for (var v : new ArrayList<>(policyCatalogRepository.versions(policy)))
            policyCatalogRepository.deleteVersion(v.id);
        configurationRepository.flush();
        policyCatalogRepository.deleteRootMetadata(policy);
        policyCatalogRepository.deletePolicyRoot(policy);
        configurationRepository.clear();
        audit(actor, "POLICY_ROOT_DELETE", policy, old.body(), null);
    }

    public ConfigurationView retireRoot(long policy, String tag, long actor) {
        var old = root(policy);
        ConfigRules.match(old.tag(), tag);
        var p = configurationRepository.find(MghpChinhSach.class, policy);
        p.setDangHoatDong(false);
        configurationRepository.flush();
        policyCatalogRepository.touchRoot(policy);
        configurationRepository.clear();
        var result = root(policy);
        audit(actor, "POLICY_ROOT_RETIRE", policy, old.body(), result.body());
        return result;
    }

    public ConfigurationView retireVersion(long policy, int number, String tag, long actor) {
        var old = version(policy, number);
        ConfigRules.match(old.tag(), tag);
        var v = policyCatalogRepository.version(policy, number);
        policyCatalogRepository.retire(v.id, policyCatalogRepository.versionFence(v.id));
        var result = version(policy, number);
        audit(actor, "POLICY_VERSION_RETIRE", v.id, old.body(), result.body());
        return result;
    }

    public void ensureEditable(List<?> unfinished) {
        if (!unfinished.isEmpty())
            throw new ConfigFailure(409, "POLICY_UNFINISHED_ROUND");
    }

    public void audit(long actor, String action, long id, Object before, Object after) {
        var n = json.createObjectNode();
        n.set("before", json.valueToTree(before));
        n.set("after", json.valueToTree(after));
        configurationRepository.audit(actor, action, "mghp_policy_catalog", id, n.toString());
    }

    public OffsetDateTime now() {
        return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

}
