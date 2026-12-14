package pbl6.ctsv.shcn.shared.signing;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions.SignerProfile;
import static org.assertj.core.api.Assertions.*;

/** Pure configuration tests. No CA, network or database calls. */
class PhanCongSigningOptionsTest {
    MockEnvironment environment(String mode) {
        return new MockEnvironment().withProperty("ctsv.shcn.signing.enabled","true")
            .withProperty("ctsv.shcn.signing.mode",mode).withProperty("ctsv.shcn.signing.provider-id","1")
            .withProperty("ctsv.shcn.signing.category-id","12345678-1234-1234-1234-123456789abc")
            .withProperty("ctsv.shcn.signing.test-signer-email","test@example.invalid");
    }
    @Test void disabledSigningRequiresConfiguration() {
        assertThatThrownBy(()->new PhanCongSigningOptions(new MockEnvironment()).resolve(null)).hasMessage("SIGNING_CONFIGURATION_REQUIRED");
    }
    @Test void onlyRealCaModesAreAccepted() {
        assertThatThrownBy(()->new PhanCongSigningOptions(environment("STUB")).resolve(null)).hasMessage("SIGNING_CONFIGURATION_REQUIRED");
    }
    @Test void testModeUsesConfiguredCertificateWithoutChangingActorName() {
        var plan=new PhanCongSigningOptions(environment("TEST")).resolve(new SignerProfile("Synthetic signer","actual@example.invalid"));
        assertThat(plan.signerEmail()).isEqualTo("test@example.invalid");assertThat(plan.signerDisplayName()).isEqualTo("Synthetic signer");
    }
    @Test void productionUsesTheActualSigner() {
        var plan=new PhanCongSigningOptions(environment("PRODUCTION")).resolve(new SignerProfile("Synthetic signer","actual@example.invalid"));
        assertThat(plan.signerEmail()).isEqualTo("actual@example.invalid");
    }
    @Test void productionWithoutProfileIsUnavailable() {
        assertThatThrownBy(()->new PhanCongSigningOptions(environment("PRODUCTION")).resolve(null)).hasMessage("SIGNING_CONFIGURATION_REQUIRED");
    }
    @Test void missingEmailOnExistingProfileRequiresConfigurationOnlyInProduction() {
        var signer = new SignerProfile("Synthetic signer", null);
        assertThatThrownBy(() -> new PhanCongSigningOptions(environment("PRODUCTION")).resolve(signer))
                .hasMessage("SIGNING_CONFIGURATION_REQUIRED");
        assertThat(new PhanCongSigningOptions(environment("TEST")).resolve(signer).signerEmail())
                .isEqualTo("test@example.invalid");
    }
    @Test void invalidProviderIsUnavailable() {
        assertThatThrownBy(()->new PhanCongSigningOptions(environment("TEST").withProperty("ctsv.shcn.signing.provider-id","0")).resolve(null)).hasMessage("SIGNING_CONFIGURATION_REQUIRED");
    }
    @Test void preparationSupportsBothRealCaModesWithoutBindingAnUnknownSigner() {
        for(String mode:java.util.List.of("TEST","PRODUCTION"))assertThat(new PhanCongSigningOptions(environment(mode)).resolvePreparation().mode()).isEqualTo(mode);
    }
    @Test void preparationRejectsDisabledOrUnsupportedMode() {
        assertThatThrownBy(()->new PhanCongSigningOptions(new MockEnvironment()).resolvePreparation()).hasMessage("SIGNING_CONFIGURATION_REQUIRED");
        assertThatThrownBy(()->new PhanCongSigningOptions(environment("STUB")).resolvePreparation()).hasMessage("SIGNING_CONFIGURATION_REQUIRED");
    }
    @Test void preparationRequiresProviderAndCategory() {
        assertThatThrownBy(()->new PhanCongSigningOptions(environment("TEST").withProperty("ctsv.shcn.signing.provider-id","0")).resolvePreparation()).hasMessage("SIGNING_CONFIGURATION_REQUIRED");
        assertThatThrownBy(()->new PhanCongSigningOptions(environment("TEST").withProperty("ctsv.shcn.signing.category-id","invalid")).resolvePreparation()).hasMessage("SIGNING_CONFIGURATION_REQUIRED");
    }
}
