package pbl6.ctsv.drl.service.signing;

import java.util.Objects;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.signing.DrlSigningFlowRepository.Step;
import pbl6.ctsv.drl.service.dossier.DrlDossierService;
import pbl6.ctsv.shared.ca.CaFailure;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.documents.ManagedDocuments.Slot;
import pbl6.ctsv.shared.files.FileProblem;
import pbl6.ctsv.shared.files.ManagedFiles;

/** Shared by the original signer and retrySave. No POST operation is needed here. */
record DrlSignedOutput(ManagedFiles files, DrlSigningPort provider) {
    static ManagedFiles.Pdf readInput(ManagedFiles files, long fileId) {
        try {
            return files.read(fileId);
        } catch (IllegalStateException failure) {
            if ("FILE_NOT_READY".equals(failure.getMessage())) throw integrity();
            throw failure;
        }
    }

    static boolean isAnomaly(RuntimeException failure) {
        return failure instanceof IllegalArgumentException || failure instanceof DrlProblem
                || failure instanceof FileProblem file && ("FILE_INTEGRITY_FAILED".equals(file.getMessage())
                        || "KEY_REUSED".equals(file.getMessage()))
                || failure instanceof CaFailure ca && (ca.code().startsWith("PDF_") || switch (ca.code()) {
                    case "CA_CRYPTO_NOT_VERIFIED", "CA_REVISION_MISMATCH", "CA_SIGNED_HASH_MISMATCH",
                            "CA_RECEIPT_MISMATCH", "CA_DOWNLOAD_NOT_PDF" -> true;
                    default -> false;
                });
    }

    ManagedFiles.Info save(Step step, byte[] input, Runnable beforeGet) {
        var request = step.request();
        var receipt = step.receipt();
        provider.verify(request, receipt);
        checkPdf(input, request.inputSha256(), request.slot());
        // The SIGN correlation is durable before any I/O and survives all SAVE retries.
        var operation = request.correlation();
        var committed = files.committed(operation, request.actorId(), receipt.outputSha256());
        byte[] bytes;
        if (committed.isPresent()) {
            var existing = files.operation(DrlDossierService.FILE_SCOPE, operation, request.actorId());
            if (!"ready".equals(existing.state()) || !committed.get().equals(existing.file())) throw integrity();
            bytes = readInput(files, existing.file().id()).bytes();
        } else {
            bytes = provider.download(request, receipt, input, beforeGet);
        }
        checkPdf(bytes, receipt.outputSha256(), request.slot());
        provider.verifyOutput(request, receipt, input, bytes);
        // ManagedFiles reconciles a pending upload by deterministic key, without re-uploading it.
        var output = committed.orElseGet(() ->
                files.store(DrlDossierService.FILE_SCOPE, operation, request.actorId(), bytes, step.name()));
        if (!output.ready() || !Objects.equals(output.owner(), request.actorId())
                || bytes.length != output.size() || !receipt.outputSha256().equals(output.sha256())) throw integrity();
        return output;
    }

    static boolean hasBox(Slot slot) {
        return slot.page() != null && slot.x() != null && slot.y() != null
                && slot.width() != null && slot.height() != null;
    }

    static void checkPdf(byte[] bytes, String expected, Slot slot) {
        if (!hasBox(slot) || bytes == null || !CaPdfPreflight.sha256(bytes).equals(expected)) {
            throw integrity();
        }
        CaPdfPreflight.inspect(bytes, new CaPdfPreflight.Box(slot.page(), slot.x(), slot.y(), slot.width(), slot.height()));
    }

    static DrlProblem integrity() {
        return DrlProblem.conflict("DRL_SIGNING_INTEGRITY_CONFLICT", "Không xác minh được dữ liệu ký.");
    }
}
