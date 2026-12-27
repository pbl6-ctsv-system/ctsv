package pbl6.ctsv.mghp.configuration;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.mghp.HandlerException.ConfigFailure;
import pbl6.ctsv.mghp.dto.policy.ConfigurationView;
import pbl6.ctsv.mghp.entity.policy.PolicyCatalogVersion;
import pbl6.ctsv.mghp.repository.configuration.ConfigurationRepository;
import pbl6.ctsv.mghp.repository.configuration.PolicyCatalogRepository;
import pbl6.ctsv.mghp.service.policy.PolicyCatalogService;

class PolicyCatalogDeletionTest {
    private final ConfigurationRepository repository = mock(ConfigurationRepository.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-26T00:00:00Z"), ZoneOffset.UTC);

    private PolicyCatalogService service() {
        var service = spy(new PolicyCatalogService(repository, new ObjectMapper(), clock));
        doReturn(new ConfigurationView(Map.of("id", "41"), "\"fresh\"" )).when(service).root(41);
        return service;
    }

    @Test void referencedPolicyCannotDeleteAnyOfItsVersionsOrWriteAnAudit() {
        try (var construction = mockConstruction(PolicyCatalogRepository.class)) {
            var service = service();
            var catalog = construction.constructed().getFirst();
            when(catalog.rootUsed(41)).thenReturn(true);
            assertThatThrownBy(() -> service.deleteRoot(41, "\"fresh\"", 9))
                    .isInstanceOfSatisfying(ConfigFailure.class, error -> {
                        assertThat(error.status).isEqualTo(409);
                        assertThat(error.code).isEqualTo("POLICY_REFERENCED");
                    });
            verify(catalog, never()).deleteVersion(anyLong());
            verify(catalog, never()).deletePolicyRoot(anyLong());
            verify(repository, never()).audit(anyLong(), anyString(), anyString(), anyLong(), anyString());
        }
    }

    @Test void unusedPolicyDeletesAllVersionsBeforeTheRootAndRecordsTheActor() {
        try (var construction = mockConstruction(PolicyCatalogRepository.class)) {
            var service = service();
            var catalog = construction.constructed().getFirst();
            var first = new PolicyCatalogVersion();
            first.id = 51L;
            var second = new PolicyCatalogVersion();
            second.id = 52L;
            when(catalog.versions(41)).thenReturn(List.of(first, second));
            service.deleteRoot(41, "\"fresh\"", 9);
            var ordered = inOrder(catalog, repository);
            ordered.verify(catalog).deleteVersion(51);
            ordered.verify(catalog).deleteVersion(52);
            ordered.verify(repository).flush();
            ordered.verify(catalog).deleteRootMetadata(41);
            ordered.verify(catalog).deletePolicyRoot(41);
            ordered.verify(repository).clear();
            ordered.verify(repository).audit(eq(9L), eq("POLICY_ROOT_DELETE"), eq("mghp_policy_catalog"),
                    eq(41L), argThat(body -> body.contains("\"before\":{\"id\":\"41\"}") && body.contains("\"after\":null")));
        }
    }

    @Test void staleRootTagStopsBeforeReferenceQueriesAndDeletes() {
        try (var construction = mockConstruction(PolicyCatalogRepository.class)) {
            var service = service();
            assertThatThrownBy(() -> service.deleteRoot(41, "\"stale\"", 9))
                    .isInstanceOfSatisfying(ConfigFailure.class, error -> assertThat(error.status).isEqualTo(412));
            verifyNoInteractions(construction.constructed().getFirst(), repository);
        }
    }
}
