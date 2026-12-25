package pbl6.ctsv.hocbong.sponsorship.application;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import pbl6.ctsv.hocbong.sponsorship.notice.NoticeDtos.FormReference;

public final class SupplementDtos {
    public static final String MEDIA="application/vnd.ctsv.hocbong.sponsored-supplements-1+json";
    public static final String MANAGE="hocbong.taitro.record.manage";
    public record RequestView(String id,String baseSubmissionId,String content,String deadline,String requestedAt,String status,String respondedAt,boolean canRespond) {}
    public record SubmissionView(String id,int number,String requestId,String submittedAt) {}
    public record Workspace(ApplicationDtos.Detail application,List<RequestView> requests,List<SubmissionView> submissions,boolean canRequest) {}
    public record Snapshot(String id,int number,String requestId,String submittedAt,FormReference form,JsonNode answers,ApplicationDtos.Profile profile,JsonNode basis,List<ApplicationDtos.Attachment> files) {}
    public record ManagedItem(ApplicationDtos.Item application,ApplicationDtos.Profile profile) {}
    public record Page(List<ManagedItem> items,int page,int size,long totalElements) {}
    public record Receipt(String operation,String targetId,Workspace workspace) {}
    public record Written(Workspace workspace,boolean replayed) {}
    private SupplementDtos() {}
}
