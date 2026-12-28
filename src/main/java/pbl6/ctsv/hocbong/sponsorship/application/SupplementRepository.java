package pbl6.ctsv.hocbong.sponsorship.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.sponsorship.application.entity.*;

public class SupplementRepository {
    public record CommandRecord(String requestHash,SupplementDtos.Receipt receipt) {}
    private final EntityManager em;private final JdbcTemplate jdbc;private final ObjectMapper json;
    public SupplementRepository(EntityManager em,JdbcTemplate jdbc,ObjectMapper json){this.em=em;this.jdbc=jdbc;this.json=json;}
    private void tx(){if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Supplement requires caller TX");}
    public void commandLock(long actor,UUID key){
        tx();em.flush();jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky WITH(UPDLOCK,HOLDLOCK) WHERE nguoi_dung_id=? AND correlation_id=? AND loai_doi_tuong=N'hbtt_supplement_command'",Long.class,actor,key);
        Integer lock=jdbc.queryForObject("DECLARE @r int; EXEC @r=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000; SELECT @r",Integer.class,"ctsv:hb:tt:supplement:"+actor+":"+key);
        if(lock==null||lock<0)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
    }
    public SponsoredApplication root(long id,boolean lock){
        tx();if(lock){em.flush();if(jdbc.queryForList("SELECT id FROM dbo.hbtt_ho_so WITH(UPDLOCK,HOLDLOCK) WHERE id=?",Long.class,id).isEmpty())throw new HocBongFailure(404,"NOT_FOUND");em.clear();}
        var row=em.find(SponsoredApplication.class,id);if(row==null)throw new HocBongFailure(404,"NOT_FOUND");return row;
    }
    public List<SupplementRequest> requests(long root){tx();return em.createQuery("SELECT r FROM SupplementRequest r WHERE r.applicationId=:a ORDER BY r.id DESC",SupplementRequest.class).setParameter("a",root).getResultList();}
    public List<SupplementDtos.SubmissionView> submissions(long root){
        tx();
        return jdbc.query("""
            SELECT id,lan_nop,yeu_cau_bo_sung_id,nop_luc FROM dbo.hbtt_lan_nop_ho_so
            WHERE ho_so_tt_id=? ORDER BY lan_nop DESC
            """,(r,n)->new SupplementDtos.SubmissionView(r.getString(1),r.getInt(2),r.getString(3),
                r.getObject(4,java.time.OffsetDateTime.class).toInstant().toString()),root);
    }
    public ApplicationSubmission submission(long root,int number){tx();return em.createQuery("SELECT s FROM ApplicationSubmission s WHERE s.applicationId=:a AND s.number=:n",ApplicationSubmission.class).setParameter("a",root).setParameter("n",number).getResultStream().findFirst().orElseThrow(()->new HocBongFailure(404,"NOT_FOUND"));}
    public boolean hasFile(long root,long file){tx();return jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hbtt_tep_ho_so f JOIN dbo.hbtt_lan_nop_ho_so s ON s.id=f.lan_nop_id WHERE s.ho_so_tt_id=? AND f.tep_id=?",Long.class,root,file)>0;}
    private String where(String q,Long noticeId){return " WHERE 1=1"+(noticeId==null?"":" AND a.noticeId=:noticeId")+(q==null||q.isBlank()?"":" AND (LOCATE(:q,a.studentCode)>0 OR LOCATE(:q,a.title)>0)");}
    public List<SponsoredApplication> list(String q,Long noticeId,int page,int size){
        tx();var query=em.createQuery("SELECT a FROM SponsoredApplication a"+where(q,noticeId)+" ORDER BY a.id DESC",SponsoredApplication.class);
        if(noticeId!=null)query.setParameter("noticeId",noticeId);if(q!=null&&!q.isBlank())query.setParameter("q",q);
        return query.setFirstResult(Math.multiplyExact(page,size)).setMaxResults(size).getResultList();
    }
    public long count(String q,Long noticeId){
        tx();var query=em.createQuery("SELECT COUNT(a) FROM SponsoredApplication a"+where(q,noticeId),Long.class);
        if(noticeId!=null)query.setParameter("noticeId",noticeId);if(q!=null&&!q.isBlank())query.setParameter("q",q);
        return query.getSingleResult();
    }
    public CommandRecord receipt(long actor,UUID key){
        tx();var rows=jdbc.queryForList("SELECT du_lieu_sau FROM dbo.hb_nhat_ky WHERE nguoi_dung_id=? AND correlation_id=? AND loai_doi_tuong=N'hbtt_supplement_command'",String.class,actor,key);
        if(rows.isEmpty())return null;if(rows.size()!=1)throw new HocBongFailure(409,"APPLICATION_INTEGRITY_FAILED");
        try{return json.readValue(rows.getFirst(),CommandRecord.class);}catch(Exception e){throw new HocBongFailure(409,"APPLICATION_INTEGRITY_FAILED");}
    }
}
