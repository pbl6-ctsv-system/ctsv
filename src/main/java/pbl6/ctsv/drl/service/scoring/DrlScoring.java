package pbl6.ctsv.drl.service.scoring;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Detail;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Rating;

/**
 * Pure scoring rules for one sealed form pinned by the caller. Callers enforce object permissions,
 * confirmation flags and workflow deadlines, then persist successful results in their own transaction.
 * All exposed score values use one decimal place. Rating thresholds retain their pinned precision.
 */
public final class DrlScoring {
    private static final Pattern SCORE = Pattern.compile("[0-9]+(?:[.][0-9]{1,2})?");
    private static final BigDecimal ZERO = new BigDecimal("0.0");
    private static final BigDecimal TENTH = new BigDecimal("0.1");
    public static final String ROUNDING_NOTE = "Tỷ lệ làm tròn HALF_UP đến một chữ số thập phân. "
            + "Tổng tỷ lệ có thể khác 100% do làm tròn.";
    private final Detail form;

    public enum Column { SELF, CLASS }

    public enum Mode { SELF_DRAFT, SELF_CONFIRM, CLASS_SAVE }

    public enum Scope { CELL, GROUP, BALLOT, FIELD }

    public record Issue(String code, Scope scope, String field, String groupId, String criterionId,
                        Column column, String message) {}

    public static final class Rejected extends IllegalArgumentException {
        private final List<Issue> errors;

        private Rejected(List<Issue> errors) {
            super(errors.getFirst().code());
            this.errors = List.copyOf(errors);
        }

        public List<Issue> errors() {
            return errors;
        }
    }

    /** The JSON adapter checks that both fields exist and that value is a string or explicit null. */
    public record CellInput(String criterionId, String value) {}
    public record CellScore(String criterionId, String value) {}
    public record GroupTotal(String groupId, String total) {}
    public record ColumnScore(String formVersionId, Column column, List<CellScore> scores,
                              List<GroupTotal> groupTotals, String total) {
        public ColumnScore {
            scores = List.copyOf(scores);
            groupTotals = List.copyOf(groupTotals);
        }
    }

    public record Result(String classTotal, String lockedClassTotal, String officeTotal, String finalScore,
                         Rating classRating, Rating finalRating) {}

    public enum LockedScoreSource { LT_CHAM, KHONG_TU_DANH_GIA }

    public record LockedScore(String ballotId, String total, LockedScoreSource source) {}
    public record Bucket(Rating rating, long count, long denominator, String percentage, String roundingNote) {}

    public DrlScoring(Detail pinnedForm) {
        this.form = Objects.requireNonNull(pinnedForm);
    }

    /** Validates a required office total for a write. Null is rejected even when no adjustment exists yet. */
    public String normalizeOfficeTotal(String raw) {
        BigDecimal total = normalize(raw, new BigDecimal(form.maxScore()));
        if (total == null) {
            throw new Rejected(List.of(new Issue("DRL_ADJUSTMENT_TOTAL_INVALID", Scope.FIELD, "officeTotal",
                    null, null, null, "Tổng CTSV sai định dạng hoặc vượt trần biểu mẫu trước hay sau làm tròn.")));
        }
        return total.toPlainString();
    }

    /**
     * Uses already normalized, effective totals from the caller's authorized read. Before locking,
     * classTotal is available only after an LT save. After locking, lockedClassTotal takes priority.
     * A returned rating identifies its row by the pinned form version and minScore for DRL-115.
     */
    public Result result(String classTotal, String lockedClassTotal, String officeTotal) {
        BigDecimal live = storedTotal(classTotal);
        BigDecimal locked = storedTotal(lockedClassTotal);
        BigDecimal office = storedTotal(officeTotal);
        BigDecimal original = locked == null ? live : locked;
        BigDecimal current = office == null ? original : office;
        return new Result(decimal(original), decimal(locked), decimal(office), decimal(current),
                rating(original), rating(current));
    }

