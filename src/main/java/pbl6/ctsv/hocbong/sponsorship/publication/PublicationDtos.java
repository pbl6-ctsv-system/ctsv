package pbl6.ctsv.hocbong.sponsorship.publication;

import java.util.List;
import pbl6.ctsv.hocbong.kkht.kysobienban.KyBienBanDtos.File;

public final class PublicationDtos {
 public static final String MEDIA="application/vnd.ctsv.hocbong.sponsored-publication-1+json";
 public static final String PUBLISH="hocbong.taitro.result.publish",READ="hocbong.taitro.record.manage";
 public record Publication(String id,String noticeId,String revisionId,String title,String academicYear,String publishedAt,int recipients,String totalAmount,File file){}
 public record Status(String noticeId,String revisionId,String title,String academicYear,boolean minutesCompleted,boolean awardsCompleted,boolean canPublish,Publication publication,String etag){}
 public record Written(Publication publication,boolean replayed){}
 public record Summary(long publications,long recipients,String totalAmount){}
 public record Report(List<Publication> items,int page,int size,long totalElements,Summary summary){}
 public record OwnResult(String applicationId,String decision,String amount,String annualTotal,Publication publication){}
 public record OwnPage(List<OwnResult> items,int page,int size,long totalElements){}
 private PublicationDtos(){}
}
