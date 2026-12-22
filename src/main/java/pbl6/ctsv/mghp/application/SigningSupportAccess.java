package pbl6.ctsv.mghp.application;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.mghp.authz.*;

@Component @ConditionalOnProperty(name="ctsv.mghp.signing.enabled",havingValue="true")
class SigningSupportAccess {
 final FoundationAccess foundation;final MghpActors actors;final MghpAuthorization permissions;final AuthAccess auth;
 SigningSupportAccess(FoundationAccess foundation,MghpActors actors,MghpAuthorization permissions,AuthAccess auth){this.foundation=foundation;this.actors=actors;this.permissions=permissions;this.auth=auth;}
 FoundationAccess.Identity require(AuthAccess.Principal principal){
  var i=actors.actor(principal);
  permissions.requirePlatform(i.userId(),"ctsv.signing.support");
  return i;
 }
 /** Only after an Admin confirmation has been durably reserved. Logout does not retract it. */
 FoundationAccess.Identity accepted(AuthAccess.Principal principal){
  auth.requireAcceptedWorkAccess(principal,principal.accountId());var i=foundation.identify(principal,false);
  permissions.requirePlatform(i.userId(),"ctsv.signing.support");return i;
 }
}
