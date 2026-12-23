package pbl6.ctsv.drl.service.signing;

import java.util.UUID;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.signing.DrlSigningFlowRepository.Step;
import pbl6.ctsv.drl.service.dossier.DrlDossierService;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.documents.ManagedDocuments.Slot;
import pbl6.ctsv.shared.files.ManagedFiles;

/** Shared by the original signer and retrySave. No POST operation is needed here. */
record DrlSignedOutput(ManagedFiles files, DrlSigningPort provider) {
    ManagedFiles.Info save(Step step, byte[] input) {
        var request = step.request();
        var receipt = step.receipt();
        provider.verify(request, receipt);
        checkPdf(input, request.inputSha256(), request.slot());
        var bytes = provider.download(request, receipt, input);
        checkPdf(bytes, receipt.outputSha256(), request.slot());
        var output = files.store(DrlDossierService.FILE_SCOPE, UUID.randomUUID(), request.actorId(), bytes, step.name());
        if (!output.ready() || !receipt.outputSha256().equals(output.sha256())) throw integrity();
        return output;
    }

    static void checkPdf(byte[] bytes, String expected, Slot slot) {
        if (bytes == null || !CaPdfPreflight.sha256(bytes).equals(expected)) throw integrity();
        CaPdfPreflight.inspect(bytes, new CaPdfPreflight.Box(slot.page(), slot.x(), slot.y(), slot.width(), slot.height()));
    }

    static DrlProblem integrity() {
        return DrlProblem.conflict("DRL_SIGNING_INTEGRITY_CONFLICT", "Không xác minh được dữ liệu ký.");
    }
}
