package pbl6.ctsv.hocbong.kkht.dotxet.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "kkht_dot_xet", schema = "dbo")
public class DotXet {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Long id;

    @Column(name = "hoc_ky_id", nullable = true)
    private Long hocKyId;

    @Column(name = "anh_xa_ky_nguon_id", nullable = true)
    private Long sourceMappingId;
    @Column(name="hoc_ky_foundation_id") private Long hocKyFoundationId;
    public Long getHocKyFoundationId(){return hocKyFoundationId;}
    public void setHocKyFoundationId(Long value){hocKyFoundationId=value;}

    @Column(name = "so_dot", nullable = false)
    private Integer number;

    @Nationalized
    @Column(name = "ten_dot", nullable = false, length = 512)
    private String name;

    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "mo_luc", columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime opensAt;

    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "chot_luc", columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime closedAt;

    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "moc_chot_hoc_phi", columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime tuitionSnapshotAt;

    @Column(name = "quy_tac_id")
    private Long phienQuyTacId;
    @Column(name="ap_dung_dieu_kien_tot_nghiep") private Boolean applyGraduationEligibility;
    @Nationalized @Column(name="loc_loai_ctdt",length=16) private String programTypeFilter;
    @Column(name="phien_ban_dau_vao",nullable=false) private Integer inputRevision=0;

    @Nationalized
    @Column(name = "trang_thai", nullable = false, length = 32)
    private String status;

    @Column(name = "nguoi_tao_id", nullable = false)
    private Long createdBy;

    @Column(name="pham_vi_hien_tai_id")
    private Long phamViHienTaiId;

    @JdbcTypeCode(SqlTypes.UUID)
    @Column(name="ma_lenh_khoi_tao", columnDefinition="uniqueidentifier")
    private UUID maLenhTao;

    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name="bam_lenh_khoi_tao", length=32, columnDefinition="binary(32)")
    private byte[] bamLenhTao;

    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "phien_ban_ky_thuat", nullable = false, length = 8,
            columnDefinition = "rowversion", insertable = false, updatable = false)
    private byte[] version;

    @Column(name="bo_du_lieu_hien_tai_id") private Long boDuLieuHienTaiId;
    public Long getBoDuLieuHienTaiId(){return boDuLieuHienTaiId;}
    public void setBoDuLieuHienTaiId(Long value){boDuLieuHienTaiId=value;}
    public Long getId() { return id; }
    public Long getHocKyId() { return hocKyId; }
    public void setHocKyId(Long hocKyId) { this.hocKyId = hocKyId; }
    public Long getSourceMappingId() { return sourceMappingId; }
    public void setSourceMappingId(Long sourceMappingId) { this.sourceMappingId = sourceMappingId; }
    public Integer getNumber() { return number; }
    public void setNumber(Integer number) { this.number = number; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public OffsetDateTime getOpensAt() { return opensAt; }
    public void setOpensAt(OffsetDateTime opensAt) { this.opensAt = opensAt; }
    public OffsetDateTime getClosedAt() { return closedAt; }
    public void setClosedAt(OffsetDateTime closedAt) { this.closedAt = closedAt; }
    public OffsetDateTime getTuitionSnapshotAt() { return tuitionSnapshotAt; }
    public void setTuitionSnapshotAt(OffsetDateTime tuitionSnapshotAt) { this.tuitionSnapshotAt = tuitionSnapshotAt; }
    public Long getPhienQuyTacId() { return phienQuyTacId; }
    public void setPhienQuyTacId(Long phienQuyTacId) { this.phienQuyTacId = phienQuyTacId; }
    public Boolean getApplyGraduationEligibility(){return applyGraduationEligibility;} public void setApplyGraduationEligibility(Boolean v){applyGraduationEligibility=v;}
    public String getProgramTypeFilter(){return programTypeFilter;} public void setProgramTypeFilter(String v){programTypeFilter=v;}
    public Integer getInputRevision(){return inputRevision;} public void setInputRevision(Integer v){inputRevision=v;}
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public byte[] getVersion() { return version == null ? null : version.clone(); }
    public Long getPhamViHienTaiId() { return phamViHienTaiId; }
    public void setPhamViHienTaiId(Long value) { phamViHienTaiId=value; }
    public UUID getMaLenhTao() { return maLenhTao; }
    public void setMaLenhTao(UUID value) { maLenhTao=value; }
    public byte[] getBamLenhTao() { return bamLenhTao==null?null:bamLenhTao.clone(); }
    public void setBamLenhTao(byte[] value) { bamLenhTao=value==null?null:value.clone(); }
}
