package pbl6.ctsv.hocbong.kkht.kiemtra.dto;

import java.util.List;
import pbl6.ctsv.hocbong.kkht.hoidong.dto.HoiDongDtos;
import pbl6.ctsv.hocbong.tailieu.dto.TaiLieuDtos;

public final class KiemTraDtos {
    public static final String MEDIA_TYPE = "application/vnd.ctsv.hocbong.review-1+json";
    public record Gui(long revisionId, long documentId, long documentVersionId, String documentSha256, String documentEtag) {}
    public record NhanHoSo(String roundName, int roundNumber, int runNumber,
                          @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) String academicYear) {
        public NhanHoSo(String roundName,int roundNumber,int runNumber){this(roundName,roundNumber,runNumber,null);}
    }
    public record Vong(String id, String roundId, String runId, String revisionId, String documentId,
                       String documentVersionId, String state, String submittedBy, String submittedAt,
                       String reviewedBy, String reviewedAt, String reason,
                       @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) NhanHoSo display) {}
    public record HieuLuc(long rowCount, long grantedCount, String totalAmount) {}
    public record ChiTiet(Vong review, HoiDongDtos.Phien council, TaiLieuDtos.Phien documentVersion, HieuLuc effectivity) {}
    public record View(ChiTiet body, String etag) {}
    public record NguCanh(String roundId, String runId, String revisionId, Vong current,
                         String workflowEtag, boolean canSubmit, List<String> blockingReasons) {}
    public record DaGui(View view, boolean replayed) {}
    public record BienNhan(String requestId, String reviewId, String command) {}
    public record Trang(List<Vong> items, int page, int size, long totalElements) {}
    public record LichSu(String roundId, String runId, String latestReviewId,
                         List<Vong> items, int page, int size, long totalElements) {}
    private KiemTraDtos() {}
}
