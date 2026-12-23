package pbl6.ctsv.mghp.service.round;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.beans.factory.ObjectProvider;
import pbl6.ctsv.mghp.HandlerException.ConfigFailure;
import pbl6.ctsv.mghp.dto.intake.TimelineModels;
import pbl6.ctsv.mghp.dto.policy.ConfigurationView;
import pbl6.ctsv.mghp.entity.round.MghpDotXet;
import pbl6.ctsv.mghp.mapper.round.RoundTimelineMapper;
import pbl6.ctsv.mghp.repository.configuration.ConfigurationRepository;
import pbl6.ctsv.mghp.repository.configuration.RoundTimelineRepository;
import pbl6.ctsv.mghp.service.evaluation.ReviewSourceAccess;
import pbl6.ctsv.mghp.validator.intake.ConfigRules;
import pbl6.ctsv.mghp.validator.intake.TimelineRules;

public final class RoundTimelineService {

    private final ConfigurationRepository configurationRepository;

    private final RoundService rounds;

    private final RoundTimelineRepository history;

    private final ObjectProvider<ReviewSourceAccess> sources;

    private final ObjectMapper json;

    private final Clock clock;

    public RoundTimelineService(ConfigurationRepository configurationRepository, RoundService rounds,
            ObjectProvider<ReviewSourceAccess> sources, ObjectMapper json, Clock clock) {
        this.configurationRepository = configurationRepository;
        this.rounds = rounds;
        this.history = new RoundTimelineRepository(configurationRepository);
        this.sources = sources;
        this.json = json;
        this.clock = clock;
    }

    public ConfigurationView update(long id, JsonNode body, String tag, long actor) {
        ConfigRules.shape(body, "schedule,reason");
        String reason = ConfigRules.text(body, "reason", 4000, true);
        var input = body.path("schedule");
        ConfigRules.shape(input, TimelineRules.FIELDS + ",reviewDeadline");
        var planned = input.deepCopy();
        ((ObjectNode) planned).remove("reviewDeadline");
        var plan = TimelineRules.parse(planned);
        var deadline = TimelineRules.instant(input, "reviewDeadline");
        var fence = configurationRepository.fence("mghp_dot_xet", id);
        ConfigRules.match(rounds.detail(id, true).tag(), tag);
        var round = configurationRepository.find(MghpDotXet.class, id);
        editable(round);
        if (deadline != null && round.getHanNop() != null && deadline.isBefore(round.getHanNop().toInstant()))
            throw ConfigFailure.invalid("reviewDeadline");
        history.baseline(id, actor, now());
        var values = RoundTimelineRepository.columns(plan);
        values.put("han_ra_soat", RoundTimelineMapper.offset(deadline));
        values.put("thoi_diem_cap_nhat", now());
        configurationRepository.cas("mghp_dot_xet", id, fence, values);
        history.changed(id, actor, "SCHEDULE", reason, now());
        return rounds.detail(id, true);
    }

    public ConfigurationView extend(long id, JsonNode body, String tag, long actor) {
        ConfigRules.shape(body, "submissionDeadline,reason");
        String reason = ConfigRules.text(body, "reason", 4000, true);
        var deadline = TimelineRules.instant(body, "submissionDeadline");
        if (deadline == null)
            throw ConfigFailure.invalid("submissionDeadline");
        var fence = configurationRepository.fence("mghp_dot_xet", id);
        ConfigRules.match(rounds.detail(id, true).tag(), tag);
        var round = configurationRepository.find(MghpDotXet.class, id);
        if (!"open".equals(round.getTrangThai()) || round.getThoiDiemDongXet() != null)
            throw state();
        if (!deadline.isAfter(clock.instant()) || round.getHanNop() == null
                || !deadline.isAfter(round.getHanNop().toInstant()) || round.getHanRaSoat() == null
                || deadline.isAfter(round.getHanRaSoat().toInstant()))
            throw ConfigFailure.invalid("submissionDeadline");
        history.baseline(id, actor, now());
        var values = new LinkedHashMap<String, Object>();
        values.put("han_nop", RoundTimelineMapper.offset(deadline));
        values.put("thoi_diem_cap_nhat", now());
        configurationRepository.cas("mghp_dot_xet", id, fence, values);
        history.changed(id, actor, "EXTEND_SUBMISSION", reason, now());
        return rounds.detail(id, true);
    }

