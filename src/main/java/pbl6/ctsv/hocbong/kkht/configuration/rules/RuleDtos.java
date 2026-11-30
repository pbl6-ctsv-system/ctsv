package pbl6.ctsv.hocbong.kkht.configuration.rules;

import java.time.LocalDate;
import java.util.List;

public final class RuleDtos {
    private RuleDtos() {}
    public record Conditions(String academicAverageMin,int conductScoreMin,String firstAttemptGradeMin,
            boolean withinStandardDuration,String progressRatioMin) {}
    public record Level(String academicAverageMin,int conductScoreMin,String tuitionMultiplier) {}
    public record Levels(Level A,Level B,Level C) {}
    public record Priority(List<String> levelOrder,List<String> rankingOrder,String fallback) {
        public Priority { levelOrder=List.copyOf(levelOrder); rankingOrder=List.copyOf(rankingOrder); }
    }
    public record Rounding(String stage,int scale,String mode) {}
    public record TuitionBasis(String formula,Rounding rounding) {}
    public record TiePolicy(String mode) {}
    public record LastSlot(String minimumRemainderRatio,String comparison,String amountMode) {}
    public record Command(String legalBasis,LocalDate effectiveFrom,LocalDate effectiveTo,Conditions conditions,
            Levels levels,Priority priority,TuitionBasis tuitionBasis,TiePolicy tiePolicy,LastSlot lastSlot) {}
    public sealed interface ReadModel permits Detail,DetailV2 {
        String id();int version();String legalBasis();String effectiveFrom();String effectiveTo();String status();String usedAt();Levels levels();
    }
    public record Detail(String id,int version,String legalBasis,String effectiveFrom,String effectiveTo,
            Conditions conditions,Levels levels,Priority priority,TuitionBasis tuitionBasis,TiePolicy tiePolicy,
            LastSlot lastSlot,String status,String usedAt) implements ReadModel {
        @com.fasterxml.jackson.annotation.JsonProperty public int formatVersion(){return 1;}
        @com.fasterxml.jackson.annotation.JsonProperty public String decisionNumber(){return null;}
        @com.fasterxml.jackson.annotation.JsonProperty public String parentVersionId(){return null;}
        @com.fasterxml.jackson.annotation.JsonProperty public boolean editable(){return false;}
        @com.fasterxml.jackson.annotation.JsonProperty public String lockReason(){return "LEGACY_FORMAT";}
    }
    public sealed interface Condition permits DecimalCondition,IntegerCondition,FlagCondition {String type();}
    public record DecimalCondition(String type,String minimum) implements Condition {}
    public record IntegerCondition(String type,int minimum) implements Condition {}
    public record FlagCondition(String type) implements Condition {}
    public record CommandV2(String decisionNumber,String legalBasis,LocalDate effectiveFrom,LocalDate effectiveTo,
            Long parentVersionId,List<Condition> conditions,Levels levels) {
        public CommandV2 {conditions=List.copyOf(conditions);}
    }
    public record Calculation(String tuitionBasis,List<String> levelOrder,List<String> rankingOrder,String fallback,Rounding rounding) {
        public Calculation {levelOrder=List.copyOf(levelOrder);rankingOrder=List.copyOf(rankingOrder);}
    }
    public static Calculation calculation(){return new Calculation("ACTUAL_PAID_TUITION",List.of("A","B","C"),List.of("ACADEMIC_AVERAGE_DESC","CONDUCT_SCORE_DESC"),"HIGHEST_ELIGIBLE",new Rounding("FINAL_AMOUNT",0,"HALF_UP"));}
    public record DetailV2(String id,int version,int formatVersion,String decisionNumber,String legalBasis,
            String effectiveFrom,String effectiveTo,String parentVersionId,List<Condition> conditions,Levels levels,
            String status,String usedAt,boolean editable,String lockReason,Calculation calculation) implements ReadModel {
        public DetailV2 {conditions=List.copyOf(conditions);}
    }
    public record Page(List<? extends ReadModel> items,int page,int size,long totalElements) {
        public Page { items=List.copyOf(items); }
    }
    public record View(ReadModel body,String etag) {}
}
