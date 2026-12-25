package pbl6.ctsv.hocbong.sponsorship.notice;

import java.time.OffsetDateTime;
import java.util.List;

public final class NoticeDtos {
    public static final String MEDIA="application/vnd.ctsv.hocbong.sponsored-notices-1+json";
    public static final String MANAGE="hocbong.taitro.notice.manage", PUBLISH="hocbong.taitro.notice.publish", SELF="hocbong.taitro.self.read";
    public record SponsorInput(String name,String contact,boolean active) {}
    public record NoticeInput(String title,String content,String conditions,long sponsorId,String academicYear,
            String awardAmount,String annualThreshold,long formId,OffsetDateTime opensAt,OffsetDateTime closesAt) {}
    public record SponsorDetail(String id,String name,String contact,boolean active,String updatedAt,String etag) {}
    public record FormReference(String id,String kind,String name,int version,String definitionJson,String rulesJson) {}
    public record NoticeItem(String id,String title,String sponsorName,String academicYear,String awardAmount,
            String status,String opensAt,String closesAt,boolean accepting,boolean locked,String etag) {}
    public record NoticeDetail(String id,String title,String content,String conditions,String sponsorId,String sponsorName,
            String academicYear,String awardAmount,String annualThreshold,String formId,FormReference form,
            String status,String opensAt,String closesAt,boolean accepting,String usedAt,String publishedAt,String updatedAt,String etag) {}
    public record PublicNotice(String id,String title,String content,String conditions,String sponsorName,String academicYear,
            String awardAmount,String formId,FormReference form,String opensAt,String closesAt,boolean accepting) {}
    public record Page<T>(List<T> items,int page,int size,long totalElements) {}
    public record Receipt(String resource,String operation,String targetId,SponsorDetail sponsor,NoticeDetail notice) {}
    public record Written(Receipt receipt,boolean replayed) {}
    private NoticeDtos() {}
}
