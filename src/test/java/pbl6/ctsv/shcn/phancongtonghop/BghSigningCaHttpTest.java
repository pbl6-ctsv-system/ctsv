package pbl6.ctsv.shcn.phancongtonghop;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import pbl6.ctsv.shared.ca.CaDutClient;
import pbl6.ctsv.shcn.phancongtonghop.signing.BghSigningWorker;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningGateway;
import static org.assertj.core.api.Assertions.*;

/** Actual loopback HTTP CA client + worker + CMS. SQL/IAM/storage remain mocked, not SQL integration. */
class BghSigningCaHttpTest {
    @Test void workerUsesSharedCaClientWithDurableIntentsAndProviderSigner()throws Exception{
        var fixture=new BghSigningWorkerTest();fixture.setup();
        try(var server=new BghCaLoopback(BghSigningServiceTest.CLOCK);var client=server.client()){
            var factory=new StaticListableBeanFactory();factory.addBean("ca",client);
            server.before=phase->assertThat(fixture.work.get().phase()).isEqualTo(phase);
            var worker=new BghSigningWorker(fixture.f.manager,fixture.auth,fixture.f.identities,pbl6.ctsv.shcn.shared.signing.WorkerIdentityFixture.verified(),fixture.f.ref,fixture.f.roots,fixture.f.repo,
                PhanCongSigningGateway.fromProvider(factory.getBeanProvider(CaDutClient.class)),fixture.f.files,BghSigningServiceTest.CLOCK);
            // Storage double checks its exact output; use the bytes produced by the actual loopback CA.
            org.mockito.Mockito.doAnswer(a->{BghSigningServiceTest.outside();byte[] bytes=a.getArgument(2);assertThat(pbl6.ctsv.shared.ca.CaPdfSignatureVerifier.verify(bytes).cryptoVerified()).isTrue();return new pbl6.ctsv.shared.files.ManagedFiles.Info(91,7L,"signed.pdf",bytes.length,pbl6.ctsv.shared.ca.CaPdfPreflight.sha256(bytes),true);}).when(fixture.f.files).store(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyLong(),org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any());
            assertThat(worker.runRequest(30)).isTrue();assertThat(server.failure.get()).isNull();assertThat(fixture.f.state.get()).isEqualTo("CO_HIEU_LUC");
            assertThat(server.uploads.get()).isEqualTo(1);assertThat(server.signs.get()).isEqualTo(1);assertThat(server.downloads.get()).isEqualTo(1);
        }
    }
}
