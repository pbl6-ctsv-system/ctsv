package pbl6.ctsv.shcn.phancongtonghop;

import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Consumer;
import pbl6.ctsv.shared.ca.*;

/** Test-only CA DUT protocol server. Uses genuine incremental PDF/CMS signatures; never a runtime mode. */
final class BghCaLoopback implements AutoCloseable {
    static final UUID CERT=UUID.fromString("11111111-1111-4111-8111-111111111111"),USER=UUID.fromString("22222222-2222-4222-8222-222222222222");
    static final String EMAIL="staff.c@dut.udn.vn",NAME="Synthetic vice rector",SERIAL="BGH-TEST-101";
    final ObjectMapper json=new ObjectMapper();
    final AtomicInteger uploads=new AtomicInteger(),signs=new AtomicInteger(),downloads=new AtomicInteger();
    final AtomicReference<Throwable> failure=new AtomicReference<>();
    final Map<UUID,byte[]> originals=new ConcurrentHashMap<>(),outputs=new ConcurrentHashMap<>();
    final HttpServer server;
    final ExecutorService threads=Executors.newCachedThreadPool();
    final Clock clock;
    volatile Consumer<String> before=phase->{};
    BghCaLoopback()throws IOException{this(Clock.systemUTC());}
    BghCaLoopback(Clock clock)throws IOException{
        this.clock=clock;
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);server.setExecutor(threads);server.createContext("/",this::handle);server.start();
    }
    CaDutClient client(){return CaDutClient.forLoopbackStub(URI.create("http://127.0.0.1:"+server.getAddress().getPort()),"synthetic-client","synthetic-secret",Clock.systemUTC(),5000);}
    private void handle(HttpExchange e)throws IOException{
        try{
            String path=e.getRequestURI().getPath();
            if(path.equals("/api/v1/auth/token/")){
                String token=Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"HS256\"}".getBytes(StandardCharsets.UTF_8))+"."+Base64.getUrlEncoder().withoutPadding().encodeToString(("{\"exp\":"+(Instant.now().getEpochSecond()+3600)+"}").getBytes(StandardCharsets.UTF_8))+".synthetic";
                reply(e,200,Map.of("success",true,"data",Map.of("access",token,"refresh","synthetic-refresh")));return;
            }
            if(path.equals("/api/v1/certificates/")){
                if(!e.getRequestURI().getRawQuery().contains("status=active"))throw new AssertionError("CA06 must filter active certificates");
                var c=new LinkedHashMap<String,Object>();c.put("id",CERT);c.put("user",USER);c.put("user_display",NAME);c.put("serial_number",SERIAL);c.put("status","active");c.put("valid_from",clock.instant().minusSeconds(3600).toString());c.put("valid_to",clock.instant().plusSeconds(3600).toString());c.put("is_valid",true);c.put("has_private_key",true);
                var root=json.createObjectNode().put("count",1).putNull("next");root.set("results",json.valueToTree(List.of(c)));reply(e,200,root);return;
            }
            if(path.equals("/api/v1/documents/")&&"POST".equals(e.getRequestMethod())){
                before.accept("upload_intent");byte[] body=e.getRequestBody().readAllBytes();String boundary=e.getRequestHeaders().getFirst("Content-Type").split("boundary=",2)[1];
                byte[] marker="Content-Type: application/pdf\r\n\r\n".getBytes(StandardCharsets.UTF_8),end=("\r\n--"+boundary+"--\r\n").getBytes(StandardCharsets.UTF_8);
                int start=index(body,marker)+marker.length,finish=body.length-end.length;
                if(start<marker.length||finish<=start)throw new AssertionError("Multipart PDF missing");byte[] input=Arrays.copyOfRange(body,start,finish);
                UUID doc=UUID.randomUUID();originals.put(doc,input);uploads.incrementAndGet();reply(e,201,Map.of("success",true,"data",Map.of("id",doc,"file_hash",CaPdfPreflight.sha256(input),"category",BghSigningServiceTest.CATEGORY,"current_version",1,"status","draft","is_signed",false)));return;
            }
            if(path.equals("/api/v1/signatures/sign/")){
                before.accept("sign_intent");var body=json.readTree(e.getRequestBody());
                if(body.has("user_signature_id")||body.has("signature_image_base64")||!CERT.toString().equals(body.path("certificate_id").asText())||!EMAIL.equals(body.path("signer_email").asText())||!NAME.equals(body.path("signer_name").asText()))throw new AssertionError("Wrong signer binding or forbidden template override");
                UUID doc=UUID.fromString(body.path("document_id").asText());byte[] original=originals.get(doc),signed=pbl6.ctsv.ca.CaPdfSignatureVerifierTest.signed(original,101);outputs.put(doc,signed);signs.incrementAndGet();
                var receipt=new LinkedHashMap<String,Object>();receipt.put("id",UUID.randomUUID());receipt.put("document",doc);receipt.put("certificate",CERT);receipt.put("certificate_serial",SERIAL);receipt.put("signer_email",EMAIL);receipt.put("signer_name",NAME);receipt.put("document_hash",CaPdfPreflight.sha256(original));receipt.put("signed_pdf_hash",CaPdfPreflight.sha256(signed));receipt.put("signed_at",Instant.now().toString());receipt.put("status","valid");reply(e,201,Map.of("success",true,"data",receipt));return;
            }
            if(path.endsWith("/view-file/")){
                UUID doc=UUID.fromString(path.split("/")[4]);byte[] bytes=outputs.get(doc);downloads.incrementAndGet();e.getResponseHeaders().set("Content-Type","application/pdf");e.sendResponseHeaders(200,bytes.length);e.getResponseBody().write(bytes);e.close();return;
            }
            reply(e,404,Map.of());
        }catch(Throwable problem){failure.compareAndSet(null,problem);reply(e,500,Map.of());}
    }
    private static int index(byte[] haystack,byte[] needle){outer:for(int i=0;i<=haystack.length-needle.length;i++){for(int j=0;j<needle.length;j++)if(haystack[i+j]!=needle[j])continue outer;return i;}return -1;}
    private void reply(HttpExchange e,int status,Object value)throws IOException{byte[] bytes=json.writeValueAsBytes(value);e.getResponseHeaders().set("Content-Type","application/json");e.sendResponseHeaders(status,bytes.length);e.getResponseBody().write(bytes);e.close();}
    @Override public void close(){server.stop(0);threads.shutdownNow();}
}
