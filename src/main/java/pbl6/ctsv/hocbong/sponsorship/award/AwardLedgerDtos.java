package pbl6.ctsv.hocbong.sponsorship.award;

import java.util.List;

public final class AwardLedgerDtos {
 public record Entry(String id,String noticeId,String title,String amount,String receivedOn,String source,String sourceKey,
                     String recordedAt,String confirmedAt,String confirmedBy,String adjustmentForId,String adjustmentReason,String fileId){}
 public record Snapshot(String studentCode,String academicYear,String asOf,String total,List<Entry> entries){}
 public record BookItem(String studentCode,String academicYear,Entry entry){}
 public record BookPage(List<BookItem> items,int page,int size,long totalElements,String asOf){}
 public record Current(String applicationId,String etag,int submissionNumber,String studentCode,String academicYear,
                       String asOf,String total,String threshold,boolean reachesThreshold,List<Entry> entries){}
 private AwardLedgerDtos(){}
}
