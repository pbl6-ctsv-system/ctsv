
import pbl6.ctsv.mghp.repository.authz.MghpOwnershipRepository;
import pbl6.ctsv.mghp.service.authz.MghpAuthorization;


/** Read-only SQL rehearsal over the owner-approved clone; never creates/reset fixtures. */
public final class OwnershipProbe {
 static int checks;
 static void require(boolean condition,String label){if(!condition)throw new IllegalStateException(label);checks++;}
 static void missing(Runnable action){try{action.run();throw new IllegalStateException("IDOR accepted");}catch(pbl6.ctsv.mghp.HandlerException.AuthorizationFailure denied){require(denied.status()==404&&denied.code().equals("RESOURCE_NOT_FOUND"),"Uniform private 404");}}
 public static void main(String[]args)throws Exception{
  var source=UpgradeAuthz.guardedSource();var r=new MghpOwnershipRepository(source);
  require(r.application(30051L,11L).readOnly(),"Published root remains read-only");
  missing(()->r.application(30051L,12L));missing(()->r.application(Long.MAX_VALUE,11L));
  require(r.submission(30051L,30067L,11L).readOnly(),"Exact published submission");
  missing(()->r.submission(30051L,30068L,11L));missing(()->r.submission(30051L,30067L,12L));
  require(!r.context(10008L,11L).readOnly(),"Independent future context survives root completion");
  missing(()->r.context(10008L,12L));
  require(!r.duty(10006L,11L).readOnly(),"Duty uses its own context");missing(()->r.duty(10006L,12L));
  require(!r.evidenceRequest(20021L,18L).readOnly(),"Independent open request");missing(()->r.evidenceRequest(20021L,11L));
  missing(()->r.supplement(20021L,18L)); // Cannot access a post-publication request through initial-intake API.
  require(!r.benefit(10002L,11L).readOnly(),"Own benefit seek");missing(()->r.benefit(10002L,12L));
  require(!r.notification(60126L,2L).readOnly(),"Recipient read receipt");missing(()->r.notification(60126L,Long.MAX_VALUE));
  missing(()->r.round(Long.MAX_VALUE));
  System.out.println("OWNERSHIP_SQL_PASS checks="+checks+" database=ctsv_authz_upgrade_test_20261214 writes=0");
 }
}
