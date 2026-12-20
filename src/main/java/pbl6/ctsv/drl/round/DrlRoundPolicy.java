package pbl6.ctsv.drl.round;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import pbl6.ctsv.drl.support.DrlWire.RoundStatus;
import pbl6.ctsv.drl.round.DrlRoundModels.Schedule;
import pbl6.ctsv.drl.round.DrlRoundReader.DeadlineRow;

/** C5 business rules used by both the advertised actions and their commands. */
final class DrlRoundPolicy {
    private static final Pattern MAIN_SEMESTER = Pattern.compile("[0-9]{2}[12]0");

    private DrlRoundPolicy() {}

    static boolean isMainSemester(String code) {
        return code != null && MAIN_SEMESTER.matcher(code).matches();
    }

    static boolean canUpdateSchedule(RoundStatus status) {
        return status != RoundStatus.PUBLISHED;
    }

    static boolean isClassLocked(DeadlineRow row) {
        return row.classLockedAt() != null || row.dossierCreatedAt() != null;
    }

    private static boolean canChangeDeadline(DeadlineRow row) {
        return row.status() == RoundStatus.OPEN && !row.selfConfirmed() && !isClassLocked(row);
    }

    static Instant effectiveSelfDeadline(DeadlineRow row) {
        var extended = row.extendedSelfDeadline();
        var common = row.commonSelfDeadline();
        return extended == null || common.isAfter(extended) ? common : extended;
    }

    static boolean isPermittedDeadline(DeadlineRow row, Instant now, Instant proposed) {
        return proposed == null || (proposed.isAfter(deadlineLowerBound(row, now))
                && !proposed.isAfter(row.classDeadline()));
    }

    static List<String> deadlineActions(DeadlineRow row, Instant now) {
        if (!canChangeDeadline(row)) {
            return List.of();
        }

        var actions = new ArrayList<String>(2);
        boolean hasExtension = row.extendedSelfDeadline() != null;
        if (row.classDeadline().isAfter(deadlineLowerBound(row, now))) {
            actions.add(hasExtension ? "updateDeadline" : "grantDeadline");
        }
        if (hasExtension) {
            actions.add("revokeDeadline");
        }
        return List.copyOf(actions);
    }

    static boolean changesLockedSchedule(Schedule current, Schedule proposed, Instant now) {
        return !now.isBefore(current.classStartAt())
                && (!current.selfStartAt().equals(proposed.selfStartAt())
                    || !current.commonSelfDeadline().equals(proposed.commonSelfDeadline())
                    || !current.classStartAt().equals(proposed.classStartAt())
                    || proposed.classDeadline().isBefore(current.classDeadline()));
    }

    static boolean interruptsStartedSelfAssessment(Schedule current, Schedule proposed, Instant now) {
        return !now.isBefore(current.selfStartAt()) && proposed.selfStartAt().isAfter(now);
    }

    private static Instant deadlineLowerBound(DeadlineRow row, Instant now) {
        return row.commonSelfDeadline().isAfter(now) ? row.commonSelfDeadline() : now;
    }
}
