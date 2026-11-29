package pbl6.ctsv.hocbong.kkht.round;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Loopback HTTP/Tomcat wire checks only. Auth/Foundation/service/SQL transaction are MOCK;
 * real persistence readback is verified separately in ScopeV2SqlIT. No DEV/JWT/browser claim. */
@SpringBootTest(classes=RoundMultipartHttpTest.Fixture.class,webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties={"server.address=127.0.0.1","server.ssl.enabled=false","ctsv.foundation.enabled=true",
        "ctsv.auth.origins[0]=https://ctsv.example.test","spring.servlet.multipart.resolve-lazily=false"})
@ActiveProfiles("test")
class ScopeReadHttpTest {
    @LocalServerPort int port;
    @Autowired AuthAccess auth;
    @Autowired FoundationAccess identities;
    @Autowired FoundationRoleAccess roles;
    @Autowired PlatformTransactionManager manager;
    @Autowired ScopeService scopes;
    final ObjectMapper json=new ObjectMapper();
    final String revision="A".repeat(43);
    final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    @BeforeEach void fixture() {
        reset(auth,identities,roles,manager,scopes);
        var principal=new AuthAccess.Principal("synthetic",UUID.randomUUID(),0);
        when(auth.verifyAccessToken("synthetic")).thenReturn(principal);
        when(manager.getTransaction(any())).thenAnswer(call->new SimpleTransactionStatus());
        when(identities.identify(principal,true)).thenReturn(new FoundationAccess.Identity(301,null,principal));
        when(roles.findActiveGlobalRole(301,"HOC_BONG","hoc_bong_chuyen_vien")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(74)));
    }
    @Test void catalogUsesProgrammeWireAndRejectsLegacyQueryOverHttp() throws Exception {
        when(scopes.catalog(eq(21L),eq(20L),eq(30L),eq(null),any()))
            .thenReturn(new ScopeDtos.Catalog(3,revision,List.of(new ScopeDtos.Programme("9007199254740993","N","Ngành","30","P","Chương trình","CN","21","2510")),0,20,1));
        var response=get("/kkht/pham-vi-nguon?sourceSemesterId=21&nationalMajorId=20&programId=30",true);
        assertThat(response.statusCode()).isEqualTo(200);assertThat(response.headers().firstValue("Cache-Control")).hasValue("no-store");
        var body=json.readTree(response.body());assertThat(body.path("formatVersion").asInt()).isEqualTo(3);
        assertThat(body.at("/items/0/nationalMajorId").asText()).isEqualTo("9007199254740993");
        assertThat(body.at("/items/0/programName").asText()).isEqualTo("Chương trình");
        assertThat(body.at("/items/0").has("majorId")).isFalse();
        assertThat(body.at("/items/0").has("cohortId")).isFalse();
        assertThat(body.at("/items/0").has("studentCount")).isFalse();
        var invalid=get("/kkht/pham-vi-nguon?sourceSemesterId=21&majorId=20",true);
        assertThat(invalid.statusCode()).isEqualTo(400);assertThat(json.readTree(invalid.body()).path("code").asText()).isEqualTo("VALIDATION_ERROR");
    }
    @Test void savedScopeWireKeepsLegacyAndNewIdsSeparateAndCarriesParentTag() throws Exception {
        for(int format:new int[]{1,2,3}) {
            ScopeDtos.SnapshotGroup group=switch(format) {
                case 1 -> new ScopeDtos.Group("10",null,"20","OLD","Ngành cũ",7);
                case 2 -> new ScopeDtos.GroupV2("10",null,"20","NEW","Ngành quốc gia","30",null,"Chương trình",null,2);
                default -> new ScopeDtos.ProgramGroup("20","NEW","Ngành quốc gia","30",null,"Chương trình","CN","21","2510",2);
            };
            ScopeDtos.SavedScope saved=format==3?
                new ScopeDtos.ProgramVersion(3,"601",1,"all",revision,"B".repeat(43),List.of((ScopeDtos.ProgramGroup)group),"2094-01-01T00:00:00Z","301"):
                new ScopeDtos.Version(format,"601",1,"all",revision,List.of(group),"2094-01-01T00:00:00Z","301");
            when(scopes.scope(1001)).thenReturn(new ScopeDtos.View("1001","\"parent-tag\"",
                saved));
            var response=get("/kkht/dot-xet/1001/pham-vi",true);assertThat(response.statusCode()).isEqualTo(200);
            var body=json.readTree(response.body());assertThat(body.path("roundEtag").asText()).isEqualTo("\"parent-tag\"");
            assertThat(body.at("/scope/formatVersion").asInt()).isEqualTo(format);
            assertThat(body.at("/scope/groups/0").has("majorId")).isEqualTo(format==1);
            assertThat(body.at("/scope/groups/0").has("nationalMajorId")).isEqualTo(format>=2);
            assertThat(body.at("/scope/groups/0").has("cohortId")).isEqualTo(format<3);
            assertThat(body.at("/scope/groups/0/studentCount").asInt()).isEqualTo(format==1?7:2);
            assertThat(body.at("/scope").has("membershipRevision")).isEqualTo(format==3);
            if(format==3) assertThat(body.at("/scope/groups/0/startSemesterCode").asText()).isEqualTo("2510");
        }
    }
    @Test void authenticationAndCapabilityRunBeforeScopeLookupOverHttp() throws Exception {
        assertThat(get("/kkht/dot-xet/1001/pham-vi",false).statusCode()).isEqualTo(401);
        when(roles.findActiveGlobalRole(301,"HOC_BONG","hoc_bong_chuyen_vien")).thenReturn(Optional.empty());
        assertThat(get("/kkht/dot-xet/1001/pham-vi",true).statusCode()).isEqualTo(403);
        verifyNoInteractions(scopes);
    }
    private HttpResponse<String> get(String path,boolean token) throws Exception {
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+RoundController.BASE+path)).timeout(Duration.ofSeconds(10));
        if(token)request.header("Authorization","Bearer synthetic");
        return client.send(request.GET().build(),HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
    }
}
