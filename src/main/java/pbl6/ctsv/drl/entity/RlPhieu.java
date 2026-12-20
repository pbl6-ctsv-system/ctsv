package pbl6.ctsv.drl.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import org.hibernate.type.SqlTypes;

/** Internal DRL mapping for dbo.RLPhieu; all foreign keys are scalar CTSV identities. */
@Entity
@Table(name = "`RLPhieu`", schema = "dbo")
@DynamicInsert
@DynamicUpdate
public class RlPhieu extends DrlEntity {
    @Column(name = "`LopDotID`", nullable = false)
    private Long lopDotId;

    @Column(name = "`HocKyID`", nullable = false, updatable = false)
    private Long hocKyId;

    @Column(name = "`SinhVienID`", nullable = false)
    private Long sinhVienId;

    // Captured by the roster write. Legacy ballots can have an incomplete snapshot.
    @Column(name = "`LoaiLopGhep`", insertable = false, updatable = false)
    private Boolean loaiLopGhep;

    @Column(name = "`KhoaHocID`", insertable = false, updatable = false)
    private Long khoaHocId;

    @Nationalized
    @Column(name = "`MaKhoaHoc`", length = 128, insertable = false, updatable = false)
    private String maKhoaHoc;

    @Nationalized
    @Column(name = "`HeDaoTao`", length = 16, insertable = false, updatable = false)
    private String heDaoTao;

    @Column(name = "`LopDaoTaoID`", insertable = false, updatable = false)
    private Long lopDaoTaoId;

    @Column(name = "`XacNhanSV`", nullable = false, columnDefinition = "bit")
    private Boolean xacNhanSv = false;

    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "`NgayXNSV`", columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime ngayXnSv;

    @Column(name = "`XacNhanLop`", nullable = false, columnDefinition = "bit")
    private Boolean xacNhanLop = false;

    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "`NgayXNLop`", columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime ngayXnLop;

    @JdbcTypeCode(SqlTypes.TINYINT)
    @Column(name = "`ThamDuHop`", columnDefinition = "tinyint")
    private Short thamDuHop;

    @Column(name = "`KhongDanhGia`", nullable = false, columnDefinition = "bit")
    private Boolean khongDanhGia = false;

    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "`HanGiaHanSV`", columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime hanGiaHanSv;

    @Column(name = "`TongDiemLopChot`", precision = 5, scale = 2)
    private BigDecimal tongDiemLopChot;

    @Nationalized
    @Column(name = "`NguonDiemLopChot`", length = 32)
    private String nguonDiemLopChot;

    public Long getLopDotId() {
        return lopDotId;
    }

    public void setLopDotId(Long lopDotId) {
        this.lopDotId = lopDotId;
    }

    public Long getHocKyId() {
        return hocKyId;
    }

    public void setHocKyId(Long hocKyId) {
        this.hocKyId = hocKyId;
    }

    public Long getSinhVienId() {
        return sinhVienId;
    }

    public void setSinhVienId(Long sinhVienId) {
        this.sinhVienId = sinhVienId;
    }

    public Boolean getLoaiLopGhep() {
        return loaiLopGhep;
    }

    public Long getKhoaHocId() {
        return khoaHocId;
    }

    public String getMaKhoaHoc() {
        return maKhoaHoc;
    }

    public String getHeDaoTao() {
        return heDaoTao;
    }

    public Long getLopDaoTaoId() {
        return lopDaoTaoId;
    }

    public Boolean getXacNhanSv() {
        return xacNhanSv;
    }

    public void setXacNhanSv(Boolean xacNhanSv) {
        this.xacNhanSv = xacNhanSv;
    }

    public OffsetDateTime getNgayXnSv() {
        return ngayXnSv;
    }

    public void setNgayXnSv(OffsetDateTime ngayXnSv) {
        this.ngayXnSv = ngayXnSv;
    }

    public Boolean getXacNhanLop() {
        return xacNhanLop;
    }

    public void setXacNhanLop(Boolean xacNhanLop) {
        this.xacNhanLop = xacNhanLop;
    }

    public OffsetDateTime getNgayXnLop() {
        return ngayXnLop;
    }

    public void setNgayXnLop(OffsetDateTime ngayXnLop) {
        this.ngayXnLop = ngayXnLop;
    }

    public Short getThamDuHop() {
        return thamDuHop;
    }

    public void setThamDuHop(Short thamDuHop) {
        this.thamDuHop = thamDuHop;
    }

    public Boolean getKhongDanhGia() {
        return khongDanhGia;
    }

    public void setKhongDanhGia(Boolean khongDanhGia) {
        this.khongDanhGia = khongDanhGia;
    }

    public OffsetDateTime getHanGiaHanSv() {
        return hanGiaHanSv;
    }

    public void setHanGiaHanSv(OffsetDateTime hanGiaHanSv) {
        this.hanGiaHanSv = hanGiaHanSv;
    }

    public BigDecimal getTongDiemLopChot() {
        return tongDiemLopChot;
    }

    public void setTongDiemLopChot(BigDecimal tongDiemLopChot) {
        this.tongDiemLopChot = tongDiemLopChot;
    }

    public String getNguonDiemLopChot() {
        return nguonDiemLopChot;
    }

    public void setNguonDiemLopChot(String nguonDiemLopChot) {
        this.nguonDiemLopChot = nguonDiemLopChot;
    }
}

