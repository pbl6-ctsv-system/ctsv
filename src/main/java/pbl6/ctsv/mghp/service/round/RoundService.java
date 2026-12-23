package pbl6.ctsv.mghp.service.round;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import pbl6.ctsv.mghp.HandlerException.ConfigFailure;
import pbl6.ctsv.mghp.dto.policy.ConfigurationView;
import pbl6.ctsv.mghp.dto.round.RoundSearch;
import pbl6.ctsv.mghp.entity.round.MghpDotXet;
import pbl6.ctsv.mghp.mapper.round.RoundTimelineMapper;
import pbl6.ctsv.mghp.repository.configuration.ConfigurationRepository;
import pbl6.ctsv.mghp.repository.configuration.PolicyCatalogRepository;
import pbl6.ctsv.mghp.repository.configuration.RoundCompletion;
import pbl6.ctsv.mghp.repository.configuration.RoundTimelineRepository;
import pbl6.ctsv.mghp.validator.intake.ConfigRules;
import pbl6.ctsv.mghp.validator.intake.TimelineRules;
import pbl6.ctsv.mghp.validator.round.RoundRules;
import pbl6.ctsv.shared.files.FileProblem;
import pbl6.ctsv.shared.files.ManagedFiles;

public final class RoundService {

    public final ManagedFiles files;

    public final ConfigurationRepository configurationRepository;

    public final ObjectMapper json;

    public final Clock clock;

    public RoundService(ConfigurationRepository r, ObjectMapper json, Clock clock) {
        this(r, json, clock, null);
    }

    public RoundService(ConfigurationRepository configurationRepository, ObjectMapper json, Clock clock,
            ManagedFiles files) {
        this.configurationRepository = configurationRepository;
        this.json = json;
        this.clock = clock;
        this.files = files;
    }

    public ConfigurationView detail(long id, boolean manager) {
        byte[] f = configurationRepository.fence("mghp_dot_xet", id);
        var b = configurationRepository.roundView(id, manager);
        return new ConfigurationView(b, manager ? ConfigRules.tag("round:" + id + ":manager", f, b, json) : null);
    }

    public Object list(boolean manager, RoundSearch search, int[] page) {
        if (search.semesterId() != null)
            semester(search.semesterId());
        return configurationRepository.rounds(manager, search, page);
    }

    public Object list(boolean manager, Long semester, int[] page) {
        if (semester != null)
            semester(semester);
        return configurationRepository.rounds(manager, semester, page);
    }

    public Map<String, Object> semester(long id) {
        return configurationRepository.semester(id);
    }

    public void references(JsonNode n, long actor) {
        references(n, actor, Set.of());
    }

    public void references(JsonNode n, long actor, Set<Long> retained) {
        semester(ConfigRules.id(n.path("semesterId").asText()));
        var policyIds = new HashSet<String>();
        var ids = new TreeSet<Long>();
        for (var p : n.path("policyVersions"))
            ids.add(ConfigRules.id(p.path("policyVersionId").asText()));
        for (long id : ids) {
            configurationRepository.fence("mghp_phien_ban_chinh_sach", id);
            if (!retained.contains(id))
                new PolicyCatalogRepository(configurationRepository).requireCurrent(id);
            var pv = configurationRepository.policyView(id);
            if (!policyIds.add(pv.get("policyId").toString()))
                throw ConfigFailure.invalid("policyVersions");
        }
        for (var p : n.path("policyVersions"))
            if (!p.path("applicationTemplateFileId").isNull())
                file(ConfigRules.id(p.path("applicationTemplateFileId").asText()), actor);
    }

    public void file(long id, long actor) {
        if (files == null)
            throw new ConfigFailure(503, "DEPENDENCY_UNAVAILABLE");
        try {
            files.requireBindingScope("module:mghp", id);
        }
        catch (FileProblem e) {
            throw new ConfigFailure(e.status(), e.getMessage());
        }
        var file = configurationRepository.file(id);
        if (file.get("fileScope") instanceof String scope && scope.startsWith("module:")
                && !"module:mghp".equals(scope))
            throw new ConfigFailure(404, "NOT_FOUND");
        boolean owned = Objects.equals(file.get("ownerId"), Long.toString(actor))
                || Objects.equals(file.get("uploaderId"), Long.toString(actor));
        // This method is reached only after online MGHP-manager authorization. Bound
        // templates inherit round access (TEP02).
        boolean bound = configurationRepository.boundTemplate(id);
        if (!owned && !bound)
            throw new ConfigFailure(404, "NOT_FOUND");
        if (!"available".equals(file.get("state")) || file.get("deleted") != null
                || !"application/pdf".equals(file.get("mime")))
            throw new ConfigFailure(409, "ROUND_NOT_READY");
    }

