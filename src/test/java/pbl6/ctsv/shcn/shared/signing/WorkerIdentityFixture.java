package pbl6.ctsv.shcn.shared.signing;

import java.util.Optional;
import pbl6.ctsv.foundation.api.SigningIdentityPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;

public final class WorkerIdentityFixture {
    private WorkerIdentityFixture() {}
    public static SigningIdentityPort verified() {
        return (user, account) -> Optional.of(new SigningIdentityPort.SigningIdentity(
                new UserIdentity(user,null,null), account,"Fixture",
                user == 31 ? "officer.e@dut.udn.vn" : "staff.c@dut.udn.vn"));
    }
}
