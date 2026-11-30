package pbl6.ctsv.hocbong.kkht.round;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Programme selection/hash0.5; keep parsers/hashes0.3/0.4 separate for compatibility. */
final class ScopeRules {
    static final int LIMIT=2000;
    record Pair(long cohortId,long majorId) {}
    record Selection(String mode,List<Pair> groups) {
        Selection { groups=List.copyOf(groups); }
    }
    record Create(long sourceSemesterId,String catalogRevision,Selection scope) {}
    record Update(String catalogRevision,Selection scope) {}
    record CreateV3(long sourceSemesterId,String catalogRevision,ProgramSelection scope,long ruleVersionId,boolean applyGraduationEligibility,String programTypeFilter) {}
    record UpdateV3(String catalogRevision,ProgramSelection scope,long ruleVersionId,boolean applyGraduationEligibility,String programTypeFilter) {}
    static CreateV3 createV3(JsonNode body){
        commandShape(body,Set.of("sourceSemesterId","catalogRevision","scope","ruleVersionId","applyGraduationEligibility","programTypeFilter"));
        return new CreateV3(textId(body.get("sourceSemesterId"),"sourceSemesterId"),revision(body),selectionV3(body.get("scope")),textId(body.get("ruleVersionId"),"ruleVersionId"),graduation(body),programType(body));
    }
    static UpdateV3 updateV3(JsonNode body){
        commandShape(body,Set.of("catalogRevision","scope","ruleVersionId","applyGraduationEligibility","programTypeFilter"));
        return new UpdateV3(revision(body),selectionV3(body.get("scope")),textId(body.get("ruleVersionId"),"ruleVersionId"),graduation(body),programType(body));
    }
    static boolean hasConfiguration(JsonNode body){return body!=null&&(body.has("ruleVersionId")||body.has("applyGraduationEligibility")||body.has("programTypeFilter"));}
    private static void commandShape(JsonNode body,Set<String> fields){
        if(body==null||!body.isObject())throw RoundFailure.invalid("body");
        body.fieldNames().forEachRemaining(k->{if(!fields.contains(k))throw RoundFailure.invalid(k);});
        for(String k:fields)if(!body.has(k))throw RoundFailure.invalid(k);
    }
    private static boolean graduation(JsonNode n){if(!n.get("applyGraduationEligibility").isBoolean())throw RoundFailure.invalid("applyGraduationEligibility");return n.get("applyGraduationEligibility").booleanValue();}
    private static String programType(JsonNode n){var v=n.get("programTypeFilter");if(!v.isTextual()||!Set.of("CN","KS","KHONG_LOC").contains(v.textValue()))throw RoundFailure.invalid("programTypeFilter");return v.textValue();}
    static final Comparator<Pair> PAIRS=Comparator.comparingLong(Pair::cohortId).thenComparingLong(Pair::majorId);
    record Triple(long cohortId,long nationalMajorId,long programId) {}
    static final Comparator<Triple> TRIPLES=Comparator.comparingLong(Triple::cohortId)
        .thenComparingLong(Triple::nationalMajorId).thenComparingLong(Triple::programId);
    record SelectionV2(String mode,List<Triple> groups) {
        SelectionV2 {
            if(groups==null || !("all".equals(mode)||"groups".equals(mode))) throw RoundFailure.invalid("scope");
            if("all".equals(mode)?!groups.isEmpty():groups.isEmpty()||groups.size()>LIMIT) throw RoundFailure.invalid("scope");
            var ordered=new TreeSet<>(TRIPLES);
            for(var group:groups) {
                if(group==null||group.cohortId()<1||group.nationalMajorId()<1||group.programId()<1||!ordered.add(group))
                    throw RoundFailure.invalid("scope");
            }
            groups=List.copyOf(ordered);
        }
    }
    static SelectionV2 selectionV2(JsonNode node) {
        if(node==null||!node.isObject()||!node.path("mode").isTextual()) throw RoundFailure.invalid("scope");
        if("all".equals(node.get("mode").textValue())) {
            shape(node,Set.of("mode"),"scope");return new SelectionV2("all",List.of());
        }
        shape(node,Set.of("mode","groups"),"scope");
        var groups=node.get("groups");
        if(!groups.isArray()||groups.isEmpty()||groups.size()>LIMIT) throw RoundFailure.invalid("scope");
        var triples=new ArrayList<Triple>();
        for(var group:groups) {
            shape(group,Set.of("cohortId","nationalMajorId","programId"),"scope");
            triples.add(new Triple(textId(group.get("cohortId"),"scope"),textId(group.get("nationalMajorId"),"scope"),
                textId(group.get("programId"),"scope")));
        }
        return new SelectionV2(node.get("mode").textValue(),triples);
    }
    record ProgramKey(long nationalMajorId,long programId) {}
    static final Comparator<ProgramKey> PROGRAMS=Comparator.comparingLong(ProgramKey::nationalMajorId).thenComparingLong(ProgramKey::programId);
    record ProgramSelection(String mode,List<ProgramKey> groups) {
        ProgramSelection {
            if(groups==null||!("all".equals(mode)||"groups".equals(mode))) throw RoundFailure.invalid("scope");
            if("all".equals(mode)?!groups.isEmpty():groups.isEmpty()||groups.size()>LIMIT) throw RoundFailure.invalid("scope");
            var keys=new TreeSet<>(PROGRAMS);var ids=new HashSet<Long>();
            for(var key:groups) if(key==null||key.nationalMajorId()<1||key.programId()<1||!ids.add(key.programId())||!keys.add(key)) throw RoundFailure.invalid("scope");
            groups=List.copyOf(keys);
        }
    }
    static ProgramSelection selectionV3(JsonNode node) {
        if(node==null||!node.isObject()||!node.path("mode").isTextual()) throw RoundFailure.invalid("scope");
        if("all".equals(node.get("mode").textValue())) {shape(node,Set.of("mode"),"scope");return new ProgramSelection("all",List.of());}
        shape(node,Set.of("mode","groups"),"scope");var groups=node.get("groups");
        if(!groups.isArray()||groups.isEmpty()||groups.size()>LIMIT) throw RoundFailure.invalid("scope");
        var keys=new ArrayList<ProgramKey>();
        for(var group:groups) {shape(group,Set.of("nationalMajorId","programId"),"scope");keys.add(new ProgramKey(textId(group.get("nationalMajorId"),"scope"),textId(group.get("programId"),"scope")));}
        return new ProgramSelection(node.get("mode").textValue(),keys);
    }

