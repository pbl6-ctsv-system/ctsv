package pbl6.ctsv.mghp.entity.intake;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

@Entity(name = "P06Comparison")
@Table(name = "mghp_doi_chieu_ke_khai", schema = "dbo")
public class IntakeComparison extends MghpRow {

    @Column(name = "phien_ban_ho_so_id", nullable = false)
    public Long versionId;

    @Column(name = "ma_truong", nullable = false, columnDefinition = "nvarchar(128)")
    public String field;

    @Column(name = "gia_tri_khai_bao", columnDefinition = "nvarchar(max)")
    public String claimed;

    @Column(name = "gia_tri_nguon", columnDefinition = "nvarchar(max)")
    public String source;

    @Column(name = "ket_qua_doi_chieu", columnDefinition = "nvarchar(128)")
    public String result;

    @Column(name = "thoi_diem_lay_nguon", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime observedAt;

}
