package pbl6.ctsv.hocbong.sponsorship.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.sponsorship.application.entity.*;

public class ApplicationRepository {
    public record CommandRecord(String requestHash,ApplicationDtos.Receipt receipt) {}
    private final EntityManager em;private final JdbcTemplate jdbc;private final ObjectMapper json;
    public ApplicationRepository(EntityManager em,JdbcTemplate jdbc,ObjectMapper json){this.em=em;this.jdbc=jdbc;this.json=json;}
    private void tx(){if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Application requires caller TX");}
    public void commandLock(long actor,UUID key){
        tx();em.flush();
        // Dynamic authorization is RAM-only. Force JDBC's deferred BEGIN before transaction-owned applock.
        jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky WITH(UPDLOCK,HOLDLOCK) WHERE nguoi_dung_id=? AND correlation_id=? AND loai_doi_tuong=N'hbtt_application_command'",Long.class,actor,key);
        Integer v=jdbc.queryForObject("DECLARE @r int; EXEC @r=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000; SELECT @r",Integer.class,"ctsv:hb:tt:application:"+actor+":"+key);
        if(v==null||v<0)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
    }
    public SponsoredApplication own(long id,long student,boolean lock){
        tx();if(lock){em.flush();if(jdbc.queryForList("SELECT id FROM dbo.hbtt_ho_so WITH(UPDLOCK,HOLDLOCK) WHERE id=? AND sinh_vien_id=?",Long.class,id,student).isEmpty())throw new HocBongFailure(404,"NOT_FOUND");em.clear();}
        var row=em.find(SponsoredApplication.class,id);if(row==null||row.getStudentId()!=student)throw new HocBongFailure(404,"NOT_FOUND");return row;
    }
    public boolean exists(long notice,long student){tx();return em.createQuery("SELECT COUNT(a) FROM SponsoredApplication a WHERE a.noticeId=:n AND a.studentId=:s",Long.class).setParameter("n",notice).setParameter("s",student).getSingleResult()>0;}
    public Optional<SponsoredApplication> byNotice(long notice,long student){tx();return em.createQuery("SELECT a FROM SponsoredApplication a WHERE a.noticeId=:n AND a.studentId=:s",SponsoredApplication.class).setParameter("n",notice).setParameter("s",student).getResultStream().findFirst();}
    public List<SponsoredApplication> list(long student,int page,int size){tx();return em.createQuery("SELECT a FROM SponsoredApplication a WHERE a.studentId=:s ORDER BY a.id DESC",SponsoredApplication.class).setParameter("s",student).setFirstResult(Math.multiplyExact(page,size)).setMaxResults(size).getResultList();}
    public long count(long student){tx();return em.createQuery("SELECT COUNT(a) FROM SponsoredApplication a WHERE a.studentId=:s",Long.class).setParameter("s",student).getSingleResult();}
    public ApplicationSubmission latest(long app){tx();return em.createQuery("SELECT s FROM ApplicationSubmission s WHERE s.applicationId=:a ORDER BY s.number DESC",ApplicationSubmission.class).setParameter("a",app).setMaxResults(1).getResultStream().findFirst().orElseThrow(()->new HocBongFailure(409,"APPLICATION_INTEGRITY_FAILED"));}
    public List<ApplicationAttachment> attachments(long submission){tx();return em.createQuery("SELECT f FROM ApplicationAttachment f WHERE f.submissionId=:s ORDER BY f.id",ApplicationAttachment.class).setParameter("s",submission).getResultList();}
    public Optional<Long> boundStudent(long file){tx();return jdbc.queryForList("SELECT a.sinh_vien_id FROM dbo.hbtt_tep_ho_so f JOIN dbo.hbtt_lan_nop_ho_so s ON s.id=f.lan_nop_id JOIN dbo.hbtt_ho_so a ON a.id=s.ho_so_tt_id WHERE f.tep_id=?",Long.class,file).stream().findFirst();}
    public void save(Object row){tx();em.persist(row);em.flush();em.refresh(row);}
    public CommandRecord receipt(long actor,UUID key){
        tx();var rows=jdbc.queryForList("SELECT du_lieu_sau FROM dbo.hb_nhat_ky WHERE nguoi_dung_id=? AND correlation_id=? AND loai_doi_tuong=N'hbtt_application_command'",String.class,actor,key);
        if(rows.isEmpty())return null;if(rows.size()!=1)throw new HocBongFailure(409,"APPLICATION_INTEGRITY_FAILED");
        try{return json.readValue(rows.getFirst(),CommandRecord.class);}catch(Exception e){throw new HocBongFailure(409,"APPLICATION_INTEGRITY_FAILED");}
    }
}
