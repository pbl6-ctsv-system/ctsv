package pbl6.ctsv.hocbong.kkht.dotxet.dto;

import java.util.List;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyHeThongDtos;

public final class DotXetNhomDtos {
    public static final String MEDIA_TYPE=pbl6.ctsv.hocbong.web.ConfiguredGroupMedia.CURRENT;
    public static final String LEGACY_MEDIA_TYPE=pbl6.ctsv.hocbong.web.ConfiguredGroupMedia.LEGACY;
    public sealed interface NoiDung permits DotXet,Legacy {String id();String inputModel();}
    public record DotXet(String id,String inputModel,HocKyHeThongDtos.HocKy semester,int number,String name,String status,String createdBy,
            String ruleVersionId,boolean applyGraduationEligibility,String programTypeFilter,int inputRevision,PhamViNhomDtos.PhamVi scope) implements NoiDung {}
    public record Legacy(String id,String inputModel,DotXetFoundationDtos.NoiDung legacyFoundation) implements NoiDung {}
    public record View(NoiDung body,String etag) {}
    public record Created(View view,boolean replayed) {}
    public record TomTat(String id,String semesterId,int number,String name,String status,String inputModel) {}
    public record Page(List<TomTat> items,int page,int size,long totalElements) {public Page {items=List.copyOf(items);} }
    private DotXetNhomDtos() {}
}
