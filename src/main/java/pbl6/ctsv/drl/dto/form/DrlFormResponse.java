package pbl6.ctsv.drl.dto.form;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.util.List;
import pbl6.ctsv.drl.dto.DrlPaging;

public final class DrlFormResponse {
    private DrlFormResponse() {}

    public record Page(List<Item> items, long totalElements) {
        public Page {
            items = List.copyOf(items);
        }
    }

    public record Item(String formVersionId, String formCode, int formVersion, String baseFormVersionId,
                       Integer baseFormVersion, String title, String maxScore) {}

    public record Detail(String formVersionId, String formCode, int formVersion, String baseFormVersionId,
                         Integer baseFormVersion, String title, String maxScore, String generalInstructions,
                         List<Group> groups, List<Rating> ratingThresholds) {
        public Detail {
            groups = List.copyOf(groups);
            ratingThresholds = List.copyOf(ratingThresholds);
        }
    }

    public record Group(String groupId, int displayOrder, String name, String maxScore, List<Criterion> criteria) {
        public Group {
            criteria = List.copyOf(criteria);
        }
    }

    public record Criterion(String criterionId, String criterionCode, String kind, int displayOrder, String content,
                            String outlineLabel, String maxScore, String parentCriterionId) {}

    public record Rating(String minScore, String label) {}

    public record Receipt(String formVersionId, String formCode, int formVersion, String baseFormVersionId) {}
    public record WriteResult(Receipt receipt, boolean replayed) {}

    public record Meta(String moduleCode, String scope) {}
    public record ListItem(@JsonUnwrapped Item form, List<String> allowedActions) {}
    public record FormDetail(@JsonUnwrapped Detail form, List<String> allowedActions) {}
    public record Collection(List<ListItem> items, DrlPaging page, List<String> allowedActions, Meta meta) {}
}
