package pbl6.ctsv.mghp.validator.intake;

import com.fasterxml.jackson.databind.node.TextNode;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IntakeRulesTest {
    @Test
    void missingOperationIdIsInvalidBeforeReplayLookup() {
        var error = assertThrows(IntakeProblem.class, () -> IntakeRules.operation(null));
        assertEquals(400, error.status);
        assertEquals("operationId", error.field);
    }

    @Test
    void preservesOperationIdForReplay() {
        var id = UUID.randomUUID();
        assertEquals(id, IntakeRules.operation(TextNode.valueOf(id.toString())));
    }
}
