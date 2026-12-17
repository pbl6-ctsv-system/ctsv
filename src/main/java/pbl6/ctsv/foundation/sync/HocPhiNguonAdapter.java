package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.math.BigDecimal;
import java.util.Set;
import java.util.List;

/**
 * Legacy four-column tuition adapter retained for historical HSI test compatibility only.
 * Production CT-26 synchronization uses {@link TuitionFullPairSync} ({@code V100+}).
 */
@Deprecated
public final class HocPhiNguonAdapter {
    private HocPhiNguonAdapter() {}
    /** Destination adapter only. No upstream URL/CT26 wire is implied by this factory. */
    public static SyncTarget dichDongBo(){
        return new JdbcFoundationTarget(new SyncResourceRegistry.ResourceSpec("tuition-payments","HocPhiCanNop","hoc_phi_sinh_vien_ky",List.of(
            new SyncResourceRegistry.Field("MaHS","student_record_code","sinh_vien_id","nvarchar(128)","bigint",false,"sinh_vien","ma_ho_so_goc_nguon","student_record_code"),
            new SyncResourceRegistry.Field("IDCode","semester_code","hoc_ky_id","nvarchar(4)","bigint",false,"hoc_ky","hoc_ky_ma_goc_nguon","semester_code"),
            new SyncResourceRegistry.Field("SoTien","paid_tuition","hoc_phi_da_nop","decimal(28,10)","decimal(28,10)",false,null,null,null))));
    }
    public static ObjectNode chuanHoa(JsonNode raw) {
        if(raw==null||!raw.isObject()||raw.size()!=4
                ||!Set.of("ID","MaHS","IDCode","SoTien").stream().allMatch(raw::has))
            throw new IllegalArgumentException("Exactly ID, MaHS, IDCode, SoTien are required");
        String id=id(raw.get("ID"));var recordCode=raw.get("MaHS");
        // Existing students source defines MaHS as nvarchar(128), not a numeric source PK.
        if(!recordCode.isTextual()||recordCode.textValue().isBlank()||recordCode.textValue().length()>128)
            throw new IllegalArgumentException("Exact nonblank student record code up to128 UTF-16 units required");
        String student=recordCode.textValue();
        var code=raw.get("IDCode");var money=raw.get("SoTien");
        if(!code.isTextual()||!code.textValue().matches("[0-9]{2}(10|20|21)"))
            throw new IllegalArgumentException("Exact four-digit semester code required");
        if(!money.isTextual()||!money.textValue().matches("[0-9]+(\\.[0-9]{1,10})?"))
            throw new IllegalArgumentException("Exact nonnegative decimal string required");
        var amount=new BigDecimal(money.textValue());
        if(amount.precision()-amount.scale()>18)throw new IllegalArgumentException("Tuition outside decimal(28,10)");
        var item=JsonNodeFactory.instance.objectNode().put("source_id",id).put("operation","upsert");
        item.putNull("change_version");
        item.putObject("data").put("student_record_code",student).put("semester_code",code.textValue()).put("paid_tuition",money.textValue());
        return item;
    }
    private static String id(JsonNode value){long id=CtSchema.number(value);if(id<1)throw new IllegalArgumentException("Positive source ID required");return Long.toString(id);}
}
