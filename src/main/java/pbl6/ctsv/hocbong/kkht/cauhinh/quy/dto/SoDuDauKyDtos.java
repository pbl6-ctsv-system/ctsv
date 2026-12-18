package pbl6.ctsv.hocbong.kkht.cauhinh.quy.dto;

import java.util.List;

public final class SoDuDauKyDtos {
 public record SoDu(String groupId,String semesterId,String semesterCode,String semesterName,String amount,
                     boolean editable,String lockReason,String etag){}
 public record DanhSach(List<SoDu> items){public DanhSach{items=List.copyOf(items);}}
 public record View(SoDu body,String etag){}
 private SoDuDauKyDtos(){}
}
