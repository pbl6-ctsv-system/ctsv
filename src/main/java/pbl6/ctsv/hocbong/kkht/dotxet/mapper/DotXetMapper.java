package pbl6.ctsv.hocbong.kkht.dotxet.mapper;

import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.entity.DotXet;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyDtos;
import pbl6.ctsv.hocbong.kkht.hocky.entity.AnhXaHocKyNguon;
import pbl6.ctsv.hocbong.kkht.hocky.entity.HocKyHocBong;

import java.time.OffsetDateTime;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.util.Base64;
import java.nio.charset.StandardCharsets;

public final class DotXetMapper {
    public static HocKyDtos.HocKyDto hocKy(HocKyHocBong s) {
        return new HocKyDtos.HocKyDto(s.getId().toString(),s.getAcademicYear(),s.getSemesterOrder(),
            s.getStartDate().toString(),s.getEndDate()==null?null:s.getEndDate().toString(),s.getStatus());
    }
    public static DotXetDtos.ChiTietDotXet detail(DotXet r,HocKyHocBong s,AnhXaHocKyNguon m) {
        return new DotXetDtos.ChiTietDotXet(r.getId().toString(),m.getSourceSemesterCode(),r.getNumber(),r.getName(),
            r.getStatus(),r.getCreatedBy().toString(),hocKy(s),instant(r.getOpensAt()),instant(r.getClosedAt()),
            instant(r.getTuitionSnapshotAt()),r.getPhienQuyTacId()==null?null:r.getPhienQuyTacId().toString(),r.getApplyGraduationEligibility(),r.getProgramTypeFilter(),r.getInputRevision());
    }
    public static DotXetDtos.TomTatDotXet summary(DotXet r,HocKyHocBong s,AnhXaHocKyNguon m) {
        return new DotXetDtos.TomTatDotXet(r.getId().toString(),m.getSourceSemesterCode(),s.getId().toString(),
            s.getAcademicYear(),s.getSemesterOrder(),r.getNumber(),r.getName(),r.getStatus());
    }
    private static String instant(OffsetDateTime value) { return value==null?null:value.toInstant().toString(); }
    private DotXetMapper() {}
    public static String tag(long id,byte[] version,Object body,ObjectMapper json) {
        try {
            var digest=MessageDigest.getInstance("SHA-256");
            digest.update(("hocbong:round:"+id+"|application/json|identity|").getBytes(StandardCharsets.UTF_8));
            digest.update(version);
            return "\""+Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest(json.writeValueAsBytes(body)))+"\"";
        } catch(Exception e) { throw new IllegalStateException("Cannot encode round representation",e); }
    }
}
