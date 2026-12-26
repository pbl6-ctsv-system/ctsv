package pbl6.ctsv.hocbong.sponsorship.review.entity;
import jakarta.persistence.*;import java.time.OffsetDateTime;import org.hibernate.annotations.Nationalized;
@Entity @Table(name="hbtt_ket_qua_du_kien",schema="dbo")
public class SponsoredProvisionalResult {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(name="ho_so_tt_id") private long rootId;
 @Column(name="phien_ban") private int version;
 @Column(name="doi_chieu_id") private long comparisonId;
 @Column(name="ket_qua",length=32) private String outcome;
 @Column(name="gia_tri_de_xuat",precision=19,scale=0) private java.math.BigDecimal amount;
 @Column(name="tong_da_nhan_nam_hoc",precision=19,scale=0) private java.math.BigDecimal receivedYearTotal;
 @Column(name="nguong_da_dung",precision=19,scale=0) private java.math.BigDecimal threshold;
 @Column(name="cho_hoi_dong") private boolean waitingCouncil;
 @Nationalized @Column(name="pham_vi_tong_da_nhan_json",columnDefinition="nvarchar(max)") private String ledgerScope;
 @Nationalized @Column(name="can_cu_tong_da_nhan_json",columnDefinition="nvarchar(max)") private String ledgerBasis;
 @Nationalized @Column(name="can_cu_json",columnDefinition="nvarchar(max)") private String basis;
 @Nationalized @Column(name="ly_do",length=2000) private String note;
 @Column(name="nguoi_nhap_id") private long createdBy;
 @Column(name="nhap_luc",columnDefinition="datetimeoffset(7)") private OffsetDateTime createdAt;
}