    public static String percentage(long count, long denominator) {
        if (count < 0 || denominator < count) {
            throw new IllegalArgumentException("Invalid distribution count");
        }
        return denominator == 0 ? null : BigDecimal.valueOf(count).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(denominator), 1, RoundingMode.HALF_UP).toPlainString();
    }

    /** Requires the full roster and one locked class snapshot per ballot, including non-assessment zeroes. */
    public List<Bucket> distribution(List<String> ballotIds, List<LockedScore> snapshots) {
        var roster = new HashSet<String>();
        for (String ballotId : ballotIds) {
            if (ballotId == null || ballotId.isBlank() || !roster.add(ballotId)) {
                throw new IllegalArgumentException("Roster must contain distinct ballot IDs");
            }
        }
        var counts = new HashMap<Rating, Long>();
        for (Rating threshold : form.ratingThresholds()) {
            counts.put(threshold, 0L);
        }
        var seen = new HashSet<String>();
        for (LockedScore snapshot : snapshots) {
            if (snapshot == null || !roster.contains(snapshot.ballotId()) || !seen.add(snapshot.ballotId())) {
                throw new IllegalArgumentException("Snapshots must match the entire roster exactly once");
            }
            if (snapshot.total() == null || snapshot.source() == null) {
                throw new IllegalArgumentException("Every locked snapshot requires a total and source");
            }
            BigDecimal total = storedTotal(snapshot.total());
            if (snapshot.source() == LockedScoreSource.KHONG_TU_DANH_GIA && total.signum() != 0) {
                throw new IllegalArgumentException("A non-assessment snapshot must have a zero total");
            }
            Rating threshold = rating(total);
            counts.put(threshold, counts.get(threshold) + 1);
        }
        if (seen.size() != roster.size()) {
            throw new IllegalArgumentException("Snapshots must cover the entire roster");
        }
        var thresholds = new ArrayList<>(form.ratingThresholds());
        thresholds.sort(Comparator.comparing(threshold -> new BigDecimal(threshold.minScore())));
        var buckets = new ArrayList<Bucket>();
        long denominator = roster.size();
        for (Rating threshold : thresholds) {
            long count = counts.get(threshold);
            String percentage = percentage(count, denominator);
            buckets.add(new Bucket(threshold, count, denominator, percentage, ROUNDING_NOTE));
        }
        return List.copyOf(buckets);
    }

    private BigDecimal storedTotal(String value) {
        if (value == null) {
            return null;
        }
        if (!SCORE.matcher(value).matches()) {
            throw new IllegalArgumentException("Stored total must be a normalized decimal");
        }
        BigDecimal total = new BigDecimal(value);
        if (total.compareTo(new BigDecimal(form.maxScore())) > 0 || total.remainder(TENTH).signum() != 0) {
            throw new IllegalArgumentException("Stored total must be within the pinned ceiling and step 0.1");
        }
        return total.setScale(1, RoundingMode.UNNECESSARY);
    }

    private Rating rating(BigDecimal total) {
        if (total == null) {
            return null;
        }
        Rating selected = null;
        BigDecimal minimum = null;
        for (Rating candidate : form.ratingThresholds()) {
            BigDecimal threshold = new BigDecimal(candidate.minScore());
            if (threshold.compareTo(total) <= 0 && (minimum == null || threshold.compareTo(minimum) > 0)) {
                selected = candidate;
                minimum = threshold;
            }
        }
        if (selected == null) {
            throw new IllegalArgumentException("Pinned form has no rating threshold for this total");
        }
        return selected;
    }

    private static String decimal(BigDecimal value) {
        return value == null ? null : value.toPlainString();
    }

    /**
     * Checks the entire scoring criterion set of one column. JSON adapters validate field presence,
     * string types and non-null criterion IDs before creating inputs. A rejection exposes no partial result.
     */
    public ColumnScore score(Mode mode, List<CellInput> inputs) {
        Objects.requireNonNull(mode);
        Column column = mode == Mode.CLASS_SAVE ? Column.CLASS : Column.SELF;
        var issues = new ArrayList<Issue>();
        var expected = scoringGroups();
        var supplied = readInputs(inputs, expected, column, issues);
        var scores = new ArrayList<CellScore>();
        var groupTotals = new LinkedHashMap<String, BigDecimal>();
        for (var group : form.groups()) {
            BigDecimal groupTotal = ZERO;
            for (var criterion : group.criteria()) {
                if (!"SCORING".equals(criterion.kind()) || !supplied.containsKey(criterion.criterionId())) {
                    continue;
                }
                String raw = supplied.get(criterion.criterionId());
                BigDecimal value = raw == null ? null : normalize(raw, new BigDecimal(criterion.maxScore()));
                if (raw != null && value == null) {
                    issues.add(cellIssue(group.groupId(), criterion.criterionId(), column,
                            "Điểm sai định dạng hoặc vượt trần tiêu chí trước hay sau làm tròn."));
                    continue;
                }
                if (value == null && mode != Mode.SELF_DRAFT) {
                    value = ZERO;
                }
                scores.add(new CellScore(criterion.criterionId(), value == null ? null : value.toPlainString()));
                if (value != null) {
                    groupTotal = groupTotal.add(value);
                }
            }
            groupTotals.put(group.groupId(), groupTotal);
        }
        if (!issues.isEmpty()) {
            throw new Rejected(issues);
        }
        var groups = new ArrayList<GroupTotal>();
        BigDecimal total = ZERO;
        for (var group : form.groups()) {
            BigDecimal groupTotal = groupTotals.get(group.groupId());
            if (groupTotal.compareTo(new BigDecimal(group.maxScore())) > 0) {
                issues.add(new Issue("DRL_SCORE_TOTAL_EXCEEDED", Scope.GROUP, "scores", group.groupId(), null,
                        column, "Tổng điểm nhóm vượt trần đã ghim."));
            }
            groups.add(new GroupTotal(group.groupId(), groupTotal.toPlainString()));
            total = total.add(groupTotal);
        }
        if (total.compareTo(new BigDecimal(form.maxScore())) > 0) {
            issues.add(new Issue("DRL_SCORE_TOTAL_EXCEEDED", Scope.BALLOT, "scores", null, null,
                    column, "Tổng điểm phiếu vượt trần đã ghim."));
        }
        if (!issues.isEmpty()) {
            throw new Rejected(issues);
        }
        return new ColumnScore(form.formVersionId(), column, scores, groups, total.toPlainString());
    }

    private Map<String, String> scoringGroups() {
        var expected = new LinkedHashMap<String, String>();
        for (var group : form.groups()) {
            for (var criterion : group.criteria()) {
                if ("SCORING".equals(criterion.kind())) {
                    expected.put(criterion.criterionId(), group.groupId());
                }
            }
        }
        return expected;
    }

    private static Map<String, String> readInputs(List<CellInput> inputs, Map<String, String> expected,
                                                Column column, List<Issue> issues) {
        var supplied = new HashMap<String, String>();
        for (CellInput input : inputs) {
            String id = input.criterionId();
            if (!expected.containsKey(id)) {
                issues.add(cellIssue(null, id, column, "Dòng không phải tiêu chí chấm của mẫu đã ghim."));
            } else if (supplied.containsKey(id)) {
                issues.add(cellIssue(expected.get(id), id, column, "Tiêu chí được gửi nhiều lần."));
            } else {
                supplied.put(id, input.value());
            }
        }
        for (var criterion : expected.entrySet()) {
            if (!supplied.containsKey(criterion.getKey())) {
                issues.add(cellIssue(criterion.getValue(), criterion.getKey(), column, "Thiếu tiêu chí chấm."));
            }
        }
        return supplied;
    }

    private static Issue cellIssue(String groupId, String criterionId, Column column, String message) {
        return new Issue("DRL_SCORE_DETAIL_INVALID", Scope.CELL, "scores", groupId, criterionId, column, message);
    }

    private static BigDecimal normalize(String raw, BigDecimal ceiling) {
        if (raw == null || !SCORE.matcher(raw).matches()) {
            return null;
        }
        BigDecimal original = new BigDecimal(raw);
        if (original.compareTo(ceiling) > 0) {
            return null;
        }
        BigDecimal normalized = original.setScale(1, RoundingMode.HALF_UP);
        if (normalized.compareTo(ceiling) > 0) {
            return null;
        }
        return normalized;
    }
}
