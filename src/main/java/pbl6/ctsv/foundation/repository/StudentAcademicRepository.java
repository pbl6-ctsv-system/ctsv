package pbl6.ctsv.foundation.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.StudentAcademicSource;

@Repository
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class StudentAcademicRepository implements StudentAcademicSource {
    private final JdbcTemplate jdbc;private final ObjectMapper json;
    public StudentAcademicRepository(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    private static final String DATA="""
        WITH selected AS (
          SELECT reference,studentId,referenceDate FROM OPENJSON(?)
          WITH(reference bigint '$.reference',studentId bigint '$.studentId',referenceDate date '$.date')
        ), scores AS (
          SELECT q.reference,q.referenceDate,
            CASE WHEN k.total=1 THEN k.id END AS semester_id,
            CASE WHEN k.total=1 THEN k.name END AS semester_name,
            CASE WHEN k.total=1 THEN k.academic_year END AS academic_year,
            CASE WHEN k.total=1 AND h.total=1 AND h.average BETWEEN 0 AND 10 THEN h.average END AS average,
            CASE WHEN k.total=1 AND h.total=1 AND h.conduct BETWEEN 0 AND 100 THEN h.conduct END AS conduct,
            CASE WHEN k.total=0 THEN 'SEMESTER_UNAVAILABLE' WHEN k.total>1 THEN 'SEMESTER_AMBIGUOUS'
              WHEN h.total=0 THEN 'ACADEMIC_UNAVAILABLE' WHEN h.total>1 THEN 'ACADEMIC_AMBIGUOUS'
              WHEN h.average IS NULL OR h.conduct IS NULL OR h.average NOT BETWEEN 0 AND 10 OR h.conduct NOT BETWEEN 0 AND 100
                THEN 'SCORES_INCOMPLETE' ELSE 'AVAILABLE' END AS status
          FROM selected q
          OUTER APPLY(SELECT COUNT_BIG(*) total,MIN(id) id,MIN(COALESCE(NULLIF(LTRIM(RTRIM(ten)),N''),ma)) name,MIN(NULLIF(LTRIM(RTRIM(nam_hoc_nguon)),N'')) academic_year
            FROM dbo.hoc_ky WHERE dang_hien_dien_nguon=1 AND q.referenceDate BETWEEN ngay_bat_dau AND ngay_ket_thuc)k
          OUTER APPLY(SELECT COUNT_BIG(*) total,MIN(diem_tb_hoc_tap_he_10) average,
              MIN(TRY_CONVERT(decimal(28,10),NULLIF(REPLACE(LTRIM(RTRIM(diem_ren_luyen_nguon)),',','.'),''))) conduct
            FROM dbo.du_lieu_hoc_vu_dong_bo WHERE sinh_vien_id=q.studentId AND hoc_ky_id=k.id
              AND k.total=1 AND dang_hien_dien_nguon=1)h
        ) SELECT * FROM scores
        """;
    @Override public List<Scores> read(List<AtDate> requests){
        if(requests==null||requests.size()>200)throw new IllegalArgumentException("At most 200 academic lookups");
        return query(requests,null,null,0,0);
    }
    @Override public List<Scores> pageByScore(List<AtDate> requests,Metric metric,Direction direction,int page,int size){
        if(metric==null||direction==null||page<0||size<1||size>50)throw new IllegalArgumentException("Invalid academic ordering");
        return query(requests,metric,direction,page,size);
    }
    private List<Scores> query(List<AtDate> requests,Metric metric,Direction direction,int page,int size){
        if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Academic lookup requires caller TX");
        if(requests==null)throw new IllegalArgumentException("Academic requests required");
        var keys=new HashSet<Long>();
        for(var q:requests)if(q==null||q.reference()<1||q.studentId()<1||q.date()==null||!keys.add(q.reference()))throw new IllegalArgumentException("Unique positive references and dates required");
        if(requests.isEmpty())return List.of();
        String body;try{body=json.writeValueAsString(requests.stream().map(q->Map.of("reference",q.reference(),"studentId",q.studentId(),"date",q.date().toString())).toList());}catch(Exception e){throw new IllegalStateException(e);}
        String order=" ORDER BY reference DESC";var args=new ArrayList<Object>();args.add(body);
        if(metric!=null){String column=metric==Metric.AVERAGE?"average":"conduct";order=" ORDER BY CASE WHEN "+column+" IS NULL THEN 1 ELSE 0 END,"+column+" "+direction.name()+",reference DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY";args.add(Math.multiplyExact(page,size));args.add(size);}
        return jdbc.query(DATA+order,(r,n)->new Scores(r.getLong("reference"),r.getDate("referenceDate").toLocalDate(),r.getObject("semester_id",Long.class),r.getString("semester_name"),r.getString("academic_year"),r.getBigDecimal("average"),r.getBigDecimal("conduct"),r.getString("status")),args.toArray());
    }
}
