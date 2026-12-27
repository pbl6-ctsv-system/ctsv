package pbl6.ctsv.mghp.configuration;

import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import pbl6.ctsv.mghp.HandlerException.ConfigFailure;
import pbl6.ctsv.mghp.testsupport.QualityPolicyFixture;
import pbl6.ctsv.mghp.validator.policy.PolicyRules;
import pbl6.ctsv.mghp.validator.intake.ConfigRules;

class PolicyBoundaryPartitionsTest {
    @ParameterizedTest
    @ValueSource(strings={"M1","M2","M3","M4","M5","M6","M7","M8","M9"})
    void approvedProfileHasACompleteIndependentRequiredPaperList(String profile) {
        var policy = QualityPolicyFixture.policy(profile);
        assertThatCode(() -> PolicyRules.confirm(policy, profile)).doesNotThrowAnyException();
        assertThat(policy.path("documentGroups")).allSatisfy(group -> {
            assertThat(group.path("minimumRequired").asInt()).isEqualTo(1);
            assertThat(group.path("documents").size()).isEqualTo(1);
        });
    }

    @ParameterizedTest
    @ValueSource(strings={"0","0.000000001","0.25","0.5","0.7","0.999999999","1","1.000000000"})
    void decimalRateInsideTheInclusiveDomainIsAccepted(String rate) {
        assertThatCode(() -> PolicyRules.validate(QualityPolicyFixture.policy("M2").put("rate", rate)))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings={"-0.000000001","1.000000001","0.0000000001","50","1e0","NaN",""," 0.5",".5"})
    void rateOutsideItsDomainHasTheCorrectFieldAndError(String rate) {
        assertThatThrownBy(() -> PolicyRules.validate(QualityPolicyFixture.policy("M2").put("rate", rate)))
                .isInstanceOfSatisfying(ConfigFailure.class, error -> {
                    assertThat(error.status).isEqualTo(400);
                    assertThat(error.code).isEqualTo("VALIDATION_ERROR");
                    assertThat(error.field).isEqualTo("rate");
                });
    }

    @ParameterizedTest
    @ValueSource(strings={"0","-1","01","9223372036854775808","1.0","1e3",""," "})
    void invalidIdentifiersAreRejectedBeforeAnyPersistence(String value) {
        assertThatThrownBy(() -> ConfigRules.id(value)).isInstanceOfSatisfying(ConfigFailure.class,
                error -> assertThat(error.field).isEqualTo("id"));
    }

    @ParameterizedTest
    @ValueSource(strings={"1","9223372036854775807"})
    void identifierEndpointsRemainSupported(String value) {
        assertThat(ConfigRules.id(value)).isEqualTo(Long.parseLong(value));
    }
}
