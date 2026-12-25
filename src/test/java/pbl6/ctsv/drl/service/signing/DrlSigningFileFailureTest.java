package pbl6.ctsv.drl.service.signing;

import org.junit.jupiter.api.Test;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.shared.ca.CaFailure;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.documents.ManagedDocuments.Slot;
import pbl6.ctsv.shared.files.FileProblem;
import pbl6.ctsv.shared.files.ManagedFiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DrlSigningFileFailureTest {
    @Test
    void unavailableDocumentCannotBeAcceptedAsUploadEvidence() {
        var files = mock(ManagedFiles.class);
        when(files.read(11)).thenThrow(new IllegalStateException("FILE_NOT_READY"));
        assertThatThrownBy(() -> DrlSignedOutput.readInput(files, 11))
                .isInstanceOfSatisfying(DrlProblem.class, failure -> {
                    assertThat(failure.status().value()).isEqualTo(409);
                    assertThat(failure.errorCode()).isEqualTo("DRL_SIGNING_INTEGRITY_CONFLICT");
                });
    }

    @Test
    void damagedInputOnRetryIsAnomalous() {
        var failure = mock(FileProblem.class);
        when(failure.getMessage()).thenReturn("FILE_INTEGRITY_FAILED");
        assertThat(DrlSignedOutput.isAnomaly(failure)).isTrue();
    }

    @Test
    void invalidPdfOnRetryIsAnomalous() {
        var slot = new Slot(7, 1, "gvcn", null, 51L, 1, 20d, 20d, 100d, 40d, "prepared");
        byte[] invalid = {1, 2, 3};
        assertThatThrownBy(() -> DrlSignedOutput.checkPdf(invalid, CaPdfPreflight.sha256(invalid), slot))
                .isInstanceOfSatisfying(CaFailure.class, error -> {
                    assertThat(error.code()).isEqualTo("PDF_INVALID");
                    assertThat(DrlSignedOutput.isAnomaly(error)).isTrue();
                });
    }

    @Test
    void unrelatedReadFailuresAreNotMappedToAnIntegrityConflict() {
        var files = mock(ManagedFiles.class);
        var failure = new IllegalStateException("Unavailable");
        when(files.read(11)).thenThrow(failure);
        assertThatThrownBy(() -> DrlSignedOutput.readInput(files, 11)).isSameAs(failure);
        assertThat(DrlSignedOutput.isAnomaly(failure)).isFalse();
    }

    @Test
    void temporaryStorageFailureIsNotAnIntegrityMismatch() {
        assertThat(DrlSignedOutput.isAnomaly(FileProblem.unavailable())).isFalse();
        assertThat(DrlSignedOutput.isAnomaly(new CaFailure("DEPENDENCY_UNAVAILABLE", 503, true))).isFalse();
    }

    @Test
    void invalidCmsOrMismatchedRevisionRequiresInvestigation() {
        assertThat(DrlSignedOutput.isAnomaly(new CaFailure("CA_CRYPTO_NOT_VERIFIED"))).isTrue();
        assertThat(DrlSignedOutput.isAnomaly(new CaFailure("CA_REVISION_MISMATCH"))).isTrue();
        assertThat(DrlSignedOutput.isAnomaly(new CaFailure("CA_SIGNED_HASH_MISMATCH"))).isTrue();
        assertThat(DrlSignedOutput.isAnomaly(new CaFailure("CA_RECEIPT_MISMATCH"))).isTrue();
        assertThat(DrlSignedOutput.isAnomaly(new CaFailure("CA_DOWNLOAD_NOT_PDF"))).isTrue();
    }
}
