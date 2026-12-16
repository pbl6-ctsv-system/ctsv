package pbl6.ctsv.drl.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Nationalized;
import org.hibernate.annotations.TimeZoneStorage;
import org.hibernate.annotations.TimeZoneStorageType;
import org.hibernate.type.SqlTypes;

/** Read mapping for the adjustment ledger. Ledger writes belong to the adjustment transaction. */
@Entity
@Table(name = "`RLDieuChinhDiem`", schema = "dbo")
@Immutable
public class RlDieuChinhDiem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "`ID`", nullable = false)
    private Long id;

    @Column(name = "`PhieuID`", nullable = false)
    private Long phieuId;

    @Column(name = "`LanDieuChinh`", nullable = false)
    private Integer lanDieuChinh;

    @Column(name = "`TongDiemTruoc`", nullable = false, precision = 5, scale = 2)
    private BigDecimal tongDiemTruoc;

    @Column(name = "`TongDiemSau`", nullable = false, precision = 5, scale = 2)
    private BigDecimal tongDiemSau;

    @Column(name = "`XepLoaiTruocID`", nullable = false)
    private Long xepLoaiTruocId;

    @Column(name = "`XepLoaiSauID`", nullable = false)
    private Long xepLoaiSauId;

    @Nationalized
    @Column(name = "`LyDo`", nullable = false, length = 2000)
    private String lyDo;

    @Column(name = "`TepToTrinhID`", nullable = false)
    private Long tepToTrinhId;

    @Column(name = "`NguoiDieuChinhID`", nullable = false)
    private Long nguoiDieuChinhId;

    @TimeZoneStorage(TimeZoneStorageType.NATIVE)
    @Column(name = "`ThoiDiemDieuChinh`", nullable = false, columnDefinition = "datetimeoffset(7)")
    private OffsetDateTime thoiDiemDieuChinh;

    @Column(name = "`PhienBanKetQuaSau`", nullable = false)
    private Long phienBanKetQuaSau;

    @JdbcTypeCode(SqlTypes.UUID)
    @Column(name = "`MaChongTrung`", nullable = false, columnDefinition = "uniqueidentifier")
    private UUID maChongTrung;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "`MaBamYeuCau`", nullable = false, length = 64, columnDefinition = "char(64)")
    private String maBamYeuCau;

    protected RlDieuChinhDiem() {}

    public Long getId() { return id; }
    public Long getPhieuId() { return phieuId; }
    public Integer getLanDieuChinh() { return lanDieuChinh; }
    public BigDecimal getTongDiemTruoc() { return tongDiemTruoc; }
    public BigDecimal getTongDiemSau() { return tongDiemSau; }
    public Long getXepLoaiTruocId() { return xepLoaiTruocId; }
    public Long getXepLoaiSauId() { return xepLoaiSauId; }
    public String getLyDo() { return lyDo; }
    public Long getTepToTrinhId() { return tepToTrinhId; }
    public Long getNguoiDieuChinhId() { return nguoiDieuChinhId; }
    public OffsetDateTime getThoiDiemDieuChinh() { return thoiDiemDieuChinh; }
    public Long getPhienBanKetQuaSau() { return phienBanKetQuaSau; }
    public UUID getMaChongTrung() { return maChongTrung; }
    public String getMaBamYeuCau() { return maBamYeuCau; }
}
