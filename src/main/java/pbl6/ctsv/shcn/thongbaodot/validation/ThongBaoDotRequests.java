package pbl6.ctsv.shcn.thongbaodot.validation;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import pbl6.ctsv.shcn.thongbaodot.service.ThongBaoDotService.Submit;
import pbl6.ctsv.shcn.thongbaodot.exception.ThongBaoDotFailure;

public final class ThongBaoDotRequests {
    public Submit submit(JsonNode body) {
        if (body == null || !body.isObject() || body.size() != 2 || !body.has("version")
                || !body.has("daXemTruocPdf") || !body.get("version").isTextual()
                || !body.get("daXemTruocPdf").isBoolean())
            throw new ThongBaoDotFailure(400, "VALIDATION_ERROR");
        try {
            String text = body.get("version").textValue();
            byte[] bytes = Base64.getDecoder().decode(text);
            if (bytes.length != 8 || !Base64.getEncoder().encodeToString(bytes).equals(text))
                throw new IllegalArgumentException();
            return new Submit(bytes, body.get("daXemTruocPdf").booleanValue());
        } catch (IllegalArgumentException e) {
            throw new ThongBaoDotFailure(400, "VALIDATION_ERROR");
        }
    }
}
