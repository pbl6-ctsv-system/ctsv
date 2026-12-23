package pbl6.ctsv.mghp.service.signing;

import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pbl6.ctsv.shared.ca.CaSignedPdf;
import pbl6.ctsv.shared.ca.CaProviderDtos.Receipt;
import pbl6.ctsv.shared.files.ManagedFiles;

@Component
@ConditionalOnProperty(name = "ctsv.mghp.signing.enabled", havingValue = "true")
public class SigningArtifacts {

    public final ManagedFiles files;

    public SigningArtifacts(ManagedFiles files) {
        this.files = files;
    }

    public ManagedFiles.Info store(UUID operation, long actor, byte[] input, byte[] output, Receipt receipt,
            String name) {
        return store(operation, actor, input, output, receipt, name, () -> {
        });
    }

    public ManagedFiles.Info store(UUID operation, long actor, byte[] input, byte[] output, Receipt receipt,
            String name, Runnable verified) {
        CaSignedPdf.verify(input, output, receipt);
        verified.run();
        return files.store(operation, actor, output, name);
    }

}
