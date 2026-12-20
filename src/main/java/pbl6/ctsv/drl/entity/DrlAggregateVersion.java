package pbl6.ctsv.drl.entity;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** SQL-managed version metadata. DML triggers and explicit SQL CAS are its writers. */
@MappedSuperclass
public abstract class DrlAggregateVersion {
    @Column(name = "`LanGhi`", nullable = false, insertable = false, updatable = false)
    private Long lanGhi;

    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "`PhienBan`", nullable = false, insertable = false, updatable = false,
            length = 8, columnDefinition = "rowversion")
    private byte[] phienBan;

    protected DrlAggregateVersion() {}

    public Long getLanGhi() {
        return lanGhi;
    }

    public byte[] getPhienBan() {
        return phienBan == null ? null : phienBan.clone();
    }
}
