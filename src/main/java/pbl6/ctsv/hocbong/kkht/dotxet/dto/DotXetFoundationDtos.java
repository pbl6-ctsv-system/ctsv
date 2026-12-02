package pbl6.ctsv.hocbong.kkht.dotxet.dto;

import java.util.List;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyHeThongDtos;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViDtos;

/** Opt-in foundation-1 wire. IDs inside legacyRound/legacyScope keep their legacy domain. */
public final class DotXetFoundationDtos {
    public static final String MEDIA_TYPE="application/vnd.ctsv.hocbong.foundation-1+json";
    public sealed interface NoiDung permits DotXet,Legacy {String id();String inputModel();}
    public record Nhom(String nationalMajorId,String nationalMajorCode,String nationalMajorName,String programId,
            String programCode,String programName,String programType,String startSemesterId,String startSemesterCode,Integer studentCount){}
    public record PhamVi(int formatVersion,String id,int revision,String mode,String catalogRevision,
            String membershipRevision,List<Nhom> groups){public PhamVi{groups=List.copyOf(groups);}}
    public record DotXet(String id,String inputModel,HocKyHeThongDtos.HocKy semester,int number,String name,
            String status,String createdBy,String ruleVersionId,boolean applyGraduationEligibility,
            String programTypeFilter,int inputRevision,PhamVi scope)implements NoiDung{}
    public record Legacy(String id,String inputModel,HocKyHeThongDtos.HocKy semester,
            DotXetDtos.ChiTietDotXet legacyRound,PhamViDtos.PhamViDaLuu legacyScope)implements NoiDung{}
    public record View(NoiDung body,String etag){}
    public record Created(View view,boolean replayed){}
    public record TomTat(String id,String semesterId,int number,String name,String status,String inputModel){}
    public record Page(List<TomTat> items,int page,int size,long totalElements){public Page{items=List.copyOf(items);}}
    private DotXetFoundationDtos(){}
}
