package pbl6.ctsv.mghp.entity.intake;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.LocalDate;

@Entity(name = "P06RelatedPerson")
@Table(name = "mghp_nguoi_lien_quan", schema = "dbo")
public class IntakeRelatedPerson extends MghpRow {

    @Column(name = "phien_ban_ho_so_id", nullable = false)
    public Long versionId;

    @Column(name = "loai_quan_he", columnDefinition = "nvarchar(128)")
    public String relation;

    @Column(name = "ho_ten", columnDefinition = "nvarchar(512)")
    public String fullName;

    @Column(name = "so_cccd", columnDefinition = "nvarchar(64)")
    public String citizenId;

    @Column(name = "dan_toc_id")
    public Long ethnicityId;

    @Column(name = "dia_chi_thuong_tru", columnDefinition = "nvarchar(max)")
    public String permanentAddress;

    @Column(name = "ma_dia_ban", columnDefinition = "nvarchar(128)")
    public String localityCode;

    @Column(name = "don_vi_cong_tac_id")
    public Long workplaceUnitId;

    @Column(name = "ten_don_vi_cong_tac", columnDefinition = "nvarchar(512)")
    public String workplaceName;

    @Column(name = "nhom_don_vi_cong_tac", columnDefinition = "nvarchar(128)")
    public String workplaceGroup;

    @Column(name = "tinh_trang_cong_tac", columnDefinition = "nvarchar(128)")
    public String employmentStatus;

    @Column(name = "ngay_bat_dau_tinh_trang")
    public LocalDate statusFrom;

    @Column(name = "ngay_ket_thuc_tinh_trang")
    public LocalDate statusUntil;

    @Column(name = "ma_can_bo_doi_chieu", columnDefinition = "nvarchar(128)")
    public String matchingStaffCode;

}