    static Create create(JsonNode body) {
        shape(body,Set.of("sourceSemesterId","catalogRevision","scope"),"body");
        return new Create(textId(body.get("sourceSemesterId"),"sourceSemesterId"),revision(body),selection(body.get("scope")));
    }
    static Update update(JsonNode body) {
        shape(body,Set.of("catalogRevision","scope"),"body");
        return new Update(revision(body),selection(body.get("scope")));
    }
    static UUID requestId(String key) {
        if(key==null || !key.matches("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"))
            throw RoundFailure.invalid("Idempotency-Key");
        return UUID.fromString(key);
    }
    static UUID lookupId(String key) {
        try { return requestId(key); } catch(RoundFailure e) { throw RoundFailure.invalid("requestId"); }
    }
    private static String revision(JsonNode body) {
        var value=body.get("catalogRevision");
        if(!value.isTextual() || !value.textValue().matches("[A-Za-z0-9_-]{43}")) throw RoundFailure.invalid("catalogRevision");
        // A SHA-256 base64url encoding has exactly 256 bits, including canonical pad bits.
        String revision=value.textValue();
        if(!Base64.getUrlEncoder().withoutPadding().encodeToString(Base64.getUrlDecoder().decode(revision)).equals(revision))
            throw RoundFailure.invalid("catalogRevision");
        return revision;
    }
    private static Selection selection(JsonNode node) {
        if(node==null || !node.isObject() || !node.path("mode").isTextual()) throw RoundFailure.invalid("scope");
        String mode=node.get("mode").textValue();
        if("all".equals(mode)) {shape(node,Set.of("mode"),"scope");return new Selection(mode,List.of());}
        if(!"groups".equals(mode)) throw RoundFailure.invalid("scope");
        shape(node,Set.of("mode","groups"),"scope");
        var groups=node.get("groups");
        if(!groups.isArray() || groups.isEmpty() || groups.size()>LIMIT) throw RoundFailure.invalid("scope");
        var selected=new TreeSet<>(PAIRS);
        for(var group:groups) {
            shape(group,Set.of("cohortId","majorId"),"scope");
            if(!selected.add(new Pair(textId(group.get("cohortId"),"scope"),textId(group.get("majorId"),"scope"))))
                throw RoundFailure.invalid("scope");
        }
        return new Selection(mode,List.copyOf(selected));
    }
    private static long textId(JsonNode value,String field) {
        if(value==null || !value.isTextual()) throw RoundFailure.invalid(field);
        return RoundRules.id(field,value.textValue());
    }
    private static void shape(JsonNode value,Set<String> fields,String field) {
        if(value==null || !value.isObject() || value.size()!=fields.size()) throw RoundFailure.invalid(field);
        for(var key:fields) if(!value.has(key)) throw RoundFailure.invalid(field);
    }
    static byte[] intentHash(Create command) {
        var text=new StringBuilder("hocbong:create:0.3|").append(command.sourceSemesterId()).append('|')
            .append(command.catalogRevision()).append('|').append(command.scope().mode());
        command.scope().groups().stream().sorted(PAIRS).forEach(pair->text.append('|').append(pair.cohortId()).append(':').append(pair.majorId()));
        return digest(text.toString());
    }
    /** Pure 0.4 hash, not a writer/parser. T03.3g supplies all validated configuration fields. */
    static byte[] intentHashV2(long sourceId,String catalogRevision,SelectionV2 scope,long ruleId,boolean graduation,String programType) {
        var text=new StringBuilder("hocbong:create:0.4|").append(sourceId).append('|').append(catalogRevision).append('|').append(scope.mode());
        scope.groups().forEach(group->text.append('|').append(group.cohortId()).append(':').append(group.nationalMajorId()).append(':').append(group.programId()));
        text.append("|rule:").append(ruleId).append("|graduation:").append(graduation?'1':'0').append("|programType:").append(programType);
        return digest(text.toString());
    }
    private static byte[] digest(String text) {
        try {return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));}
        catch(java.security.NoSuchAlgorithmException e) {throw new IllegalStateException(e);}
    }
    static byte[] intentHashV3(long sourceId,String revision,ProgramSelection scope,long ruleId,boolean graduation,String programType) {
        var text=new StringBuilder("hocbong:create:0.5|").append(sourceId).append('|').append(revision).append('|').append(scope.mode());
        scope.groups().forEach(p->text.append('|').append(p.nationalMajorId()).append(':').append(p.programId()));
        return digest(text.append("|rule:").append(ruleId).append("|graduation:").append(graduation?'1':'0').append("|programType:").append(programType).toString());
    }
    static String name(String year,int order,int number) {
        return year.replace('-','/')+" - Học kỳ "+order+" - Đợt "+number;
    }
    private ScopeRules() {}
}
