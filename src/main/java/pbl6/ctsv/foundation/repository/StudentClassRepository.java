package pbl6.ctsv.foundation.repository;

import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Collections;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class StudentClassRepository implements pbl6.ctsv.foundation.api.StudentClassSource {
    private final JdbcTemplate jdbc;
    public StudentClassRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    @Override public Profile profile(long id){
        if(!org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Profile requires caller transaction");
        if(id<1)throw new IllegalArgumentException("Positive student ID required");
        return jdbc.query("""
            SELECT s.id,s.mssv,s.ho_ten,COALESCE(NULLIF(LTRIM(RTRIM(l.ten)),N''),l.ma),d.ten,s.dang_hien_dien_nguon
            FROM dbo.sinh_vien s LEFT JOIN dbo.lop_sinh_hoat l ON l.id=s.lop_hien_tai_id
            LEFT JOIN dbo.don_vi d ON d.id=l.khoa_quan_ly_id WHERE s.id=?
            """,(r,n)->new Profile(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5),r.getBoolean(6)),id)
            .stream().findFirst().orElseThrow(()->new pbl6.ctsv.foundation.api.FoundationAccess.Failure(409,"STUDENT_PROFILE_UNAVAILABLE","studentId"));
    }
    @Override public Map<Long,String> labels(List<Long> ids){
        if(!org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Student class lookup requires caller transaction");
        if(ids==null||ids.size()>200||ids.stream().anyMatch(id->id==null||id<1))
            throw new IllegalArgumentException("At most 200 positive student IDs required");
        if(ids.isEmpty())return Map.of();
        var result=new HashMap<Long,String>();
        jdbc.query("SELECT s.id,COALESCE(NULLIF(LTRIM(RTRIM(l.ten)),N''),NULLIF(LTRIM(RTRIM(l.ma)),N'')) AS label "
            +"FROM dbo.sinh_vien s JOIN dbo.lop_sinh_hoat l ON l.id=s.lop_hien_tai_id WHERE s.id IN ("
            +String.join(",",Collections.nCopies(ids.size(),"?"))+")",
            rs->{String label=rs.getString("label");if(label!=null)result.put(rs.getLong("id"),label);},ids.toArray());
        return Map.copyOf(result);
    }
}
