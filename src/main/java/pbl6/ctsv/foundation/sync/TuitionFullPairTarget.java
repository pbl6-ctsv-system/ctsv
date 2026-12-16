package pbl6.ctsv.foundation.sync;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Transaction-owned projection writer. Existing manual/legacy identities are never adopted. */
final class TuitionFullPairTarget {
    private record Student(long id, String code) {}
    private record Plan(long id, String code) {}

    static void apply(Connection c, long source, TuitionAggregation input, UUID paidRun, UUID dueRun) throws SQLException {
        if (c.getAutoCommit()) throw new IllegalStateException("Pair transaction required");
        Map<String, Student> students = new HashMap<>();
        try (var s = c.prepareStatement("SELECT id,ma_dinh_danh_ben_ngoai,ma_ho_so_nguon FROM dbo.sinh_vien WITH(HOLDLOCK) WHERE he_thong_nguon_id=? AND dang_hien_dien_nguon=1")) {
            s.setLong(1, source);
            try (var r = s.executeQuery()) { while(r.next()) students.put(r.getString(2),new Student(r.getLong(1),r.getString(3))); }
        }
        Map<String, Plan> plans = new HashMap<>(); Map<String, Long> canonicalPlans = new HashMap<>();
        try (var s = c.prepareStatement("SELECT id,ma_dinh_danh_ben_ngoai,ma FROM dbo.hoc_ky WITH(HOLDLOCK) WHERE he_thong_nguon_id=? AND dang_hien_dien_nguon=1")) {
            s.setLong(1,source);
            try(var r=s.executeQuery()) { while(r.next()) {
                plans.put(r.getString(2),new Plan(r.getLong(1),r.getString(3)));
                if(canonicalPlans.put(r.getString(3),r.getLong(1))!=null) throw new IllegalStateException("PARENT_MISSING");
            }}
        }
        for(var ref:input.planCodes().entrySet()) {
            var plan=plans.get(ref.getKey());
            if(plan==null || !ref.getValue().equals(plan.code())) throw new IllegalStateException("PARENT_MISSING");
        }
        try(var s=c.createStatement()) { s.execute("""
                CREATE TABLE #tuition_full_pair(student_id bigint NOT NULL,semester_id bigint NOT NULL,
                    identity_code nvarchar(128) COLLATE DATABASE_DEFAULT NOT NULL,
                    student_code nvarchar(128) COLLATE DATABASE_DEFAULT NOT NULL,
                    semester_code nvarchar(4) COLLATE DATABASE_DEFAULT NOT NULL,
                    paid decimal(28,10) NOT NULL,due decimal(28,10) NOT NULL,
                    row_hash char(64) COLLATE DATABASE_DEFAULT NOT NULL,
                    PRIMARY KEY(student_id,semester_id));
                """); }
        try(var s=c.prepareStatement("INSERT #tuition_full_pair VALUES(?,?,?,?,?,?,?,?)")) {
            int count=0;
            for(var row:input.acceptedRows()) {
                Student student=students.get(row.studentSourceId()); Long semester=canonicalPlans.get(row.semesterCode());
                if(student==null || semester==null || !row.studentRecordCode().equals(student.code()))
                    throw new IllegalStateException("PARENT_MISSING");
                BigDecimal paid=row.paid()==null?BigDecimal.ZERO:row.paid();
                BigDecimal due=row.due()==null?BigDecimal.ZERO:row.due();
                String identity="tuition:"+row.studentSourceId()+":"+row.semesterCode();
                String hash=DurableSyncStore.hash(TuitionAggregation.MAPPING_VERSION+"|"+identity+"|"+row.studentRecordCode()+"|"
                        +paid.stripTrailingZeros().toPlainString()+"|"+due.stripTrailingZeros().toPlainString());
                s.setLong(1,student.id()); s.setLong(2,semester); s.setNString(3,identity);
                s.setNString(4,row.studentRecordCode()); s.setNString(5,row.semesterCode());
                s.setBigDecimal(6,paid); s.setBigDecimal(7,due); s.setString(8,hash); s.addBatch();
                if(++count%500==0) s.executeBatch();
            }
            s.executeBatch();
        }
        // Serialize on exact business keys. Conflicting legacy/current/manual rows require an explicit reviewed reconciliation.
        try(var s=c.prepareStatement("""
                SELECT TOP(1) h.id FROM dbo.hoc_phi_sinh_vien_ky h WITH(UPDLOCK,HOLDLOCK)
                WHERE (h.he_thong_nguon_id=? AND h.dang_hien_dien_nguon=1 AND h.hoc_ky_ma_goc_nguon LIKE '%21')
                   OR EXISTS(SELECT 1 FROM #tuition_full_pair t WHERE h.sinh_vien_id=t.student_id AND h.hoc_ky_id=t.semester_id
                     AND (h.dang_hien_dien_nguon=1 OR (h.he_thong_nguon_id=? AND h.ma_dinh_danh_ben_ngoai=t.identity_code))
                     AND (h.he_thong_nguon_id<>? OR h.phien_ban_anh_xa<>? OR h.ma_dinh_danh_ben_ngoai<>t.identity_code))
                """)) {
            s.setLong(1,source); s.setLong(2,source); s.setLong(3,source); s.setNString(4,TuitionAggregation.MAPPING_VERSION);
            try(var r=s.executeQuery()) { if(r.next()) throw new IllegalStateException("BASELINE_CONFIRMATION_REQUIRED"); }
        }
        try(var s=c.prepareStatement("""
                UPDATE h SET hoc_phi_da_nop=t.paid,hoc_phi=t.due,dang_hien_dien_nguon=1,
                    sha256_ban_ghi_nguon=t.row_hash,luot_thuc_nop_id=?,luot_phai_nop_id=?,
                    thoi_diem_dong_bo=SYSUTCDATETIME(),thoi_diem_cap_nhat=SYSUTCDATETIME()
                FROM dbo.hoc_phi_sinh_vien_ky h JOIN #tuition_full_pair t
                    ON h.he_thong_nguon_id=? AND h.ma_dinh_danh_ben_ngoai=t.identity_code
                WHERE h.phien_ban_anh_xa=? AND (h.sha256_ban_ghi_nguon<>t.row_hash OR h.dang_hien_dien_nguon=0);
                INSERT dbo.hoc_phi_sinh_vien_ky(sinh_vien_id,hoc_ky_id,hoc_phi_da_nop,hoc_phi,
                    hoc_ky_ma_goc_nguon,ma_ho_so_goc_nguon,he_thong_nguon_id,ma_dinh_danh_ben_ngoai,
                    thoi_diem_dong_bo,thoi_diem_tao,thoi_diem_cap_nhat,sha256_ban_ghi_nguon,phien_ban_anh_xa,
                    trang_thai_chuan_hoa,dang_hien_dien_nguon,luot_thuc_nop_id,luot_phai_nop_id)
                SELECT t.student_id,t.semester_id,t.paid,t.due,t.semester_code,t.student_code,?,t.identity_code,
                    SYSUTCDATETIME(),SYSUTCDATETIME(),SYSUTCDATETIME(),t.row_hash,?,N'VALID',1,?,?
                FROM #tuition_full_pair t WHERE NOT EXISTS(SELECT 1 FROM dbo.hoc_phi_sinh_vien_ky h WITH(UPDLOCK,HOLDLOCK)
                    WHERE h.he_thong_nguon_id=? AND h.ma_dinh_danh_ben_ngoai=t.identity_code);
                UPDATE h SET dang_hien_dien_nguon=0,thoi_diem_dong_bo=SYSUTCDATETIME(),thoi_diem_cap_nhat=SYSUTCDATETIME(),
                    luot_thuc_nop_id=?,luot_phai_nop_id=?
                FROM dbo.hoc_phi_sinh_vien_ky h WHERE h.he_thong_nguon_id=? AND h.phien_ban_anh_xa=?
                    AND h.dang_hien_dien_nguon=1 AND NOT EXISTS(SELECT 1 FROM #tuition_full_pair t
                        WHERE h.ma_dinh_danh_ben_ngoai=t.identity_code);
                DROP TABLE #tuition_full_pair;
                """)) {
            s.setObject(1,paidRun); s.setObject(2,dueRun); s.setLong(3,source); s.setNString(4,TuitionAggregation.MAPPING_VERSION);
            s.setLong(5,source); s.setNString(6,TuitionAggregation.MAPPING_VERSION); s.setObject(7,paidRun); s.setObject(8,dueRun);
            s.setLong(9,source); s.setObject(10,paidRun); s.setObject(11,dueRun);
            s.setLong(12,source); s.setNString(13,TuitionAggregation.MAPPING_VERSION); executeAll(s);
        }
    }

    /** SQL Server may report a later statement's constraint error after earlier update counts. */
    static void executeAll(java.sql.PreparedStatement statement) throws SQLException {
        boolean result=statement.execute();
        while(result || statement.getUpdateCount()!=-1)
            result=statement.getMoreResults(java.sql.Statement.CLOSE_CURRENT_RESULT);
    }
}
