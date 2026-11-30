package pbl6.ctsv.mghp.application;

import jakarta.persistence.*;
import java.time.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import static pbl6.ctsv.mghp.application.ApplicationEntities.Row;

/** Internal MGHP mappings; scalar FKs, no cascades and no entity in an API response. */
final class EvidenceLifecycleEntities {
    private EvidenceLifecycleEntities() {}
    @MappedSuperclass static class Fenced extends Row {
        @JdbcTypeCode(SqlTypes.BINARY) @org.hibernate.annotations.Generated(event={org.hibernate.generator.EventType.INSERT,org.hibernate.generator.EventType.UPDATE})
        @Column(name="phien_ban_ky_thuat",insertable=false,updatable=false,columnDefinition="rowversion",length=8) byte[] fence;
    }
    @Entity(name="ELEvidenceType") @Table(name="mghp_loai_minh_chung",schema="dbo")
    static class EvidenceType extends Row {
        @Column(name="ma",nullable=false,columnDefinition="nvarchar(128)") String code;
        @Column(name="ten",nullable=false,columnDefinition="nvarchar(512)") String name;
    }
    @Entity(name="ELContext") @Table(name="mghp_ngu_canh_cap_nhat_minh_chung",schema="dbo")
    static class Context extends Fenced {
        @Column(name="cong_bo_nguon_id") Long publicationId;
        @Column(name="phien_ban_ho_so_nguon_id") Long sourceSubmissionId;
        @Column(name="ho_so_id",nullable=false) Long rootId;
        @Column(name="hoc_ky_id",nullable=false) Long semesterId;
        @Column(name="ma_pham_vi",nullable=false,columnDefinition="nvarchar(128)") String scope;
        @Column(name="phien_ban_chinh_sach_id",nullable=false) Long policyVersionId;
        @Column(name="dot_xet_id") Long roundId;
        @Column(name="ngu_canh_truoc_id") Long previousId;
        @Column(name="so_vong",nullable=false) Integer sequence;
        @Column(name="trang_thai",nullable=false,columnDefinition="nvarchar(32)") String status;
        @Column(name="nguoi_tao_id",nullable=false) Long actorId;
        @Column(name="thoi_diem_tao",nullable=false,columnDefinition="datetimeoffset(7)") OffsetDateTime at;
    }
    @Entity(name="ELDuty") @Table(name="mghp_nghia_vu_minh_chung",schema="dbo")
    static class Duty extends Fenced {
        @Column(name="xac_nhan_su_dung_id") Long confirmationId;
        @Column(name="ngu_canh_id",nullable=false) Long contextId;
        @Column(name="loai_minh_chung_id",nullable=false) Long typeId;
        @Column(name="giay_to_bat_buoc_id",nullable=false) Long requirementId;
        @Column(name="chu_the",nullable=false,columnDefinition="nvarchar(128)") String subject;
        @Column(name="ly_do",nullable=false,columnDefinition="nvarchar(4000)") String reason;
        @Column(name="quy_tac_ap_dung",nullable=false,columnDefinition="nvarchar(max)") String rules;
        @Column(name="can_truoc_ngay") LocalDate neededBy;
        @Column(name="trang_thai",nullable=false,columnDefinition="nvarchar(32)") String status;
        @Column(name="nguoi_tao_id",nullable=false) Long actorId;
        @Column(name="thoi_diem_tao",nullable=false,columnDefinition="datetimeoffset(7)") OffsetDateTime at;
    }
    @Entity(name="ELContentRevision") @Table(name="mghp_phien_ban_noi_dung_bo_sung",schema="dbo")
    static class ContentRevision extends Row {
        @Column(name="yeu_cau_id",nullable=false) Long requestId;
        @Column(name="so_phien_ban",nullable=false) Integer number;
        @Column(name="ly_do",nullable=false,columnDefinition="nvarchar(4000)") String reason;
        @Column(name="han_nop",nullable=false,columnDefinition="datetimeoffset(7)") OffsetDateTime deadline;
        @Column(name="dot_xet_luc_gui_id") Long roundId;
        @Column(name="nguoi_gui_id",nullable=false) Long actorId;
        @Column(name="thoi_diem_gui",nullable=false,columnDefinition="datetimeoffset(7)") OffsetDateTime at;
    }
    @Entity(name="ELContentItem") @Table(name="mghp_muc_phien_ban_bo_sung",schema="dbo")
    static class ContentItem extends Row {
        @Column(name="phien_ban_id",nullable=false) Long revisionId;
        @Column(name="nghia_vu_id",nullable=false) Long dutyId;
        @Column(name="quy_tac_ap_dung",nullable=false,columnDefinition="nvarchar(max)") String rules;
        @Column(name="ly_do",nullable=false,columnDefinition="nvarchar(4000)") String reason;
    }
    @Entity(name="ELConfirmation") @Table(name="mghp_xac_nhan_minh_chung",schema="dbo")
    static class Confirmation extends Row {
        @Column(name="nghia_vu_id") Long dutyId;
        @Column(name="da_hoan_tat",nullable=false) Boolean finalized;
        @Column(name="giay_to_id",nullable=false) Long documentId;
        @Column(name="phien_ban_ho_so_id",nullable=false) Long submissionId;
        @Column(name="loai_minh_chung_id",nullable=false) Long typeId;
        @Column(name="chu_the",nullable=false,columnDefinition="nvarchar(128)") String subject;
        @Column(name="ngu_canh_id",nullable=false) Long contextId;
        @Column(name="muc_bo_sung_id") Long itemId;
        @Column(name="ket_qua",nullable=false,columnDefinition="nvarchar(32)") String result;
        @Column(name="ly_do",columnDefinition="nvarchar(4000)") String reason;
        @Column(name="loai_thoi_han",nullable=false,columnDefinition="nvarchar(32)") String expiryKind;
        @Column(name="ngay_cap") LocalDate issuedOn;
        @Column(name="ngay_het_han") LocalDate expiresOn;
        @Column(name="chung_minh_tu") LocalDate proofFrom;
        @Column(name="chung_minh_den") LocalDate proofUntil;
        @Column(name="quy_tac_ap_dung",nullable=false,columnDefinition="nvarchar(max)") String rules;
        @Column(name="xac_nhan_nguon_id") Long sourceId;
        @Column(name="thay_the_id") Long previousId;
        @Column(name="nguoi_xac_nhan_id",nullable=false) Long actorId;
        @Column(name="thoi_diem_xac_nhan",nullable=false,columnDefinition="datetimeoffset(7)") OffsetDateTime at;
    }
    @Entity(name="ELConfirmationBasis") @Table(name="mghp_can_cu_xac_nhan_minh_chung",schema="dbo")
    static class ConfirmationBasis extends Row {
        @Column(name="xac_nhan_id",nullable=false) Long confirmationId;
        @Column(name="giay_to_id",nullable=false) Long documentId;
        @Column(name="kiem_tra_id",nullable=false) Long checkId;
        @Column(name="loai_kiem_tra",nullable=false,columnDefinition="nvarchar(128)") String kind;
    }
    @Entity(name="ELSealedSource") @Table(name="mghp_nguon_chot_dot",schema="dbo")
    static class SealedSource extends Row {
        @Column(name="dot_xet_id",nullable=false) Long roundId;
        @Column(name="qua_trinh_hoc_id",nullable=false) Long processId;
        @Column(name="hoc_ky_id",nullable=false) Long semesterId;
        @Column(name="ma_pham_vi",nullable=false,columnDefinition="nvarchar(128)") String scope;
        @Column(name="phien_ban_giao_thuc",nullable=false) Integer protocol;
        @Column(name="du_lieu_nguon",nullable=false,columnDefinition="nvarchar(max)") String payload;
        @Column(name="sha256",nullable=false,columnDefinition="char(64)") String hash;
        @Column(name="nguoi_chot_id",nullable=false) Long actorId;
        @Column(name="thoi_diem_chot",nullable=false,columnDefinition="datetimeoffset(7)") OffsetDateTime at;
    }
    @Entity(name="ELSealedMember") @Table(name="mghp_thanh_phan_nguon_chot",schema="dbo")
    static class SealedMember extends Row {
        @Column(name="nguon_chot_id",nullable=false) Long sourceId;
        @Column(name="danh_gia_id",nullable=false) Long evaluationId;
        @Column(name="ngu_canh_id") Long contextId;
        @Column(name="xac_nhan_id") Long confirmationId;
        @Column(name="giay_to_id") Long documentId;
        @Column(name="du_lieu_nguon",nullable=false,columnDefinition="nvarchar(max)") String payload;
        @Column(name="sha256",nullable=false,columnDefinition="char(64)") String hash;
    }
}
