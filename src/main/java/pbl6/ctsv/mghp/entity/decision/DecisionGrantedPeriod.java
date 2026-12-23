package pbl6.ctsv.mghp.entity.decision;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.hibernate.annotations.DynamicUpdate;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "P10GrantedPeriod")
@Table(name = "mghp_khoang_huong", schema = "dbo")
@DynamicUpdate
public class DecisionGrantedPeriod extends MghpRow {

    @Column(name = "dong_qd_id")
    public Long lineId;

    @Column(name = "ung_vien_id")
    public Long candidateId;

    @Column(name = "ngay_bat_dau")
    public LocalDate from;

    @Column(name = "ngay_ket_thuc")
    public LocalDate to;

    @Column(name = "ty_le_giam", precision = 12, scale = 9)
    public BigDecimal rate;

}
