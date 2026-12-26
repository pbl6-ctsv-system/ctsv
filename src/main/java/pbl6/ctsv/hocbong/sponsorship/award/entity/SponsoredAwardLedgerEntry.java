package pbl6.ctsv.hocbong.sponsorship.award.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.*;
import org.hibernate.annotations.Nationalized;

@Entity @Table(name="hbtt_hoc_bong_da_nhan",schema="dbo")
public class SponsoredAwardLedgerEntry {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Nationalized @Column(name="ma_sv",length=64,nullable=false) private String studentCode;
 @Column(name="nam_hoc",length=9,nullable=false) private String academicYear;
 @Column(name="thong_bao_tt_id") private Long noticeId;
 @Nationalized @Column(name="ten_hb",length=200,nullable=false) private String title;
 @Column(name="so_tien_da_nhan",precision=19,scale=0,nullable=false) private BigDecimal amount;
 @Column(name="ngay_nhan",nullable=false) private LocalDate receivedOn;
 @Column(name="nguon",length=32,nullable=false) private String source;
 @Nationalized @Column(name="khoa_nguon",length=128,nullable=false) private String sourceKey;
 @Column(name="can_cu_tep_id") private Long fileId;
 @Column(name="trang_thai_xac_nhan",length=16,nullable=false) private String status;
 @Column(name="nguoi_xac_nhan_id",nullable=false) private long confirmedBy;
 @Column(name="xac_nhan_luc",columnDefinition="datetimeoffset(7)",nullable=false) private OffsetDateTime confirmedAt;
 @Column(name="ghi_nhan_luc",columnDefinition="datetimeoffset(7)",nullable=false) private OffsetDateTime recordedAt;
 @Column(name="ban_ghi_dieu_chinh_cho_id") private Long adjustmentForId;
 @Nationalized @Column(name="ly_do_dieu_chinh",length=2000) private String adjustmentReason;
}
