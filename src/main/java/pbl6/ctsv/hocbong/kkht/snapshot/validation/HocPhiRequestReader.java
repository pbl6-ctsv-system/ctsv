package pbl6.ctsv.hocbong.kkht.snapshot.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.http.MediaType;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.snapshot.dto.DuLieuChuanBiDtos.Lenh;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;

/** Endpoint-local envelope limit; called only after authorization, outside a SQL transaction. */
public final class HocPhiRequestReader {
    private static final int BODY_LIMIT=12*1024*1024,FILE_LIMIT=8*1024*1024;
    private final ObjectMapper json;
    public HocPhiRequestReader(ObjectMapper json){this.json=json.copy().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);}
    public Lenh read(HttpServletRequest request,boolean confirm){
        if(request.getQueryString()!=null)throw HocBongFailure.invalid("query");
        String type=single(request,"Content-Type"),encoding=single(request,"Content-Encoding");
        try{
            var media=type==null?null:MediaType.parseMediaType(type);
            if(media==null||!MediaType.APPLICATION_JSON.equalsTypeAndSubtype(media)||!(media.getParameters().isEmpty()||media.getParameters().size()==1&&StandardCharsets.UTF_8.equals(media.getCharset()))
                    ||encoding!=null&&!"identity".equalsIgnoreCase(encoding))throw new HocBongFailure(415,"UNSUPPORTED_MEDIA_TYPE");
        }catch(IllegalArgumentException e){throw new HocBongFailure(415,"UNSUPPORTED_MEDIA_TYPE");}
        if(request.getContentLengthLong()>BODY_LIMIT)throw new HocBongFailure(413,"PAYLOAD_TOO_LARGE");
        try{
            var bytes=request.getInputStream().readNBytes(BODY_LIMIT+1);if(bytes.length>BODY_LIMIT)throw new HocBongFailure(413,"PAYLOAD_TOO_LARGE");
            var node=json.readTree(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
            if(node==null||!node.isObject())throw HocBongFailure.invalid("body");
            var allowed=confirm?Set.of("academicSnapshotId","file","previewRevision"):Set.of("academicSnapshotId","file","page","size");
            node.fieldNames().forEachRemaining(f->{if(!allowed.contains(f))throw HocBongFailure.invalid(f);});
            if(!node.path("academicSnapshotId").isTextual())throw HocBongFailure.invalid("academicSnapshotId");
            long academic=HocBongRequestValidator.id("academicSnapshotId",node.path("academicSnapshotId").textValue());
            String revision=null;
            if(confirm){if(!node.path("previewRevision").isTextual()||!node.path("previewRevision").textValue().matches("[A-Za-z0-9_-]{43}"))throw HocBongFailure.invalid("previewRevision");revision=node.path("previewRevision").textValue();}
            byte[] file=null;
            if(node.hasNonNull("file")){
                if(!node.path("file").isTextual())throw HocBongFailure.invalid("file");String base64=node.path("file").textValue();
                if(base64.length()>((FILE_LIMIT+2L)/3)*4)throw new HocBongFailure(413,"PAYLOAD_TOO_LARGE","file");
                try{file=Base64.getDecoder().decode(base64);}catch(IllegalArgumentException e){throw HocBongFailure.invalid("file");}
                if(file.length>FILE_LIMIT)throw new HocBongFailure(413,"PAYLOAD_TOO_LARGE","file");if(file.length==0)throw HocBongFailure.invalid("file");
            }
            for(String field:List.of("page","size"))if(node.has(field)&&!node.path(field).isIntegralNumber())throw HocBongFailure.invalid(field);
            var page=HocBongRequestValidator.page(node.has("page")?node.path("page").asText():null,node.has("size")?node.path("size").asText():null);
            return new Lenh(academic,file,revision,page);
        }catch(java.io.IOException e){throw HocBongFailure.invalid("body");}
    }
    private static String single(HttpServletRequest request,String name){var values=request.getHeaders(name);if(!values.hasMoreElements())return null;String value=values.nextElement();if(values.hasMoreElements()||value.contains(","))throw HocBongFailure.invalid(name);return value;}
}
