package pbl6.ctsv.mghp.config;

import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import pbl6.ctsv.mghp.service.signing.SigningProvider;
import pbl6.ctsv.shared.ca.CaDutClient;
import pbl6.ctsv.shared.ca.CaFailure;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.ca.CaProviderDtos.CertificateRequest;
import pbl6.ctsv.shared.ca.CaProviderDtos.Certificates;
import pbl6.ctsv.shared.ca.CaProviderDtos.Receipt;
import pbl6.ctsv.shared.ca.CaProviderDtos.Uploaded;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "ctsv.mghp.signing.enabled", havingValue = "true")
public class SigningProviderConfiguration {

    @Bean
    @ConditionalOnMissingBean(SigningProvider.class)
    public SigningProvider signingProvider(ObjectProvider<CaDutClient> clients) {
        return new SigningProvider() {
            public CaDutClient client() {
                var c = clients.getIfAvailable();
                if (c == null)
                    throw new CaFailure("CA_NOT_CONFIGURED");
                return c;
            }

            public Certificates certificates(String email) {
                return client().certificates(email);
            }

            public Uploaded upload(CaPdfPreflight.Input in, String title, UUID category) {
                return client().upload(in, title, category);
            }

            public Receipt sign(UUID doc, UUID cert, String email, String name, CaPdfPreflight.Box box) {
                return client().sign(doc, cert, email, name, box);
            }

            public byte[] download(UUID doc) {
                return client().download(doc);
            }

            public CertificateRequest renewCertificate(String email, String reason) {
                return client().renewCertificate(email, reason);
            }

            public List<CertificateRequest> certificateRequests(String email, String status) {
                return client().certificateRequests(email, status);
            }
        };
    }

}
