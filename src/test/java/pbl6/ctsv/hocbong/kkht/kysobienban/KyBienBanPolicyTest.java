package pbl6.ctsv.hocbong.kkht.kysobienban;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class KyBienBanPolicyTest {
    @Test void finalListProgressRequiresBothSignaturesAndNeverSkipsUncertainFirstStep() {
        assertThat(KyBienBanPolicy.next(List.of("waiting","waiting"))).isEqualTo(1);
        assertThat(KyBienBanPolicy.next(List.of("unknown","waiting"))).isEqualTo(1);
        assertThat(KyBienBanPolicy.next(List.of("completed","waiting"))).isEqualTo(2);
        assertThat(KyBienBanPolicy.next(List.of("completed","completed"))).isZero();
    }
    @Test void trialIdentityIsECEDespiteThreeDifferentBusinessSteps() {
        assertThat(java.util.stream.IntStream.rangeClosed(1,3).mapToObj(KyBienBanPolicy::email)).containsExactly(
            "officer.e@dut.udn.vn","staff.c@dut.udn.vn","officer.e@dut.udn.vn");
        assertThat(KyBienBanPolicy.role(1)).isEqualTo("cv_ctsv");
        assertThat(KyBienBanPolicy.role(2)).isEqualTo("pho_truong_phong");
        assertThat(KyBienBanPolicy.role(3)).isEqualTo("pho_hieu_truong");
    }
    @Test void sameTrialCertificateCanSignFirstAndThirdWithoutMergingTheirSteps() {
        assertThat(KyBienBanPolicy.next(List.of("completed","completed","waiting"))).isEqualTo(3);
        assertThat(KyBienBanPolicy.next(List.of("completed","waiting","waiting"))).isEqualTo(2);
        assertThat(KyBienBanPolicy.next(List.of("completed","completed","completed"))).isZero();
    }
    @Test void failedOrPendingStepDoesNotSkipAhead() {
        for(String state:List.of("waiting","queued","upload_intent","sign_intent","unknown","failed","receipt"))
            assertThat(KyBienBanPolicy.next(List.of("completed",state,"waiting"))).isEqualTo(2);
    }
    @Test void uncertainNetworkIntentIsNeverRetriedAutomatically() {
        assertThat(KyBienBanPolicy.resumable("sign_intent",false)).isFalse();
        assertThat(KyBienBanPolicy.resumable("upload_intent",false)).isFalse();
        assertThat(KyBienBanPolicy.resumable("unknown",false)).isFalse();
        assertThat(KyBienBanPolicy.resumable("receipt",true)).isTrue();
        assertThat(KyBienBanPolicy.resumable("queued",false)).isTrue();
    }
    @Test void invalidStepIsRejected() {
        for(int step:List.of(0,4,-1))assertThatThrownBy(()->KyBienBanPolicy.email(step)).isInstanceOf(IllegalArgumentException.class);
    }
}
