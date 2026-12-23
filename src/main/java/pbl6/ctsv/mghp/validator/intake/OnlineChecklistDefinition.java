package pbl6.ctsv.mghp.validator.intake;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class OnlineChecklistDefinition {

    public static final String VERSION = "mghp-online-20261128-v1";

    public record Item(String key, String label, List<String> notes) {
        public Item {
            notes = List.copyOf(notes);
        }
    }

    private static final Map<String, List<Item>> CATALOG = Map.ofEntries(Map.entry("M1", List.of(
            new Item("M1.1", "Sinh viên còn thuộc diện ưu đãi người có công/thân nhân trong thời gian xét.", List.of()),
            new Item("M1.2",
                    "Có giấy xác nhận của cơ quan quản lý người có công; thông tin đối tượng và quan hệ với sinh viên khớp nhau.",
                    List.of()))),
            Map.entry("M2",
                    List.of(new Item("M2.1", "Có xác nhận khuyết tật hợp lệ, thuộc đúng sinh viên.", List.of()),
                            new Item("M2.2", "Tình trạng được xác nhận còn phù hợp trong thời gian xét.", List.of()))),
            Map.entry("M3",
                    List.of(new Item("M3.1", "Thuộc độ tuổi 16–22 theo quy định.", List.of()),
                            new Item("M3.2", "Đang học đại học văn bằng thứ nhất.", List.of()),
                            new Item("M3.3", "Còn thuộc diện trợ cấp xã hội phù hợp.", List.of()))),
            Map.entry("M4",
                    List.of(new Item("M4.1", "Sinh viên là người dân tộc thiểu số.", List.of()),
                            new Item("M4.2", "Có giấy xác nhận nghèo/cận nghèo phù hợp kỳ xét.", List.of()),
                            new Item("M4.3", "Đã bổ sung giấy xác nhận vào đầu học kỳ đang xét.", List.of()))),
            Map.entry("M5",
                    List.of(new Item("M5.1", "Sinh viên thuộc dân tộc thiểu số rất ít người.", List.of()),
                            new Item("M5.2", "Thuộc địa bàn phù hợp với chính sách.", List.of()),
                            new Item("M5.3", "Căn cứ phân loại địa bàn áp dụng đúng thời gian đang xét.", List.of()))),
            Map.entry("M6", List.of(new Item("M6.1",
                    "Sinh viên là người dân tộc thiểu số (không thuộc nhóm dân tộc thiểu số rất ít người).", List.of()),
                    new Item("M6.2", "Sinh viên và cha hoặc mẹ có thường trú đáp ứng quy định.", List.of()),
                    new Item("M6.3", "Địa bàn thuộc một trong các nhóm quy định.",
                            List.of("Thôn/bản đặc biệt khó khăn.",
                                    "Xã khu vực III vùng đồng bào dân tộc thiểu số và miền núi.",
                                    "Xã đặc biệt khó khăn vùng bãi ngang, ven biển và hải đảo.")),
                    new Item("M6.4", "Căn cứ phân loại địa bàn còn áp dụng trong thời gian xét.", List.of()))),
            Map.entry("M7", List.of(new Item("M7.1", "Xác minh đúng quan hệ cha/mẹ với sinh viên.", List.of()),
                    new Item("M7.2", "Cha hoặc mẹ bị tai nạn lao động hoặc bệnh nghề nghiệp.", List.of()),
                    new Item("M7.3", "Được hưởng trợ cấp thường xuyên, có quyết định trợ cấp hằng tháng do BHXH cấp.",
                            List.of()),
                    new Item("M7.4", "Quyết định phù hợp với thời gian đang xét.", List.of()))),
            Map.entry("M8",
                    List.of(new Item("M8.1", "Đúng quan hệ cha/mẹ – con.", List.of()),
                            new Item("M8.2", "Cha/mẹ còn đáp ứng điều kiện công tác tại ĐHĐN.", List.of()),
                            new Item("M8.3", "Có xác nhận của cơ quan công tác phù hợp.", List.of()),
                            new Item("M8.4", "Đã thực hiện đúng chu kỳ nộp đơn.",
                                    List.of("Con CBVC DUT: một lần đầu khóa.",
                                            "Con CBVC trường thành viên khác: đầu mỗi học kỳ.")))),
            Map.entry("M9",
                    List.of(new Item("M9.1", "Đúng quan hệ cha/mẹ – con.", List.of()),
                            new Item("M9.2", "Có căn cứ nghỉ hưu theo chế độ phù hợp với chính sách ĐHĐN.", List.of()),
                            new Item("M9.3", "Sinh viên còn thuộc phạm vi hỗ trợ của chính sách đó.", List.of()))));

    public static List<Item> items(String policy) {
        var items = CATALOG.get(policy);
        if (items == null)
            throw new IllegalArgumentException("policyCode");
        return items;
    }

    public static List<Item> items(String policy, Map<String, Object> content) {
        if (CATALOG.containsKey(policy))
            return items(policy);
        var result = new ArrayList<Item>();
        Object raw = content.get("criteria");
        if (!(raw instanceof List<?> criteria))
            throw new IllegalArgumentException("criteria");
        for (var row : criteria) {
            if (!(row instanceof Map<?, ?> c))
                throw new IllegalArgumentException("criteria");
            String key = Objects.toString(c.get("code"), ""), label = Objects.toString(c.get("name"), "");
            if (key.isBlank() || label.isBlank())
                throw new IllegalArgumentException("criteria");
            var notes = new ArrayList<String>();
            for (var k : List.of("assessmentGuidance", "applicabilityGuidance"))
                if (c.get(k) != null && !c.get(k).toString().isBlank())
                    notes.add(c.get(k).toString());
            result.add(new Item("POLICY." + key, label, notes));
        }
        if (result.isEmpty())
            throw new IllegalArgumentException("criteria");
        return List.copyOf(result);
    }

    public static List<String> normalize(String policy, Map<String, Object> content, List<String> checked) {
        return normalizeItems(items(policy, content), checked);
    }

    public static List<String> normalizeItems(List<Item> items, List<String> checked) {
        if (checked == null || checked.size() > items.size() || checked.stream().anyMatch(Objects::isNull))
            throw new IllegalArgumentException("checkedKeys");
        var keys = items.stream().map(Item::key).toList();
        var unique = new HashSet<>(checked);
        if (unique.size() != checked.size() || !keys.containsAll(checked))
            throw new IllegalArgumentException("checkedKeys");
        return keys.stream().filter(unique::contains).toList();
    }

    public static List<String> normalize(String policy, List<String> checked) {
        if (checked == null || checked.size() > 28 || checked.stream().anyMatch(Objects::isNull))
            throw new IllegalArgumentException("checkedKeys");
        var keys = items(policy).stream().map(Item::key).toList();
        var unique = new HashSet<>(checked);
        if (unique.size() != checked.size() || !keys.containsAll(checked))
            throw new IllegalArgumentException("checkedKeys");
        return keys.stream().filter(unique::contains).toList();
    }

    public static boolean complete(String policy, List<String> checked) {
        return normalize(policy, checked).size() == items(policy).size();
    }

    private OnlineChecklistDefinition() {
    }

}
