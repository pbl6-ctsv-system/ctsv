package pbl6.ctsv.drl.form;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import pbl6.ctsv.drl.form.DrlFormService.Receipt;
import pbl6.ctsv.drl.web.DrlProblemAdvice;
import pbl6.ctsv.shared.audit.AuditWriter;

/** All operations join the transaction opened by DrlFormService. */
final class DrlFormCommands {
    record Command(long actor, Long baseId, UUID key) {
        int kind() {
            return baseId == null ? 0 : 1;
        }
    }

    record Saved(byte[] fingerprint, Receipt receipt) {}

    private final JdbcTemplate jdbc;
    private final AuditWriter audit = new AuditWriter();

    DrlFormCommands(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void lock(Command command) {
        // With JDBC implicit transactions, a table read starts the transaction if authorization did not.
        String resource = "drl:form:" + command.actor() + ":" + command.kind() + ":" + command.key();
        int result = jdbc.queryForObject("""
                DECLARE @result int;
                IF @@TRANCOUNT = 0 SELECT @result = COUNT(*) FROM dbo.RLBieuMau WHERE ID = 0;
                EXEC @result = sys.sp_getapplock @Resource=?, @LockMode='Exclusive',
                     @LockOwner='Transaction', @LockTimeout=0;
                SELECT @result;
                """, Integer.class, resource);
        if (result == -1) {
            throw DrlProblemAdvice.commandInProgress();
        }
        if (result < 0) {
            throw new DataAccessResourceFailureException("Could not acquire the form command lock");
        }
    }

    Optional<Saved> receipt(Command command) {
        return jdbc.query("""
                SELECT r.MaBamYeuCau, f.ID, f.MaBieuMau, f.SoPhienBan, f.PhienBanGocID
                FROM dbo.RLBieuMauBienNhan r JOIN dbo.RLBieuMau f ON f.ID=r.BieuMauID
                WHERE r.NguoiDungID=? AND r.LoaiLenh=? AND r.MaChongTrung=CONVERT(uniqueidentifier,?)
                """, (row, index) -> new Saved(row.getBytes(1),
                new Receipt(row.getString(2), row.getString(3), row.getInt(4), row.getString(5))),
                command.actor(), command.kind(), command.key().toString()).stream().findFirst();
    }

    /** Use the database's actual comparison rules and keep request indexes, independent of display order. */
    void validateReferences(String payload) {
        jdbc.query("""
                WITH criteria AS (
                    SELECT CONVERT(int,g.[key]) AS groupIndex, CONVERT(int,c.[key]) AS rowIndex,
                           JSON_VALUE(c.value,'$.criterionCode') COLLATE DATABASE_DEFAULT AS code,
                           JSON_VALUE(c.value,'$.parentCriterionCode') COLLATE DATABASE_DEFAULT AS parentCode,
                           JSON_VALUE(c.value,'$.kind') AS kind
                    FROM OPENJSON(CAST(? AS nvarchar(max)),'$.groups') g
                    CROSS APPLY OPENJSON(g.value,'$.criteria') c
                ), numbered AS (
                    SELECT *, ROW_NUMBER() OVER (PARTITION BY groupIndex, code ORDER BY rowIndex) AS occurrence
                    FROM criteria
                )
                SELECT TOP (1) groupIndex, rowIndex, occurrence FROM numbered n
                WHERE occurrence > 1 OR (n.kind = 'GUIDANCE' AND NOT EXISTS (
                    SELECT 1 FROM criteria p WHERE p.groupIndex=n.groupIndex AND p.code=n.parentCode AND p.kind='SCORING'
                ))
                ORDER BY groupIndex, rowIndex
                """, (RowCallbackHandler) row -> {
            String path = "groups[" + row.getInt(1) + "].criteria[" + row.getInt(2) + "]";
            if (row.getLong(3) > 1) {
                throw DrlProblemAdvice.invalidField(path + ".criterionCode", "Mã dòng bị trùng trong nhóm.");
            }
            throw DrlProblemAdvice.invalidParent(path + ".parentCriterionCode");
        }, payload);
    }

    Receipt create(Long baseId, String payload) {
        return jdbc.queryForObject("""
                EXEC dbo.RL_TaoBieuMau @BaseFormVersionID=?, @Payload=?
                """, (row, index) -> new Receipt(row.getString("FormVersionId"), row.getString("FormCode"),
                row.getInt("FormVersion"), row.getString("BaseFormVersionId")), baseId, payload);
    }

    void audit(Command command, Receipt receipt) {
        String action = command.baseId() == null ? "RL_TAO_BIEU_MAU" : "RL_KE_THUA_BIEU_MAU";
        Map<String, String> details = command.baseId() == null ? Map.of()
                : Map.of("PhienBanGocID", receipt.baseFormVersionId());
        jdbc.execute((ConnectionCallback<Long>) connection -> audit.append(connection, command.actor(), null,
                command.key(), action, "RLBieuMau", receipt.formVersionId(), null, details));
    }

    void record(Command command, byte[] fingerprint, Receipt receipt) {
        jdbc.update("""
                INSERT dbo.RLBieuMauBienNhan (NguoiDungID, LoaiLenh, MaChongTrung, MaBamYeuCau, BieuMauID)
                VALUES (?, ?, CONVERT(uniqueidentifier, ?), ?, ?)
                """, command.actor(), command.kind(), command.key().toString(), fingerprint,
                Long.parseLong(receipt.formVersionId()));
    }
}
