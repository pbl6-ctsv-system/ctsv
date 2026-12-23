package pbl6.ctsv.mghp.service.signing;

import java.util.List;
import java.util.UUID;
import pbl6.ctsv.shared.ca.CaFailure;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.ca.CaProviderDtos.CertificateRequest;
import pbl6.ctsv.shared.ca.CaProviderDtos.Certificates;
import pbl6.ctsv.shared.ca.CaProviderDtos.Receipt;
import pbl6.ctsv.shared.ca.CaProviderDtos.Uploaded;

public interface SigningProvider {

    public Certificates certificates(String email);

    public Uploaded upload(CaPdfPreflight.Input input, String title, UUID category);

    public Receipt sign(UUID document, UUID certificate, String email, String name, CaPdfPreflight.Box box);

    public byte[] download(UUID document);

    public default CertificateRequest renewCertificate(String email, String reason) {
        throw new CaFailure("CA_NOT_CONFIGURED");
    }

    public default List<CertificateRequest> certificateRequests(String email, String status) {
        throw new CaFailure("CA_NOT_CONFIGURED");
    }

}
