package pbl6.ctsv.shcn.baocaokhoa.signing;

import java.util.*;
import org.apache.pdfbox.Loader;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shared.ca.CaPdfPreflight.Box;

public final class BaoCaoKhoaSigningPdf {
    private BaoCaoKhoaSigningPdf() {
    }

    public static int pages(byte[] input) {
        try (var doc = Loader.loadPDF(input)) {
            return doc.getNumberOfPages();
        } catch (java.io.IOException e) {
            throw new CaFailure("PDF_INVALID");
        }
    }

    /** Same rectangle intersection as CaSigningSequence; touching edges are allowed. */
    public static boolean overlap(Box a, Box b) {
        return a.page() == b.page() && a.x() < b.x() + b.width() && b.x() < a.x() + a.width()
                && a.y() < b.y() + b.height() && b.y() < a.y() + a.height();
    }

    public static void verify(byte[] input, byte[] output, String hash, int order) {
        if (output == null || !CaPdfPreflight.sha256(output).equals(hash))
            throw new CaFailure("CA_SIGNED_HASH_MISMATCH");
        if (output.length > CaPdfPreflight.MAX_BYTES)
            throw new CaFailure("PDF_TOO_LARGE");
        if (output.length <= input.length || !Arrays.equals(input, Arrays.copyOf(output, input.length)))
            throw new CaFailure("CA_REVISION_MISMATCH");
        var before = CaPdfSignatureVerifier.verify(input);
        var after = CaPdfSignatureVerifier.verify(output);
        if (before.signatures().size() != order - 1 || order > 1 && !before.cryptoVerified()
                || !after.cryptoVerified() || after.signatures().size() != order
                || !after.signatures().subList(0, order - 1).equals(before.signatures()))
            throw new CaFailure("CA_CRYPTO_NOT_VERIFIED");
    }
}