    public ConfigurationView create(JsonNode n, long actor) {
        RoundRules.validate(n);
        references(n, actor);
        if (configurationRepository.roundCodeTaken(n.path("code").asText(), null))
            throw new ConfigFailure(409, "ROUND_CODE_CONFLICT");
        var v = ConfigurationRepository.values(n, ConfigurationRepository.ROUND);
        v.put("trang_thai", "draft");
        v.put("nguoi_tao_id", actor);
        v.put("thoi_diem_tao", now());
        v.put("thoi_diem_cap_nhat", now());
        long id = configurationRepository.insertRecordsForRoundCreate(v);
        if (n.has("schedule")) {
            configurationRepository.find(MghpDotXet.class, id)
                .setLichTrinh(RoundTimelineMapper.entity(TimelineRules.parse(n.get("schedule"))));
        }
        configurationRepository.roundChildren(id, n, false);
        configurationRepository.audit(actor, "ROUND_CREATE", "mghp_dot_xet", id, null);
        new RoundTimelineRepository(configurationRepository).changed(id, actor, "CREATE", "Tạo lịch của đợt", now());
        return detail(id, true);
    }

    public ConfigurationView update(long id, JsonNode n, String tag, long actor) {
        RoundRules.validate(n);
        var hint = configurationRepository.roundView(id, true);
        var semesters = new TreeSet<Long>();
        semesters.add(ConfigRules.id(hint.get("semesterId").toString()));
        semesters.add(ConfigRules.id(n.path("semesterId").asText()));
        for (long s : semesters)
            semester(s);
        var retained = new HashSet<Long>();
        for (var old : (List<?>) hint.get("policyVersions"))
            retained.add(ConfigRules.id(((Map<?, ?>) old).get("policyVersionId").toString()));
        references(n, actor, retained);
        var f = configurationRepository.fence("mghp_dot_xet", id);
        var old = detail(id, true);
        ConfigRules.match(old.tag(), tag);
        var body = configurationRepository.roundView(id, true);
        if (!"draft".equals(body.get("status")) || body.get("configLockedAt") != null
                || configurationRepository.hasApplications(id))
            throw new ConfigFailure(409, "ROUND_CONFIG_LOCKED");
        if (configurationRepository.roundCodeTaken(n.path("code").asText(), id))
            throw new ConfigFailure(409, "ROUND_CODE_CONFLICT");
        var v = ConfigurationRepository.values(n, ConfigurationRepository.ROUND);
        v.put("thoi_diem_cap_nhat", now());
        new RoundTimelineRepository(configurationRepository).baseline(id, actor, now());
        if (n.has("schedule"))
            v.putAll(RoundTimelineRepository.columns(TimelineRules.parse(n.get("schedule"))));
        configurationRepository.cas("mghp_dot_xet", id, f, v);
        configurationRepository.roundChildren(id, n, true);
        new RoundTimelineRepository(configurationRepository).changed(id, actor, "DRAFT_UPDATE",
                "Cập nhật cấu hình nháp", now());
        configurationRepository.audit(actor, "ROUND_UPDATE", "mghp_dot_xet", id, null);
        return detail(id, true);
    }

