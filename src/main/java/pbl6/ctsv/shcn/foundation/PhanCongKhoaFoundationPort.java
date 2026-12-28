package pbl6.ctsv.shcn.foundation;

import java.util.*;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.phancongkhoa.dto.PhanCongKhoaDtos.*;
import pbl6.ctsv.shcn.phancongkhoa.validation.PhanCongKhoaRequests.PageQuery;

/** SHCN consumer boundary; implementation reads Foundation without changing its schema/entities. */
public interface PhanCongKhoaFoundationPort {
    record Khoa(long id, String ma, String ten, boolean doc, boolean lap, boolean guiChuyenVien,
            boolean dangHoatDong) {
        public Khoa(long id, String ma, String ten, boolean doc, boolean lap, boolean dangHoatDong) {
            this(id, ma, ten, doc, lap, false, dangHoatDong);
        }
    }

    record Actor(long userId, String accountId, boolean doc, boolean lap, boolean guiChuyenVien,
            List<Khoa> khoa) {
        public Actor {
            khoa = List.copyOf(khoa);
        }

        public Actor(long userId, String accountId, boolean doc, boolean lap, List<Khoa> khoa) {
            this(userId, accountId, doc, lap, false, khoa);
        }
    }

    Actor quyen(FoundationAccess.Identity identity);

    PhamViDTO phamVi(Actor actor);

    List<String> namHoc();

    boolean maLuuDuoc(String value);

    Page<LopDTO> lop(Khoa khoa, String year, PageQuery query);

    Page<GiangVienDTO> giangVien(Khoa khoa, PageQuery query);

    Map<String, LopDTO> lopTheoMa(Khoa khoa, Collection<String> codes);

    Map<String, GiangVienDTO> giangVienTheoMa(Khoa khoa, Collection<String> codes);

    boolean trungMaLopTheoCollation(List<String> codes);

    List<LopDTO> tatCaLopHoatDong(Khoa khoa, String year);
}
