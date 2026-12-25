package pbl6.ctsv.shared.ca;

import java.util.Arrays;
import java.util.UUID;
import pbl6.ctsv.shared.ca.CaProviderDtos.DetailedReceipt;
import pbl6.ctsv.shared.ca.CaProviderDtos.Receipt;

/** Shared integrity check for an incremental signature. Does not establish PKI/legal trust. */
public final class CaSignedPdf {
    private CaSignedPdf() {}
    /** Bind the API-09 result to the original request, including on checkpoint replay. */
    public static void verifyReceipt(DetailedReceipt detail, UUID document, UUID certificate, UUID owner,
                                     String serial, String email, String name, CaPdfPreflight.Box box, String inputSha256) {
        var receipt = detail == null ? null : detail.receipt();
        if (receipt == null || receipt.id() == null || receipt.signedAt() == null || !"valid".equals(receipt.status())
                || document == null || !document.equals(receipt.document())
                || certificate == null || !certificate.equals(receipt.certificate())
                || owner == null || !owner.equals(detail.signerId())
                || serial == null || serial.isBlank() || !serial.equals(receipt.certificateSerial())
                || email == null || !email.equalsIgnoreCase(receipt.signerEmail())
                || name == null || name.isBlank() || !name.equals(receipt.signerName())
                || box == null || !box.equals(detail.box())
                || detail.sourceApp() == null || detail.sourceApp().isBlank()
                || inputSha256 == null || !inputSha256.matches("(?i)[0-9a-f]{64}")
                || !inputSha256.equalsIgnoreCase(receipt.documentHash())
                || receipt.signedPdfHash() == null || !receipt.signedPdfHash().matches("(?i)[0-9a-f]{64}"))
            throw new CaFailure("CA_RECEIPT_MISMATCH", 201, true);
    }

    public static void verify(byte[] input,byte[] output,Receipt receipt) {
        if(!CaPdfPreflight.sha256(input).equals(receipt.documentHash())||!CaPdfPreflight.sha256(output).equals(receipt.signedPdfHash()))throw new CaFailure("CA_SIGNED_HASH_MISMATCH");
        if(output.length>CaPdfPreflight.MAX_BYTES)throw new CaFailure("PDF_TOO_LARGE");
        if(output.length<=input.length||!Arrays.equals(input,Arrays.copyOf(output,input.length)))throw new CaFailure("CA_REVISION_MISMATCH");
        var before=CaPdfSignatureVerifier.verify(input);var after=CaPdfSignatureVerifier.verify(output);
        if(!before.signatures().isEmpty()&&!before.cryptoVerified()||!after.cryptoVerified()||after.signatures().size()!=before.signatures().size()+1
            ||!after.signatures().subList(0,before.signatures().size()).equals(before.signatures()))throw new CaFailure("CA_CRYPTO_NOT_VERIFIED");
    }
}
