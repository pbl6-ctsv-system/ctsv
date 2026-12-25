package pbl6.ctsv.hocbong.sponsorship.application;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import static pbl6.ctsv.hocbong.sponsorship.application.ApplicationDtos.*;

public final class ApplicationRules {
    public static void only(JsonNode n,String... keys){
        if(n==null||!n.isObject())throw HocBongFailure.invalid("body");var allowed=Set.of(keys);
        n.fieldNames().forEachRemaining(k->{if(!allowed.contains(k))throw HocBongFailure.invalid(k);});
    }
    private static String text(JsonNode n,String field,int max){if(n==null||!n.isTextual()||n.textValue().isBlank()||n.textValue().length()>max||n.textValue().contains("\0"))throw HocBongFailure.invalid(field);return n.textValue();}
    public static Submit submit(JsonNode n){
        only(n,"formId","answers","files");long form=HocBongRequestValidator.id("formId",text(n.get("formId"),"formId",19));
        if(!n.path("answers").isObject()||!n.path("files").isArray()||n.get("files").size()>250)throw HocBongFailure.invalid("answers");
        var files=new ArrayList<FileInput>();var seen=new HashSet<Long>();
        for(var f:n.get("files")){
            only(f,"fieldCode","fileId","sha256");String code=text(f.get("fieldCode"),"fieldCode",64),hash=text(f.get("sha256"),"sha256",64);
            long id=HocBongRequestValidator.id("fileId",text(f.get("fileId"),"fileId",19));
            if(!code.matches("[a-z][a-z0-9_]{0,63}")||!hash.matches("[0-9a-f]{64}")||!seen.add(id))throw HocBongFailure.invalid("files");
            files.add(new FileInput(code,id,hash));
        }
        return new Submit(form,n.get("answers").deepCopy(),List.copyOf(files));
    }
    public static String reason(JsonNode n){only(n,"reason");String v=text(n.get("reason"),"reason",2000).trim();if(v.isEmpty())throw HocBongFailure.invalid("reason");return v;}
    /** Compare exactly the FILE answers against actual links, including missing/extra fields. */
    public static void fileAnswers(JsonNode definition,Submit c){
        var expected=new HashSet<String>();
        for(var f:definition.path("fields"))if("FILE".equals(f.path("type").asText())){
            var answer=c.answers().get(f.path("code").asText());
            if(answer!=null&&answer.isArray())for(var id:answer)if(!expected.add(f.path("code").asText()+":"+id.asText()))throw HocBongFailure.invalid("files");
        }
        var actual=new HashSet<String>();c.files().forEach(f->actual.add(f.fieldCode()+":"+f.fileId()));
        if(!expected.equals(actual))throw HocBongFailure.invalid("files");
    }
    private ApplicationRules() {}
}
