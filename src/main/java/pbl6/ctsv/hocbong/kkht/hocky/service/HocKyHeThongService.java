package pbl6.ctsv.hocbong.kkht.hocky.service;

import java.time.*;
import java.util.*;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyHeThongDtos;
import pbl6.ctsv.hocbong.kkht.hocky.validation.MaHocKyValidator;

/** Foundation-only reader. The authorized caller retains its local transaction. */
public class HocKyHeThongService {
    private static final int PAGE_SIZE = 100;
    private static final Comparator<HocKyHeThongDtos.HocKy> ORDER =
            Comparator.comparing(HocKyHeThongDtos.HocKy::startDate).reversed()
                    .thenComparing(HocKyHeThongDtos.HocKy::academicYear, Comparator.reverseOrder())
                    .thenComparing(HocKyHeThongDtos.HocKy::semesterOrder, Comparator.reverseOrder())
                    .thenComparing(HocKyHeThongDtos.HocKy::code)
                    .thenComparingLong(s -> Long.parseLong(s.id()));
    private final AcademicSemesterSource source;
    private final Clock clock;

    public HocKyHeThongService(AcademicSemesterSource source, Clock clock) {
        this.source = source;
        this.clock = clock;
    }
    public HocKyHeThongDtos.HocKy doc(long id) {
        return dto(source.findById(id).orElseThrow(() -> new HocBongFailure(404, "NOT_FOUND")));
    }
    public HocKyHeThongDtos.Page danhSach(String q, int[] page) {
        var rows = source.findPage(q, page[0], page[1]);
        return new HocKyHeThongDtos.Page(rows.items().stream().map(HocKyHeThongService::dto).toList(),
                rows.page(), rows.size(), rows.totalElements());
    }
    /** Multi-page source reads require the caller's SERIALIZABLE read transaction. */
    public HocKyHeThongDtos.MacDinh macDinh() {
        var today = LocalDate.ofInstant(clock.instant(), ZoneId.of("Asia/Ho_Chi_Minh"));
        HocKyHeThongDtos.HocKy best = null;
        for (int page = 0; ; page++) {
            var candidates = source.findStartedPage(today, page, PAGE_SIZE);
            if (candidates.items().isEmpty()) break;
            for (var value : candidates.items()) {
                var candidate = dto(value);
                if (best != null && candidate.startDate() != null
                        && candidate.startDate().compareTo(best.startDate()) < 0)
                    return new HocKyHeThongDtos.MacDinh(best, null);
                if (candidate.selectable() && !LocalDate.parse(candidate.startDate()).isAfter(today)
                        && (best == null || ORDER.compare(candidate, best) < 0)) best = candidate;
            }
            if (((long) page + 1) * PAGE_SIZE >= candidates.totalElements()) break;
        }
        return new HocKyHeThongDtos.MacDinh(best, best == null ? "NO_ELIGIBLE_SEMESTER" : null);
    }
    private static HocKyHeThongDtos.HocKy dto(AcademicSemesterSource.Semester s) {
        var period = MaHocKyValidator.period(s.code()).orElse(null);
        String reason = null;
        if (!s.present()) reason = "SOURCE_NOT_PRESENT";
        else if (period != null && period.summer()) reason = "SUMMER_MERGED_INTO_SEMESTER_2";
        else if (s.startDate() == null || s.endDate() != null && s.startDate().isAfter(s.endDate()))
            reason = "SOURCE_DATES_UNVERIFIED";
        else if (period == null) reason = "SEMESTER_MAPPING_REQUIRED";
        return new HocKyHeThongDtos.HocKy(Long.toString(s.id()), s.code(), s.name(),
                period == null ? null : period.academicYear(), period == null ? null : period.semesterOrder(),
                s.startDate() == null ? null : s.startDate().toString(),
                s.endDate() == null ? null : s.endDate().toString(), reason == null, reason);
    }
}
