package pbl6.ctsv.hocbong.kkht.configuration.rules;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import pbl6.ctsv.hocbong.kkht.round.RoundFailure;
import pbl6.ctsv.hocbong.kkht.round.RoundRules;

/** Approved format2 whitelist. Never decode legacy JSON through this validator. */
final class RuleV2Rules {
    static final List<String> TYPES=List.of("ACADEMIC_AVERAGE_MIN","CONDUCT_SCORE_MIN","COURSE_FINAL_GRADE_MIN","GRADUATION_ELIGIBLE","PROGRAM_TYPE");
    static RuleDtos.CommandV2 command(JsonNode node) {
        shape(node,"body","decisionNumber","legalBasis","effectiveFrom","effectiveTo","parentVersionId","conditions","levels");
        String decision=text(node.get("decisionNumber"),"decisionNumber",128).strip();
        String basis=text(node.get("legalBasis"),"legalBasis",4000);
        LocalDate from=date(node.get("effectiveFrom"),"effectiveFrom"),to=node.get("effectiveTo").isNull()?null:date(node.get("effectiveTo"),"effectiveTo");
        if(to!=null&&to.isBefore(from))throw RoundFailure.invalid("effectiveTo");
        JsonNode parent=node.get("parentVersionId");
        Long parentId=parent.isNull()?null:RoundRules.id("parentVersionId",text(parent,"parentVersionId",19));
        var conditions=node.get("conditions");
        if(!conditions.isArray()||conditions.size()>5)throw RoundFailure.invalid("conditions");
        var result=new ArrayList<RuleDtos.Condition>();var seen=new HashSet<String>();
        for(int i=0;i<conditions.size();i++) {
            var c=conditions.get(i);String path="conditions["+i+"]";
            if(!c.isObject())throw RoundFailure.invalid(path);
            String type=text(c.get("type"),path+".type",64);
            if(!TYPES.contains(type)||!seen.add(type))throw RoundFailure.invalid(path+".type");
            if(type.equals("GRADUATION_ELIGIBLE")||type.equals("PROGRAM_TYPE")) {
                shape(c,path,"type");result.add(new RuleDtos.FlagCondition(type));
            }else {
                shape(c,path,"type","minimum");
                if(type.equals("CONDUCT_SCORE_MIN"))result.add(new RuleDtos.IntegerCondition(type,integer(c.get("minimum"),path+".minimum",0,100)));
                else result.add(new RuleDtos.DecimalCondition(type,decimal(c.get("minimum"),path+".minimum",2,BigDecimal.ZERO,BigDecimal.TEN)));
            }
        }
        result.sort(Comparator.comparingInt(c->TYPES.indexOf(c.type())));
        var levels=node.get("levels");shape(levels,"levels","A","B","C");
        var l=new RuleDtos.Levels(level(levels.get("A"),"A"),level(levels.get("B"),"B"),level(levels.get("C"),"C"));
        if(d(l.A().academicAverageMin()).compareTo(d(l.B().academicAverageMin()))<=0||d(l.B().academicAverageMin()).compareTo(d(l.C().academicAverageMin()))<=0
            ||l.A().conductScoreMin()<=l.B().conductScoreMin()||l.B().conductScoreMin()<=l.C().conductScoreMin()
            ||d(l.A().tuitionMultiplier()).compareTo(d(l.B().tuitionMultiplier()))<0||d(l.B().tuitionMultiplier()).compareTo(d(l.C().tuitionMultiplier()))<0)throw RoundFailure.invalid("levels");
        for(var c:result) {
            if(c instanceof RuleDtos.DecimalCondition gate&&gate.type().equals("ACADEMIC_AVERAGE_MIN")&&d(l.C().academicAverageMin()).compareTo(d(gate.minimum()))<0)throw RoundFailure.invalid("levels.C.academicAverageMin");
            if(c instanceof RuleDtos.IntegerCondition gate&&l.C().conductScoreMin()<gate.minimum())throw RoundFailure.invalid("levels.C.conductScoreMin");
        }
        return new RuleDtos.CommandV2(decision,basis,from,to,parentId,result,l);
    }
    static void bootstrap(RuleDtos.CommandV2 c) {
        if(!c.decisionNumber().equals("1414/QĐ-ĐHBK"))throw RoundFailure.invalid("decisionNumber");
        var expected=List.<RuleDtos.Condition>of(new RuleDtos.DecimalCondition(TYPES.get(0),"7.00"),new RuleDtos.IntegerCondition(TYPES.get(1),65),new RuleDtos.DecimalCondition(TYPES.get(2),"5.00"),new RuleDtos.FlagCondition(TYPES.get(3)),new RuleDtos.FlagCondition(TYPES.get(4)));
        if(!c.conditions().equals(expected))throw RoundFailure.invalid("conditions");
        var levels=new RuleDtos.Levels(new RuleDtos.Level("9.00",90,"1.5000"),new RuleDtos.Level("8.00",80,"1.2000"),new RuleDtos.Level("7.00",65,"1.0000"));
        if(!c.levels().equals(levels))throw RoundFailure.invalid("levels");
    }
    static void subset(RuleDtos.CommandV2 child,RuleDtos.CommandV2 parent) {
        var types=parent.conditions().stream().map(RuleDtos.Condition::type).toList();
        if(child.conditions().stream().anyMatch(c->!types.contains(c.type())))throw new RoundFailure(409,"RULE_INHERITANCE_INVALID");
    }
    private static RuleDtos.Level level(JsonNode n,String name) {
        String p="levels."+name;shape(n,p,"academicAverageMin","conductScoreMin","tuitionMultiplier");
        return new RuleDtos.Level(decimal(n.get("academicAverageMin"),p+".academicAverageMin",2,BigDecimal.ZERO,BigDecimal.TEN),integer(n.get("conductScoreMin"),p+".conductScoreMin",0,100),decimal(n.get("tuitionMultiplier"),p+".tuitionMultiplier",4,new BigDecimal("0.0001"),new BigDecimal("999999999999999.9999")));
    }
    private static void shape(JsonNode n,String path,String...keys) {
        if(n==null||!n.isObject())throw RoundFailure.invalid(path);var allowed=Set.of(keys);
        n.fieldNames().forEachRemaining(key->{if(!allowed.contains(key))throw RoundFailure.invalid(path+"."+key);});
        for(var key:keys)if(!n.has(key))throw RoundFailure.invalid(path+"."+key);
    }
    private static String text(JsonNode n,String p,int max) {
        if(n==null||!n.isTextual()||n.textValue().isBlank()||n.textValue().length()>max)throw RoundFailure.invalid(p);
        String s=n.textValue();
        for(int i=0;i<s.length();i++)if(Character.isSurrogate(s.charAt(i))&&(!Character.isHighSurrogate(s.charAt(i))||i+1==s.length()||!Character.isLowSurrogate(s.charAt(++i))))throw RoundFailure.invalid(p);
        return s;
    }
    private static String decimal(JsonNode n,String p,int scale,BigDecimal min,BigDecimal max) {
        String value=text(n,p,30);if(!value.matches("(0|[1-9][0-9]*)\\.[0-9]{"+scale+"}"))throw RoundFailure.invalid(p);
        if(d(value).compareTo(min)<0||d(value).compareTo(max)>0)throw RoundFailure.invalid(p);return value;
    }
    private static int integer(JsonNode n,String p,int min,int max) {
        if(n==null||!n.isIntegralNumber()||!n.canConvertToInt()||n.intValue()<min||n.intValue()>max)throw RoundFailure.invalid(p);return n.intValue();
    }
    private static LocalDate date(JsonNode n,String p) {
        String s=text(n,p,10);try{if(!s.matches("(?!0000)[0-9]{4}-[0-9]{2}-[0-9]{2}"))throw new IllegalArgumentException();return LocalDate.parse(s);}
        catch(java.time.DateTimeException|IllegalArgumentException e){throw RoundFailure.invalid(p);}
    }
    private static BigDecimal d(String value){return new BigDecimal(value);}
}
