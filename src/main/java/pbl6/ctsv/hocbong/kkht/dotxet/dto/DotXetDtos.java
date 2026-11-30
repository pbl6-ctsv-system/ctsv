package pbl6.ctsv.hocbong.kkht.dotxet.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyDtos;

import java.util.List;

/** HTTP whitelist. Foundation and persistence objects never cross this boundary. */
public final class DotXetDtos {
    @JsonPropertyOrder({"student","specialist"})
    public record Groups(
            @JsonProperty("student") boolean student,
            @JsonProperty("specialist") boolean specialist) {}

    @JsonPropertyOrder({"items","page","size","totalElements"})
    public record Page<T>(
            @JsonProperty("items") List<T> items,
            @JsonProperty("page") int page,
            @JsonProperty("size") int size,
            @JsonProperty("totalElements") long totalElements) {
        public Page { items=List.copyOf(items); }
    }

    @JsonPropertyOrder({"id","sourceSemesterId","number","name","status","createdBy","semester","opensAt","closedAt","tuitionSnapshotAt","ruleVersionId","applyGraduationEligibility","programTypeFilter","inputRevision"})
    public record ChiTietDotXet(
            @JsonProperty("id") String id,
            @JsonProperty("sourceSemesterId") String hocKyNguonId,
            @JsonProperty("number") int number,
            @JsonProperty("name") String name,
            @JsonProperty("status") String status,
            @JsonProperty("createdBy") String createdBy,
            @JsonProperty("semester") HocKyDtos.HocKyDto hocKy,
            @JsonProperty("opensAt") String opensAt,
            @JsonProperty("closedAt") String closedAt,
            @JsonProperty("tuitionSnapshotAt") String tuitionSnapshotAt,
            @JsonProperty("ruleVersionId") String phienQuyTacId,
            @JsonProperty("applyGraduationEligibility") Boolean applyGraduationEligibility,
            @JsonProperty("programTypeFilter") String programTypeFilter,
            @JsonProperty("inputRevision") int inputRevision) {}
    @JsonPropertyOrder({"id","sourceSemesterId","semesterId","academicYear","semesterOrder","number","name","status"})
    public record TomTatDotXet(
            @JsonProperty("id") String id,
            @JsonProperty("sourceSemesterId") String hocKyNguonId,
            @JsonProperty("semesterId") String hocKyId,
            @JsonProperty("academicYear") String academicYear,
            @JsonProperty("semesterOrder") int semesterOrder,
            @JsonProperty("number") int number,
            @JsonProperty("name") String name,
            @JsonProperty("status") String status) {}
    @JsonPropertyOrder({"body","etag"})
    public record View(
            @JsonProperty("body") ChiTietDotXet body,
            @JsonProperty("etag") String etag) {}
    private DotXetDtos() {}
    @JsonPropertyOrder({"view","replayed"})
    public record Created(
            @JsonProperty("view") View view,
            @JsonProperty("replayed") boolean replayed) {}
    @JsonPropertyOrder({"requestId","roundId"})
    public record CreationLookup(
            @JsonProperty("requestId") String requestId,
            @JsonProperty("roundId") String dotXetId) {}
}
