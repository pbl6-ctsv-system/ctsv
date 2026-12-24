package pbl6.ctsv.shcn.shared.access;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** The real public CT mapping inventory is used; a permissive snapshot mock hid a DEV 500. */
class ShcnSnapshotResourceContractTest {
    @Test
    void staffParticipantOnlyRequestsRegisteredSnapshotResources() throws Exception {
        verifyResources(new UserIdentity(7, null, 13L), false);
    }

    @Test
    void studentParticipantChecksSemesterAndClassAssignmentResources() throws Exception {
        verifyResources(new UserIdentity(7, 11L, null), true);
    }

    @SuppressWarnings("unchecked")
    private void verifyResources(UserIdentity identity, boolean student) throws Exception {
        Set<String> registered = new HashSet<>();
        try (var mapping = getClass().getResourceAsStream("/contracts/foundation-resources.json")) {
            assertThat(mapping).isNotNull();
            for (var row : new ObjectMapper().readTree(mapping)) {
                registered.add(row.path("resource").asText());
            }
        }
        assertThat(registered).hasSize(27);
        var gate = mock(FoundationSyncReadPort.class);
        when(gate.acquireVerifiedSnapshotGate(anySet())).thenAnswer(call -> {
            Set<String> requested = call.getArgument(0);
            assertThat(requested).as("canonical Foundation snapshot resource names")
                    .allMatch(registered::contains)
                    .contains("staff", "units", "classes", "plans");
            if (student) {
                assertThat(requested).contains("students", "class-officers", "conduct-class-assignments");
            }
            return new FoundationSyncReadPort.VerifiedSourceContext(5, UUID.randomUUID(), null);
        });
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(anyString(), any(RowMapper.class), eq("SIS"))).thenReturn(List.of(5L));
        var roles = mock(ShcnParticipantRolePort.class);
        when(roles.resolveStaffIdentity(7)).thenReturn(Optional.empty());
        var reader = new ShcnParticipantPresence(jdbc, roles, "SIS", gate);
        assertThat(reader.resolve(identity)).isEqualTo(new ShcnParticipantPresence.Presence(false, false, false, false));
    }
}