    public Object history(long id, int[] page) {
        return history.history(id, page);
    }

    public void scope(long id, long semesterId) {
        if (!Objects.equals(configurationRepository.find(MghpDotXet.class, id).getHocKyId(), semesterId))
            throw ConfigFailure.invalid("semesterId");
    }

    public ConfigurationView onlinePreflight(long id, long semesterId) {
        scope(id, semesterId);
        var round = configurationRepository.find(MghpDotXet.class, id);
        var source = sources.getIfAvailable();
        if (source == null)
            throw new ConfigFailure(503, "DEPENDENCY_UNAVAILABLE");
        var snapshot = source.readIntake(id);
        var blockers = new ArrayList<>(snapshot.blockers());
        boolean sealed = round.getThoiDiemChotOnline() != null || round.getThoiDiemDongXet() != null;
        boolean active = Set.of("open", "closed").contains(Objects.toString(round.getTrangThai(), ""))
                && round.getThoiDiemMo() != null && !clock.instant().isBefore(round.getThoiDiemMo().toInstant());
        if (!active && !sealed)
            blockers.add(new ReviewSourceAccess.Blocker(null, null, "ROUND_NOT_ACTIVE"));
        var body = new LinkedHashMap<String, Object>();
        body.put("roundId", Long.toString(id));
        body.put("semesterId", Long.toString(semesterId));
        body.put("status", round.getTrangThai());
        body.put("onlineClosedAt", TimelineModels.string(RoundTimelineMapper.instant(round.getThoiDiemChotOnline())));
        body.put("reviewClosedAt", TimelineModels.string(RoundTimelineMapper.instant(round.getThoiDiemDongXet())));
        body.put("intakeSealed", sealed);
        body.put("sourceSha256", snapshot.sha256());
        body.put("eligibleCount", snapshot.eligibleCount());
        body.put("excludedCount", snapshot.excludedCount());
        var counts = new TreeMap<String, Integer>();
        for (var b : blockers)
            counts.merge(b.code(), 1, Integer::sum);
        body.put("blockerCount", blockers.size());
        body.put("counts", counts);
        body.put("blockers", blockers.stream().limit(20).toList());
        body.put("hasMore", blockers.size() > 20);
        body.put("canSeal", active && !sealed && blockers.isEmpty());
        return new ConfigurationView(body,
                ConfigRules.tag("close-online:" + id, configurationRepository.fence("mghp_dot_xet", id), body, json));
    }

    public ConfigurationView closeOnline(long id, long semesterId, String reason, String tag, long actor) {
        var before = onlinePreflight(id, semesterId);
        ConfigRules.match(before.tag(), tag);
        var context = (Map<?, ?>) before.body();
        var round = configurationRepository.find(MghpDotXet.class, id);
        if ("completed".equals(round.getTrangThai()))
            throw state();
        if (Boolean.TRUE.equals(context.get("intakeSealed")))
            return before;
        if (!Boolean.TRUE.equals(context.get("canSeal")))
            throw state();
        history.baseline(id, actor, now());
        if ("open".equals(round.getTrangThai()))
            rounds.transition(id, "close", rounds.detail(id, true).tag(), reason, actor);
        var values = new LinkedHashMap<String, Object>();
        values.put("nguoi_chot_online_id", actor);
        values.put("thoi_diem_chot_online", now());
        values.put("sha256_nguon_chot_online", context.get("sourceSha256"));
        values.put("thoi_diem_cap_nhat", now());
        configurationRepository.cas("mghp_dot_xet", id, configurationRepository.fence("mghp_dot_xet", id), values);
        history.changed(id, actor, "CLOSE_ONLINE", reason, now());
        return onlinePreflight(id, semesterId);
    }

