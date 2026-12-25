package pbl6.ctsv.hocbong.kkht.dotxet;

import org.junit.jupiter.api.Test;

/** Reader fixture compatibility only. Does not close the outstanding T10.3 business cases. */
class FormGuardCompatibilitySqlIT {
    @Test void existingGuardAcceptsFormsSchemaAndPreservesAllStartingHistory() throws Exception {
        if(!Boolean.getBoolean("hocbong.forms.test.enabled"))throw new IllegalStateException("Explicit forms TEST opt-in required");
        try(var db=T103TestDatabase.open()){db.verifyUnchanged();}
    }
}
