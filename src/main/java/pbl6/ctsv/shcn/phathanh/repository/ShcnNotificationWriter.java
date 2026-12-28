package pbl6.ctsv.shcn.phathanh.repository;

import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.phathanh.dto.PhatHanhDtos.*;

/** One notice per class; direct inbox delivery. Both batch inserts join the caller's SQL transaction. */
public class ShcnNotificationWriter {
    private final JdbcTemplate jdbc;

    public ShcnNotificationWriter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Faculty step/state/artifact and inbox deliveries commit together, once per completed work item. */
    public void facultyReport(long report, long actor, String faculty, boolean remindHead,
            List<Long> recipients, OffsetDateTime now) {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Notification must join signing transaction");
        var people = new LinkedHashSet<>(recipients);
        long id = Objects.requireNonNull(jdbc.queryForObject(
                """
   INSERT dbo.thong_bao(ma_phan_he,tieu_de,noi_dung,nhom_phan_loai,loai_doi_tuong,doi_tuong_id,lan_sua_doi_doi_tuong,url_thao_tac,la_quan_trong,trang_thai,thoi_diem_cong_bo,nguoi_tao_id,thoi_diem_tao)
   VALUES(N'SHCN',?,?,N'shcn',N'shcn_bao_cao_khoa',?,1,?,1,N'published',?,?,?);SELECT CAST(SCOPE_IDENTITY() AS bigint)
   """,
                Long.class, remindHead ? "Báo cáo Khoa chờ Trưởng khoa ký" : "Khoa đã nộp báo cáo SHCN",
                remindHead
                        ? "Thư ký Khoa " + faculty + " đã ký báo cáo. Mời Trưởng khoa kiểm tra và ký gửi CTSV."
                        : "Khoa " + faculty
                                + " đã hoàn tất ký báo cáo SHCN và gửi kiến nghị được chọn đến CTSV.",
                Long.toString(report), "/shcn/bao-cao-khoa?id=" + report, now, actor, now));
        jdbc.batchUpdate(
                "INSERT dbo.doi_tuong_nhan_thong_bao(thong_bao_id,loai_doi_tuong_nhan,ma_phan_he,nguoi_dung_id) VALUES(?,N'user',N'SHCN',?)",
                people, 500, (p, user) -> {
                    p.setLong(1, id);
                    p.setLong(2, user);
                });
        jdbc.batchUpdate(
                "INSERT dbo.nguoi_nhan_thong_bao(thong_bao_id,nguoi_dung_id,thoi_diem_chuyen_thanh_cong,thoi_diem_tao) VALUES(?,?,?,?)",
                people, 500, (p, user) -> {
                    p.setLong(1, id);
                    p.setLong(2, user);
                    p.setObject(3, now);
                    p.setObject(4, now);
                });
    }

    /** BB-02 completion joins the artifact/state transaction. Recipients come from the pinned schedule only. */
    public void remindTeacher(long minutes, long actor, long teacher, String classroom, OffsetDateTime now) {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Notification must join signing transaction");
        long id = Objects.requireNonNull(jdbc.queryForObject(
                """
   INSERT dbo.thong_bao(ma_phan_he,tieu_de,noi_dung,nhom_phan_loai,loai_doi_tuong,doi_tuong_id,lan_sua_doi_doi_tuong,url_thao_tac,la_quan_trong,trang_thai,thoi_diem_cong_bo,nguoi_tao_id,thoi_diem_tao)
   VALUES(N'SHCN',N'Biên bản lớp chờ GVCN ký',?,N'shcn',N'shcn_bien_ban_lop',?,1,?,1,N'published',?,?,?);SELECT CAST(SCOPE_IDENTITY() AS bigint)
   """,
                Long.class,
                "Lớp trưởng lớp " + classroom + " đã ký biên bản. Mời GVCN kiểm tra và ký hoàn tất.",
                Long.toString(minutes), "/shcn/bien-ban-lop?id=" + minutes, now, actor, now));
        jdbc.update(
                "INSERT dbo.doi_tuong_nhan_thong_bao(thong_bao_id,loai_doi_tuong_nhan,ma_phan_he,nguoi_dung_id) VALUES(?,N'user',N'SHCN',?)",
                id, teacher);
        jdbc.update(
                "INSERT dbo.nguoi_nhan_thong_bao(thong_bao_id,nguoi_dung_id,thoi_diem_chuyen_thanh_cong,thoi_diem_tao) VALUES(?,?,?,?)",
                id, teacher, now, now);
    }

    public static String content(String round, String semester, ClassRow row, String template) {
        return "Đợt: " + round + ". Học kỳ: " + semester + ". Lớp: " + row.tenLop() + " (" + row.maLop()
                + "). Ngày họp: " + row.date() + ". Tiết: " + row.first() + "–" + row.last() + ". Hình thức: "
                + ("ONLINE".equals(row.mode()) ? "Trực tuyến / Ms Teams" : "Trực tiếp tại phòng " + row.room())
                + ". GVCN: " + row.tenGiaoVien() + ". Mẫu biên bản: " + template
                + ". Lớp trưởng lập biên bản theo mẫu đã phát hành.";
    }

    public long write(long dot, long actor, ClassRow row, List<Recipient> recipients, String round,
            String semester, String template, String title, OffsetDateTime now) {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Notification must join publishing transaction");
        var people = new LinkedHashMap<Long, Recipient>();
        for (var r : recipients)
            people.putIfAbsent(r.userId(), r);
        long id = Objects.requireNonNull(jdbc.queryForObject(
                """
   INSERT dbo.thong_bao(ma_phan_he,tieu_de,noi_dung,nhom_phan_loai,loai_doi_tuong,doi_tuong_id,lan_sua_doi_doi_tuong,url_thao_tac,la_quan_trong,trang_thai,thoi_diem_cong_bo,nguoi_tao_id,thoi_diem_tao)
   VALUES(N'SHCN',?,?,N'shcn',N'shcn_lich_hop',?,1,?,1,N'published',?,?,?);SELECT CAST(SCOPE_IDENTITY() AS bigint)
   """,
                Long.class, title, content(round, semester, row, template), Long.toString(row.id()),
                "/shcn/lich-hop?dot=" + dot, now, actor, now));
        jdbc.batchUpdate(
                "INSERT dbo.doi_tuong_nhan_thong_bao(thong_bao_id,loai_doi_tuong_nhan,ma_phan_he,lop_id,nguoi_dung_id) VALUES(?,?,N'SHCN',?,?)",
                people.values(), 500, (p, r) -> {
                    p.setLong(1, id);
                    p.setString(2, r.group());
                    p.setLong(3, row.classId());
                    p.setLong(4, r.userId());
                });
        jdbc.batchUpdate(
                """
   INSERT dbo.nguoi_nhan_thong_bao(thong_bao_id,nguoi_dung_id,thoi_diem_chuyen_thanh_cong,thoi_diem_tao)
   SELECT ?,?,?,? WHERE NOT EXISTS(SELECT 1 FROM dbo.nguoi_nhan_thong_bao WITH(UPDLOCK,HOLDLOCK) WHERE thong_bao_id=? AND nguoi_dung_id=?)
   """,
                people.values(), 500, (p, r) -> {
                    p.setLong(1, id);
                    p.setLong(2, r.userId());
                    p.setObject(3, now);
                    p.setObject(4, now);
                    p.setLong(5, id);
                    p.setLong(6, r.userId());
                });
        return id;
    }
}
