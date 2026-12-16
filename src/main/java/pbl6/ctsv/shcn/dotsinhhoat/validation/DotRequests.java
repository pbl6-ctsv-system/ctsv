package pbl6.ctsv.shcn.dotsinhhoat.validation;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.*;
import java.util.*;
import org.springframework.http.*;
import pbl6.ctsv.shcn.dotsinhhoat.dto.DotDtos.*;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;
import static pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure.invalid;

public final class DotRequests {
    private static final Set<String> CONFIG=Set.of("maHocKy","tenDot","tietUuTienDau","tietUuTienCuoi","doiTuongApDung","mauBienBan");
    public static final Set<String> STATES=Set.of("NHAP","CHO_PHO_PHONG_DUYET_KY","BI_TRA_LAI","DA_DUYET_KY","DA_PHAT_HANH");
    private final ObjectMapper json;
    public DotRequests(ObjectMapper json){this.json=json.copy().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);}
    public JsonNode body(HttpServletRequest r){return body(r,new String[0]);}
    public JsonNode body(HttpServletRequest r,String...allowed){
        if(allowed.length==0&&r.getQueryString()!=null)throw invalid("query");query(r,allowed);
        try{var media=r.getContentType()==null?null:MediaType.parseMediaType(r.getContentType());
            if(media==null||!MediaType.APPLICATION_JSON.includes(media)||media.getCharset()!=null&&!StandardCharsets.UTF_8.equals(media.getCharset()))throw new DotFailure(415,"UNSUPPORTED_MEDIA_TYPE");
        }catch(IllegalArgumentException e){throw new DotFailure(415,"UNSUPPORTED_MEDIA_TYPE");}
        if(r.getHeader("Content-Encoding")!=null&&!"identity".equals(r.getHeader("Content-Encoding")))throw new DotFailure(415,"UNSUPPORTED_MEDIA_TYPE");
        try{var bytes=r.getInputStream().readNBytes(1048577);if(bytes.length>1048576)throw new DotFailure(413,"PAYLOAD_TOO_LARGE");return json.readTree(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());}
        catch(java.io.IOException e){throw invalid("body");}
    }
    public void get(HttpServletRequest r,String...allowed){
        query(r,allowed);
        try{if(r.getInputStream().read()!=-1)throw invalid("body");}catch(java.io.IOException e){throw invalid("body");}
    }
    private static void query(HttpServletRequest r,String...allowed){var keys=Set.of(allowed);for(var k:r.getParameterMap().keySet())if(!keys.contains(k)||r.getParameterValues(k).length!=1)throw invalid(k);}
    public CauHinh create(JsonNode n){
        allowed(n,CONFIG);String ky=code(text(n.get("maHocKy"),"maHocKy",32),"maHocKy");
        int a=n.has("tietUuTienDau")?period(n.get("tietUuTienDau"),"tietUuTienDau"):11,b=n.has("tietUuTienCuoi")?period(n.get("tietUuTienCuoi"),"tietUuTienCuoi"):12;
        if(a>b)throw invalid("tietUuTienCuoi");
        return new CauHinh(ky,name(n.get("tenDot")),a,b,audiences(n),n.has("mauBienBan")?new MauRequests().configuration(n.get("mauBienBan")):null);
    }
    public SuaDot update(JsonNode n){
        allowed(n,Set.of("expectedVersion","tenDot","tietUuTienDau","tietUuTienCuoi","doiTuongApDung"));
        var v=version(n.get("expectedVersion"));if(n.size()<2)throw invalid("body");
        Integer a=n.has("tietUuTienDau")?period(n.get("tietUuTienDau"),"tietUuTienDau"):null,b=n.has("tietUuTienCuoi")?period(n.get("tietUuTienCuoi"),"tietUuTienCuoi"):null;
        if(a!=null&&b!=null&&a>b)throw invalid("tietUuTienCuoi");
        return new SuaDot(v,new CauHinh(null,n.has("tenDot")?name(n.get("tenDot")):null,a,b,n.has("doiTuongApDung")?audiences(n):null));
    }
    public byte[] ifMatch(HttpServletRequest r){
        get(r);var headers=Collections.list(r.getHeaders(HttpHeaders.IF_MATCH));
        if(headers.isEmpty())throw new DotFailure(428,"PRECONDITION_REQUIRED");
        if(headers.size()!=1)throw invalid("If-Match");String h=headers.getFirst();
        if(h.length()!=14||h.charAt(0)!='"'||h.charAt(13)!='"')throw invalid("If-Match");
        return version(json.getNodeFactory().textNode(h.substring(1,13)));
    }
    private static String name(JsonNode n){var s=text(n,"tenDot",200);if(s.isBlank()||space(s.charAt(0))||space(s.charAt(s.length()-1)))throw invalid("tenDot");return s;}
    private static int period(JsonNode n,String f){int v=integer(n,f);if(v>16)throw invalid(f);return v;}
    private static void allowed(JsonNode n,Set<String> keys){if(n==null||!n.isObject())throw invalid("body");n.fieldNames().forEachRemaining(k->{if(!keys.contains(k))throw invalid(k);});}
    private List<DoiTuong> audiences(JsonNode n){
        var rows=n.get("doiTuongApDung");if(rows==null||!rows.isArray()||rows.isEmpty()||rows.size()>1000)throw invalid("doiTuongApDung");
        var result=new ArrayList<DoiTuong>();var keys=new HashSet<String>();
        for(int i=0;i<rows.size();i++){
            var r=rows.get(i);String f="doiTuongApDung["+i+"]";
            shape(r,Set.of("loaiDoiTuong","maDoiTuong","hinhThuc","tuNgay","denNgay"),f);
            String type=text(r.get("loaiDoiTuong"),f+".loaiDoiTuong",40),code=code(text(r.get("maDoiTuong"),f+".maDoiTuong",32),f+".maDoiTuong");
            String mode=text(r.get("hinhThuc"),f+".hinhThuc",16);
            if(!Set.of("KHOA_HOC","LOP").contains(type)||!keys.add(type+":"+code))throw invalid(f+".maDoiTuong");
            if(!Set.of("OFFLINE","ONLINE").contains(mode))throw invalid(f+".hinhThuc");
            var from=date(r.get("tuNgay"),f+".tuNgay");var until=date(r.get("denNgay"),f+".denNgay");if(until.isBefore(from))throw invalid(f+".denNgay");
            result.add(new DoiTuong(type,code,mode,from,until));
        }return result;
    }
    public static Query query(String page,String size,String sort,String q,String semester,String faculty,String state){
        int p=number(page,"page",0,Integer.MAX_VALUE,0),s=number(size,"size",1,100,25);long offset=(long)p*s;if(offset>100000)throw invalid("page");
        if(sort!=null&&!Set.of("id:asc","id:desc").contains(sort))throw invalid("sort");
        if(q!=null){unicode(q,"q");if(q.isEmpty()||q.length()>200)throw invalid("q");}
        if(state!=null&&!STATES.contains(state))throw invalid("trangThai");
        return new Query(p,s,(int)offset,"id:desc".equals(sort),q==null?"":q,semester==null?null:code(semester,"maHocKy"),faculty==null?null:code(faculty,"maKhoa"),state);
    }
    private static int number(String s,String f,int min,int max,int defaultValue){if(s==null)return defaultValue;try{if(!s.matches("[0-9]+"))throw invalid(f);long v=Long.parseLong(s);if(v<min||v>max)throw invalid(f);return(int)v;}catch(NumberFormatException e){throw invalid(f);}}
    public static long id(String s){try{if(s==null||!s.matches("[1-9][0-9]{0,18}"))throw invalid("dotId");return Long.parseLong(s);}catch(NumberFormatException e){throw invalid("dotId");}}
    public static String code(String s,String field){unicode(s,field);if(s.isEmpty()||s.length()>32||s.chars().anyMatch(c->space((char)c)))throw invalid(field);return s;}
    private static boolean space(char c){return Character.isWhitespace(c)||Character.isSpaceChar(c);}
    private static void unicode(String s,String field){for(int i=0;i<s.length();i++){char c=s.charAt(i);if(Character.isHighSurrogate(c)){if(++i>=s.length()||!Character.isLowSurrogate(s.charAt(i)))throw invalid(field);}else if(Character.isLowSurrogate(c))throw invalid(field);}}
    private static String text(JsonNode n,String f,int max){if(n==null||!n.isTextual()||n.textValue().isEmpty()||n.textValue().length()>max)throw invalid(f);unicode(n.textValue(),f);return n.textValue();}
    private static void shape(JsonNode n,Set<String> fields,String prefix){if(n==null||!n.isObject())throw invalid(prefix.isEmpty()?"body":prefix);for(var key:fields)if(!n.has(key))throw invalid(prefix.isEmpty()?key:prefix+"."+key);var names=n.fieldNames();while(names.hasNext())if(!fields.contains(names.next()))throw invalid(prefix.isEmpty()?"body":prefix);}
    private static int integer(JsonNode n,String f){if(n==null||!n.isIntegralNumber()||!n.canConvertToInt()||n.intValue()<1||n.intValue()>32767)throw invalid(f);return n.intValue();}
    private static LocalDate date(JsonNode n,String f){String s=text(n,f,10);if(!s.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))throw invalid(f);try{var d=LocalDate.parse(s,DateTimeFormatter.ISO_LOCAL_DATE.withResolverStyle(ResolverStyle.STRICT));if(d.getYear()<1)throw invalid(f);return d;}catch(DateTimeException e){throw invalid(f);}}
    private static byte[] version(JsonNode n){String s=text(n,"expectedVersion",12);try{var bytes=Base64.getDecoder().decode(s);if(bytes.length!=8||!Base64.getEncoder().encodeToString(bytes).equals(s))throw invalid("expectedVersion");return bytes;}catch(IllegalArgumentException e){throw invalid("expectedVersion");}}
}
