package pbl6.ctsv.mghp.application;
import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.mghp.authz.MghpActors;
import pbl6.ctsv.mghp.authz.MghpAuthorization;
import static pbl6.ctsv.mghp.application.SigningEntities.*;

@Component @ConditionalOnProperty(name="ctsv.mghp.signing.enabled",havingValue="true")
class SigningAccess {
 final FoundationAccess access;final MghpActors actors;final MghpAuthorization permissions;final SigningRepository repo;final AuthAccess auth;
 SigningAccess(FoundationAccess access,MghpActors actors,MghpAuthorization permissions,SigningRepository repo,AuthAccess auth){this.access=access;this.actors=actors;this.permissions=permissions;this.repo=repo;this.auth=auth;}
 FoundationAccess.Identity actor(AuthAccess.Principal p){return actors.management(p);}
 /** Only worker dispatch after SQL has durably recorded the actor's explicit consent. */
 FoundationAccess.Identity acceptedActor(AuthAccess.Principal p){auth.requireAcceptedWorkAccess(p,p.accountId());return access.identify(p,false);}
 static String stepPermission(String stepRole){return switch(stepRole){case "chuyen_vien"->"mghp.signing.minutes.sign";case "pho_phong"->"mghp.signing.decision.sign";case "pho_hieu_truong"->"mghp.signing.final.sign";default->throw new IllegalArgumentException("Unknown signing step");};}
 boolean canSignStep(long user,String stepRole){return permissions.canManagement(user,"mghp.signing.sign")&&permissions.canManagement(user,stepPermission(stepRole));}
 void require(long user,String stepRole){permissions.requireManagement(user,"mghp.signing.sign");permissions.requireManagement(user,stepPermission(stepRole));}
 FoundationAccess.Identity specialist(AuthAccess.Principal p){var i=actor(p);permissions.requireManagement(i.userId(),"mghp.signing.prepare");return i;}
 boolean readable(long user,long documentVersion){
  if(!permissions.canManagement(user,"mghp.signing.read"))return false;
  if(!repo.mghpVersion(documentVersion))return false;
  if(permissions.canManagement(user,"mghp.signing.all.read"))return true;
  var request=repo.request(documentVersion);
  if(request!=null&&repo.steps(request.id).stream().anyMatch(s->Objects.equals(s.userId,user)))return true;
  var link=repo.link(documentVersion);
  if(link.minutesId==null||request==null||!"completed".equals(request.state))return false;
  return repo.ppReadsMinutes(user,link.minutesId);
 }
 void requireRead(long user,long version){if(!readable(user,version))throw IntakeProblem.missing();}
}