    public ConfigurationView preflight(long id) {
        var round = configurationRepository.find(MghpDotXet.class, id);
        var source = sources.getIfAvailable();
        if (source == null)
            throw new ConfigFailure(503, "DEPENDENCY_UNAVAILABLE");
        var snapshot = source.read(id);
        var blockers = new ArrayList<>(snapshot.blockers());
        if (!"closed".equals(round.getTrangThai()))
            blockers.add(new ReviewSourceAccess.Blocker(null, null, "INTAKE_NOT_CLOSED"));
        if (round.getThoiDiemChotOnline() == null && round.getThoiDiemDongXet() == null)
            blockers.add(new ReviewSourceAccess.Blocker(null, null, "ONLINE_NOT_SEALED"));
        if (configurationRepository.pending(id)
                && blockers.stream().noneMatch(b -> b.code().equals("SUPPLEMENT_UNRESOLVED")))
            blockers.add(new ReviewSourceAccess.Blocker(null, null, "MANDATORY_WORK_UNRESOLVED"));
        var counts = new TreeMap<String, Integer>();
        for (var b : blockers)
            counts.merge(b.code(), 1, Integer::sum);
        var body = new LinkedHashMap<String, Object>();
        body.put("roundId", Long.toString(id));
        body.put("status", round.getTrangThai());
        body.put("reviewClosedAt", TimelineModels.string(RoundTimelineMapper.instant(round.getThoiDiemDongXet())));
        body.put("sourceSha256", snapshot.sha256());
        body.put("eligibleCount", snapshot.eligibleCount());
        body.put("excludedCount", snapshot.excludedCount());
        body.put("blockerCount", blockers.size());
        body.put("counts", counts);
        body.put("blockers", blockers.stream().limit(20).toList());
        body.put("hasMore", blockers.size() > 20);
        body.put("semesterId", round.getHocKyId().toString());
        body.put("onlineClosedAt", TimelineModels.string(RoundTimelineMapper.instant(round.getThoiDiemChotOnline())));
        body.put("intakeSealed", round.getThoiDiemChotOnline() != null || round.getThoiDiemDongXet() != null);
        body.put("canSeal",
                "closed".equals(round.getTrangThai()) && round.getThoiDiemDongXet() == null && blockers.isEmpty());
        // Planned dates and the clock cannot stale a source context. State/actual marker
        // and every source fact can.
        return new ConfigurationView(body, ConfigRules.tag("close-review:" + id, new byte[0], body, json));
    }

    public ConfigurationView close(long id, String reason, String tag, long actor) {
        var before = preflight(id);
        ConfigRules.match(before.tag(), tag);
        var context = (Map<?, ?>) before.body();
        var round = configurationRepository.find(MghpDotXet.class, id);
        if ("completed".equals(round.getTrangThai()))
            throw state();
        if (round.getThoiDiemDongXet() != null)
            return before;
        if (((Number) context.get("blockerCount")).intValue() != 0)
            throw state();
        var fence = configurationRepository.fence("mghp_dot_xet", id);
        history.baseline(id, actor, now());
        var values = new LinkedHashMap<String, Object>();
        values.put("nguoi_dong_xet_id", actor);
        values.put("thoi_diem_dong_xet", now());
        var source = sources.getIfAvailable();
        if (source == null)
            throw new ConfigFailure(503, "DEPENDENCY_UNAVAILABLE");
        var sealed = source.seal(id, context.get("sourceSha256").toString(), actor, now().toInstant());
        values.put("sha256_nguon_dong_xet", sealed.sha256());
        values.put("giao_thuc_nguon", sealed.protocol());
        values.put("snapshot_nguon_dong_xet", sealed.payload());
        values.put("thoi_diem_cap_nhat", now());
        configurationRepository.cas("mghp_dot_xet", id, fence, values);
        history.changed(id, actor, "CLOSE_REVIEW", reason, now());
        return preflight(id);
    }

