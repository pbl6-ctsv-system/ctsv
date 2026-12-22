package pbl6.ctsv.hocbong.kkht.kysobienban;

import java.util.List;
import com.fasterxml.jackson.databind.JsonNode;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.shared.ca.CaPdfPreflight;

public final class KyBienBanDtos {
    public static final String MEDIA="application/vnd.ctsv.hocbong.minutes-signing-1+json";
    public record File(String id,String fileName,String sha256) {}
    public record Step(int order,String role,String email,String state,String actorId,String signedAt,File output,CaPdfPreflight.Box geometry,String errorCode) {}
    public record Detail(String reviewId,String roundId,String runId,String roundName,String requestId,String mode,String state,
                         String etag,int currentStep,boolean canPrepare,boolean canSign,boolean canRecover,boolean configured,
                         File original,File input,List<Step> steps) {}
    public record Item(String reviewId,String roundId,String runId,String roundName,String state,int currentStep) {}
    public record Page(List<Item> items,int page,int size,long totalElements) {}
    public record Command(CaPdfPreflight.Box geometry) {}
    public record Saved(Detail detail,boolean replayed) {}
    public record Receipt(String requestId,String reviewId,int order) {}
    public static void empty(JsonNode body) { shape(body,List.of()); }
    public static Command command(JsonNode body) {
        shape(body,List.of("geometry","confirmReviewed"));
        if(!body.path("confirmReviewed").isBoolean()||!body.path("confirmReviewed").booleanValue())throw HocBongFailure.invalid("confirmReviewed");
        var g=body.path("geometry");shape(g,List.of("page","x","y","width","height"));
        if(!g.path("page").isIntegralNumber()||!g.path("page").canConvertToInt()||g.path("page").intValue()<1)throw HocBongFailure.invalid("geometry.page");
        for(String key:List.of("x","y","width","height"))if(!g.path(key).isNumber()||!Double.isFinite(g.path(key).doubleValue())||g.path(key).doubleValue()<0)throw HocBongFailure.invalid("geometry."+key);
        if(g.path("width").doubleValue()<=0||g.path("height").doubleValue()<=0)throw HocBongFailure.invalid("geometry");
        return new Command(new CaPdfPreflight.Box(g.path("page").intValue(),g.path("x").doubleValue(),g.path("y").doubleValue(),g.path("width").doubleValue(),g.path("height").doubleValue()));
    }
    private static void shape(JsonNode n,List<String> keys) {
        if(n==null||!n.isObject()||n.size()!=keys.size()||keys.stream().anyMatch(k->!n.has(k)))throw HocBongFailure.invalid("body");
    }
    private KyBienBanDtos() {}
}
