package pbl6.ctsv.mghp.entity.intake;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

@Entity(name = "P06Notification")
@Table(name = "thong_bao", schema = "dbo")
public class IntakeNotification extends MghpRow {

    @Column(name = "ma_phan_he", columnDefinition = "nvarchar(128)")
    public String module;

    @Column(name = "tieu_de", columnDefinition = "nvarchar(512)")
    public String title;

    @Column(name = "noi_dung", columnDefinition = "nvarchar(max)")
    public String content;

    @Column(name = "nhom_phan_loai", columnDefinition = "nvarchar(128)")
    public String category;

    @Column(name = "loai_doi_tuong", columnDefinition = "nvarchar(128)")
    public String objectType;

    @Column(name = "doi_tuong_id", columnDefinition = "nvarchar(128)")
    public String objectId;

    @Column(name = "url_thao_tac", columnDefinition = "nvarchar(2048)")
    public String actionUrl;

    @Column(name = "han_xu_ly", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime deadline;

    @Column(name = "la_quan_trong")
    public Boolean important;

    @Column(name = "trang_thai", columnDefinition = "nvarchar(128)")
    public String status;

    @Column(name = "thoi_diem_cong_bo", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime publishedAt;

    @Column(name = "nguoi_tao_id")
    public Long createdBy;

    @Column(name = "thoi_diem_tao", columnDefinition = "datetimeoffset(7)")
    public OffsetDateTime createdAt;

}
