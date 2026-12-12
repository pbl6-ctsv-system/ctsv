package pbl6.ctsv.hocbong.access;

import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor;

/** No published-result, TT or DH handler exists yet. Do not invent a student area at login. */
@Component
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public final class HocBongContextualRoleContributor implements SubsystemContextualRoleContributor {
    public SubsystemCode subsystem(){return SubsystemCode.HOC_BONG;}
    public List<DynamicRolePresence> findDynamicRoles(UserIdentity identity){return List.of();}
}
