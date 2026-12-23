package pbl6.ctsv.mghp.authz;

import java.time.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.AccessMode;
import pbl6.ctsv.mghp.service.authz.MghpContextualRoleContributor;
import static org.junit.jupiter.api.Assertions.*;


class MghpContextualRoleContributorTest {
 @Test void identityWithoutStudentNeverRunsLifecycleQuery(){var calls=new AtomicInteger();var c=new MghpContextualRoleContributor(()->{calls.incrementAndGet();return new pbl6.ctsv.mghp.dto.authz.Lifecycle(true,true);},Clock.systemUTC());assertTrue(c.findDynamicRoles(new UserIdentity(1,null,4L)).isEmpty());assertEquals(0,calls.get());}
 @Test void activeUpdatesRemainWritableEvenWhenAllOriginalRoundsAreCompleted(){var c=new MghpContextualRoleContributor(()->new pbl6.ctsv.mghp.dto.authz.Lifecycle(true,true),Clock.systemUTC());assertEquals(AccessMode.ACTIVE,c.findDynamicRoles(new UserIdentity(1,9L,null)).getFirst().mode());}
 @Test void publishedHistoryIsReadOnlyAndEmptyModuleIsAbsent(){var history=new MghpContextualRoleContributor(()->new pbl6.ctsv.mghp.dto.authz.Lifecycle(false,true),Clock.systemUTC());assertEquals(AccessMode.HISTORY_ONLY,history.findDynamicRoles(new UserIdentity(1,9L,null)).getFirst().mode());var empty=new MghpContextualRoleContributor(()->new pbl6.ctsv.mghp.dto.authz.Lifecycle(false,false),Clock.systemUTC());assertTrue(empty.findDynamicRoles(new UserIdentity(1,9L,null)).isEmpty());}
 @Test void lifecycleCacheIsSharedAcrossStudentsAndInvalidatedAfterCommit(){var calls=new AtomicInteger();var c=new MghpContextualRoleContributor(()->{calls.incrementAndGet();return new pbl6.ctsv.mghp.dto.authz.Lifecycle(true,false);},Clock.systemUTC());c.findDynamicRoles(new UserIdentity(1,9L,null));c.findDynamicRoles(new UserIdentity(2,10L,null));assertEquals(1,calls.get());c.invalidateAfterCommit();c.findDynamicRoles(new UserIdentity(2,10L,null));assertEquals(2,calls.get());}
}
