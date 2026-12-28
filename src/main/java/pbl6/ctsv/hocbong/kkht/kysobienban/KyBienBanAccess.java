package pbl6.ctsv.hocbong.kkht.kysobienban;

import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import static pbl6.ctsv.hocbong.kkht.kysobienban.KyBienBanState.*;
import java.util.List;

/** Local permission plus business role and exact dossier. CA emails never participate in authorization. */
public class KyBienBanAccess {
    public record Actor(long user,Long cv,Long pp,Long pht) {
        Long role(int order) { return switch(order){case 1->cv;case 2->pp;case 3->pht;default->null;}; }
    }
    private final KyHoSoPlan plan;
    private final FoundationAccess identities;
    private final FoundationRoleAccess roles;
    private final FoundationAuthzPort authz;
    private final AuthAccess auth;
    private final SigningIdentityPort signing;

    String signingEmail(long user, java.util.UUID account) {
        var identity = signing.lockForSigning(user, account)
                .orElseThrow(() -> new HocBongFailure(409,"SIGNING_STEP_NOT_READY"));
        try {
            return pbl6.ctsv.shared.ca.CaDutClient.email(identity.email());
        } catch (pbl6.ctsv.shared.ca.CaFailure invalid) {
            throw new HocBongFailure(409,"SIGNING_STEP_NOT_READY");
        }
    }
    public KyBienBanAccess(FoundationAccess identities,FoundationRoleAccess roles,FoundationAuthzPort authz,AuthAccess auth,SigningIdentityPort signing) {
        this(identities,roles,authz,auth,signing,KyHoSoPlan.MINUTES);
    }
    public KyBienBanAccess(FoundationAccess identities,FoundationRoleAccess roles,FoundationAuthzPort authz,AuthAccess auth,SigningIdentityPort signing,KyHoSoPlan plan) {
        this.signing=signing;this.plan=plan;this.identities=identities;this.roles=roles;this.authz=authz;this.auth=auth;
    }
    public void online(HocBongAccess.Caller caller) { auth.requireCtsvAccess(caller.principal(),caller.principal().accountId()); }
    public void accepted(AuthAccess.Principal p) { auth.requireAcceptedWorkAccess(p,p.accountId()); }
    public Actor actor(HocBongAccess.Caller caller) {
        var i=identities.identify(caller.principal(),false);
        if(caller.trustedIdentity()!=null&&i.userId()!=caller.trustedIdentity().userId())throw new HocBongFailure(403,"FORBIDDEN");
        var permission=authz.checkManagement(i.userId(),FoundationAuthzPort.SubsystemCode.HOC_BONG,plan.sponsored()?"hocbong.taitro.signing.sign":QuyenHocBong.SIGN);
        if(!permission.allowed())throw HocBongFailure.authorization(permission);
        var a=new Actor(i.userId(),role(i.userId(),1),role(i.userId(),2),role(i.userId(),3));
        if(a.cv()==null&&a.pp()==null&&a.pht()==null)throw new HocBongFailure(403,"FORBIDDEN");return a;
    }
    private Long role(long user,int order) { return roles.findActiveGlobalRole(user,"HOC_BONG",KyBienBanPolicy.role(order)).map(FoundationRoleAccess.ActiveRole::roleId).orElse(null); }
    public boolean visible(Actor a,KyBienBanRepository.Source s,List<Step> steps) {
        return a.cv()!=null&&s.context().sender()==a.user()||a.pp()!=null&&(plan==KyHoSoPlan.SPONSORED_AWARDS||java.util.Objects.equals(s.context().reviewer(),a.user()))
            ||a.pht()!=null&&steps.size()==plan.size&&"completed".equals(steps.get(plan.size-2).phase)&&(steps.get(plan.size-1).actor==null||steps.get(plan.size-1).actor==a.user());
    }
    public void read(Actor a,KyBienBanRepository.Source s,List<Step> steps) { if(!visible(a,s,steps))throw new HocBongFailure(404,"NOT_FOUND"); }
    public boolean signer(Actor a,KyBienBanRepository.Source s,int order) {
        int role=plan.roleOrder(order);return a.role(role)!=null&&switch(role){case 1->s.context().sender()==a.user();case 2->plan==KyHoSoPlan.SPONSORED_AWARDS||java.util.Objects.equals(s.context().reviewer(),a.user());case 3->true;default->false;};
    }
    public void requirePreparer(Actor a,KyBienBanRepository.Source s) { if(a.cv()==null||s.context().sender()!=a.user())throw new HocBongFailure(403,"FORBIDDEN"); }
    public void requireSigner(Actor a,KyBienBanRepository.Source s,int order) { if(!signer(a,s,order))throw new HocBongFailure(403,"FORBIDDEN"); }
}
