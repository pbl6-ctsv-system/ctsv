package pbl6.ctsv.hocbong.sponsorship.application;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import pbl6.ctsv.hocbong.api.TepHocBongAccess;
import pbl6.ctsv.hocbong.sponsorship.notice.NoticeDtos.FormReference;

public final class ApplicationDtos {
    public static final String MEDIA="application/vnd.ctsv.hocbong.sponsored-applications-1+json";
    public static final String READ="hocbong.taitro.self.read",INTERACT="hocbong.taitro.self.interact";
    public record FileInput(String fieldCode,long fileId,String sha256) {}
    public record Submit(long formId,JsonNode answers,List<FileInput> files) {}
    public record Profile(String studentId,String mssv,String fullName,String className,String facultyName) {}
    public record Item(String id,String noticeId,String title,String status,String submittedAt,String withdrawnAt,String etag) {}
    public record Attachment(String fieldCode,TepHocBongAccess.Tep file) {}
    public record Detail(String id,String noticeId,String studentId,String title,String status,String submittedAt,String withdrawnAt,
            String reason,String formId,FormReference form,JsonNode answers,Profile profile,JsonNode basis,List<Attachment> files,boolean canWithdraw,String etag) {}
    public record Page(List<Item> items,int page,int size,long totalElements) {}
    public record Receipt(String operation,String targetId,Detail detail) {}
    public record Written(Detail detail,boolean replayed) {}
    private ApplicationDtos() {}
}
