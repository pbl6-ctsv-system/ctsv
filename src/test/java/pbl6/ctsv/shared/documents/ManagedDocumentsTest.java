package pbl6.ctsv.shared.documents;

import java.time.Instant;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shared.files.ManagedFiles;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ManagedDocumentsTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final ManagedFiles files = mock(ManagedFiles.class);
    private final ManagedDocuments documents = new ManagedDocuments(jdbc, files);

    @Test
    void allMetadataOperationsRequireTheBusinessTransaction() {
        assertThatThrownBy(() -> documents.describe("DRL", List.of(1L))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> documents.findByFile("DRL", 1)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> documents.reassignPrepared("DRL", List.of())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> documents.createPrepared("DRL", "module:drl", "test-v1", "root:1",
                "a".repeat(64), 1, Instant.EPOCH, List.of())).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(jdbc, files);
    }

    @Test
    void invalidGeometryAndRepeatedPositionsCannotCreateAnyMetadata() {
        inTransaction(() -> {
            var outside = new ManagedDocuments.SlotInput(1, "role", null, null, 1, Double.NaN, 0, 200, 80);
            assertInvalid(List.of(outside));
            var first = new ManagedDocuments.SlotInput(1, "role-a", null, null, 1, 0, 0, 200, 80);
            var repeated = new ManagedDocuments.SlotInput(1, "role-b", null, null, 1, 210, 0, 200, 80);
            assertInvalid(List.of(first, repeated));
        });
        verifyNoInteractions(jdbc, files);
    }

    @Test
    void invalidIdentityHashAndRecipientBatchAreRejectedBeforeSql() {
        inTransaction(() -> {
            assertThatThrownBy(() -> documents.createPrepared("DRL", "module:drl", "test-v1", "root:1", "bad",
                    1, Instant.EPOCH, List.of())).isInstanceOf(ManagedDocuments.Problem.class).hasMessage("VALIDATION_ERROR");
            assertThatThrownBy(() -> documents.reassignPrepared("DRL",
                    List.of(new ManagedDocuments.Recipient(1, 2L, null), new ManagedDocuments.Recipient(1, 3L, null))))
                    .isInstanceOf(ManagedDocuments.Problem.class).hasMessage("VALIDATION_ERROR");
            assertThatThrownBy(() -> documents.describe("DRL", List.of(-1L)))
                    .isInstanceOf(ManagedDocuments.Problem.class).hasMessage("VALIDATION_ERROR");
        });
        verifyNoInteractions(jdbc, files);
    }

    @Test
    void missingHistoricalPageCountIsNotConvertedToZero() throws Exception {
        var row = mock(ResultSet.class);
        when(row.getLong("document_id")).thenReturn(1L);
        when(row.getLong("version_id")).thenReturn(2L);
        when(row.getLong("file_id")).thenReturn(3L);
        var projection = new JdbcTemplate() {
            @Override public void query(String sql, RowCallbackHandler handler, Object... args) {}
            @Override public <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) {
                try {
                    return List.of(mapper.mapRow(row, 0));
                } catch (SQLException error) {
                    throw new IllegalStateException(error);
                }
            }
        };
        inTransaction(() -> {
            var result = new ManagedDocuments(projection, files).describe("DRL", List.of(2L)).getFirst();
            assertThat(result.pageCount()).isNull();
            assertThat(result.requestId()).isNull();
        });
    }

    @Test
    void anAvailableFileWithoutVerifiedPdfMetadataCannotProduceDocumentRows() {
        var writes = new AtomicInteger();
        var projection = new JdbcTemplate() {
            @Override public <T> T queryForObject(String sql, Class<T> type, Object... args) {
                writes.incrementAndGet();
                return type.cast(Long.valueOf(writes.get()));
            }
            @Override public int update(String sql, Object... args) {
                writes.incrementAndGet();
                return 1;
            }
            @Override public void query(String sql, RowCallbackHandler handler, Object... args) {}
            @Override public <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) {
                return List.of();
            }
        };
        when(files.forBinding("module:drl", 1)).thenReturn(new ManagedFiles.Scoped(
                new ManagedFiles.Info(1, 1L, "test.pdf", 100, "b".repeat(64), true), "module:drl", false));
        var slot = new ManagedDocuments.SlotInput(1, "role", null, null, 1, 0, 0, 200, 80);
        var original = new ManagedDocuments.Original("TEST", "Title", null, 1, "b".repeat(64), List.of(slot));
        inTransaction(() -> assertThatThrownBy(() -> new ManagedDocuments(projection, files).createPrepared(
                "DRL", "module:drl", "test-v1", "root:1", "a".repeat(64), 1, Instant.EPOCH, List.of(original)))
                .isInstanceOf(ManagedDocuments.Problem.class).hasMessage("DOCUMENT_STATE_CONFLICT"));
        assertThat(writes).hasValue(0);
    }

    private void assertInvalid(List<ManagedDocuments.SlotInput> slots) {
        var original = new ManagedDocuments.Original("TEST", "Title", null, 1, "b".repeat(64), slots);
        assertThatThrownBy(() -> documents.createPrepared("DRL", "module:drl", "test-v1", "root:1", "a".repeat(64),
                1, Instant.EPOCH, List.of(original)))
                .isInstanceOf(ManagedDocuments.Problem.class).hasMessage("VALIDATION_ERROR");
    }

    private static void inTransaction(Runnable action) {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            action.run();
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
    }
}