    public Object progress(long id) {
        var round = configurationRepository.find(MghpDotXet.class, id);
        var plan = RoundTimelineMapper.plan(round.getLichTrinh());
        var actuals = configurationRepository.timelineActuals(id);
        var warnings = new ArrayList<String>();
        var stages = new ArrayList<Object>();
        stage(stages, warnings, "submission", RoundTimelineMapper.instant(round.getThoiDiemMo()),
                RoundTimelineMapper.instant(round.getHanNop()),
                Set.of("closed", "completed").contains(Objects.toString(round.getTrangThai(), "")), null);
        stage(stages, warnings, "supplement", plan.supplementPlannedStartAt(), plan.supplementPlannedEndAt(),
                round.getThoiDiemDongXet() != null || "completed".equals(round.getTrangThai()), null);
        stage(stages, warnings, "review", plan.reviewPlannedStartAt(),
                RoundTimelineMapper.instant(round.getHanRaSoat()), round.getThoiDiemDongXet() != null,
                RoundTimelineMapper.instant(round.getThoiDiemDongXet()));
        for (String code : List.of("council", "signing", "publication")) {
            Instant from = code.equals("council") ? null
                    : code.equals("signing") ? plan.signingPlannedStartAt() : plan.publicationPlannedStartAt();
            Instant to = code.equals("council") ? null
                    : code.equals("signing") ? plan.signingPlannedEndAt() : plan.publicationPlannedEndAt();
            var v = new LinkedHashMap<String, Object>();
            v.put("code", code);
            v.put("plannedStart", TimelineModels.string(from));
            v.put("plannedEnd", TimelineModels.string(to));
            if (code.equals("council")) {
                v.put("plannedDate", TimelineModels.string(plan.councilPlannedDate()));
                var actual = actuals.get("councilAt") == null
                        ? RoundTimelineMapper.instant(round.getThoiDiemHoiDongChot())
                        : Instant.parse(actuals.get("councilAt").toString());
                var date = plan.councilPlannedDate();
                var today = LocalDate.ofInstant(clock.instant(), ZoneId.of("Asia/Ho_Chi_Minh"));
                String state = actual != null ? "completed" : date == null ? "unplanned"
                        : today.isBefore(date) ? "upcoming" : today.isAfter(date) ? "overdue" : "in_progress";
                v.put("actualTime", TimelineModels.string(actual));
                v.put("status", state);
                if (state.equals("overdue"))
                    warnings.add("council:DEADLINE_PASSED");
            }
            else {
                var actual = actuals.get(code.equals("signing") ? "signedAt" : "publishedAt");
                v.put("actualTime", actual);
                v.put("status",
                        actual != null ? "completed"
                                : from == null && to == null ? "unplanned" : to != null && clock.instant().isAfter(to)
                                        ? "overdue"
                                        : from != null && clock.instant().isBefore(from) ? "upcoming" : "in_progress");
            }
            stages.add(v);
            if (v.get("actualTime") == null && to != null && clock.instant().isAfter(to))
                warnings.add(code + ":PLANNED_DEADLINE_PASSED");
        }
        var completion = new LinkedHashMap<String, Object>();
        completion.put("code", "completion");
        completion.put("plannedStart", null);
        completion.put("plannedEnd", null);
        completion.put("actualTime", TimelineModels.string(RoundTimelineMapper.instant(round.getThoiDiemHoanTat())));
        completion.put("status", "completed".equals(round.getTrangThai()) ? "completed" : "upcoming");
        stages.add(completion);
        if (plan.unplanned())
            warnings.add("UNPLANNED");
        if (plan.signingPlannedEndAt() != null && plan.publicationPlannedStartAt() != null
                && plan.publicationPlannedStartAt().isBefore(plan.signingPlannedEndAt()))
            warnings.add("PUBLICATION_OVERLAPS_SIGNING");
        if (plan.supplementPlannedEndAt() != null && round.getHanRaSoat() != null
                && plan.supplementPlannedEndAt().isAfter(round.getHanRaSoat().toInstant()))
            warnings.add("SUPPLEMENT_EXCEEDS_REVIEW_PLAN");
        return Map.of("asOf", clock.instant().toString(), "stages", stages, "warnings", warnings);
    }

    private void stage(List<Object> stages, List<String> warnings, String code, Instant start, Instant end,
            boolean done, Instant actual) {
        String state = done ? "completed"
                : start == null && end == null ? "unplanned" : end != null && clock.instant().isAfter(end) ? "overdue"
                        : start != null && clock.instant().isBefore(start) ? "upcoming" : "in_progress";
        if (state.equals("overdue"))
            warnings.add(code + ":DEADLINE_PASSED");
        var m = new LinkedHashMap<String, Object>();
        m.put("code", code);
        m.put("plannedStart", TimelineModels.string(start));
        m.put("plannedEnd", TimelineModels.string(end));
        m.put("actualTime", TimelineModels.string(actual));
        m.put("status", state);
        stages.add(m);
    }

    private void editable(MghpDotXet e) {
        if (!Set.of("draft", "open", "closed").contains(Objects.toString(e.getTrangThai(), "")))
            throw state();
    }

    private ConfigFailure state() {
        return new ConfigFailure(409, "ROUND_STATE_CONFLICT");
    }

    private OffsetDateTime now() {
        return clock.instant().atOffset(ZoneOffset.UTC);
    }

}
