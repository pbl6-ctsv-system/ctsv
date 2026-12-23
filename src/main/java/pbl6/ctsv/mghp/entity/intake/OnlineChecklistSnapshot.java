package pbl6.ctsv.mghp.entity.intake;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;

@Entity(name = "MghpOnlineChecklist")
@Table(name = "mghp_checklist_online", schema = "dbo")
@Immutable
public class OnlineChecklistSnapshot extends MghpRow {

    @Column(name = "ho_so_id", nullable = false)
    public Long applicationId;

    @Column(name = "phien_ban_ho_so_id", nullable = false)
    public Long submissionId;

    @Column(name = "phien_ban_chinh_sach_id", nullable = false)
    public Long policyVersionId;

    @Column(name = "ma_dien", nullable = false, columnDefinition = "nvarchar(128)")
    public String policyCode;

    @Column(name = "phien_ban_dinh_nghia", nullable = false, columnDefinition = "nvarchar(128)")
    public String definitionVersion;

    @Column(name = "noi_dung_snapshot", nullable = false, columnDefinition = "nvarchar(max)")
    public String items;

    @Column(name = "muc_da_xac_nhan", nullable = false, columnDefinition = "nvarchar(max)")
    public String checked;

    @Column(name = "trang_thai", nullable = false, columnDefinition = "nvarchar(128)")
    public String status;

    @Column(name = "nguoi_xac_nhan_id", nullable = false)
    public Long actor;

    @Column(name = "thoi_diem_xac_nhan", nullable = false)
    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    public OffsetDateTime at;

}
