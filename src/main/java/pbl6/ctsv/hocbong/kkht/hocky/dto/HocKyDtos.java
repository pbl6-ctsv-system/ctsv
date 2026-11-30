package pbl6.ctsv.hocbong.kkht.hocky.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.List;
public final class HocKyDtos {
    @JsonPropertyOrder({"semester","reason"})
    public record HocKyMacDinh(
            @JsonProperty("semester") HocKyNguonDto hocKy,
            @JsonProperty("reason") String reason) {}
    @JsonPropertyOrder({"sourceSemesterId","code","name","academicYear","semesterOrder","startDate","endDate","scholarshipSemesterId","selectable","unavailableReason"})
    public record HocKyNguonDto(
            @JsonProperty("sourceSemesterId") String hocKyNguonId,
            @JsonProperty("code") String code,
            @JsonProperty("name") String name,
            @JsonProperty("academicYear") String academicYear,
            @JsonProperty("semesterOrder") Integer semesterOrder,
            @JsonProperty("startDate") String startDate,
            @JsonProperty("endDate") String endDate,
            @JsonProperty("scholarshipSemesterId") String hocKyHocBongId,
            @JsonProperty("selectable") boolean selectable,
            @JsonProperty("unavailableReason") String unavailableReason) {}
    @JsonPropertyOrder({"id","academicYear","semesterOrder","startDate","endDate","status"})
    public record HocKyDto(
            @JsonProperty("id") String id,
            @JsonProperty("academicYear") String academicYear,
            @JsonProperty("semesterOrder") int semesterOrder,
            @JsonProperty("startDate") String startDate,
            @JsonProperty("endDate") String endDate,
            @JsonProperty("status") String status) {}
    @JsonPropertyOrder({"items","page","size","totalElements"})
    public record Page<T>(
            @JsonProperty("items") List<T> items,
            @JsonProperty("page") int page,
            @JsonProperty("size") int size,
            @JsonProperty("totalElements") long totalElements){public Page{items=List.copyOf(items);}}
    private HocKyDtos(){}
}
