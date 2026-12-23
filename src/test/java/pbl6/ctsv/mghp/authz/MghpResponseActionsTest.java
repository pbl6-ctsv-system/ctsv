package pbl6.ctsv.mghp.authz;

import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.mghp.controller.authz.MghpResponseActions;
import static org.junit.jupiter.api.Assertions.*;


class MghpResponseActionsTest {
 @Test void unknownActionIsDeniedWithoutBreakingTheResponse(){assertEquals(List.of(),MghpResponseActions.project(Map.of("allowedActions",List.of("unmapped_future_action")),Set.of()).get("allowedActions"));}
 @Test void permissionCanRemoveButNeverGrantABusinessIneligibleAction(){var body=Map.<String,Object>of("canPublish",false,"canPrepare",true);var result=MghpResponseActions.project(body,Set.of("mghp.decision.publish"));assertEquals(false,result.get("canPublish"));assertEquals(false,result.get("canPrepare"));assertEquals(List.of(),result.get("allowedActions"));}
 @Test void reviewOnlyProjectionRequiresTheCorrespondingPermission(){var body=Map.<String,Object>of("onlineReviewAllowed",true,"evaluationAllowed",true,"withdrawAllowed",false);var result=MghpResponseActions.project(body,Set.of("mghp.record.read"));assertEquals(false,result.get("onlineReviewAllowed"));assertEquals(false,result.get("evaluationAllowed"));assertEquals(List.of(),result.get("allowedActions"));}
 @Test void currentBusinessActionsAreIntersectedWithoutChangingSourceOrHistory(){var history=Map.of("canPublish",true,"sourceHash","a".repeat(64));var body=Map.<String,Object>of("canPublish",true,"history",List.of(history));var projected=MghpResponseActions.project(body,Set.of("mghp.decision.publish"));assertEquals(List.of("publish"),projected.get("allowedActions"));assertEquals(true,body.get("canPublish"));assertFalse(body.containsKey("allowedActions"));assertSame(body.get("history"),projected.get("history"));}
 @Test void precomputedSigningEligibilityIsNeverAddedByPermissionAlone(){assertEquals(List.of(),MghpResponseActions.project(Map.of("allowedActions",List.of()),Set.of("mghp.signing.sign")).get("allowedActions"));assertEquals(List.of(),MghpResponseActions.project(Map.of("allowedActions",List.of("sign")),Set.of()).get("allowedActions"));assertEquals(List.of("sign"),MghpResponseActions.project(Map.of("allowedActions",List.of("sign")),Set.of("mghp.signing.sign")).get("allowedActions"));}
}
