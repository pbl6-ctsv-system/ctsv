package pbl6.ctsv.hocbong.kkht.phamvi.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.List;

public final class PhamViDtos {
    public sealed interface SnapshotGroup permits Group,GroupV2,ProgramGroup {
        int studentCount();
    }
    @JsonPropertyOrder({"cohortId","cohortCode","majorId","majorCode","majorName","studentCount"})
    public record Group(
            @JsonProperty("cohortId") String cohortId,
            @JsonProperty("cohortCode") String cohortCode,
            @JsonProperty("majorId") String majorId,
            @JsonProperty("majorCode") String majorCode,
            @JsonProperty("majorName") String majorName,
            @JsonProperty("studentCount") int studentCount) implements SnapshotGroup {}
    @JsonPropertyOrder({"cohortId","cohortCode","nationalMajorId","nationalMajorCode","nationalMajorName","programId","programCode","programName","programType","studentCount"})
    public record GroupV2(
            @JsonProperty("cohortId") String cohortId,
            @JsonProperty("cohortCode") String cohortCode,
            @JsonProperty("nationalMajorId") String nationalMajorId,
            @JsonProperty("nationalMajorCode") String nationalMajorCode,
            @JsonProperty("nationalMajorName") String nationalMajorName,
            @JsonProperty("programId") String programId,
            @JsonProperty("programCode") String programCode,
            @JsonProperty("programName") String programName,
            @JsonProperty("programType") String programType,
            @JsonProperty("studentCount") int studentCount) implements SnapshotGroup {}
    @JsonPropertyOrder({"nationalMajorId","nationalMajorCode","nationalMajorName","programId","programCode","programName","programType","startSemesterId","startSemesterCode"})
    public record Programme(
            @JsonProperty("nationalMajorId") String nationalMajorId,
            @JsonProperty("nationalMajorCode") String nationalMajorCode,
            @JsonProperty("nationalMajorName") String nationalMajorName,
            @JsonProperty("programId") String programId,
            @JsonProperty("programCode") String programCode,
            @JsonProperty("programName") String programName,
            @JsonProperty("programType") String programType,
            @JsonProperty("startSemesterId") String startSemesterId,
            @JsonProperty("startSemesterCode") String startSemesterCode) {}
    @JsonPropertyOrder({"nationalMajorId","nationalMajorCode","nationalMajorName","programId","programCode","programName","programType","startSemesterId","startSemesterCode","studentCount"})
    public record ProgramGroup(
            @JsonProperty("nationalMajorId") String nationalMajorId,
            @JsonProperty("nationalMajorCode") String nationalMajorCode,
            @JsonProperty("nationalMajorName") String nationalMajorName,
            @JsonProperty("programId") String programId,
            @JsonProperty("programCode") String programCode,
            @JsonProperty("programName") String programName,
            @JsonProperty("programType") String programType,
            @JsonProperty("startSemesterId") String startSemesterId,
            @JsonProperty("startSemesterCode") String startSemesterCode,
            @JsonProperty("studentCount") int studentCount) implements SnapshotGroup {}
    @JsonPropertyOrder({"formatVersion","catalogRevision","items","page","size","totalElements"})
    public record Catalog(
            @JsonProperty("formatVersion") int formatVersion,
            @JsonProperty("catalogRevision") String catalogRevision,
            @JsonProperty("items") List<Programme> items,
            @JsonProperty("page") int page,
            @JsonProperty("size") int size,
            @JsonProperty("totalElements") long totalElements) {}
    public sealed interface PhamViDaLuu permits Version,ProgramVersion {
        int formatVersion();String id();int revision();String mode();String catalogRevision();
        List<? extends SnapshotGroup> groups();String createdAt();String createdBy();
    }
    @JsonPropertyOrder({"formatVersion","id","revision","mode","catalogRevision","groups","createdAt","createdBy"})
    public record Version(
            @JsonProperty("formatVersion") int formatVersion,
            @JsonProperty("id") String id,
            @JsonProperty("revision") int revision,
            @JsonProperty("mode") String mode,
            @JsonProperty("catalogRevision") String catalogRevision,
            @JsonProperty("groups") List<? extends SnapshotGroup> groups,
            @JsonProperty("createdAt") String createdAt,
            @JsonProperty("createdBy") String createdBy) implements PhamViDaLuu {}
    @JsonPropertyOrder({"formatVersion","id","revision","mode","catalogRevision","membershipRevision","groups","createdAt","createdBy"})
    public record ProgramVersion(
            @JsonProperty("formatVersion") int formatVersion,
            @JsonProperty("id") String id,
            @JsonProperty("revision") int revision,
            @JsonProperty("mode") String mode,
            @JsonProperty("catalogRevision") String catalogRevision,
            @JsonProperty("membershipRevision") String membershipRevision,
            @JsonProperty("groups") List<ProgramGroup> groups,
            @JsonProperty("createdAt") String createdAt,
            @JsonProperty("createdBy") String createdBy) implements PhamViDaLuu {}
    @JsonPropertyOrder({"roundId","roundEtag","scope"})
    public record View(
            @JsonProperty("roundId") String dotXetId,
            @JsonProperty("roundEtag") String roundEtag,
            @JsonProperty("scope") PhamViDaLuu phamVi) {}

    private PhamViDtos() {}
}
