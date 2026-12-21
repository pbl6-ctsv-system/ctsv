package pbl6.ctsv.drl.service.scoring;

import java.util.List;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Criterion;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Detail;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Group;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Rating;

final class DrlScoringFixture {
    private DrlScoringFixture() {}

    static Detail form(String maximum, Group... groups) {
        return new Detail("1", "TEST", 1, null, null, "Mẫu kiểm thử", maximum, null,
                List.of(groups), List.of(new Rating("0.0", "Kém")));
    }

    static Detail ratings(Detail form, Rating... ratings) {
        return new Detail(form.formVersionId(), form.formCode(), form.formVersion(), null, null,
                form.title(), form.maxScore(), null, form.groups(), List.of(ratings));
    }

    static Group group(String id, int order, String maximum, Criterion... criteria) {
        return new Group(id, order, "Nhóm " + id, maximum, List.of(criteria));
    }

    static Criterion criterion(String id, int order, String maximum) {
        return new Criterion(id, id, "SCORING", order, "Tiêu chí " + id, null, maximum, null);
    }

    static Criterion guidance(String id, int order, String parent) {
        return new Criterion(id, id, "GUIDANCE", order, "Hướng dẫn", null, null, parent);
    }

    static Detail pair(String cellMaximum, String groupMaximum) {
        return form(groupMaximum, group("G", 1, groupMaximum,
                guidance("NOTE", 1, "A"), criterion("A", 2, cellMaximum), criterion("B", 3, cellMaximum)));
    }

    static Detail rl2120Ratings() {
        return ratings(form("100.0", group("G", 1, "100.0", criterion("A", 1, "100.0"))),
                new Rating("80.0", "Tốt"), new Rating("0.0", "Kém"), new Rating("90.0", "Xuất sắc"),
                new Rating("35.0", "Yếu"), new Rating("65.0", "Khá"), new Rating("50.0", "Trung bình"));
    }
}
