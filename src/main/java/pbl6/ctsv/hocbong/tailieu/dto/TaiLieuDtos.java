package pbl6.ctsv.hocbong.tailieu.dto;

import java.util.List;
import pbl6.ctsv.hocbong.api.TepHocBongAccess.Tep;

public final class TaiLieuDtos {
 public static final String MEDIA_TYPE="application/vnd.ctsv.hocbong.documents-1+json";
 public record PhamVi(String kind,String groupId,String nationalMajorId,String programmeId){}
 public record Tao(String type,PhamVi scope,long fileId,String sha256){}
 public record Thay(long fileId,String sha256){}
 public record Phien(String id,int number,Tep file,String createdBy,String createdAt,String lockedBy,String lockedAt){}
 public record TaiLieu(String id,String roundId,String runId,String type,PhamVi scope,String state,String createdBy,String createdAt,Phien version){}
 public record View(TaiLieu body,String etag){}
 public record Created(View view,boolean replayed){}
 public record Lenh(String requestId,String documentId){}
 public record Page<T>(List<T> items,int page,int size,long totalElements){public Page{items=List.copyOf(items);}}
 private TaiLieuDtos(){}
}
