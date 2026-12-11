package pbl6.ctsv.shcn.shared.signing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions.SignerProfile;
import static org.assertj.core.api.Assertions.*;

/** SHCN-P2-02: pure configuration, no CA call or permission grant. */
class PhanCongSigningOptionsStepTest {
    MockEnvironment environment(String mode) {
        return new MockEnvironment().withProperty("ctsv.shcn.signing.enabled","true")
            .withProperty("ctsv.shcn.signing.mode",mode).withProperty("ctsv.shcn.signing.provider-id","1")
            .withProperty("ctsv.shcn.signing.category-id","12345678-1234-1234-1234-123456789abc")
            .withProperty("ctsv.shcn.signing.test-signer-email","legacy@example.invalid");
    }
    @Test void defaultsUseTwoOfficialTestIdentitiesWithoutChangingLegacySingleStep() {
        var options=new PhanCongSigningOptions(environment("TEST"));
        assertThat(options.resolve(null).signerEmail()).isEqualTo("legacy@example.invalid");
        assertThat(options.resolveStep(1,new SignerProfile("Lớp trưởng","real@example.invalid")).signerEmail()).isEqualTo("officer.e@dut.udn.vn");
        assertThat(options.resolveStep(2,null).signerEmail()).isEqualTo("staff.c@dut.udn.vn");
        assertThatCode(options::validateDistinctTestSigners).doesNotThrowAnyException();
    }
    @Test void testOverridesPreserveInternalActorNames() {
        var env=environment("TEST").withProperty("ctsv.shcn.signing.test-first-signer-email","first@example.invalid")
            .withProperty("ctsv.shcn.signing.test-second-signer-email","second@example.invalid");
        var options=new PhanCongSigningOptions(env);
        var plans=options.resolveSteps(new SignerProfile("First actor","ignored@example.invalid"),new SignerProfile("Second actor",null));
        assertThat(plans).extracting(PhanCongSigningOptions.ResolvedPlan::signerEmail).containsExactly("first@example.invalid","second@example.invalid");
        assertThat(plans).extracting(PhanCongSigningOptions.ResolvedPlan::signerDisplayName).containsExactly("First actor","Second actor");
    }
    @Test void productionResolvesEachActualActorAndChecksThePair() {
        var options=new PhanCongSigningOptions(environment("PRODUCTION"));
        var plans=options.resolveSteps(new SignerProfile("First","first@example.invalid"),new SignerProfile("Second","second@example.invalid"));
        assertThat(plans).extracting(PhanCongSigningOptions.ResolvedPlan::signerEmail).containsExactly("first@example.invalid","second@example.invalid");
        assertThatThrownBy(()->options.resolveSteps(new SignerProfile("First","same@example.invalid"),new SignerProfile("Second"," SAME@example.invalid ")))
            .hasMessage("SIGNING_CONFIGURATION_REQUIRED");
    }
    @ParameterizedTest @ValueSource(strings={"same@example.invalid"," SAME@example.invalid "})
    void duplicateTestEmailRejectsTheSequence(String second) {
        var options=new PhanCongSigningOptions(environment("TEST").withProperty("ctsv.shcn.signing.test-first-signer-email","same@example.invalid")
            .withProperty("ctsv.shcn.signing.test-second-signer-email",second));
        assertThatThrownBy(options::validateDistinctTestSigners).isInstanceOfSatisfying(ShcnSigningFailure.class,e->assertThat(e.status()).isEqualTo(503));
        assertThatThrownBy(()->options.resolveStep(1,null)).hasMessage("SIGNING_CONFIGURATION_REQUIRED");
    }
    @ParameterizedTest @ValueSource(ints={0,3,-1})
    void unsupportedStepCannotSilentlyUseASingleSigner(int step) {
        assertThatThrownBy(()->new PhanCongSigningOptions(environment("TEST")).resolveStep(step,null)).hasMessage("SIGNING_CONFIGURATION_REQUIRED");
    }
    @ParameterizedTest @ValueSource(strings={"STUB","","UNKNOWN"})
    void unsupportedRuntimeModeIsRejected(String mode) {
        assertThatThrownBy(()->new PhanCongSigningOptions(environment(mode)).resolveStep(1,null)).hasMessage("SIGNING_CONFIGURATION_REQUIRED");
    }
    @Test void explicitBlankTestIdentityIsNotReplacedWithDefaults() {
        var options=new PhanCongSigningOptions(environment("TEST").withProperty("ctsv.shcn.signing.test-second-signer-email"," "));
        assertThatThrownBy(options::validateDistinctTestSigners).hasMessage("SIGNING_CONFIGURATION_REQUIRED");
    }
    @Test void productionMissingActorAndDisabledSigningFailClosed() {
        assertThatThrownBy(()->new PhanCongSigningOptions(environment("PRODUCTION")).resolveStep(2,null)).hasMessage("SIGNING_CONFIGURATION_REQUIRED");
        assertThatThrownBy(()->new PhanCongSigningOptions(environment("TEST").withProperty("ctsv.shcn.signing.enabled","false")).resolveStep(1,null)).hasMessage("SIGNING_CONFIGURATION_REQUIRED");
    }
}
