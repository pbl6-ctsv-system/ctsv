package pbl6.ctsv.mghp.application;
import jakarta.persistence.*;import java.time.*;import java.math.BigDecimal;
import static pbl6.ctsv.mghp.application.ApplicationEntities.Row;

final class PublicationEntities {
 private PublicationEntities(){}
 @Entity(name="P12Publication") @Table(name="mghp_cong_bo",schema="dbo")
 static class Publication extends Row {
  @Column(name="phien_ban_qd_id") Long versionId;
  @Column(name="thong_bao_id") Long notificationId;
  @Column(name="nguoi_cong_bo_id") Long actor;
  @Column(name="thoi_diem_cong_bo") @org.hibernate.annotations.TimeZoneStorage(org.hibernate.annotations.TimeZoneStorageType.NATIVE) OffsetDateTime publishedAt;
  @Column(name="ma_cong_bo",columnDefinition="nvarchar(128)") String code;
  @Column(name="sha256_tap_du_lieu",columnDefinition="varchar(64)") String hash;
  @Column(name="ghi_chu_cong_khai",columnDefinition="nvarchar(max)") String note;
  @Column(name="thoi_diem_tao") @org.hibernate.annotations.TimeZoneStorage(org.hibernate.annotations.TimeZoneStorageType.NATIVE) OffsetDateTime createdAt;
  @Column(name="tep_bb_da_ky_id") Long minutesFile;
  @Column(name="tep_qd_da_ky_id") Long decisionFile;
  @Column(name="sha256_pdf_bb",columnDefinition="varchar(64)") String minutesHash;
  @Column(name="sha256_pdf_qd",columnDefinition="varchar(64)") String decisionHash;
 }
 @Entity(name="P12Result") @Table(name="mghp_ket_qua_hoc_ky",schema="dbo")
 static class Result extends Row {
  @Column(name="ma_ket_qua_huong",columnDefinition="nvarchar(128)") String code;
  @Column(name="lan_sua_doi") Integer revision;
  @Column(name="sinh_vien_id") Long studentId;
  @Column(name="qua_trinh_hoc_id") Long processId;
  @Column(name="hoc_ky_id") Long semesterId;
  @Column(name="ma_pham_vi",columnDefinition="nvarchar(128)") String scope;
  @Column(name="phien_ban_chinh_sach_id") Long policyVersionId;
  @Column(name="dong_qd_id") Long lineId;
  @Column(name="quyen_huong_id") Long benefitId;
  @Column(name="danh_gia_dieu_kien_id") Long evaluationId;
  @Column(name="loai_huong",columnDefinition="nvarchar(128)") String type;
  @Column(name="loai_thao_tac",columnDefinition="nvarchar(128)") String operation;
  @Column(name="ty_le_giam",precision=12,scale=9) BigDecimal rate;
  @Column(name="la_ban_hien_hanh") Boolean current;
  @Column(name="trang_thai",columnDefinition="nvarchar(128)") String state;
  @Column(name="ngay_hieu_luc") LocalDate effectiveOn;
  @Column(name="trang_thai_ke_toan",columnDefinition="nvarchar(128)") String accountingState;
  @Column(name="thoi_diem_tao") @org.hibernate.annotations.TimeZoneStorage(org.hibernate.annotations.TimeZoneStorageType.NATIVE) OffsetDateTime createdAt;
  @Column(name="ngay_huong_tu") LocalDate from;
  @Column(name="ngay_huong_den") LocalDate to;
  @Column(name="pham_vi_thoi_gian_huong",columnDefinition="nvarchar(128)") String timeScope;
 }
}
