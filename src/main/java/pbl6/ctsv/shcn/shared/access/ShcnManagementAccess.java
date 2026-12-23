package pbl6.ctsv.shcn.shared.access;

import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.SHCN;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason.PERMISSION_DENIED;

/** Live OR across independently granted management operations in SHCN. */
public final class ShcnManagementAccess {
 private final FoundationAuthzPort authz;
 public ShcnManagementAccess(FoundationAuthzPort authz){this.authz=authz;}
 public AuthorizationDecision check(long user,String... permissions){
  var denied=AuthorizationDecision.deny(PERMISSION_DENIED);
  for(String permission:permissions){
   var decision=authz.checkManagement(user,SHCN,permission);
   if(decision.allowed())return decision;
   if(decision.reason()!=PERMISSION_DENIED)denied=decision;
  }
  return denied;
 }
}
