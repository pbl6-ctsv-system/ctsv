package pbl6.ctsv.foundation.web;
final class FoundationFailure extends pbl6.ctsv.foundation.api.FoundationAccess.Failure {
 final int status; final String code; final String field;final String authzAction;
 FoundationFailure(int status,String code){this(status,code,"request");}
 FoundationFailure(int status,String code,String field){this(status,code,field,status==401?"RELOGIN":"NONE");}
 private FoundationFailure(int status,String code,String field,String action){super(status,code,field);this.status=status;this.code=code;this.field=field;this.authzAction=action;}
 static FoundationFailure authorization(pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision d){return new FoundationFailure(403,d.errorCode(),"request",d.authzAction());}
 static FoundationFailure invalid(String field){return new FoundationFailure(400,"VALIDATION_ERROR",field);}
}
