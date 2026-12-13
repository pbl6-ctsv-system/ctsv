package pbl6.ctsv.hocbong.kkht.kiemtra.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Nationalized;
import org.hibernate.type.SqlTypes;

/** Immutable submission identity; its single terminal transition uses SQL rowversion CAS. */
@Entity @Table(name = "hb_kiem_tra_ket_qua", schema = "dbo") @Immutable
public class KiemTraKetQua {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "dot_xet_id", nullable = false) private long dotXetId;
    @Column(name = "phien_id", nullable = false) private long phienId;
    @Column(name = "tai_lieu_id", nullable = false) private long taiLieuId;
    @Column(name = "phien_van_ban_id", nullable = false) private long phienVanBanId;
    @Column(name = "nguoi_gui_id", nullable = false) private long nguoiGuiId;
    @Column(name = "gui_luc", nullable = false, columnDefinition = "datetimeoffset(7)") private OffsetDateTime guiLuc;
    @Column(name = "ma_lenh_gui", nullable = false, columnDefinition = "uniqueidentifier") private UUID maLenhGui;
    @Column(name = "bam_lenh_gui", nullable = false, length = 43) private String bamLenhGui;
    @Column(name = "trang_thai", nullable = false, length = 24) private String trangThai;
    @Column(name = "nguoi_kiem_tra_id") private Long nguoiKiemTraId;
    @Column(name = "kiem_tra_luc", columnDefinition = "datetimeoffset(7)") private OffsetDateTime kiemTraLuc;
    @Nationalized @Column(name = "noi_dung_can_sua", length = 2000) private String noiDungCanSua;
    @Column(name = "ma_lenh_kiem_tra", columnDefinition = "uniqueidentifier") private UUID maLenhKiemTra;
    @Column(name = "bam_lenh_kiem_tra", length = 43) private String bamLenhKiemTra;
    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "phien_ban_ky_thuat", nullable = false, length = 8, columnDefinition = "rowversion", insertable = false, updatable = false)
    private byte[] phienBan;

    protected KiemTraKetQua() {}

    public KiemTraKetQua(long round, long revision, long document, long version, long actor,
                        OffsetDateTime now, UUID request, String intent) {
        dotXetId = round; phienId = revision; taiLieuId = document; phienVanBanId = version;
        nguoiGuiId = actor; guiLuc = now; maLenhGui = request; bamLenhGui = intent; trangThai = "submitted";
    }

    public Long getId() { return id; }
    public long getDotXetId() { return dotXetId; }
    public long getPhienId() { return phienId; }
    public long getTaiLieuId() { return taiLieuId; }
    public long getPhienVanBanId() { return phienVanBanId; }
    public long getNguoiGuiId() { return nguoiGuiId; }
    public OffsetDateTime getGuiLuc() { return guiLuc; }
    public UUID getMaLenhGui() { return maLenhGui; }
    public String getBamLenhGui() { return bamLenhGui; }
    public String getTrangThai() { return trangThai; }
    public Long getNguoiKiemTraId() { return nguoiKiemTraId; }
    public OffsetDateTime getKiemTraLuc() { return kiemTraLuc; }
    public String getNoiDungCanSua() { return noiDungCanSua; }
    public UUID getMaLenhKiemTra() { return maLenhKiemTra; }
    public String getBamLenhKiemTra() { return bamLenhKiemTra; }
    public byte[] getPhienBan() { return phienBan == null ? null : phienBan.clone(); }
}
