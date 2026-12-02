package pbl6.ctsv.hocbong.kkht.hocky.service;

import java.util.*;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.hocbong.kkht.hocky.repository.HocKyRepository;
import pbl6.ctsv.hocbong.kkht.hocky.validation.MaHocKyValidator;

/** Read-only crosswalk assessment for guarded migration; this is not permission to rewrite IDs. */
public class DoiChieuHocKyService {
    public enum TrangThai { KHOP, THIEU_ANH_XA, ANH_XA_MO_HO, ID_NGUON_SAI, THIEU_KY_NGUON, KY_KHONG_KHOP }
    public record KetQua(long hocKyHocBongId, Long hocKyFoundationId, TrangThai trangThai, List<Long> aliasIds) {
        public KetQua { aliasIds = List.copyOf(aliasIds); }
    }
    private final HocKyRepository repo;
    private final AcademicSemesterSource source;
    public DoiChieuHocKyService(HocKyRepository repo, AcademicSemesterSource source) {
        this.repo = repo;
        this.source = source;
    }
    public KetQua doiChieu(long hocKyHocBongId) {
        var legacy = repo.hocKy(hocKyHocBongId);
        var aliases = repo.cacAnhXa(hocKyHocBongId).stream()
                .filter(a -> "CTSV".equals(a.getSourceSystem()) && "ctsv_hoc_ky_id".equals(a.getSourceKind())
                        && a.getSourceRoundCode() == null).toList();
        var ids = aliases.stream().map(a -> a.getId()).filter(Objects::nonNull).sorted().toList();
        if (aliases.isEmpty()) return new KetQua(hocKyHocBongId, null, TrangThai.THIEU_ANH_XA, ids);
        var targets = new HashSet<Long>();
        for (var alias : aliases) {
            var code = alias.getSourceSemesterCode();
            if (code == null || !code.matches("[1-9][0-9]{0,18}"))
                return new KetQua(hocKyHocBongId, null, TrangThai.ID_NGUON_SAI, ids);
            try { targets.add(Long.parseLong(code)); }
            catch (NumberFormatException e) { return new KetQua(hocKyHocBongId, null, TrangThai.ID_NGUON_SAI, ids); }
        }
        if (targets.size() != 1) return new KetQua(hocKyHocBongId, null, TrangThai.ANH_XA_MO_HO, ids);
        long canonical = targets.iterator().next();
        var term = source.findById(canonical).orElse(null);
        if (term == null || !term.present()) return new KetQua(hocKyHocBongId, canonical, TrangThai.THIEU_KY_NGUON, ids);
        var period = MaHocKyValidator.period(term.code()).orElse(null);
        boolean matches = period != null && !period.summer() && period.academicYear().equals(legacy.getAcademicYear())
                && period.semesterOrder() == legacy.getSemesterOrder() && term.startDate() != null
                && term.startDate().equals(legacy.getStartDate());
        return new KetQua(hocKyHocBongId, canonical, matches ? TrangThai.KHOP : TrangThai.KY_KHONG_KHOP, ids);
    }
}
