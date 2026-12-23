package pbl6.ctsv.mghp.entity.evidence;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.generator.EventType;
import org.hibernate.type.SqlTypes;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@MappedSuperclass
public class EvidenceFenced extends MghpRow {

    @JdbcTypeCode(SqlTypes.BINARY)
    @Generated(event = { EventType.INSERT, EventType.UPDATE })
    @Column(name = "phien_ban_ky_thuat", insertable = false, updatable = false, columnDefinition = "rowversion",
            length = 8)
    public byte[] fence;

}
