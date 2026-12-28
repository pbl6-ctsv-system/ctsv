package pbl6.ctsv.shcn.baocaokhoa.signing;

import java.time.Instant;
import java.util.List;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shared.ca.CaProviderDtos.*;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningGateway;

/** Same selection/binding before HTTP acceptance and immediately before the worker's CA POST. */
final class BaoCaoKhoaSigningCertificates {
    private BaoCaoKhoaSigningCertificates() {
    }

    static CaSignerBinding.Signer resolve(PhanCongSigningGateway ca, String email, Instant now) {
        var certificates = ca.certificates(email);
        var active = certificates.items().stream()
                .filter(c -> "active".equals(c.status()) && c.valid() && c.hasPrivateKey()
                        && c.validFrom() != null && c.validTo() != null && !now.isBefore(c.validFrom())
                        && now.isBefore(c.validTo()))
                .toList();
        if (active.size() != 1)
            throw new CaFailure("CA_CERTIFICATE_SELECTION_REQUIRED");
        var cert = active.getFirst();
        return CaSignerBinding.bind(email, cert.user(), cert.id(), null, certificates,
                new Templates(email, List.of()), now);
    }

    static void distinct(BaoCaoKhoaSigningRepository.StepRow first, CaSignerBinding.Signer next) {
        var previous = new Certificate(first.certificate(), first.caUser(), first.name(), first.serial(),
                "active", null, null, true, true);
        CaSignerBinding.requireDistinct(
                List.of(new CaSignerBinding.Signer(first.email(), first.name(), previous, null), next));
    }
}
