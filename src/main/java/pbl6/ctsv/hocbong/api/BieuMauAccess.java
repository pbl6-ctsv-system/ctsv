package pbl6.ctsv.hocbong.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;

/** Exact published forms. Consumer must own a local transaction and authorize its notice/application first.
 * File reference validation here is structural only; consumer must resolve/authorize real files before binding.
 */
public interface BieuMauAccess {
    record BanPhatHanh(long id, String loai, String ma, String ten, int phienBan,
                      String dinhNghiaJson, String quyTacJson) {}
    record Loi(String field, String code, String message) {}
    record KiemTra(boolean valid, List<Loi> issues) {}
    BanPhatHanh banPhatHanh(long id, String loai);
    KiemTra kiemTra(long id, String loai, JsonNode answers);
}
