package pbl6.ctsv.mghp.entity.signing;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@MappedSuperclass
public class SigningSupportFenced extends MghpRow {

    @Column(name = "phien_ban_ky_thuat", insertable = false, updatable = false, columnDefinition = "rowversion")
    @JdbcTypeCode(SqlTypes.BINARY)
    public byte[] fence;

}
