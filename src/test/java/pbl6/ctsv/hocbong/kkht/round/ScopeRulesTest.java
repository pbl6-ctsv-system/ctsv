package pbl6.ctsv.hocbong.kkht.round;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

/** HB-T024-007–012/017/024: contract rules, no DB or provider assumptions. */
class ScopeRulesTest {
    final ObjectMapper json=new ObjectMapper();
    final String revision="A".repeat(43);
    @Test void canonicalIntentIgnoresGroupOrderButKeepsModeSourceAndRevision() throws Exception {
        var first=ScopeRules.create(json.readTree(body("groups","[{\"cohortId\":\"10\",\"majorId\":\"2\"},{\"cohortId\":\"2\",\"majorId\":\"3\"}]")));
        var second=ScopeRules.create(json.readTree(body("groups","[{\"cohortId\":\"2\",\"majorId\":\"3\"},{\"cohortId\":\"10\",\"majorId\":\"2\"}]")));
        assertThat(ScopeRules.intentHash(first)).isEqualTo(ScopeRules.intentHash(second));
        assertThat(first.scope().groups().getFirst().cohortId()).isEqualTo(2);
        assertThat(ScopeRules.intentHash(first)).hasSize(32);
    }
    @Test void rejectsManualNumberNameAndUnknownScopeFields() throws Exception {
        invalid("{\"sourceSemesterId\":\"21\",\"number\":1,\"name\":\"abc\"}");
        invalid(body("groups","[]"));
        invalid(body("groups","[{\"cohortId\":\"2\",\"majorId\":\"3\"},{\"cohortId\":\"2\",\"majorId\":\"3\"}]"));
        invalid(body("groups","[{\"cohortId\":2,\"majorId\":\"3\"}]"));
        invalid(body("groups","[{\"cohortId\":\"02\",\"majorId\":\"3\"}]"));
        invalid(body("all","[]"));
    }
    @Test void allHasExactlyModeAndUpdateHasNoSource() throws Exception {
        var command=ScopeRules.create(json.readTree("{\"sourceSemesterId\":\"21\",\"catalogRevision\":\""+revision+"\",\"scope\":{\"mode\":\"all\"}}"));
        assertThat(command.scope().groups()).isEmpty();
        assertThatThrownBy(()->ScopeRules.update(json.readTree("{\"number\":1,\"name\":\"x\"}"))).isInstanceOf(RoundFailure.class);
    }
    @Test void keyMustBeCanonicalLowercaseUuidV4() {
        assertThat(ScopeRules.requestId("a1234567-1234-4234-8234-123456789012")).hasToString("a1234567-1234-4234-8234-123456789012");
        for(String key:new String[]{"A1234567-1234-4234-8234-123456789012","a1234567-1234-1234-8234-123456789012","x",""})
            assertThatThrownBy(()->ScopeRules.requestId(key)).isInstanceOf(RoundFailure.class);
        assertThatThrownBy(()->ScopeRules.requestId(null)).isInstanceOf(RoundFailure.class);
    }
    @Test void generatedNameUsesCanonicalAcademicYear() {
        assertThat(ScopeRules.name("2024-2025",2,1)).isEqualTo("2024/2025 - Học kỳ 2 - Đợt 1");
    }
    @Test void programmeSelectionIsCanonicalWithoutCohortAndHasANewHashNamespace() throws Exception {
        var scope=ScopeRules.selectionV3(json.readTree("""
            {"mode":"groups","groups":[{"nationalMajorId":"20","programId":"31"},{"nationalMajorId":"20","programId":"30"}]}
            """));
        assertThat(scope.groups()).containsExactly(new ScopeRules.ProgramKey(20,30),new ScopeRules.ProgramKey(20,31));
        var expected=java.security.MessageDigest.getInstance("SHA-256").digest(("hocbong:create:0.5|21|"+revision+
            "|groups|20:30|20:31|rule:501|graduation:0|programType:KHONG_LOC").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThat(ScopeRules.intentHashV3(21,revision,scope,501,false,"KHONG_LOC")).isEqualTo(expected);
        assertThat(ScopeRules.intentHashV3(21,revision,scope,501,true,"KHONG_LOC")).isNotEqualTo(expected);
        assertThat(ScopeRules.intentHashV3(21,revision,scope,502,false,"KHONG_LOC")).isNotEqualTo(expected);
    }
    @Test void programmeSelectionRejectsCohortAndRepeatedProgramUnderAnotherParent() throws Exception {
        assertThatThrownBy(()->ScopeRules.selectionV3(json.readTree("""
            {"mode":"groups","groups":[{"cohortId":"10","nationalMajorId":"20","programId":"30"}]}
            """))).isInstanceOf(RoundFailure.class);
        assertThatThrownBy(()->new ScopeRules.ProgramSelection("groups",List.of(new ScopeRules.ProgramKey(20,30),new ScopeRules.ProgramKey(21,30)))).isInstanceOf(RoundFailure.class);
        assertThatThrownBy(()->ScopeRules.selectionV3(json.readTree("{\"mode\":\"groups\",\"groups\":[{\"nationalMajorId\":20,\"programId\":\"30\"}]}"))).isInstanceOf(RoundFailure.class);
        assertThatThrownBy(()->new ScopeRules.ProgramSelection("groups",java.util.stream.LongStream.rangeClosed(1,2001).mapToObj(i->new ScopeRules.ProgramKey(20,i)).toList())).isInstanceOf(RoundFailure.class);
    }
    @Test void triplesKeepTwoProgramsAndSortNumericallyIncludingLargeIds() throws Exception {
        var scope=ScopeRules.selectionV2(json.readTree("""
            {"mode":"groups","groups":[
            {"cohortId":"9007199254740993","nationalMajorId":"20","programId":"31"},
            {"cohortId":"2","nationalMajorId":"20","programId":"10"},
            {"cohortId":"2","nationalMajorId":"20","programId":"3"}]}
            """));
        assertThat(scope.groups()).containsExactly(new ScopeRules.Triple(2,20,3),new ScopeRules.Triple(2,20,10),
            new ScopeRules.Triple(9007199254740993L,20,31));
    }
    @ParameterizedTest @ValueSource(strings={"null","[]","{}","{\"mode\":\"other\",\"groups\":[]}",
        "{\"mode\":\"all\",\"groups\":[]}","{\"mode\":\"groups\",\"groups\":[]}",
        "{\"mode\":\"groups\",\"groups\":[{\"cohortId\":\"1\",\"majorId\":\"2\"}]}",
        "{\"mode\":\"groups\",\"groups\":[{\"cohortId\":1,\"nationalMajorId\":\"2\",\"programId\":\"3\"}]}",
        "{\"mode\":\"groups\",\"groups\":[{\"cohortId\":\"01\",\"nationalMajorId\":\"2\",\"programId\":\"3\"}]}",
        "{\"mode\":\"groups\",\"groups\":[{\"cohortId\":\"9223372036854775808\",\"nationalMajorId\":\"2\",\"programId\":\"3\"}]}",
        "{\"mode\":\"groups\",\"groups\":[{\"cohortId\":\"1\",\"nationalMajorId\":\"2\",\"programId\":\"3\",\"majorId\":\"2\"}]}",
        "{\"mode\":\"groups\",\"groups\":[{\"cohortId\":\"1\",\"nationalMajorId\":\"2\",\"programId\":\"3\"},{\"cohortId\":\"1\",\"nationalMajorId\":\"2\",\"programId\":\"3\"}]}"})
    void invalidV2SelectionFailsAsScopeValidation(String body) {
        assertThatThrownBy(()->ScopeRules.selectionV2(json.readTree(body))).isInstanceOfSatisfying(RoundFailure.class,e->{
            assertThat(e.status).isEqualTo(400);assertThat(e.field).isEqualTo("scope");
        });
    }
    @Test void selectionLimitsAreEnforcedBeforePersistence() {
        var groups=java.util.stream.LongStream.rangeClosed(1,2000).mapToObj(i->new ScopeRules.Triple(1,2,i)).toList();
        assertThat(new ScopeRules.SelectionV2("groups",groups).groups()).hasSize(2000);
        var tooMany=new ArrayList<>(groups);tooMany.add(new ScopeRules.Triple(1,2,2001));
        assertThatThrownBy(()->new ScopeRules.SelectionV2("groups",tooMany)).isInstanceOf(RoundFailure.class);
    }
    @Test void hashesUseTheApprovedV04MaterialAndKeepV03Namespace() throws Exception {
        var a=new ScopeRules.SelectionV2("groups",List.of(new ScopeRules.Triple(10,20,31),new ScopeRules.Triple(10,20,30)));
        var b=new ScopeRules.SelectionV2("groups",List.of(new ScopeRules.Triple(10,20,30),new ScopeRules.Triple(10,20,31)));
        var expected=java.security.MessageDigest.getInstance("SHA-256").digest(("hocbong:create:0.4|21|"+revision+
            "|groups|10:20:30|10:20:31|rule:501|graduation:0|programType:KHONG_LOC").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThat(ScopeRules.intentHashV2(21,revision,a,501,false,"KHONG_LOC")).isEqualTo(expected)
            .isEqualTo(ScopeRules.intentHashV2(21,revision,b,501,false,"KHONG_LOC"));
        assertThat(ScopeRules.intentHashV2(21,revision,b,501,true,"KHONG_LOC")).isNotEqualTo(expected);
        assertThat(ScopeRules.intentHashV2(21,revision,b,502,false,"KHONG_LOC")).isNotEqualTo(expected);
        assertThat(ScopeRules.intentHashV2(21,revision,b,501,false,"CN")).isNotEqualTo(expected);
        var old=ScopeRules.create(json.readTree("{\"sourceSemesterId\":\"21\",\"catalogRevision\":\""+revision+"\",\"scope\":{\"mode\":\"all\"}}"));
        var legacy=java.security.MessageDigest.getInstance("SHA-256").digest(("hocbong:create:0.3|21|"+revision+"|all").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThat(ScopeRules.intentHash(old)).isEqualTo(legacy)
            .isNotEqualTo(ScopeRules.intentHashV2(21,revision,new ScopeRules.SelectionV2("all",List.of()),501,false,"KHONG_LOC"));
    }
    String body(String mode,String groups) {return "{\"sourceSemesterId\":\"21\",\"catalogRevision\":\""+revision+"\",\"scope\":{\"mode\":\""+mode+"\",\"groups\":"+groups+"}}";}
    void invalid(String body) {assertThatThrownBy(()->ScopeRules.create(json.readTree(body))).isInstanceOf(RoundFailure.class);}
    private com.fasterxml.jackson.databind.node.ObjectNode configured(){
        var n=json.createObjectNode().put("sourceSemesterId","9007199254740993").put("catalogRevision",revision).put("ruleVersionId","501").put("applyGraduationEligibility",false).put("programTypeFilter","KHONG_LOC");n.putObject("scope").put("mode","all");return n;
    }
    @Test void fullCommandKeepsExplicitChoicesAndBigintIds(){var c=ScopeRules.createV3(configured());assertThat(c.sourceSemesterId()).isEqualTo(9007199254740993L);assertThat(c.ruleVersionId()).isEqualTo(501);assertThat(c.applyGraduationEligibility()).isFalse();assertThat(c.programTypeFilter()).isEqualTo("KHONG_LOC");}
    @ParameterizedTest @ValueSource(strings={"sourceSemesterId","catalogRevision","scope","ruleVersionId","applyGraduationEligibility","programTypeFilter"})
    void missingChoiceOrInputNeverGetsAnImplicitDefault(String key){var n=configured();n.remove(key);assertThatThrownBy(()->ScopeRules.createV3(n)).isInstanceOfSatisfying(RoundFailure.class,e->assertThat(e.field).isEqualTo(key));}
    @ParameterizedTest @ValueSource(strings={"bool-string","filter-case","rule-number","counter","source-on-put"})
    void fullCommandRejectsForgedOrMistypedInputs(String fault){var n=configured();switch(fault){
        case "bool-string"->n.put("applyGraduationEligibility","false");case "filter-case"->n.put("programTypeFilter","cn");case "rule-number"->n.put("ruleVersionId",501);case "counter"->n.put("inputRevision",1);
        case "source-on-put"->{assertThatThrownBy(()->ScopeRules.updateV3(n)).isInstanceOf(RoundFailure.class);return;}
    }assertThatThrownBy(()->ScopeRules.createV3(n)).isInstanceOf(RoundFailure.class);}
}
