package pbl6.ctsv.hocbong.kkht.phamvi.validation;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;

public final class PhamViNhomValidator {
    public record Key(long cohortId,long internalMajorId) {}
    public record Selection(List<Key> groups) {public Selection {groups=List.copyOf(groups);} }
    public static Selection doc(JsonNode value) {
        if(value==null||!value.isObject()||value.size()!=2||!value.path("mode").isTextual()||!"groups".equals(value.path("mode").textValue())
                ||!value.path("groups").isArray()||value.get("groups").isEmpty()||value.get("groups").size()>PhamViValidator.LIMIT)throw HocBongFailure.invalid("scope");
        var keys=new HashSet<Key>();
        for(var row:value.get("groups")) {
            if(!row.isObject()||row.size()!=2||!row.path("cohortId").isTextual()||!row.path("internalMajorId").isTextual())throw HocBongFailure.invalid("scope");
            var key=new Key(HocBongRequestValidator.id("scope",row.get("cohortId").textValue()),HocBongRequestValidator.id("scope",row.get("internalMajorId").textValue()));
            if(!keys.add(key))throw HocBongFailure.invalid("scope");
        }
        return new Selection(keys.stream().sorted(Comparator.comparingLong(Key::cohortId).thenComparingLong(Key::internalMajorId)).toList());
    }
    private PhamViNhomValidator() {}
}
