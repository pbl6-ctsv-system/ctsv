package pbl6.ctsv.shared.audit;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Map;
import java.util.UUID;

/** Generic typed audit persistence, no MGHP or Foundation business decisions. */
public final class AuditWriter {

    public long append(
            Connection c,
            long systemId,
            String action,
            String type,
            String objectId,
            String reason,
            Map<String, String> values) throws SQLException {
        return appendInternal(c, "operator", null, systemId, null, action, type, objectId, reason, values);
    }

    public long append(
            Connection c,
            Long actorUserId,
            Long systemId,
            UUID correlationId,
            String action,
            String type,
            String objectId,
            String reason,
            Map<String, String> values) throws SQLException {
        String actorType = actorUserId != null ? "operator" : "system";
        return appendInternal(c, actorType, actorUserId, systemId, correlationId, action, type, objectId, reason, values);
    }

    private long appendInternal(
            Connection c,
            String actorType,
            Long actorUserId,
            Long systemId,
            UUID correlationId,
            String action,
            String type,
            String objectId,
            String reason,
            Map<String, String> values) throws SQLException {
        if (c.getAutoCommit()) {
            throw new IllegalStateException("Audit event and details require one transaction");
        }
        long id;
        String headerSql = """
                INSERT dbo.nhat_ky_thao_tac(
                    su_kien_id, loai_chu_the_thao_tac, nguoi_dung_id, he_thong_ngoai_id,
                    hanh_dong, loai_doi_tuong, doi_tuong_id, ma_lien_ket_yeu_cau, ly_do, thoi_diem_tao)
                VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'));
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """;
        try (PreparedStatement s = c.prepareStatement(headerSql)) {
            s.setString(1, UUID.randomUUID().toString());
            s.setNString(2, actorType);
            if (actorUserId == null) {
                s.setNull(3, Types.BIGINT);
            } else {
                s.setLong(3, actorUserId);
            }
            if (systemId == null) {
                s.setNull(4, Types.BIGINT);
            } else {
                s.setLong(4, systemId);
            }
            s.setNString(5, action);
            s.setNString(6, type);
            s.setNString(7, objectId);
            if (correlationId == null) {
                s.setNull(8, Types.VARCHAR);
            } else {
                s.setString(8, correlationId.toString());
            }
            if (reason == null) {
                s.setNull(9, Types.NVARCHAR);
            } else {
                s.setNString(9, reason);
            }
            try (ResultSet r = s.executeQuery()) {
                r.next();
                id = r.getLong(1);
            }
        }
        if (values != null && !values.isEmpty()) {
            String detailSql = """
                    INSERT dbo.chi_tiet_nhat_ky_thao_tac(
                        nhat_ky_id, ten_truong, kieu_gia_tri, trang_thai_gia_tri_cu, trang_thai_gia_tri_moi, chuoi_moi)
                    VALUES(?, ?, N'chuoi', N'khong_ton_tai', ?, ?)
                    """;
            try (PreparedStatement s = c.prepareStatement(detailSql)) {
                for (var entry : values.entrySet()) {
                    s.setLong(1, id);
                    s.setNString(2, entry.getKey());
                    s.setNString(3, entry.getValue() == null ? "null" : "co_gia_tri");
                    if (entry.getValue() == null) {
                        s.setNull(4, Types.NVARCHAR);
                    } else {
                        s.setNString(4, entry.getValue());
                    }
                    s.addBatch();
                }
                s.executeBatch();
            }
        }
        return id;
    }
}