    public ConfigurationView transition(long id, String action, String tag, String reason, long actor) {
        var hint = configurationRepository.roundView(id, true);
        var calendar = semester(ConfigRules.id(hint.get("semesterId").toString()));
        for (var p : (List<?>) hint.get("policyVersions")) {
            var row = (Map<?, ?>) p;
            configurationRepository.fence("mghp_phien_ban_chinh_sach",
                    ConfigRules.id(row.get("policyVersionId").toString()));
        }
        var f = configurationRepository.fence("mghp_dot_xet", id);
        var old = detail(id, true);
        ConfigRules.match(old.tag(), tag);
        var b = configurationRepository.roundView(id, true);
        String state = (String) b.get("status"), target = switch (action) {
            case "open" -> "open";
            case "close" -> "closed";
            default -> "completed";
        };
        if (target.equals(state))
            return old;
        var v = new LinkedHashMap<String, Object>();
        v.put("trang_thai", target);
        v.put("thoi_diem_cap_nhat", now());
        if (action.equals("open")) {
            if (!"draft".equals(state))
                throw new ConfigFailure(409, "ROUND_STATE_CONFLICT");
            if (configurationRepository.hasUnfinishedPublishedRound(id))
                throw new ConfigFailure(409, "ROUND_PREVIOUS_NOT_COMPLETED");
            ready(b, calendar, actor);
            v.put("nguoi_khoa_cau_hinh_id", actor);
            v.put("thoi_diem_khoa_cau_hinh", now());
        }
        else if (action.equals("close")) {
            if (!"open".equals(state))
                throw new ConfigFailure(409, "ROUND_STATE_CONFLICT");
        }
        else {
            var publications = configurationRepository.findCongBoForRoundTransition(id);
            if (publications.size() != 1 || !new RoundCompletion(configurationRepository)
                .complete(Long.parseLong(publications.getFirst().get("id").toString()), clock.instant()))
                throw new ConfigFailure(409, "ROUND_STATE_CONFLICT");
            return detail(id, true);
        }
        configurationRepository.cas("mghp_dot_xet", id, f, v);
        if (action.equals("open")) {
            var notice = new LinkedHashMap<String, Object>();
            notice.put("ma_phan_he", "MGHP");
            notice.put("tieu_de", b.get("name"));
            notice.put("noi_dung", b.get("name"));
            notice.put("loai_doi_tuong", "mghp_dot_xet");
            notice.put("doi_tuong_id", Long.toString(id));
            notice.put("trang_thai", "published");
            notice.put("thoi_diem_cong_bo", now());
            notice.put("nguoi_tao_id", actor);
            notice.put("thoi_diem_tao", now());
            long notification = configurationRepository.insertRecordsForRoundTransition(notice);
            configurationRepository.publish(notification, id, now());
        }
        configurationRepository.audit(actor, "ROUND_" + action.toUpperCase(Locale.ROOT), "mghp_dot_xet", id, reason);
        return detail(id, true);
    }

    public void ready(Map<String, Object> b, Map<String, Object> semester, long actor) {
        boolean ok = "verified".equals(semester.get("state")) && semester.get("evidence") != null
                && semester.get("startDate") != null && semester.get("endDate") != null
                && Boolean.TRUE.equals(b.get("allowRetroactive")) && "theo_phap_luat".equals(b.get("retroactiveMode"))
                && "khoang_ngay_chuyen_vien_xac_nhan".equals(b.get("midSemesterMode")) && b.get("opensAt") != null
                && b.get("submissionDeadline") != null && b.get("reviewDeadline") != null;
        if (!ok)
            throw new ConfigFailure(409, "ROUND_NOT_READY");
        Instant start = Instant.parse(b.get("opensAt").toString()),
                end = Instant.parse(b.get("submissionDeadline").toString()),
                review = Instant.parse(b.get("reviewDeadline").toString());
        if (start.isAfter(end) || end.isAfter(review) || clock.instant().isAfter(end))
            throw new ConfigFailure(409, "ROUND_NOT_READY");
        var list = (List<?>) b.get("policyVersions");
        if (list.isEmpty())
            throw new ConfigFailure(409, "ROUND_NOT_READY");
        var from = LocalDate.parse(semester.get("startDate").toString());
        var until = LocalDate.parse(semester.get("endDate").toString());
        for (var x : list) {
            var p = (Map<?, ?>) x;
            var pv = configurationRepository.policyView(ConfigRules.id(p.get("policyVersionId").toString()));
            if (!"locked".equals(pv.get("status")) || pv.get("lockedAt") == null
                    || pv.get("ruleVerificationStatus") == null || pv.get("effectiveFrom") == null
                    || LocalDate.parse(pv.get("effectiveFrom").toString()).isAfter(until)
                    || pv.get("effectiveUntil") != null
                            && LocalDate.parse(pv.get("effectiveUntil").toString()).isBefore(from))
                throw new ConfigFailure(409, "ROUND_NOT_READY");
            if (p.get("applicationTemplateFileId") != null)
                file(ConfigRules.id(p.get("applicationTemplateFileId").toString()), actor);
        }
    }

    public boolean pending(long id) {
        return configurationRepository.pending(id);
    }

    public OffsetDateTime now() {
        return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

}
