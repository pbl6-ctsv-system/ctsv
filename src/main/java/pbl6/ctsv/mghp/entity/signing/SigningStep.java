package pbl6.ctsv.mghp.entity.signing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import pbl6.ctsv.mghp.entity.intake.MghpRow;

@Entity(name = "P11Step")
@Table(name = "buoc_ky", schema = "dbo")
@DynamicUpdate
public class SigningStep extends MghpRow {

    @Column(name = "yeu_cau_ky_id")
    public Long requestId;

    @Column(name = "nguoi_dung_noi_bo_id")
    public Long userId;

    @Column(name = "thu_tu_ky")
    public Integer order;

    @Column(name = "vai_tro_nguoi_ky", columnDefinition = "nvarchar(128)")
    public String role;

    @Column(name = "ten_nguoi_ky", columnDefinition = "nvarchar(512)")
    public String name;

    @Column(name = "email_nguoi_ky", columnDefinition = "nvarchar(254)")
    public String email;

    @Column(name = "nguoi_dung_ca_id", columnDefinition = "uniqueidentifier")
    public UUID caUser;

    @Column(name = "chung_thu_id", columnDefinition = "uniqueidentifier")
    public UUID certificate;

    @Column(name = "so_seri_chung_thu", columnDefinition = "nvarchar(128)")
    public String serial;

    @Column(name = "so_trang")
    public Integer page;

    @Column(name = "toa_do_x", precision = 28, scale = 10)
    public BigDecimal x;

    @Column(name = "toa_do_y", precision = 28, scale = 10)
    public BigDecimal y;

    @Column(name = "chieu_rong", precision = 28, scale = 10)
    public BigDecimal width;

    @Column(name = "chieu_cao", precision = 28, scale = 10)
    public BigDecimal height;

    @Column(name = "trang_thai", columnDefinition = "nvarchar(128)")
    public String state;

    @Column(name = "ly_do_tu_choi", columnDefinition = "nvarchar(max)")
    public String reason;

    @Column(name = "thoi_diem_tao")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime createdAt;

    @Column(name = "thoi_diem_cap_nhat")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime updatedAt;

}
