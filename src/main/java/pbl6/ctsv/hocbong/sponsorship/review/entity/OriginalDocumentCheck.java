package pbl6.ctsv.hocbong.sponsorship.review.entity;
import jakarta.persistence.*;import java.time.OffsetDateTime;import org.hibernate.annotations.Nationalized;
@Entity @Table(name="hbtt_doi_chieu_ban_goc",schema="dbo")
public class OriginalDocumentCheck {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(name="ho_so_tt_id") private long rootId;
 @Column(name="lan_nop_can_cu") private int submissionNumber;
 @Column(name="hen_luc",columnDefinition="datetimeoffset(7)") private OffsetDateTime scheduledAt;
 @Nationalized @Column(name="dia_diem",length=500) private String location;
 @Column(name="nguoi_hen_id") private long scheduledBy;
 @Column(name="tao_luc",columnDefinition="datetimeoffset(7)") private OffsetDateTime createdAt;
 @Column(name="ket_qua",length=16) private String result;
 @Nationalized @Column(name="noi_dung_doi_chieu",length=2000) private String note;
 @Column(name="nguoi_doi_chieu_id") private Long confirmedBy;
 @Column(name="xac_nhan_luc",columnDefinition="datetimeoffset(7)") private OffsetDateTime confirmedAt;
}
