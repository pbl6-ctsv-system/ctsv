package pbl6.ctsv.hocbong.kkht.xet.dto;
import java.util.*;
import java.time.OffsetDateTime;
import com.fasterxml.jackson.databind.JsonNode;
import pbl6.ctsv.hocbong.kkht.xet.service.DieuKienEngine;
public final class KetQuaDtos {
 public record SinhVien(String id,String studentId,String studentNumber,String studentName,String programmeId,String cohortId,String groupId,String status,String reason,String academicAverage,String conductScore,String tuition,String level,String multiplier,String automaticAmount,Integer displayOrder,boolean needsReview,List<String> reviewReasons,String className) {
  public SinhVien(String id,String studentId,String studentNumber,String studentName,String programmeId,String cohortId,String groupId,String status,String reason,String academicAverage,String conductScore,String tuition,String level,String multiplier,String automaticAmount,Integer displayOrder,boolean needsReview,List<String> reviewReasons){this(id,studentId,studentNumber,studentName,programmeId,cohortId,groupId,status,reason,academicAverage,conductScore,tuition,level,multiplier,automaticAmount,displayOrder,needsReview,reviewReasons,null);}
  public SinhVien(String id,String studentId,String studentNumber,String studentName,String programmeId,String cohortId,String groupId,String status,String reason,String academicAverage,String conductScore,String tuition,String level,String multiplier,String automaticAmount,Integer displayOrder){this(id,studentId,studentNumber,studentName,programmeId,cohortId,groupId,status,reason,academicAverage,conductScore,tuition,level,multiplier,automaticAmount,displayOrder,false,List.of());}
  public SinhVien withClassName(String value){return new SinhVien(id,studentId,studentNumber,studentName,programmeId,cohortId,groupId,status,reason,academicAverage,conductScore,tuition,level,multiplier,automaticAmount,displayOrder,needsReview,reviewReasons,value);}
  public SinhVien{reviewReasons=List.copyOf(reviewReasons);}
 }
 public record TongHopNhom(pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos.Nhom group,String cohortId,String groupId,String fundVersionId,int studentCount,int eligibleCount,int failedCount,int notAssessedCount,int selectedCount,String totalTuition,String budget,String totalAmount,String remaining) {}
 public record Trang(String runId,String resultHash,List<TongHopNhom> groups,List<SinhVien> items,int page,int size,long totalElements) {}
 public record ChiTiet(String resultHash,SinhVien result,List<DieuKienEngine.KiemTra> conditions,JsonNode classification,JsonNode amountBasis,JsonNode sourceBasis) {}
 public record LuaChon(String resultHash,String mode,List<Long> resultIds){public LuaChon {resultIds=List.copyOf(resultIds);if(!Set.of("all","explicit").contains(mode)||mode.equals("all")&&!resultIds.isEmpty()||new HashSet<>(resultIds).size()!=resultIds.size()||resultIds.stream().anyMatch(v->v<1))throw pbl6.ctsv.hocbong.exception.HocBongFailure.invalid("selection");}}
 public record XemTruoc(String runId,String resultHash,List<String> resultIds,List<TongHopNhom> groups,int selectedCount,String totalAmount) {}
 public record DaLuu(String id,String runId,int version,UUID requestId,String resultHash,List<String> resultIds,List<TongHopNhom> groups,int selectedCount,String totalAmount,String createdBy,OffsetDateTime createdAt) {}
 public record LichSu(List<DaLuu> items,int page,int size,long totalElements) {}
 public record KetQuaLuu(DaLuu body,boolean replayed) {}
 private KetQuaDtos() {}
}
