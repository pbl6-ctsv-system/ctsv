package pbl6.ctsv.mghp.entity.signing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;

@Entity(name = "SigningRenewal")
@Table(name = "mghp_yeu_cau_gia_han", schema = "dbo")
@DynamicUpdate
public class SigningSupportRenewal extends SigningSupportFenced {

    @Column(name = "theo_doi_id")
    public Long certificate;

    @Column(name = "ma_thao_tac", columnDefinition = "uniqueidentifier")
    public UUID operation;

    @Column(name = "ma_yeu_cau_ca", columnDefinition = "uniqueidentifier")
    public UUID providerRequest;

    @Column(name = "chung_thu_cu", columnDefinition = "uniqueidentifier")
    public UUID previousCertificate;

    @Column(name = "trang_thai", columnDefinition = "nvarchar(32)")
    public String state;

    @Column(name = "dang_mo")
    public Boolean open;

    @Column(name = "ly_do", columnDefinition = "nvarchar(1000)")
    public String reason;

    @Column(name = "phan_hoi_ca", columnDefinition = "nvarchar(2000)")
    public String comment;

    @Column(name = "nguoi_yeu_cau_id")
    public Long actor;

    @Column(name = "thoi_diem_yeu_cau")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime at;

    @Column(name = "thoi_diem_kiem_tra")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime checkedAt;

    @Column(name = "ma_loi", columnDefinition = "nvarchar(128)")
    public String error;

}
