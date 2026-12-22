package pbl6.ctsv.mghp.authz;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;

@Component
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public final class MghpPersonalResourceChecks implements MghpPersonalResources {
    private final MghpOwnershipRepository r;
    private final pbl6.ctsv.mghp.application.MghpFiles files;
    public MghpPersonalResourceChecks(MghpOwnershipRepository r,pbl6.ctsv.mghp.application.MghpFiles files){this.r=r;this.files=files;}
    @Override public ResourceAccess requireOwnership(HttpServletRequest request,UserIdentity actor,HandlerMethod handler) {
        long student=actor.studentId();
        String key=ClassUtils.getUserClass(handler.getBeanType()).getSimpleName()+"."+handler.getMethod().getName();
        return switch(key) {
            case "ApplicationController.detail","ApplicationController.resubmit","ApplicationController.withdraw" -> r.application(id(request,"idHoSo"),student);
            case "ApplicationController.declaration" -> r.submission(id(request,"idHoSo"),id(request,"idPhienBan"),student);
            case "ApplicationController.supplement","ApplicationController.responseContext","ApplicationController.respondSupplement" -> r.supplement(id(request,"idYeuCauBoSung"),student);
            case "ApplicationController.form" -> r.round(positive(request.getParameter("dot_xet_id")));
            case "ApplicationController.markRead" -> r.notification(id(request,"idThongBao"),actor.userId());
            case "MghpController.round" -> r.round(id(request,"idDotXet"));
            case "BenefitController.read" -> r.benefit(id(request,"id"),student);
            case "EvidenceLifecycleController.context" -> r.context(id(request,"context"),student);
            case "EvidenceLifecycleController.duty" -> r.duty(id(request,"duty"),student);
            case "EvidenceLifecycleController.request","EvidenceLifecycleController.respond" -> r.evidenceRequest(id(request,"request"),student);
            case "ReviewContinuationController.history" -> r.application(id(request,"root"),student);
            case "MghpFileController.download" -> {files.requireOwned(id(request,"idTep"),actor);yield new ResourceAccess(false);}
            case "MghpFileController.operation" -> {Object attr=request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);String op=attr instanceof Map<?,?> values?(String)values.get("operation"):null;try{if(op==null||!op.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"))throw invalid();files.requireOperation(java.util.UUID.fromString(op),actor.userId());}catch(IllegalArgumentException e){throw invalid();}yield new ResourceAccess(false);}
            // Collection SQL must still intersect studentId; these operations have no object in the path.
            case "ApplicationController.list","ApplicationController.inbox","ApplicationController.initial",
                 "MghpController.rounds","BenefitController.mine","EvidenceLifecycleController.own",
                 "PortalController.profile","PortalController.results","RoundFilterController.read","MghpFileController.evidence" -> new ResourceAccess(false);
            default -> throw new MghpAuthorization.Failure(403,"PERMISSION_DENIED","NONE");
        };
    }
    private long id(HttpServletRequest request,String name){
        Object attr=request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        return positive(attr instanceof Map<?,?> values ? (String)values.get(name):null);
    }
    private long positive(String value){
        if(value==null||!value.matches("[1-9][0-9]{0,18}"))throw invalid();
        try{return Long.parseLong(value);}catch(NumberFormatException e){throw invalid();}
    }
    private MghpAuthorization.Failure invalid(){return new MghpAuthorization.Failure(400,"VALIDATION_ERROR","NONE");}
}
