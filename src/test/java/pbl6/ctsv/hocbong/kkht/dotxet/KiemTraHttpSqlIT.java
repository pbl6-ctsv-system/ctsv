package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.*;
import java.io.ByteArrayOutputStream;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.apache.pdfbox.pdmodel.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.web.servlet.*;
import org.springframework.boot.web.servlet.context.AnnotationConfigServletWebServerApplicationContext;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.servlet.server.ServletWebServerFactory;
import org.springframework.context.annotation.*;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.files.*;
import pbl6.ctsv.hocbong.kkht.hoidong.controller.HoiDongController;
import pbl6.ctsv.hocbong.kkht.kiemtra.controller.KiemTraController;
import pbl6.ctsv.hocbong.kkht.kiemtra.dto.KiemTraDtos;
import pbl6.ctsv.hocbong.kkht.kiemtra.service.*;
import pbl6.ctsv.hocbong.web.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real Tomcat/HTTP/JPA/SQL/upload parsing/PDF bytes. L0 identity/grants and Cloudinary are STUB.
 * Retains its own SYN fixture on approved UPGRADE target. No DEV, reset, drop or cleanup. */
class KiemTraHttpSqlIT {
    @Configuration(proxyBeanMethods=false) @EnableWebMvc
    static class HttpApp {
        @Bean ServletWebServerFactory webServer() throws Exception {var f=new TomcatServletWebServerFactory(0);f.setAddress(InetAddress.getByName("127.0.0.1"));return f;}
        @Bean DispatcherServlet dispatcherServlet(){return new DispatcherServlet();}
        @Bean ServletRegistrationBean<DispatcherServlet> dispatcherRegistration(DispatcherServlet servlet){var r=new ServletRegistrationBean<>(servlet,"/");r.setLoadOnStartup(1);return r;}
    }
    final KiemTraRaceSqlIT fixture=new KiemTraRaceSqlIT();
    final ObjectMapper json=new ObjectMapper().findAndRegisterModules();
    final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    String origin;
    HttpResponse<byte[]> request(String path,String token,String method,String media,byte[] body,Map<String,String> headers) throws Exception {
        var r=HttpRequest.newBuilder(URI.create(origin+path)).timeout(Duration.ofSeconds(25)).header("Authorization","Bearer "+token).header("Accept",media);
        headers.forEach(r::header);if(!method.equals("GET"))r.header("Content-Type","application/json");
        return client.send(r.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofByteArray(body)).build(),HttpResponse.BodyHandlers.ofByteArray());
    }
    HttpResponse<byte[]> get(String path,String token) throws Exception {return request(path,token,"GET",KiemTraDtos.MEDIA_TYPE,null,Map.of());}
    HttpResponse<byte[]> post(String path,String token,JsonNode body,String etag,UUID key) throws Exception {return request(path,token,"POST",KiemTraDtos.MEDIA_TYPE,json.writeValueAsBytes(body),Map.of("If-Match",etag,"Idempotency-Key",key.toString()));}
    JsonNode body(HttpResponse<byte[]> response) throws Exception {assertThat(response.statusCode()).as(new String(response.body(),java.nio.charset.StandardCharsets.UTF_8)).isBetween(200,201);return json.readTree(response.body());}

    @Test void fullReviewCycleRealHttpPreservesExactPdfAndReplaysOneConfirmation() throws Exception {
        fixture.setup();
        try {
            var c=fixture.seed();var db=fixture.db();var data=fixture.data;
            var auth=mock(AuthAccess.class);var users=Map.of("cv",c.f().base().actor(),"pp",c.pp(),"pp2",c.pp2(),"pht",new HocBongAccess.Actor(c.pp().userId()+1000000,null,null));
            for(var entry:users.entrySet()) {
                var principal=new AuthAccess.Principal("SYN-HB-T0845-HTTP-"+entry.getKey(),UUID.randomUUID(),0);
                when(auth.verifyAccessToken(entry.getKey())).thenReturn(principal);
                when(db.identities.identify(principal,false)).thenReturn(new FoundationAccess.Identity(entry.getValue().userId(),null,principal));
            }
            for(var actor:List.of(c.pp(),c.pp2()))when(db.roles.findActiveGlobalRole(actor.userId(),"HOC_BONG","pho_truong_phong")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(actor.roleId())));
            var access=new HocBongAccess(db.context.getBean(PlatformTransactionManager.class),db.identities,db.roles,data.data.authz);
            try(var web=new AnnotationConfigServletWebServerApplicationContext()) {
                web.setParent(data.child);
                web.registerBean("reviewHttpAuth",AuthAccess.class,() -> auth);
                web.registerBean("reviewHttpAccess",HocBongAccess.class,() -> access);
                web.registerBean("reviewHttpService",KiemTraService.class,() -> fixture.service);
                web.registerBean("reviewHttpPdf",KiemTraPdfService.class,() -> new KiemTraPdfService(access,fixture.service,auth,TepTestFixture.provider(pbl6.ctsv.shared.files.ManagedFiles.class,data.data.files)));
                web.registerBean("reviewController",KiemTraController.class,() -> new KiemTraController(auth,access,fixture.service,web.getBean(KiemTraPdfService.class),json));
                web.registerBean("reviewCouncilController",HoiDongController.class,() -> new HoiDongController(auth,access,data.service,data.docs,json));
                web.registerBean("reviewFileController",TepHocBongController.class,() -> new TepHocBongController(auth,data.data.fileService));
                web.registerBean("reviewErrors",HocBongErrors.class,HocBongErrors::new);
                web.registerBean("reviewEntry",FilterRegistrationBean.class,() -> {
                    jakarta.servlet.Filter filter=(request,response,chain) -> {
                        var r=(jakarta.servlet.http.HttpServletRequest)request;String h=r.getHeader("Authorization");
                        if(h!=null&&users.containsKey(h.substring(7)))FoundationAuthzRequestContext.bindIdentity(r,new FoundationAuthzPort.UserIdentity(users.get(h.substring(7)).userId(),null,901L));
                        chain.doFilter(request,response);
                    };
                    return new FilterRegistrationBean<>(filter);
                });
                web.register(HttpApp.class);web.refresh();origin="http://127.0.0.1:"+web.getWebServer().getPort();
                String base=HocBongHttp.MANAGEMENT_BASE+"/kkht",exact=base+"/kiem-tra/"+c.review();
                var detail=get(exact,"pp");assertThat(body(detail).path("review").path("state").asText()).isEqualTo("submitted");
                assertThat(get(base+"/kiem-tra","pht").statusCode()).isEqualTo(403);
                assertThat(post(exact+"/xac-nhan","cv",json.createObjectNode(),c.tag(),UUID.randomUUID()).statusCode()).isEqualTo(403);
                var returned=post(exact+"/yeu-cau-sua","pp",json.createObjectNode().put("reason","SYN-HB-T0845 đối chiếu PDF"),c.tag(),UUID.randomUUID());
                assertThat(body(returned).path("review").path("state").asText()).isEqualTo("changes_requested");

                byte[] pdfBytes;try(var document=new PDDocument();var out=new ByteArrayOutputStream()){document.addPage(new PDPage());document.getDocumentInformation().setTitle("SYN-HB-T0845 HTTP-only fixture");document.save(out);pdfBytes=out.toByteArray();}
                var multipart=TepTestFixture.request(pdfBytes,"SYN-HB-T0845.pdf");
                var upload=client.send(HttpRequest.newBuilder(URI.create(origin+HocBongHttp.MANAGEMENT_BASE+"/tep")).timeout(Duration.ofSeconds(25)).header("Authorization","Bearer cv").header("Idempotency-Key",UUID.randomUUID().toString()).header("Content-Type",multipart.getContentType()).POST(HttpRequest.BodyPublishers.ofByteArray(multipart.getContentAsByteArray())).build(),HttpResponse.BodyHandlers.ofByteArray());
                var file=body(upload);
                String council=base+"/dot-xet/"+c.f().round()+"/lan-xet/"+c.run()+"/hoi-dong";
                var councilResponse=request(council,"cv","GET",pbl6.ctsv.hocbong.kkht.hoidong.dto.HoiDongDtos.MEDIA_TYPE,null,Map.of());
                var revision=body(councilResponse).path("current");
                var create=json.createObjectNode();create.put("type","BIEN_BAN_HOI_DONG");create.putObject("scope").put("kind","round");create.put("fileId",file.path("id").asText());create.put("sha256",file.path("sha256").asText());
                var newDocument=request(council+"/phien/"+revision.path("id").asText()+"/tai-lieu","cv","POST",pbl6.ctsv.hocbong.tailieu.dto.TaiLieuDtos.MEDIA_TYPE,json.writeValueAsBytes(create),Map.of("If-Match",councilResponse.headers().firstValue("ETag").orElseThrow(),"Idempotency-Key",UUID.randomUUID().toString()));
                var doc=body(newDocument);var context=get(council+"/kiem-tra","cv");assertThat(body(context).path("canSubmit").asBoolean()).isTrue();
                var command=json.createObjectNode().put("revisionId",revision.path("id").asText()).put("documentId",doc.path("id").asText()).put("documentVersionId",doc.path("version").path("id").asText()).put("documentSha256",file.path("sha256").asText()).put("documentEtag",newDocument.headers().firstValue("ETag").orElseThrow());
                UUID sendKey=UUID.randomUUID();var sent=post(council+"/kiem-tra","cv",command,context.headers().firstValue("ETag").orElseThrow(),sendKey);
                var submitted=body(sent);String review=base+"/kiem-tra/"+submitted.path("review").path("id").asText();
                assertThat(body(get(base+"/kiem-tra/lenh/"+sendKey,"cv")).path("reviewId").asText()).isEqualTo(submitted.path("review").path("id").asText());
                assertThat(body(get(review+"/ket-qua","pp2")).path("totalElements").asInt()).isPositive();
                var content=request(review+"/bien-ban/noi-dung","pp2","GET","application/pdf",null,Map.of());assertThat(content.statusCode()).isEqualTo(200);assertThat(content.body()).containsExactly(pdfBytes);
                data.data.remote.afterDownload=() -> fixture.grants.put(c.pp2().userId(),Set.of());
                try{assertThat(request(review+"/bien-ban/noi-dung","pp2","GET","application/pdf",null,Map.of()).statusCode()).isEqualTo(403);}finally{data.data.remote.afterDownload=() -> {};fixture.grants.put(c.pp2().userId(),Set.of(QuyenHocBong.CONFIRM));}
                UUID confirmKey=UUID.randomUUID();var confirmed=post(review+"/xac-nhan","pp2",json.createObjectNode(),sent.headers().firstValue("ETag").orElseThrow(),confirmKey);
                assertThat(body(confirmed).path("review").path("state").asText()).isEqualTo("confirmed");assertThat(body(confirmed).path("effectivity").path("rowCount").asInt()).isPositive();
                var replay=post(review+"/xac-nhan","pp2",json.createObjectNode(),sent.headers().firstValue("ETag").orElseThrow(),confirmKey);assertThat(body(replay).path("review").path("id")).isEqualTo(body(confirmed).path("review").path("id"));assertThat(replay.headers().firstValue("Idempotency-Replayed")).contains("true");
                assertThat(body(get(exact,"pp")).path("review").path("state").asText()).isEqualTo("changes_requested");
                System.out.println("T0845 HTTP-SQL PASS real Tomcat/JPA/SQL/PDF bytes, return-resubmit-confirm/replay/late revoke; Auth/grants/storage STUB; round="+c.f().round());
            }
        } finally {fixture.close();}
    }
}
