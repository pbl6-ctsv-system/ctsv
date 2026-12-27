package pbl6.ctsv.mghp.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.mghp.dto.round.RoundSearch;
import pbl6.ctsv.mghp.repository.signing.SigningRepository;
import pbl6.ctsv.mghp.repository.signing.SigningSupportRepository;
import pbl6.ctsv.mghp.service.authz.MghpActors;
import pbl6.ctsv.mghp.service.authz.MghpAuthorization;
import pbl6.ctsv.mghp.service.decision.DecisionReads;
import pbl6.ctsv.mghp.service.signing.*;
import pbl6.ctsv.shared.files.ManagedFiles;

class SigningListProjectionTest {
    @Test
    @SuppressWarnings("unchecked")
    void documentWithoutARequestHasEmptyProgressInsteadOfParsingNullJson() {
        var repository = mock(SigningRepository.class);
        var permissions = mock(MghpAuthorization.class);
        var access = new SigningAccess(mock(FoundationAccess.class), mock(MghpActors.class), permissions,
                repository, mock(AuthAccess.class));
        var hashing = mock(DecisionReads.class);
        var reads = new SigningReads(repository, access, mock(SigningDocuments.class), mock(ManagedFiles.class),
                hashing, mock(SigningSupportRepository.class));
        var row = new LinkedHashMap<String, Object>();
        row.putAll(Map.of("id", "20008", "documentVersionId", "20008", "status", "not_prepared", "canSign", 0,
                "inputFileId", "7", "inputFileName", "minutes.pdf", "inputFileSize", "128", "inputFileHash", "abc"));
        row.put("signingRequestId", null);
        row.put("progressJson", null);
        when(permissions.canManagement(20021L, "mghp.signing.all.read")).thenReturn(true);
        when(repository.visibleRows(20021L, true, true, true, false, null, 0, 20, "all", RoundSearch.ALL))
                .thenReturn(List.of(row));
        when(repository.visibleCount(20021L, true, true, true, false, null, "all", RoundSearch.ALL)).thenReturn(1L);
        when(hashing.hash(any())).thenReturn("digest");

        var result = reads.list(20021L, null, false, 0, 20, "all", RoundSearch.ALL);

        var item = ((List<Map<String, Object>>) result.body().get("items")).getFirst();
        assertThat(item.get("signingRequestId")).isNull();
        assertThat(item.get("status")).isEqualTo("not_prepared");
        assertThat(((JsonNode) item.get("progress")).isArray()).isTrue();
        assertThat(((JsonNode) item.get("progress")).size()).isZero();
        assertThat(item.get("allowedActions")).isEqualTo(List.of());
        // Keep the existing IntakeMapping.wire(Long) representation unchanged.
        assertThat(result.body().get("totalElements")).isEqualTo("1");
    }
}
