package pbl6.ctsv.hocbong.forms;

import java.util.List;
import java.util.Map;

public final class FormDtos {
    public static final String MEDIA = "application/vnd.ctsv.hocbong.forms-1+json";
    public enum Kind {
        TAI_TRO_HO_SO("hocbong.taitro.notice.manage", "Hồ sơ Tài trợ"),
        DU_HOC_THONG_BAO("hocbong.duhoc.notice.manage", "Thông báo Du học");
        public final String permission;
        public final String label;
        Kind(String permission, String label) { this.permission = permission; this.label = label; }
    }
    public enum FieldType { TEXT, TEXTAREA, NUMBER, DATE, URL, SELECT, MULTISELECT, CHECKBOX, FILE }
    public record Option(String value, String label) {}
    public record Field(String code, String label, FieldType type, boolean required, String help,
                        List<Option> options, Map<String, Object> rules) {}
    public record Create(Kind kind, String code, String name, List<Field> fields) {}
    public record Edit(String name, List<Field> fields) {}
    /** clientId identifies a new UI row before the server allocates its persistent code. */
    public record InputField(String clientId, Field field) {}
    public record NewCreate(Kind kind, String name, List<InputField> fields) {}
    public record NewEdit(String name, List<InputField> fields) {}
    public record Detail(String id, String code, Kind kind, String name, int version, String status,
                         String parentId, List<Field> fields, String createdAt, String updatedAt,
                         String releasedAt, String etag) {}
    public record Item(String id, String code, Kind kind, String name, int version, String status,
                       String updatedAt, String etag) {}
    public record Page(List<Item> items, int page, int size, long totalElements) {}
    public record Receipt(String operation, String targetId, Detail detail) {}
    public record Written(Detail detail, boolean replayed) {}
    public record Issue(String field, String code, String message) {}
    public record Validation(boolean valid, List<Issue> issues) {}
    private FormDtos() {}
}
