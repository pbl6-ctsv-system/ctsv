package pbl6.ctsv.mghp.testsupport;

import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class QualityDatabaseGuardTest {
    @Test void exactApprovedTargetIsAcceptedWithoutConnectingToSql() {
        assertThatCode(() -> QualityDatabase.validateTarget("ctsv_mghp_quality_test", "DEV2022", true, 160,
                "Vietnamese_100_CI_AS_SC", "ctsv-mghp-quality-20261226")).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings={"ctsv_dev", "master", "ctsv_v118_v119_test_20261222", "ctsv_mghp_quality_test_copy", ""})
    void oldUnapprovedAndProductionTargetsAreRejected(String database) {
        assertThatThrownBy(() -> QualityDatabase.validateTarget(database, "DEV2022", true, 160,
                "Vietnamese_100_CI_AS_SC", QualityDatabase.MARKER)).isInstanceOf(IllegalStateException.class);
    }

    @Test void ownershipInstanceCollationCompatibilityAndMarkerAreAllRequired() {
        assertThatThrownBy(() -> QualityDatabase.validateTarget(QualityDatabase.NAME, "OTHER", true, 160,
                "Vietnamese_100_CI_AS_SC", QualityDatabase.MARKER)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> QualityDatabase.validateTarget(QualityDatabase.NAME, "DEV2022", false, 160,
                "Vietnamese_100_CI_AS_SC", QualityDatabase.MARKER)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> QualityDatabase.validateTarget(QualityDatabase.NAME, "DEV2022", true, 150,
                "Vietnamese_100_CI_AS_SC", QualityDatabase.MARKER)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> QualityDatabase.validateTarget(QualityDatabase.NAME, "DEV2022", true, 160,
                "SQL_Latin1_General_CP1_CI_AS", QualityDatabase.MARKER)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> QualityDatabase.validateTarget(QualityDatabase.NAME, "DEV2022", true, 160,
                "Vietnamese_100_CI_AS_SC", null)).isInstanceOf(IllegalStateException.class);
    }
}
