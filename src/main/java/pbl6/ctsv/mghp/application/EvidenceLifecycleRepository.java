package pbl6.ctsv.mghp.application;

import jakarta.persistence.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import static pbl6.ctsv.mghp.application.EvidenceLifecycleEntities.*;

@Repository @ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class EvidenceLifecycleRepository {
    @PersistenceContext private EntityManager em;
    final JdbcTemplate jdbc;final IntakeRepository intake;
    EvidenceLifecycleRepository(JdbcTemplate jdbc,IntakeRepository intake){this.jdbc=jdbc;this.intake=intake;}
    IntakeRepository intake(){return intake;}
    <T extends ApplicationEntities.Row> T save(T row){em.persist(row);return row;}
    <T> T find(Class<T> type,long id){var value=em.find(type,id);if(value==null)throw IntakeProblem.missing();return value;}
    void flush(){em.flush();}
    void refresh(Object row){em.flush();em.refresh(row);}
    Context lockContext(long id){
        var ids=intake.rows("SELECT ho_so_id root FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung WHERE id=?",id);
        if(ids.isEmpty())throw IntakeProblem.missing();
        intake.root(((Number)ids.getFirst().get("root")).longValue());
        jdbc.queryForObject("SELECT id FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung WITH(UPDLOCK,HOLDLOCK) WHERE id=?",Long.class,id);
        return find(Context.class,id);
    }
    void touch(Context c){
        em.flush();
        if(jdbc.update("UPDATE dbo.mghp_ngu_canh_cap_nhat_minh_chung SET trang_thai=trang_thai WHERE id=? AND phien_ban_ky_thuat=?",c.id,c.fence)!=1)
            throw new IntakeProblem(412,"VERSION_CONFLICT","If-Match");
        em.refresh(c);
    }
    void touch(ApplicationEntities.Supplement s){
        em.flush();
        if(jdbc.update("UPDATE dbo.mghp_yeu_cau_bo_sung SET trang_thai=trang_thai WHERE id=? AND phien_ban_ky_thuat=?",s.id,s.fence)!=1)
            throw new IntakeProblem(412,"VERSION_CONFLICT","If-Match");
        em.refresh(s);
    }
    List<Duty> duties(long context){return em.createQuery("from ELDuty where contextId=:id order by id",Duty.class).setParameter("id",context).getResultList();}
    List<ApplicationEntities.Supplement> requests(long context){return em.createQuery("from P06Supplement where evidenceContextId=:id order by number desc",ApplicationEntities.Supplement.class).setParameter("id",context).getResultList();}
    List<ContentRevision> revisions(long request){return em.createQuery("from ELContentRevision where requestId=:id order by number",ContentRevision.class).setParameter("id",request).getResultList();}
    boolean published(long root){return jdbc.queryForObject("""
        SELECT COUNT(*) FROM dbo.mghp_danh_gia_dieu_kien e
        JOIN dbo.mghp_ket_qua_hoc_ky k ON k.danh_gia_dieu_kien_id=e.id
        JOIN dbo.mghp_dong_qd d ON d.id=k.dong_qd_id
        JOIN dbo.mghp_cong_bo p ON p.phien_ban_qd_id=d.phien_ban_qd_id
        WHERE e.ho_so_nguon_id=? OR e.quyen_huong_nguon_id IN(SELECT q.id FROM dbo.mghp_quyen_huong q
          JOIN dbo.mghp_phien_ban_ho_so v ON v.id=q.phien_ban_ho_so_nguon_id WHERE v.ho_so_id=?)
        """,Integer.class,root,root)>0;}
    boolean sealed(Context c){return "sealed".equals(c.status)||jdbc.queryForObject("""
        SELECT COUNT(*) FROM dbo.mghp_thanh_phan_nguon_chot WHERE ngu_canh_id=?
        """,Integer.class,c.id)>0||c.roundId!=null&&jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_dot_xet WHERE id=? AND thoi_diem_dong_xet IS NOT NULL",Integer.class,c.roundId)>0;}
    List<Map<String,Object>> requirementOptions(long policy){return intake.rows("""
        SELECT d.id,d.ma code,g.ma groupCode,d.ten name,d.chu_the_minh_chung subject,d.loai_minh_chung_id typeId,
         d.quy_tac_minh_chung rules,d.can_doi_chieu_ban_giay hardCopy,d.can_ban_sao_chung_thuc certified,
         p.che_do_cap_nhat_minh_chung legacyMode,g.phien_ban_chinh_sach_id policyVersionId
        FROM dbo.mghp_giay_to_bat_buoc d JOIN dbo.mghp_nhom_yeu_cau_giay_to g ON g.id=d.nhom_id
        JOIN dbo.mghp_phien_ban_chinh_sach p ON p.id=g.phien_ban_chinh_sach_id
        WHERE g.phien_ban_chinh_sach_id=? ORDER BY d.thu_tu_hien_thi,d.id
        """,policy);}
    List<Confirmation> confirmations(long root,long type,String subject){return em.createQuery("""
        select v from ELConfirmation v,ELContext c where v.contextId=c.id and c.rootId=:root
        and v.finalized=true and v.typeId=:type and v.subject=:subject and not exists(select n.id from ELConfirmation n where n.previousId=v.id)
        order by v.id desc
        """,Confirmation.class).setParameter("root",root).setParameter("type",type).setParameter("subject",subject).getResultList();}
    boolean documentType(long document,long type){return jdbc.queryForObject("""
        SELECT COUNT(*) FROM dbo.mghp_giay_to_ho_so doc JOIN dbo.mghp_giay_to_bat_buoc req ON req.id=doc.giay_to_bat_buoc_id
        JOIN dbo.mghp_nhom_yeu_cau_giay_to g ON g.id=req.nhom_id JOIN dbo.mghp_phien_ban_chinh_sach p ON p.id=g.phien_ban_chinh_sach_id
        JOIN dbo.mghp_loai_minh_chung t ON t.id=? WHERE doc.id=? AND
        (doc.loai_minh_chung_id=t.id OR req.loai_minh_chung_id=t.id OR t.ma=N'lineage:'+LOWER(CONVERT(varchar(64),HASHBYTES('SHA2_256',CONVERT(varbinary(max),CONCAT(N'policy:',p.chinh_sach_id,N':',DATALENGTH(g.ma)/2,N':',g.ma,N':',DATALENGTH(req.ma)/2,N':',req.ma))),2)))
        """,Integer.class,type,document)>0;}
    boolean requirementType(long requirement,long type){return jdbc.queryForObject("""
        SELECT COUNT(*) FROM dbo.mghp_giay_to_bat_buoc req JOIN dbo.mghp_nhom_yeu_cau_giay_to g ON g.id=req.nhom_id
        JOIN dbo.mghp_phien_ban_chinh_sach p ON p.id=g.phien_ban_chinh_sach_id JOIN dbo.mghp_loai_minh_chung t ON t.id=?
        WHERE req.id=? AND (req.loai_minh_chung_id=t.id OR t.ma=N'lineage:'+LOWER(CONVERT(varchar(64),HASHBYTES('SHA2_256',CONVERT(varbinary(max),CONCAT(N'policy:',p.chinh_sach_id,N':',DATALENGTH(g.ma)/2,N':',g.ma,N':',DATALENGTH(req.ma)/2,N':',req.ma))),2)))
        """,Integer.class,type,requirement)>0;}
}
