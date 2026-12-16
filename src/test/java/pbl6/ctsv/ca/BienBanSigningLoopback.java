package pbl6.ctsv.ca;

import com.fasterxml.jackson.databind.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shared.ca.CaProviderDtos.Certificate;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningGateway;

/** Test-only HTTP double. Uses the real shared HTTP client, token handling and provider DTO parsers. */
public final class BienBanSigningLoopback implements AutoCloseable {
    private final CaHttpStub server=new CaHttpStub();
    public final AtomicInteger uploads=new AtomicInteger(),signs=new AtomicInteger();
    public final PhanCongSigningGateway gateway;
    public BienBanSigningLoopback(byte[] original,byte[] first,byte[] second,List<Certificate> certs,UUID external,UUID category)throws Exception{
        var json=new ObjectMapper();var bytes=List.of(original,first,second);
        server.handler=r->{
            try {
                if(r.path().endsWith("token/"))return CaHttpStub.token();
                if(r.path().equals("/api/v1/certificates/")){
                    var c=certs.get(r.query().contains("officer.e")?0:1);
                    var item=json.createObjectNode().put("id",c.id().toString()).put("user",c.user().toString()).put("user_display",c.userDisplay()).put("serial_number",c.serialNumber()).put("status","active").put("valid_from",c.validFrom().toString()).put("valid_to",c.validTo().toString()).put("is_valid",true).put("has_private_key",true);
                    var page=json.createObjectNode().put("count",1);page.putNull("next");page.putArray("results").add(item);return CaHttpStub.Reply.json(200,page.toString());
                }
                if(r.path().equals("/api/v1/documents/")&&r.method().equals("POST")){
                    uploads.incrementAndGet();return CaHttpStub.Reply.json(201,"{\"success\":true,\"data\":{\"id\":\""+external+"\",\"file_hash\":\""+CaPdfPreflight.sha256(original)+"\",\"category\":\""+category+"\",\"current_version\":1,\"status\":\"draft\",\"is_signed\":false}}");
                }
                if(r.path().equals("/api/v1/signatures/sign/")){
                    var body=json.readTree(r.body());int order=signs.incrementAndGet();
                    if(order>2||!body.path("document_id").asText().equals(external.toString())||body.has("user_signature_id"))return CaHttpStub.Reply.json(400,"{}");
                    var c=certs.get(order-1);var receipt=json.createObjectNode().put("id",UUID.randomUUID().toString()).put("document",external.toString()).put("certificate",c.id().toString()).put("certificate_serial",c.serialNumber()).put("signer_email",body.path("signer_email").asText()).put("signer_name",c.userDisplay()).put("document_hash",CaPdfPreflight.sha256(bytes.get(order-1))).put("signed_pdf_hash",CaPdfPreflight.sha256(bytes.get(order))).put("signed_at","2026-12-14T00:00:00Z").put("status","valid");
                    var root=json.createObjectNode().put("success",true);root.set("data",receipt);return CaHttpStub.Reply.json(201,root.toString());
                }
                if(r.path().endsWith("/view-file/"))return new CaHttpStub.Reply(200,"application/pdf",bytes.get(signs.get()));
                return CaHttpStub.Reply.json(404,"{}");
            }catch(Exception e){return CaHttpStub.Reply.json(500,"{}");}
        };
        var beans=new StaticListableBeanFactory(Map.of("ca",server.client()));gateway=PhanCongSigningGateway.fromProvider(beans.getBeanProvider(CaDutClient.class));
    }
    @Override public void close(){server.close();}
}
