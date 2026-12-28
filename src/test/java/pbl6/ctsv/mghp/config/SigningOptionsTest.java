package pbl6.ctsv.mghp.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import pbl6.ctsv.mghp.repository.signing.SigningRepository;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class SigningOptionsTest {
    @Test void usesCurrentAccountAndRejectsMissingOrDuplicateIdentity() {
        var repo = mock(SigningRepository.class);
        var env = new MockEnvironment().withProperty("ctsv.mghp.signing.mode","TEST")
                .withProperty("ctsv.mghp.signing.category-id",java.util.UUID.randomUUID().toString())
                .withProperty("ctsv.mghp.signing.provider-id","1");
        for (String key : java.util.List.of("minutes-first","last")) {
            env.setProperty("ctsv.mghp.signing."+key+".user-id", key.equals("last") ? "2" : "1");
            env.setProperty("ctsv.mghp.signing."+key+".authority-reference","fixture");
        }
        var options = new SigningOptions(env,repo);
        when(repo.signerEmail(1)).thenReturn("a@example.test");
        when(repo.signerEmail(2)).thenReturn("b@example.test");
        assertThat(options.plan(true).signers()).extracting(SigningOptions.Signer::email)
                .containsExactly("a@example.test","b@example.test");
        when(repo.signerEmail(2)).thenReturn("a@example.test");
        assertThatThrownBy(() -> options.plan(true)).isInstanceOf(pbl6.ctsv.mghp.HandlerException.IntakeProblem.class);
        when(repo.signerEmail(2)).thenReturn(null);
        assertThatThrownBy(() -> options.plan(true)).isInstanceOf(pbl6.ctsv.mghp.HandlerException.IntakeProblem.class);
    }
}
