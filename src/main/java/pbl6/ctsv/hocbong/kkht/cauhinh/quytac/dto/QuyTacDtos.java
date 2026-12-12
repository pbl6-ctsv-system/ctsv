package pbl6.ctsv.hocbong.kkht.cauhinh.quytac.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.time.LocalDate;
import java.util.List;

public final class QuyTacDtos {
    private QuyTacDtos() {}
    @JsonPropertyOrder({"academicAverageMin","conductScoreMin","firstAttemptGradeMin","withinStandardDuration","progressRatioMin"})
    public record Conditions(
            @JsonProperty("academicAverageMin") String academicAverageMin,
            @JsonProperty("conductScoreMin") int conductScoreMin,
            @JsonProperty("firstAttemptGradeMin") String firstAttemptGradeMin,
            @JsonProperty("withinStandardDuration") boolean withinStandardDuration,
            @JsonProperty("progressRatioMin") String progressRatioMin) {}
    @JsonPropertyOrder({"academicAverageMin","conductScoreMin","tuitionMultiplier"})
    public record Level(
            @JsonProperty("academicAverageMin") String academicAverageMin,
            @JsonProperty("conductScoreMin") int conductScoreMin,
            @JsonProperty("tuitionMultiplier") String tuitionMultiplier) {}
    @JsonPropertyOrder({"A","B","C"})
    public record Levels(
            @JsonProperty("A") Level A,
            @JsonProperty("B") Level B,
            @JsonProperty("C") Level C) {}
    @JsonPropertyOrder({"levelOrder","rankingOrder","fallback"})
    public record Priority(
            @JsonProperty("levelOrder") List<String> levelOrder,
            @JsonProperty("rankingOrder") List<String> rankingOrder,
            @JsonProperty("fallback") String fallback) {
        public Priority { levelOrder=List.copyOf(levelOrder); rankingOrder=List.copyOf(rankingOrder); }
    }
    @JsonPropertyOrder({"stage","scale","mode"})
    public record Rounding(
            @JsonProperty("stage") String stage,
            @JsonProperty("scale") int scale,
            @JsonProperty("mode") String mode) {}
    @JsonPropertyOrder({"formula","rounding"})
    public record TuitionBasis(
            @JsonProperty("formula") String formula,
            @JsonProperty("rounding") Rounding rounding) {}
    @JsonPropertyOrder({"mode"})
    public record TiePolicy(
            @JsonProperty("mode") String mode) {}
    @JsonPropertyOrder({"minimumRemainderRatio","comparison","amountMode"})
    public record LastSlot(
            @JsonProperty("minimumRemainderRatio") String minimumRemainderRatio,
            @JsonProperty("comparison") String comparison,
            @JsonProperty("amountMode") String amountMode) {}
    @JsonPropertyOrder({"legalBasis","effectiveFrom","effectiveTo","conditions","levels","priority","tuitionBasis","tiePolicy","lastSlot"})
    public record Command(
            @JsonProperty("legalBasis") String legalBasis,
            @JsonProperty("effectiveFrom") LocalDate effectiveFrom,
            @JsonProperty("effectiveTo") LocalDate effectiveTo,
            @JsonProperty("conditions") Conditions conditions,
            @JsonProperty("levels") Levels levels,
            @JsonProperty("priority") Priority priority,
            @JsonProperty("tuitionBasis") TuitionBasis tuitionBasis,
            @JsonProperty("tiePolicy") TiePolicy tiePolicy,
            @JsonProperty("lastSlot") LastSlot lastSlot) {}
    public sealed interface ReadModel permits Detail,DetailV2 {
        String id();int version();String legalBasis();String effectiveFrom();String effectiveTo();String status();String usedAt();Levels levels();
    }
    @JsonPropertyOrder({"id","version","legalBasis","effectiveFrom","effectiveTo","conditions","levels","priority","tuitionBasis","tiePolicy","lastSlot","status","usedAt","formatVersion","parentVersionId","decisionNumber","editable","lockReason"})
    public record Detail(
            @JsonProperty("id") String id,
            @JsonProperty("version") int version,
            @JsonProperty("legalBasis") String legalBasis,
            @JsonProperty("effectiveFrom") String effectiveFrom,
            @JsonProperty("effectiveTo") String effectiveTo,
            @JsonProperty("conditions") Conditions conditions,
            @JsonProperty("levels") Levels levels,
            @JsonProperty("priority") Priority priority,
            @JsonProperty("tuitionBasis") TuitionBasis tuitionBasis,
            @JsonProperty("tiePolicy") TiePolicy tiePolicy,
            @JsonProperty("lastSlot") LastSlot lastSlot,
            @JsonProperty("status") String status,
            @JsonProperty("usedAt") String usedAt) implements ReadModel {
        @JsonProperty public int formatVersion(){return 1;}
        @JsonProperty public String decisionNumber(){return null;}
        @JsonProperty public String parentVersionId(){return null;}
        @JsonProperty public boolean editable(){return false;}
        @JsonProperty public String lockReason(){return "LEGACY_FORMAT";}
    }
    public sealed interface Condition permits DecimalCondition,IntegerCondition,FlagCondition {String type();}
    @JsonPropertyOrder({"type","minimum"})
    public record DecimalCondition(
            @JsonProperty("type") String type,
            @JsonProperty("minimum") String minimum) implements Condition {}
    @JsonPropertyOrder({"type","minimum"})
    public record IntegerCondition(
            @JsonProperty("type") String type,
            @JsonProperty("minimum") int minimum) implements Condition {}
    @JsonPropertyOrder({"type"})
    public record FlagCondition(
            @JsonProperty("type") String type) implements Condition {}
    @JsonPropertyOrder({"decisionNumber","legalBasis","effectiveFrom","effectiveTo","parentVersionId","conditions","levels"})
    public record CommandV2(
            @JsonProperty("decisionNumber") String decisionNumber,
            @JsonProperty("legalBasis") String legalBasis,
            @JsonProperty("effectiveFrom") LocalDate effectiveFrom,
            @JsonProperty("effectiveTo") LocalDate effectiveTo,
            @JsonProperty("parentVersionId") Long parentVersionId,
            @JsonProperty("conditions") List<Condition> conditions,
            @JsonProperty("levels") Levels levels) {
        public CommandV2 {conditions=List.copyOf(conditions);}
    }
    @JsonPropertyOrder({"tuitionBasis","levelOrder","rankingOrder","fallback","rounding"})
    public record Calculation(
            @JsonProperty("tuitionBasis") String tuitionBasis,
            @JsonProperty("levelOrder") List<String> levelOrder,
            @JsonProperty("rankingOrder") List<String> rankingOrder,
            @JsonProperty("fallback") String fallback,
            @JsonProperty("rounding") Rounding rounding) {
        public Calculation {levelOrder=List.copyOf(levelOrder);rankingOrder=List.copyOf(rankingOrder);}
    }
    public static Calculation calculation(){return new Calculation("ACTUAL_PAID_TUITION",List.of("A","B","C"),List.of("ACADEMIC_AVERAGE_DESC","CONDUCT_SCORE_DESC"),"HIGHEST_ELIGIBLE",new Rounding("FINAL_AMOUNT",0,"HALF_UP"));}
    public static Calculation calculationDue(){var old=calculation();return new Calculation("TUITION_DUE",old.levelOrder(),old.rankingOrder(),old.fallback(),old.rounding());}
    @JsonPropertyOrder({"id","version","formatVersion","decisionNumber","legalBasis","effectiveFrom","effectiveTo","parentVersionId","conditions","levels","status","usedAt","editable","lockReason","calculation"})
    public record DetailV2(
            @JsonProperty("id") String id,
            @JsonProperty("version") int version,
            @JsonProperty("formatVersion") int formatVersion,
            @JsonProperty("decisionNumber") String decisionNumber,
            @JsonProperty("legalBasis") String legalBasis,
            @JsonProperty("effectiveFrom") String effectiveFrom,
            @JsonProperty("effectiveTo") String effectiveTo,
            @JsonProperty("parentVersionId") String parentVersionId,
            @JsonProperty("conditions") List<Condition> conditions,
            @JsonProperty("levels") Levels levels,
            @JsonProperty("status") String status,
            @JsonProperty("usedAt") String usedAt,
            @JsonProperty("editable") boolean editable,
            @JsonProperty("lockReason") String lockReason,
            @JsonProperty("calculation") Calculation calculation) implements ReadModel {
        public DetailV2 {conditions=List.copyOf(conditions);}
    }
    @JsonPropertyOrder({"items","page","size","totalElements"})
    public record Page(
            @JsonProperty("items") List<? extends ReadModel> items,
            @JsonProperty("page") int page,
            @JsonProperty("size") int size,
            @JsonProperty("totalElements") long totalElements) {
        public Page { items=List.copyOf(items); }
    }
    @JsonPropertyOrder({"body","etag"})
    public record View(
            @JsonProperty("body") ReadModel body,
            @JsonProperty("etag") String etag) {}
}
