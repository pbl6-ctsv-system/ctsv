package pbl6.ctsv.drl.service.adjustment;

import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.service.scoring.DrlScoring;

final class DrlAdjustmentRules {
    private DrlAdjustmentRules() {}

    static DrlScoring.Result result(DrlScoring scoring, String locked, String raw) {
        try {
            return scoring.result(locked, locked, scoring.normalizeOfficeTotal(raw));
        } catch (DrlScoring.Rejected rejected) {
            throw DrlProblem.publicFailure(400, "DRL_ADJUSTMENT_TOTAL_INVALID");
        }
    }

    static void check(boolean correction, String current, String next, String priorReason, Long priorFile,
                      String reason, long file) {
        boolean sameScore = current.equals(next);
        if (correction && priorFile == null) {
            throw conflict();
        }
        if (sameScore && (priorFile == null || (priorFile == file && reason.equals(priorReason)))) {
            throw DrlProblem.unprocessable("DRL_ADJUSTMENT_NO_CHANGE", "Không có thay đổi",
                    "Điểm, lý do và tờ trình không có thay đổi hợp lệ.");
        }
        if (correction != sameScore) {
            throw conflict();
        }
    }

    static DrlProblem conflict() {
        return DrlProblem.conflict("DRL_ADJUSTMENT_STATE_CONFLICT", "Hãy đọc lại điểm và mốc bàn giao trước khi ghi.");
    }
}
