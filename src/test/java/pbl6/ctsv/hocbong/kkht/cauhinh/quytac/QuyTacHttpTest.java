package pbl6.ctsv.hocbong.kkht.cauhinh.quytac;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.controller.QuyTacController;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.dto.QuyTacDtos;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.service.QuyTacService;
import pbl6.ctsv.hocbong.web.HocBongErrors;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real loopback Tomcat/HTTP/strict parser/controller. Auth, TX and service are MOCK.
 * SQL/JPA/cacQuyTac/transaction evidence lives in QuyTacQuyetDinhSqlIT, not this transport test. */
@SpringBootTest(classes=QuyTacHttpTest.Fixture.class,webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties={"server.address=127.0.0.1","server.ssl.enabled=false","ctsv.foundation.enabled=true","ctsv.auth.origins[0]=https://ctsv.example.test"})
@ActiveProfiles("test")
class QuyTacHttpTest {
    @TestComponent @Configuration(proxyBeanMethods=false)
    @EnableAutoConfiguration(exclude={DataSourceAutoConfiguration.class,HibernateJpaAutoConfiguration.class,FlywayAutoConfiguration.class})
    @Import({QuyTacController.class,HocBongErrors.class,HocBongErrors.MethodErrors.class})
    static class Fixture {
        @Bean AuthAccess auth(){return mock(AuthAccess.class);}
        @Bean FoundationAccess identities(){return mock(FoundationAccess.class);}
        @Bean FoundationRoleAccess roles(){return mock(FoundationRoleAccess.class);}
        @Bean PlatformTransactionManager manager(){return mock(PlatformTransactionManager.class);}
        @Bean QuyTacService service(){return mock(QuyTacService.class);}
        @Bean HocBongAccess access(PlatformTransactionManager manager,FoundationAccess identities,FoundationRoleAccess roles){return new HocBongAccess(manager,identities,roles,pbl6.ctsv.hocbong.access.HocBongAuthzFixture.fromMockedGrant(roles));}
    }
    @LocalServerPort int port;@Autowired AuthAccess auth;@Autowired FoundationAccess identities;@Autowired FoundationRoleAccess roles;@Autowired PlatformTransactionManager manager;@Autowired QuyTacService service;
    final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();QuyTacDtos.DetailV2 detail;
    @BeforeEach void setup(){
        reset(auth,identities,roles,manager,service);var principal=new AuthAccess.Principal("synthetic",UUID.randomUUID(),0);
        when(auth.verifyAccessToken("synthetic")).thenReturn(principal);when(manager.getTransaction(any())).thenAnswer(c->new SimpleTransactionStatus());
        when(identities.identify(principal,false)).thenReturn(new FoundationAccess.Identity(301,null,principal));when(roles.findActiveGlobalRole(301,"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(401)));
        var c=QuyTacFixtures.commandV2();detail=new QuyTacDtos.DetailV2("9007199254740993",15,2,c.decisionNumber(),c.legalBasis(),c.effectiveFrom().toString(),null,null,c.conditions(),c.levels(),"draft",null,true,null,QuyTacDtos.calculation());
    }
    @Test void createSerializesFormat2CalculationWithoutLegacyFieldsOverTcp() throws Exception {
        when(service.tao(any(),any())).thenReturn(new QuyTacDtos.View(detail,"\"created\""));
        var r=request("POST","",QuyTacFixtures.bodyV2().toString(),null,true);assertThat(r.statusCode()).isEqualTo(201);
        assertThat(r.headers().firstValue("Location")).hasValue(QuyTacController.BASE+"/9007199254740993");assertThat(r.headers().firstValue("ETag")).hasValue("\"created\"");
        var n=QuyTacFixtures.JSON.readTree(r.body());assertThat(n.path("formatVersion").asInt()).isEqualTo(2);assertThat(n.at("/calculation/tuitionBasis").asText()).isEqualTo("ACTUAL_PAID_TUITION");assertThat(n.has("tiePolicy")).isFalse();assertThat(n.has("lastSlot")).isFalse();
    }
    @Test void defaultListAndPutUseApprovedFilterStrongTagAndRepresentationOverTcp() throws Exception {
        when(service.list(eq(2),any())).thenReturn(new QuyTacDtos.Page(List.of(detail),0,20,1));when(service.capNhat(eq(9007199254740993L),any(),eq("\"old\""),any())).thenReturn(new QuyTacDtos.View(detail,"\"new\""));
        var list=request("GET","",null,null,true);assertThat(list.statusCode()).isEqualTo(200);assertThat(QuyTacFixtures.JSON.readTree(list.body()).at("/items/0/id").asText()).isEqualTo("9007199254740993");
        var put=request("PUT","/9007199254740993",QuyTacFixtures.bodyV2().toString(),"\"old\"",true);assertThat(put.statusCode()).isEqualTo(200);assertThat(put.headers().firstValue("ETag")).hasValue("\"new\"");
        var invalid=request("POST","",QuyTacFixtures.body().toString(),null,true);assertThat(invalid.statusCode()).isEqualTo(400);verify(service,never()).tao(any(),any());
    }
    @Test void authenticationCapabilityAndValidationRemainDistinctOverTcp() throws Exception {
        assertThat(request("GET","",null,null,false).statusCode()).isEqualTo(401);
        when(roles.findActiveGlobalRole(301,"HOC_BONG","cv_ctsv")).thenReturn(Optional.empty());assertThat(request("POST","",QuyTacFixtures.bodyV2().toString(),null,true).statusCode()).isEqualTo(403);verifyNoInteractions(service);
    }
    private HttpResponse<String> request(String method,String suffix,String body,String tag,boolean token) throws Exception {
        var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+QuyTacController.BASE+suffix)).timeout(Duration.ofSeconds(10));
        b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body));if(body!=null)b.header("Content-Type","application/json");if(token)b.header("Authorization","Bearer synthetic");if(tag!=null)b.header("If-Match",tag);
        return client.send(b.build(),HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
    }
}
