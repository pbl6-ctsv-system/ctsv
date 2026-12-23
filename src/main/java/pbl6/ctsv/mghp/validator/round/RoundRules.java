package pbl6.ctsv.mghp.validator.round;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.HashSet;
import pbl6.ctsv.mghp.HandlerException.ConfigFailure;
import pbl6.ctsv.mghp.validator.intake.ConfigRules;
import pbl6.ctsv.mghp.validator.intake.TimelineRules;

public final class RoundRules {

    public static final String FIELDS = "code,semesterId,name,description,opensAt,submissionDeadline,reviewDeadline,allowRetroactive,retroactiveMode,midSemesterMode,policyVersions";

    public static void validate(JsonNode n) {
        ConfigRules.shape(n, FIELDS + (n != null && n.has("schedule") ? ",schedule" : ""));
        if (n.has("schedule"))
            TimelineRules.parse(n.get("schedule"));
        ConfigRules.text(n, "code", 128, true);
        ConfigRules.id(ConfigRules.text(n, "semesterId", 19, true));
        ConfigRules.text(n, "name", 512, false);
        for (var k : new String[] { "description" })
            ConfigRules.text(n, k, 1048576, false);
        ConfigRules.bool(n, "allowRetroactive");
        for (var k : new String[] { "retroactiveMode", "midSemesterMode" })
            ConfigRules.text(n, k, 128, false);
        ConfigRules.allow(n, "retroactiveMode", "theo_phap_luat");
        ConfigRules.allow(n, "midSemesterMode", "khoang_ngay_chuyen_vien_xac_nhan");
        var a = ConfigRules.instant(n, "opensAt");
        var b = ConfigRules.instant(n, "submissionDeadline");
        var c = ConfigRules.instant(n, "reviewDeadline");
        if (a != null && b != null && a.isAfter(b) || b != null && c != null && b.isAfter(c))
            throw ConfigFailure.invalid("submissionDeadline");
        if (!n.path("policyVersions").isArray())
            throw ConfigFailure.invalid("policyVersions");
        var ids = new HashSet<Long>();
        for (var p : n.path("policyVersions")) {
            ConfigRules.shape(p, "policyVersionId,applicationTemplateFileId,order");
            long id = ConfigRules.id(ConfigRules.text(p, "policyVersionId", 19, true));
            if (!ids.add(id))
                throw ConfigFailure.invalid("policyVersions");
            if (!p.path("applicationTemplateFileId").isNull())
                ConfigRules.id(ConfigRules.text(p, "applicationTemplateFileId", 19, true));
            ConfigRules.integer(p, "order", false);
        }
    }

    public static boolean receives(String status, Instant start, Instant deadline, Instant serverReceived) {
        return "open".equals(status) && start != null && deadline != null && !serverReceived.isBefore(start)
                && !serverReceived.isAfter(deadline);
    }

}
