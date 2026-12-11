package pbl6.ctsv.hocbong.kkht.banxuat.dto;

import java.time.OffsetDateTime;
import java.util.*;
import pbl6.ctsv.hocbong.kkht.xet.dto.KetQuaDtos;
import pbl6.ctsv.hocbong.kkht.xet.service.XepHangKetQua;

public final class BanXuatDtos {
 public record XacNhan(UUID requestId,long selectionId,String templateVersion) {}
 public record ChiTiet(String id,String runId,String selectionId,String templateVersion,String createdBy,OffsetDateTime createdAt) {}
 public record Trang(List<ChiTiet> items,int page,int size,long totalElements){public Trang{items=List.copyOf(items);}}
 public record KetQua(ChiTiet body,boolean replayed) {}
 /** Internal detached read context; never an HTTP representation or a persistent payload. */
 public record NguCanh(ChiTiet export,KetQuaDtos.DaLuu selection,XepHangKetQua.Manifest manifest,long generation,long roundId,Set<Long> selectedIds) {public NguCanh{selectedIds=Set.copyOf(selectedIds);}}
 private BanXuatDtos() {}
}
