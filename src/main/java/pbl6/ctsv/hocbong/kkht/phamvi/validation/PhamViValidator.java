package pbl6.ctsv.hocbong.kkht.phamvi.validation;

import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
/** Pure scope formats1/2/3; legacy identities retain their original meaning. */
public final class PhamViValidator {
    public static final int LIMIT=2000;
    public record Pair(long cohortId,long majorId) {}
    public record Selection(String mode,List<Pair> groups) {
        public Selection { groups=List.copyOf(groups); }
    }
    public record Triple(long cohortId,long nationalMajorId,long programId) {}
    public record SelectionV2(String mode,List<Triple> groups) {
        public SelectionV2 {
            if(groups==null || !("all".equals(mode)||"groups".equals(mode))) throw HocBongFailure.invalid("scope");
            if("all".equals(mode)?!groups.isEmpty():groups.isEmpty()||groups.size()>LIMIT) throw HocBongFailure.invalid("scope");
            var ordered=new TreeSet<>(TRIPLES);
            for(var group:groups) {
                if(group==null||group.cohortId()<1||group.nationalMajorId()<1||group.programId()<1||!ordered.add(group))
                    throw HocBongFailure.invalid("scope");
            }
            groups=List.copyOf(ordered);
        }
    }
    public record ProgramKey(long nationalMajorId,long programId) {}
    public record ProgramSelection(String mode,List<ProgramKey> groups) {
        public ProgramSelection {
            if(groups==null||!("all".equals(mode)||"groups".equals(mode))) throw HocBongFailure.invalid("scope");
            if("all".equals(mode)?!groups.isEmpty():groups.isEmpty()||groups.size()>LIMIT) throw HocBongFailure.invalid("scope");
            var keys=new TreeSet<>(PROGRAMS);var ids=new HashSet<Long>();
            for(var key:groups) if(key==null||key.nationalMajorId()<1||key.programId()<1||!ids.add(key.programId())||!keys.add(key)) throw HocBongFailure.invalid("scope");
            groups=List.copyOf(keys);
        }
    }
    public static Selection selection(JsonNode node) {
        if(node==null || !node.isObject() || !node.path("mode").isTextual()) throw HocBongFailure.invalid("scope");
        String mode=node.get("mode").textValue();
        if("all".equals(mode)) {shape(node,Set.of("mode"),"scope");return new Selection(mode,List.of());}
        if(!"groups".equals(mode)) throw HocBongFailure.invalid("scope");
        shape(node,Set.of("mode","groups"),"scope");
        var groups=node.get("groups");
        if(!groups.isArray() || groups.isEmpty() || groups.size()>LIMIT) throw HocBongFailure.invalid("scope");
        var selected=new TreeSet<>(PAIRS);
        for(var group:groups) {
            shape(group,Set.of("cohortId","majorId"),"scope");
            if(!selected.add(new Pair(textId(group.get("cohortId"),"scope"),textId(group.get("majorId"),"scope"))))
                throw HocBongFailure.invalid("scope");
        }
        return new Selection(mode,List.copyOf(selected));
    }
    public static SelectionV2 selectionV2(JsonNode node) {
        if(node==null||!node.isObject()||!node.path("mode").isTextual()) throw HocBongFailure.invalid("scope");
        if("all".equals(node.get("mode").textValue())) {
            shape(node,Set.of("mode"),"scope");return new SelectionV2("all",List.of());
        }
        shape(node,Set.of("mode","groups"),"scope");
        var groups=node.get("groups");
        if(!groups.isArray()||groups.isEmpty()||groups.size()>LIMIT) throw HocBongFailure.invalid("scope");
        var triples=new ArrayList<Triple>();
        for(var group:groups) {
            shape(group,Set.of("cohortId","nationalMajorId","programId"),"scope");
            triples.add(new Triple(textId(group.get("cohortId"),"scope"),textId(group.get("nationalMajorId"),"scope"),
                textId(group.get("programId"),"scope")));
        }
        return new SelectionV2(node.get("mode").textValue(),triples);
    }
    public static ProgramSelection selectionV3(JsonNode node) {
        if(node==null||!node.isObject()||!node.path("mode").isTextual()) throw HocBongFailure.invalid("scope");
        if("all".equals(node.get("mode").textValue())) {shape(node,Set.of("mode"),"scope");return new ProgramSelection("all",List.of());}
        shape(node,Set.of("mode","groups"),"scope");var groups=node.get("groups");
        if(!groups.isArray()||groups.isEmpty()||groups.size()>LIMIT) throw HocBongFailure.invalid("scope");
        var keys=new ArrayList<ProgramKey>();
        for(var group:groups) {shape(group,Set.of("nationalMajorId","programId"),"scope");keys.add(new ProgramKey(textId(group.get("nationalMajorId"),"scope"),textId(group.get("programId"),"scope")));}
        return new ProgramSelection(node.get("mode").textValue(),keys);
    }
    private static void shape(JsonNode value,Set<String> fields,String field) {
        if(value==null || !value.isObject() || value.size()!=fields.size()) throw HocBongFailure.invalid(field);
        for(var key:fields) if(!value.has(key)) throw HocBongFailure.invalid(field);
    }
    private static long textId(JsonNode value,String field) {
        if(value==null || !value.isTextual()) throw HocBongFailure.invalid(field);
        return HocBongRequestValidator.id(field,value.textValue());
    }
    public static final Comparator<Pair> PAIRS=Comparator.comparingLong(Pair::cohortId).thenComparingLong(Pair::majorId);
    public static final Comparator<Triple> TRIPLES=Comparator.comparingLong(Triple::cohortId)
        .thenComparingLong(Triple::nationalMajorId).thenComparingLong(Triple::programId);
    public static final Comparator<ProgramKey> PROGRAMS=Comparator.comparingLong(ProgramKey::nationalMajorId).thenComparingLong(ProgramKey::programId);
    private PhamViValidator(){}
}
