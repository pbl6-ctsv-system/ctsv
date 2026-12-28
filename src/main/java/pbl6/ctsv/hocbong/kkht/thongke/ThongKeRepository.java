package pbl6.ctsv.hocbong.kkht.thongke;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.phamvi.entity.NhomPhamVi;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos.ChuongTrinh;
import static pbl6.ctsv.hocbong.kkht.thongke.ThongKeDtos.*;

/** Read-only analytics: JPA scope snapshots, bounded scalar SQL across HB aggregates; no Foundation SQL or source bodies. */
public class ThongKeRepository {
    public record Root(long id,long semesterId,int number,String name,long scopeId,Long reviewId,Long runId,Long revisionId,int eligibleCount,Long generation,String resultHash,boolean assessed,boolean published) {}
    public record Run(long id,long roundId,long semesterId,long scopeId,long generation,Long publishedGeneration,String status,String pipeline,boolean completed,String hash,String manifest) {}
    private final EntityManager em;private final JdbcTemplate jdbc;private final ObjectMapper json;
    public ThongKeRepository(EntityManager em,JdbcTemplate jdbc,ObjectMapper json){this.em=em;this.jdbc=jdbc;this.json=json;}
    private void tx(){if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Statistics requires caller transaction");}
    public List<Long> semesterIds(){
        tx();var ids=em.createQuery("select distinct d.hocKyFoundationId from DotXet d where d.hocKyFoundationId is not null and d.phamViHienTaiId is not null and d.inputRevision>0",Long.class).setMaxResults(1001).getResultList();
        if(ids.size()>1000)throw HocBongFailure.invalid("academicYear");return ids;
    }
    public List<Root> rounds(List<Long> semesters){
        return rounds(semesters,null);
    }
    public List<Root> rounds(List<Long> semesters,Long roundId){
        tx();if(semesters.isEmpty())return List.of();
        String sql="""
            SELECT TOP(1001) d.id,d.hoc_ky_foundation_id,d.so_dot,d.ten_dot,COALESCE(c.scope_id,d.pham_vi_hien_tai_id) scope_id,
              c.review_id,c.run_id,c.revision_id,c.so_sv,c.generation,c.result_hash,
              CASE WHEN c.review_id IS NOT NULL OR (l.trang_thai='succeeded' AND l.published_generation=l.generation AND l.completed_at IS NOT NULL AND l.pipeline_version IN('KKHT-GROUPS-FULL-1','KKHT-GROUPS-FULL-2','KKHT-GROUPS-FULL-3','KKHT-GROUPS-FULL-4','KKHT-GROUPS-FULL-5')) THEN 1 ELSE 0 END assessed,
              CASE WHEN EXISTS(SELECT 1 FROM dbo.hb_cong_bo p WHERE p.kiem_tra_id=c.review_id) THEN 1 ELSE 0 END published,
              CASE WHEN c.review_id IS NULL OR(c.council_round=d.id AND c.council_semester=d.hoc_ky_foundation_id AND c.hoan_tat=1) THEN 1 ELSE 0 END valid
            FROM dbo.kkht_dot_xet d
            OUTER APPLY(SELECT TOP(1) v.id review_id,h.id revision_id,h.lan_xet_kkht_id run_id,h.pham_vi_id scope_id,h.so_sv,h.generation,h.result_hash,h.dot_xet_id council_round,h.hoc_ky_id council_semester,h.hoan_tat
              FROM dbo.hb_kiem_tra_ket_qua v JOIN dbo.hb_phien_ket_qua_hoi_dong h ON h.id=v.phien_id
              WHERE v.dot_xet_id=d.id AND v.trang_thai='confirmed' ORDER BY v.id DESC)c
            OUTER APPLY(SELECT TOP(1) r.trang_thai,r.published_generation,r.generation,r.completed_at,r.pipeline_version
              FROM dbo.kkht_lan_xet r WHERE r.dot_xet_id=d.id ORDER BY r.lan_chay DESC,r.id DESC)l
            WHERE d.phien_ban_dau_vao>0 AND d.pham_vi_hien_tai_id IS NOT NULL AND d.hoc_ky_foundation_id IN(
            """+String.join(",",Collections.nCopies(semesters.size(),"?"))+")"+(roundId==null?"":" AND d.id=?")+" ORDER BY d.hoc_ky_foundation_id,d.so_dot,d.id";
        var parameters=new ArrayList<Object>(semesters);if(roundId!=null)parameters.add(roundId);
        var rows=jdbc.query(sql,(r,n)->{
            if(!r.getBoolean("valid"))throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");
            return new Root(r.getLong("id"),r.getLong("hoc_ky_foundation_id"),r.getInt("so_dot"),r.getString("ten_dot"),r.getLong("scope_id"),r.getObject("review_id",Long.class),r.getObject("run_id",Long.class),r.getObject("revision_id",Long.class),r.getInt("so_sv"),r.getObject("generation",Long.class),r.getString("result_hash"),r.getBoolean("assessed"),r.getBoolean("published"));
        },parameters.toArray());
        if(rows.size()>1000)throw HocBongFailure.invalid("academicYear");return rows;
    }
    public Map<Long,List<Group>> scopes(List<Long> ids){
        tx();if(ids.isEmpty())return Map.of();var result=new HashMap<Long,List<Group>>();
        for(int offset=0;offset<ids.size();offset+=200){
            var rows=em.createQuery("from NhomPhamVi s where s.phamViId in :ids order by s.phamViId,s.groupId",NhomPhamVi.class).setParameter("ids",ids.subList(offset,Math.min(offset+200,ids.size()))).getResultList();
            for(var s:rows){try{
                if(s.getGroupId()==null||s.getCohortId()==null)throw new IllegalStateException("Configured scope required");
                var programmes=json.readValue(s.getProgrammesJson(),new TypeReference<List<ChuongTrinh>>(){});
                var g=new Group(s.getGroupId().toString(),s.getGroupName(),s.getCohortId().toString(),s.getCohortCode(),s.getFacultyId()==null?null:s.getFacultyId().toString(),s.getFacultyName(),programmes.stream().map(p->new Programme(p.id(),p.code(),p.name())).toList());
                result.computeIfAbsent(s.getPhamViId(),key->new ArrayList<>()).add(g);
            }catch(Exception e){throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");}finally{em.detach(s);}}
        }
        return result;
    }
    public record Selection(Root root,Round round,Group group){}
    /** The authenticated catalogue supplies every key. One row per fund, even for empty groups. */
    public List<GroupReport> details(List<Selection> scope,String programme,int page,ThongKeExcel.Order order){
        tx();if(scope.isEmpty())return List.of();
        var keys=new ArrayList<List<Long>>();
        for(var item:scope){
            var root=item.root();
            keys.add(List.of((long)keys.size(),root.runId(),root.generation(),root.revisionId(),Long.valueOf(item.group().id()),root.id()));
        }
        String sort=order.column()==null?"":switch(order.column()){
            case "recipients"->"recipients";case "awards"->"awards";case "amount"->"granted";
            case "openingBalance"->"opening";case "tuitionPaid"->"paid";case "generatedFund"->"generated";
            case "budget"->"budget";case "grantedAmount"->"whole";case "remaining"->"balance";
            default->throw HocBongFailure.invalid("sort");
        };
        String direction="desc".equals(order.direction())?" DESC,":" ASC,";
        String orderBy=sort.isEmpty()?"":sort+direction;
        // Awards are integral. Split the sort key to keep all 12 fractional digits of decimal(38,12).
        if("balance".equals(sort))orderBy="CONVERT(decimal(37,0),FLOOR(f.budget))-CONVERT(decimal(37,0),a.whole)"+direction+
            "((f.budget%1)+1)%1"+direction;
        String sql="""
            WITH scope_rows AS (
              SELECT * FROM OPENJSON(?) WITH(pos int '$[0]',run_id bigint '$[1]',gen bigint '$[2]',rev bigint '$[3]',grp bigint '$[4]',round_id bigint '$[5]')
            ), awards_by_group AS (
              SELECT x.pos,COUNT(DISTINCT CASE WHEN hit=1 THEN k.sinh_vien_id END) students,
                COUNT(CASE WHEN hit=1 THEN k.id END) assessments,
                COUNT(CASE WHEN hit=1 AND k.trang_thai='DAT' THEN 1 END) eligible,
                COUNT(CASE WHEN hit=1 AND k.trang_thai='KHONG_DAT' THEN 1 END) failed,
                COUNT(CASE WHEN hit=1 AND k.trang_thai='KHONG_XET' THEN 1 END) skipped,
                COUNT(DISTINCT CASE WHEN hit=1 AND c.quyet_dinh='CAP' THEN k.sinh_vien_id END) recipients,
                COUNT(CASE WHEN hit=1 AND c.quyet_dinh='CAP' THEN 1 END) awards,
                COUNT(CASE WHEN hit=1 AND c.quyet_dinh='KHONG_CAP' THEN 1 END) refused,
                COUNT(CASE WHEN hit=1 AND c.quyet_dinh='CAP' AND k.loai_hoc_bong='A' THEN 1 END) level_a,
                COUNT(CASE WHEN hit=1 AND c.quyet_dinh='CAP' AND k.loai_hoc_bong='B' THEN 1 END) level_b,
                COUNT(CASE WHEN hit=1 AND c.quyet_dinh='CAP' AND k.loai_hoc_bong='C' THEN 1 END) level_c,
                SUM(CASE WHEN hit=1 AND c.quyet_dinh='CAP' THEN c.muc_hb_cuoi ELSE 0 END) granted,
                SUM(CASE WHEN c.quyet_dinh='CAP' THEN c.muc_hb_cuoi ELSE 0 END) whole
              FROM scope_rows x LEFT JOIN dbo.kkht_ket_qua_xet k ON k.lan_xet_id=x.run_id AND k.generation=x.gen AND k.nhom_ctdt_id=x.grp
              LEFT JOIN dbo.hb_ket_qua_cuoi c ON c.phien_id=x.rev AND c.ket_qua_kkht_id=k.id AND c.dang_hieu_luc=1
              CROSS APPLY (SELECT CASE WHEN ?=0 OR k.chuong_trinh_id=? THEN 1 ELSE 0 END hit) flags
              GROUP BY x.pos
            ), funds AS (
              SELECT runs.run_id,CONVERT(int,j.[key]) seq,f.*
              FROM (SELECT DISTINCT run_id FROM scope_rows) runs JOIN dbo.kkht_lan_xet r ON r.id=runs.run_id
              CROSS APPLY OPENJSON(r.ket_qua_cong_bo_json,'$.groups') j
              CROSS APPLY OPENJSON(j.value) WITH(grp bigint '$.fund.groupId',opening decimal(37,12) '$.fund.openingBalance',
                paid decimal(35,10) '$.fund.totalTuition',generated decimal(37,12) '$.fund.generatedFund',budget decimal(38,12) '$.fund.budget') f
            )
            SELECT a.*,f.opening,f.paid,f.generated,f.budget
            FROM scope_rows x JOIN awards_by_group a ON a.pos=x.pos JOIN funds f ON f.run_id=x.run_id AND f.grp=x.grp
            ORDER BY
            """+orderBy+" MIN(x.pos) OVER(PARTITION BY x.round_id),f.seq,x.pos OFFSET ? ROWS FETCH NEXT 20 ROWS ONLY";
        long filter=programme==null?0:Long.parseLong(programme);
        return jdbc.query(sql,(r,n)->{
            var key=scope.get(r.getInt("pos"));
            var counts=new Counts(r.getLong("students"),r.getLong("assessments"),r.getLong("eligible"),r.getLong("failed"),
                r.getLong("skipped"),r.getLong("recipients"),r.getLong("awards"),r.getLong("refused"),r.getLong("level_a"),
                r.getLong("level_b"),r.getLong("level_c"),money(r,"granted"));
            var funds=new Funds(money(r,"opening"),money(r,"paid"),money(r,"generated"),money(r,"budget"),money(r,"whole"),r.getBigDecimal("budget").subtract(r.getBigDecimal("whole")).stripTrailingZeros().toPlainString());
            return new GroupReport(key.round().semester(),key.round().id(),key.group(),counts,funds);
        },keys.toString(),filter,filter,page*20);
    }
    private static String money(java.sql.ResultSet r,String field)throws java.sql.SQLException{
        var amount=r.getBigDecimal(field);if(amount==null)throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");
        return amount.stripTrailingZeros().toPlainString();
    }
    public Map<Long,Run> runs(List<Long> ids){
        tx();var result=new HashMap<Long,Run>();
        if(ids.isEmpty())return result;
        if(ids.size()>20)throw new IllegalArgumentException("Run batch too large");
        var rows=jdbc.query("""
            SELECT id,dot_xet_id,hoc_ky_id,pham_vi_id,generation,published_generation,trang_thai,
                   pipeline_version,completed_at,result_hash,ket_qua_cong_bo_json
            FROM dbo.kkht_lan_xet WHERE id IN (SELECT id FROM OPENJSON(?) WITH(id bigint '$'))
            """,(r,n)->new Run(r.getLong(1),r.getLong(2),r.getLong(3),r.getLong(4),r.getLong(5),r.getObject(6,Long.class),r.getString(7),r.getString(8),r.getObject(9)!=null,r.getString(10),r.getString(11)),ids.toString());
        for(var row:rows)result.put(row.id(),row);
        return result;
    }
    public record Slice(long revision,long run,long generation,long group) {}
    public Map<Long,List<Student>> students(List<Slice> slices,int remaining){
        tx();var result=new HashMap<Long,List<Student>>();
        if(slices.isEmpty())return result;
        if(slices.size()>200||remaining<0||remaining>100000)throw new IllegalArgumentException("Invalid student batch");
        String data=slices.stream().map(s->"["+s.revision()+","+s.run()+","+s.generation()+","+s.group()+"]")
            .collect(java.util.stream.Collectors.joining(",","[","]"));
        String sql="""
            SELECT TOP(?) k.id,k.sinh_vien_id,k.nhom_ctdt_id,k.chuong_trinh_id,k.trang_thai,k.loai_hoc_bong,c.quyet_dinh,c.muc_hb_cuoi,
              CASE WHEN c.id IS NULL OR(c.sinh_vien_id=k.sinh_vien_id AND c.hoc_ky_id=k.hoc_ky_id) THEN 1 ELSE 0 END valid,x.revision
            FROM OPENJSON(?) WITH(revision bigint '$[0]',run_id bigint '$[1]',gen bigint '$[2]',grp bigint '$[3]') x
            JOIN dbo.kkht_ket_qua_xet k ON k.lan_xet_id=x.run_id AND k.generation=x.gen AND k.nhom_ctdt_id=x.grp
            LEFT JOIN dbo.hb_ket_qua_cuoi c ON c.phien_id=x.revision AND c.ket_qua_kkht_id=k.id AND c.dang_hieu_luc=1
            ORDER BY x.revision,k.id
            """;
        jdbc.query(sql,p->{p.setInt(1,remaining+1);p.setString(2,data);p.setFetchSize(200);},
            (org.springframework.jdbc.core.RowCallbackHandler)r->{
                if(!r.getBoolean(9))throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");
                result.computeIfAbsent(r.getLong(10),x->new ArrayList<>()).add(new Student(r.getLong(1),r.getLong(2),r.getLong(3),r.getLong(4),r.getString(5),r.getString(6),r.getString(7),r.getBigDecimal(8)));
            });
        return result;
    }
}
