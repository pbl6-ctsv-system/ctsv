package pbl6.ctsv.mghp.application;
import jakarta.persistence.*;
import java.time.OffsetDateTime;

@Entity(name="MghpOnlineChecklist") @Table(name="mghp_checklist_online",schema="dbo")
@org.hibernate.annotations.Immutable
class OnlineChecklistSnapshot extends ApplicationEntities.Row {
 @Column(name="ho_so_id",nullable=false) Long applicationId;
 @Column(name="phien_ban_ho_so_id",nullable=false) Long submissionId;
 @Column(name="phien_ban_chinh_sach_id",nullable=false) Long policyVersionId;
 @Column(name="ma_dien",nullable=false,columnDefinition="nvarchar(128)") String policyCode;
 @Column(name="phien_ban_dinh_nghia",nullable=false,columnDefinition="nvarchar(128)") String definitionVersion;
 @Column(name="noi_dung_snapshot",nullable=false,columnDefinition="nvarchar(max)") String items;
 @Column(name="muc_da_xac_nhan",nullable=false,columnDefinition="nvarchar(max)") String checked;
 @Column(name="trang_thai",nullable=false,columnDefinition="nvarchar(128)") String status;
 @Column(name="nguoi_xac_nhan_id",nullable=false) Long actor;
 @Column(name="thoi_diem_xac_nhan",nullable=false) @org.hibernate.annotations.TimeZoneStorage(org.hibernate.annotations.TimeZoneStorageType.NATIVE) OffsetDateTime at;
}
