package pbl6.ctsv.mghp.entity.signing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;

@Entity(name = "SigningCertificate")
@Table(name = "mghp_theo_doi_chung_thu", schema = "dbo")
@DynamicUpdate
public class SigningSupportCertificateMonitor extends SigningSupportFenced {

    @Column(name = "email", columnDefinition = "nvarchar(254)")
    public String email;

    @Column(name = "quan_sat", columnDefinition = "nvarchar(max)")
    public String observation;

    @Column(name = "trang_thai", columnDefinition = "nvarchar(32)")
    public String state;

    @Column(name = "lan_kiem_tra")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime checkedAt;

    @Column(name = "lan_doc_thanh_cong")
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime successfulAt;

    @Column(name = "ma_loi", columnDefinition = "nvarchar(128)")
    public String error;

}
