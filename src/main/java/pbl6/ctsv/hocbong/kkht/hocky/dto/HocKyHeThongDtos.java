package pbl6.ctsv.hocbong.kkht.hocky.dto;

import java.util.List;

/** IDs in this representation belong exclusively to Foundation hoc_ky. */
public final class HocKyHeThongDtos {
    public record HocKy(String id, String code, String name, String academicYear,
                        Integer semesterOrder, String startDate, String endDate,
                        boolean selectable, String unavailableReason) {}
    public record Page(List<HocKy> items, int page, int size, long totalElements) {
        public Page { items = List.copyOf(items); }
    }
    public record MacDinh(HocKy semester, String reason) {}
    private HocKyHeThongDtos() {}
}
