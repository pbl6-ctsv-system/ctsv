package pbl6.ctsv.hocbong.kkht.hoidong.dto;
import java.math.BigDecimal;
import java.util.*;
import pbl6.ctsv.hocbong.kkht.xet.dto.KetQuaDtos;

public final class HoiDongDtos {
 public static final String MEDIA_TYPE="application/vnd.ctsv.hocbong.council-1+json";
 public record LuaChon(String mode,List<Long> resultIds,Long exportId){public LuaChon{resultIds=List.copyOf(resultIds);}}
 public record ThayDoi(long resultId,BigDecimal finalAmount,String reason,boolean reasonProvided){}
 public record Lenh(String resultHash,Long baseRevisionId,LuaChon selection,List<ThayDoi> changes,boolean confirmAdjustmentRemoval){public Lenh{changes=List.copyOf(changes);}}
 public record XemTruoc(String runId,String resultHash,String sourceExportId,int eligibleCount,int grantedCount,String totalAmount,List<KetQuaDtos.TongHopNhom> groups,List<String> affectedAdjustmentResultIds){public XemTruoc{groups=List.copyOf(groups);affectedAdjustmentResultIds=List.copyOf(affectedAdjustmentResultIds);}}
 public record Phien(String id,String runId,int number,String parentRevisionId,String resultHash,String sourceExportId,String datasetHash,String state,String createdBy,String createdAt,int eligibleCount,int grantedCount,String totalAmount,List<KetQuaDtos.TongHopNhom> groups){}
 public record NguCanh(String runId,String resultHash,Phien current,String councilEtag,boolean canSave,List<String> blockingReasons){}
 public record View(Phien body,String etag){}
 public record DaLuu(View view,boolean replayed,boolean unchanged){}
 public record BienNhan(String requestId,String revisionId){}
 public record SinhVien(String resultId,String studentId,String semesterId,String decision,String finalAmount,String reason,KetQuaDtos.SinhVien autoResult){}
 public record Trang<T>(List<T> items,int page,int size,long totalElements){public Trang{items=List.copyOf(items);}}
 private HoiDongDtos(){}
}
