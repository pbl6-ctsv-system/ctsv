package pbl6.ctsv.hocbong.sponsorship.application;

public final class ApplicationContextDtos {
    public record Academic(String referenceDate,String semesterId,String semesterName,String academicYear,String average,String conduct,String status) {}
    public record Notice(String content,String conditions) {}
    public record Context(String applicationId,Academic academic,Notice notice) {}
    private ApplicationContextDtos(){}
}
