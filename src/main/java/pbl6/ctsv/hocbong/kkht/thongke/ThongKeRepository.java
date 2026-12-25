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
    public Run run(long id){
        tx();return jdbc.query("SELECT id,dot_xet_id,hoc_ky_id,pham_vi_id,generation,published_generation,trang_thai,pipeline_version,completed_at,result_hash,ket_qua_cong_bo_json FROM dbo.kkht_lan_xet WHERE id=?",(r,n)->new Run(r.getLong(1),r.getLong(2),r.getLong(3),r.getLong(4),r.getLong(5),r.getObject(6,Long.class),r.getString(7),r.getString(8),r.getObject(9)!=null,r.getString(10),r.getString(11)),id).stream().findFirst().orElseThrow(()->new HocBongFailure(409,"RESULT_INTEGRITY_FAILED"));
    }
    public List<Student> students(long revision,long run,long generation,List<Long> groups,int remaining){
        tx();if(groups.isEmpty())return List.of();if(groups.size()>200)throw new IllegalArgumentException("Bounded group batch required");
        var args=new ArrayList<Object>();args.add(remaining+1);args.add(revision);args.add(run);args.add(generation);args.addAll(groups);
        String sql="""
            SELECT TOP(?) k.id,k.sinh_vien_id,k.nhom_ctdt_id,k.chuong_trinh_id,k.trang_thai,k.loai_hoc_bong,c.quyet_dinh,c.muc_hb_cuoi,
              CASE WHEN c.id IS NULL OR(c.sinh_vien_id=k.sinh_vien_id AND c.hoc_ky_id=k.hoc_ky_id) THEN 1 ELSE 0 END valid
            FROM dbo.kkht_ket_qua_xet k LEFT JOIN dbo.hb_ket_qua_cuoi c ON c.phien_id=? AND c.ket_qua_kkht_id=k.id AND c.dang_hieu_luc=1
            WHERE k.lan_xet_id=? AND k.generation=? AND k.nhom_ctdt_id IN(
            """+String.join(",",Collections.nCopies(groups.size(),"?"))+") ORDER BY k.id";
        return jdbc.query(sql,p->{for(int i=0;i<args.size();i++)p.setObject(i+1,args.get(i));p.setFetchSize(200);},(r,n)->{
            if(!r.getBoolean(9))throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");return new Student(r.getLong(1),r.getLong(2),r.getLong(3),r.getLong(4),r.getString(5),r.getString(6),r.getString(7),r.getBigDecimal(8));
        });
    }
}
