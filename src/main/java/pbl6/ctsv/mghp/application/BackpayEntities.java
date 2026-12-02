package pbl6.ctsv.mghp.application;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

final class BackpayEntities {
 private BackpayEntities(){}
 @Entity(name="MghpBackpayConfirmation") @Table(name="mghp_truy_linh_xac_nhan",schema="dbo")
 static class Confirmation extends ApplicationEntities.Row {
  @Column(name="dot_xet_id") Long roundId;
  @Column(name="sinh_vien_id") Long studentId;
  @Column(name="ghi_chu",columnDefinition="nvarchar(2000)") String note;
  @Column(name="lan_sua_doi") Integer revision;
  @Column(name="nguon_hash",columnDefinition="char(64)") String sourceHash;
  @Column(name="lua_chon_hash",columnDefinition="char(64)") String selectionHash;
  @Column(name="nguon_json",columnDefinition="nvarchar(max)") String sourceJson;
  @Column(name="nguoi_xac_nhan_id") Long actorId;
  @Column(name="thoi_diem_xac_nhan",columnDefinition="datetimeoffset(7)") OffsetDateTime confirmedAt;
  @JdbcTypeCode(SqlTypes.BINARY) @Column(name="phien_ban_ky_thuat",insertable=false,updatable=false,columnDefinition="rowversion") byte[] version;
 }
 @Entity(name="MghpBackpayPeriod") @Table(name="mghp_truy_linh_ky",schema="dbo")
 static class Period extends ApplicationEntities.Row {
  @Column(name="xac_nhan_id") Long confirmationId;
  @Column(name="sinh_vien_id") Long studentId;
  @Column(name="hoc_ky_id") Long semesterId;
  @Column(name="hoc_phi_nguon_id") Long tuitionId;
  @Column(name="hoc_phi_da_nop",precision=28,scale=10) BigDecimal paid;
  @Column(name="ty_le_mghp",precision=12,scale=9) BigDecimal rate;
  @Column(name="nguon_hash",columnDefinition="char(64)") String sourceHash;
  @Column(name="du_lieu_json",columnDefinition="nvarchar(max)") String dataJson;
 }
 @Entity(name="MghpBackpayExport") @Table(name="mghp_truy_linh_lan_xuat",schema="dbo")
 static class Export extends ApplicationEntities.Row {
  @Column(name="ma_lan_xuat",columnDefinition="nvarchar(64)") String code;
  @Column(name="ma_thao_tac") java.util.UUID operationId;
  @Column(name="dot_xet_id") Long roundId;
  @Column(name="nguoi_xuat_id") Long actorId;
  @Column(name="thoi_diem_xuat",columnDefinition="datetimeoffset(7)") OffsetDateTime exportedAt;
  @Column(name="yeu_cau_hash",columnDefinition="char(64)") String requestHash;
  @Column(name="du_lieu_hash",columnDefinition="char(64)") String dataHash;
  @Column(name="du_lieu_json",columnDefinition="nvarchar(max)") String dataJson;
 }
}
