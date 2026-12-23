package pbl6.ctsv.mghp.validator.authz;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public final class MghpEndpointPolicy {

    private MghpEndpointPolicy() {
    }

    public record Rule(Set<String> managementPermissions, String personalPermission, String platformPermission) {
        public Rule {
            managementPermissions = Set.copyOf(managementPermissions);
        }

        public Rule(Set<String> managementPermissions, String personalPermission) {
            this(managementPermissions, personalPermission, null);
        }
    }

    private record Key(String controller, String handler) {
    }

    private static final Map<Key, Rule> RULES = build();

    public static Optional<Rule> find(String controller, String handler) {
        return Optional.ofNullable(RULES.get(new Key(controller, handler)));
    }

    private static Map<Key, Rule> build() {
        var rules = new LinkedHashMap<Key, Rule>();
        both(rules, "ApplicationController", "mghp.record.read", "mghp.self.read", "list", "detail", "declaration",
                "supplement", "responseContext");
        personal(rules, "ApplicationController", "mghp.self.read", "form");
        personal(rules, "ApplicationController", "mghp.self.interact", "initial", "resubmit", "respondSupplement",
                "withdraw");
        management(rules, "ApplicationController", "mghp.record.read", "reviewContext");
        management(rules, "ApplicationController", "mghp.record.review", "requestSupplement", "extendSupplement",
                "reviewSupplementItem", "cancelSupplement", "completeSupplement", "hardCopy", "evidenceCheck",
                "conclude", "reopen");
        // Recipient ownership still applies; read receipts do not mutate a published MGHP
        // result.
        both(rules, "ApplicationController", "mghp.notification.read", "mghp.self.read", "inbox", "markRead");

        management(rules, "ApplicationExportController", "mghp.report.export", "options", "list");
        management(rules, "BackpayController", "mghp.backpay.read", "rounds", "suggestions", "student", "confirmations",
                "listExports", "file");
        management(rules, "BackpayController", "mghp.backpay.manage", "confirm", "createExport");

        both(rules, "BenefitController", "mghp.benefit.read", "mghp.self.read", "read");
        personal(rules, "BenefitController", "mghp.self.read", "mine");
        management(rules, "BenefitController", "mghp.benefit.read", "list", "reviewContext");
        management(rules, "BenefitController", "mghp.benefit.review", "observe", "update");

        management(rules, "DecisionController", "mghp.decision.read", "list", "root", "history", "read", "children");
        management(rules, "DecisionController", "mghp.decision.manage", "create", "meeting", "confirm");
        management(rules, "EvaluationController", "mghp.record.read", "read");
        management(rules, "EvaluationController", "mghp.record.review", "create", "update", "confirm", "revision");

        management(rules, "EvidenceLifecycleController", "mghp.record.read", "list", "options", "requestList");
        personal(rules, "EvidenceLifecycleController", "mghp.self.read", "own");
        both(rules, "EvidenceLifecycleController", "mghp.record.read", "mghp.self.read", "context", "duty", "request");
        personal(rules, "EvidenceLifecycleController", "mghp.self.interact", "respond");
        management(rules, "EvidenceLifecycleController", "mghp.record.adjust", "create", "attach", "addDuty", "issue",
                "edit", "extend", "complete", "cancel", "check", "confirm", "note", "reuse", "scan", "existing");

        management(rules, "MghpController", "mghp.config.read", "policies", "versions", "policy");
        management(rules, "MghpController", "mghp.config.manage", "createPolicy", "updatePolicy", "confirm");
        both(rules, "MghpController", "mghp.round.read", "mghp.self.read", "rounds", "round");
        management(rules, "MghpController", "mghp.round.manage", "createRound", "updateRound", "open", "close",
                "complete", "schedule", "extend");
        management(rules, "MghpController", "mghp.round.read", "reviewContext", "timelineHistory", "progress",
                "onlineContext");
        management(rules, "MghpController", "mghp.record.review", "closeReview", "closeOnline");
        management(rules, "OnlineChecklistController", "mghp.record.review", "save");
        management(rules, "PolicyCatalogController", "mghp.config.read", "read", "version");
        management(rules, "PolicyCatalogController", "mghp.config.manage", "create", "update", "delete", "retire",
                "save", "deleteVersion", "retireVersion");
        personal(rules, "PortalController", "mghp.self.read", "profile", "results");
        put(rules, "MghpFileController", new Rule(Set.of("mghp.record.read", "mghp.config.read", "mghp.round.read",
                "mghp.signing.read", "mghp.decision.read", "ctsv.files.uploadDocument"), "mghp.self.read"), "download",
                "operation");
        personal(rules, "MghpFileController", "ctsv.files.uploadEvidence", "evidence");
        management(rules, "MghpFileController", "ctsv.files.uploadDocument", "document");

        management(rules, "PublicationController", "mghp.decision.read", "list", "context", "results");
        management(rules, "PublicationController", "mghp.decision.publish", "publish");
        put(rules, "ReportsController", new Rule(Set.of("mghp.report.read", "mghp.report.summary"), null), "summary",
                "detail");
        management(rules, "ReviewContinuationController", "mghp.record.read", "eligible");
        management(rules, "ReviewContinuationController", "mghp.record.review", "receive");
        both(rules, "ReviewContinuationController", "mghp.record.read", "mghp.self.read", "history");
        management(rules, "RoundArchiveController", "mghp.round.read", "context", "history");
        management(rules, "RoundArchiveController", "mghp.record.read", "applications", "application");
        // Handler must additionally check the exact requested filter scope before reading
        // its data.
        put(rules, "RoundFilterController",
                new Rule(Set.of("mghp.round.read", "mghp.signing.read", "mghp.report.read", "mghp.report.summary"),
                        "mghp.self.read"),
                "read");

        management(rules, "SigningController", "mghp.signing.prepare", "minutes", "decision", "prepare", "authority",
                "revoke");
        management(rules, "SigningController", "mghp.signing.read", "read", "request", "list", "authorities");
        management(rules, "SigningController", "mghp.signing.sign", "sign");
        management(rules, "SigningController", "mghp.signing.reconcile", "reconcile");
        platform(rules, "SigningSupportController", "ctsv.signing.support", "list", "read", "start", "finish", "note",
                "files", "delete");
        platform(rules, "SigningCertificateController", "ctsv.signing.support", "list", "read", "all", "check", "note",
                "renew", "renewal");
        return Map.copyOf(rules);
    }

    private static void management(Map<Key, Rule> rules, String controller, String permission, String... handlers) {
        put(rules, controller, new Rule(Set.of(permission), null), handlers);
    }

    private static void personal(Map<Key, Rule> rules, String controller, String permission, String... handlers) {
        put(rules, controller, new Rule(Set.of(), permission), handlers);
    }

    private static void both(Map<Key, Rule> rules, String controller, String management, String personal,
            String... handlers) {
        put(rules, controller, new Rule(Set.of(management), personal), handlers);
    }

    private static void platform(Map<Key, Rule> rules, String controller, String permission, String... handlers) {
        put(rules, controller, new Rule(Set.of(), null, permission), handlers);
    }

    private static void put(Map<Key, Rule> rules, String controller, Rule rule, String... handlers) {
        for (var handler : handlers) {
            var key = new Key(controller, handler);
            if (rules.putIfAbsent(key, rule) != null)
                throw new IllegalStateException("Duplicate endpoint policy " + key);
        }
    }

}
