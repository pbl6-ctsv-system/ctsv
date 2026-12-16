package pbl6.ctsv.foundation.sync;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class TuitionJdbcResultsTest {
    @Test void consumesAllUpdateCountsBeforeAllowingThePairCommit() throws Exception {
        var statement=mock(PreparedStatement.class);
        when(statement.execute()).thenReturn(false);
        when(statement.getUpdateCount()).thenReturn(2,1,0,-1);
        TuitionFullPairTarget.executeAll(statement);
        verify(statement,times(3)).getMoreResults(Statement.CLOSE_CURRENT_RESULT);
    }
    @Test void laterInsertConstraintFailureMustReachTheTransactionRollback() throws Exception {
        var statement=mock(PreparedStatement.class);
        when(statement.execute()).thenReturn(false);when(statement.getUpdateCount()).thenReturn(1);
        var conflict=new SQLException("Synthetic late constraint failure","23000",2627);
        when(statement.getMoreResults(Statement.CLOSE_CURRENT_RESULT)).thenThrow(conflict);
        assertThatThrownBy(()->TuitionFullPairTarget.executeAll(statement)).isSameAs(conflict);
    }
}
