package pbl6.ctsv.drl.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.service.scoring.DrlScoring.CellInput;

final class DrlScorePayload {
    private DrlScorePayload() {}

    static List<CellInput> personalScores(HttpServletRequest request) {
        return scores(request, "selfScore");
    }

    static List<CellInput> classScores(HttpServletRequest request) {
        return scores(request, "classScore");
    }

    private static List<CellInput> scores(HttpServletRequest request, String field) {
        var root = DrlJsonPayloads.readObject(request, 1024 * 1024,
                () -> DrlProblem.payloadTooLarge("Dữ liệu điểm không được vượt quá 1 MiB."));
        DrlJsonPayloads.requireAllowedFields(root, "", Set.of("scores"), null);
        var scores = root.get("scores");
        if (scores == null || !scores.isArray()) {
            throw DrlProblem.invalidField("scores", "Cần gửi đầy đủ danh sách tiêu chí chấm.");
        }
        var result = new ArrayList<CellInput>();
        for (int index = 0; index < scores.size(); index++) {
            var score = scores.get(index);
            String path = "scores[" + index + "]";
            DrlJsonPayloads.requireAllowedFields(score, path, Set.of("criterionId", field),
                    "Mỗi điểm phải là một đối tượng JSON.");
            long criterion = DrlJsonPayloads.id(DrlJsonPayloads.text(score.get("criterionId")), path + ".criterionId");
            var value = score.get(field);
            if (value == null || (!value.isNull() && !value.isTextual())) {
                throw DrlProblem.invalidField(path + "." + field, "Điểm phải hiện diện và là chuỗi hoặc null.");
            }
            result.add(new CellInput(Long.toString(criterion), value.isNull() ? null : value.textValue()));
        }
        return List.copyOf(result);
    }

    static void closeClass(HttpServletRequest request) {
        var root = DrlJsonPayloads.readOptionalObject(request, 1024 * 1024,
                () -> DrlProblem.payloadTooLarge("Dữ liệu chốt lớp không được vượt quá 1 MiB."));
        if (root != null) {
            DrlJsonPayloads.requireAllowedFields(root, "", Set.of(), null);
        }
    }
}
