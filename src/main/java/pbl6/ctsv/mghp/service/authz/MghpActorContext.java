package pbl6.ctsv.mghp.service.authz;

import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;

public interface MghpActorContext {

    UserIdentity identity();

    String area();

}
