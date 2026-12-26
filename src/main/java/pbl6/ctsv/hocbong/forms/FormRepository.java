package pbl6.ctsv.hocbong.forms;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.forms.entity.FormVersion;

/** JPA for form entities; SQL is limited to writer fences and immutable audit receipts. */
public class FormRepository {
    public record CommandRecord(String requestHash, FormDtos.Receipt receipt) {}
    private final EntityManager em;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public FormRepository(EntityManager em, JdbcTemplate jdbc, ObjectMapper json) {
        this.em=em; this.jdbc=jdbc; this.json=json;
    }
    private void tx() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) throw new IllegalStateException("Forms require caller transaction");
    }
    public void commandLock(long actor, UUID key) { lock("ctsv:hb:form:command:"+actor+":"+key); }
    public void familyLock(String code) { lock("ctsv:hb:form:family:"+code); em.clear(); }
    private void lock(String resource) {
        tx(); em.flush();
        Integer result=jdbc.queryForObject("""
            DECLARE @r int;
            EXEC @r=sys.sp_getapplock @Resource=?,@LockMode=N'Exclusive',@LockOwner=N'Transaction',@LockTimeout=5000;
            SELECT @r
            """, Integer.class, resource);
        if (result==null || result<0) throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
    }
    public FormVersion get(long id) {
        tx(); var row=em.find(FormVersion.class,id);
        if (row==null) throw new HocBongFailure(404,"NOT_FOUND");
        return row;
    }
    public FormVersion locked(long id) {
        tx(); em.flush();
        if (jdbc.queryForList("SELECT id FROM dbo.hb_form_phien_ban WITH(UPDLOCK,HOLDLOCK) WHERE id=?",Long.class,id).isEmpty()) throw new HocBongFailure(404,"NOT_FOUND");
        em.clear(); return get(id);
    }
    public List<FormVersion> list(FormDtos.Kind kind, int page, int size) {
        tx(); return em.createQuery("SELECT f FROM FormVersion f WHERE f.kind=:kind ORDER BY f.code,f.number DESC",FormVersion.class)
                .setParameter("kind",kind.name()).setFirstResult(Math.multiplyExact(page,size)).setMaxResults(size).getResultList();
    }
    public long count(FormDtos.Kind kind) {
        tx(); return em.createQuery("SELECT COUNT(f) FROM FormVersion f WHERE f.kind=:kind",Long.class).setParameter("kind",kind.name()).getSingleResult();
    }
    public int nextNumber(String code) {
        tx(); return Math.addExact(em.createQuery("SELECT COALESCE(MAX(f.number),0) FROM FormVersion f WHERE f.code=:code",Integer.class).setParameter("code",code).getSingleResult(),1);
    }
    public boolean hasDraft(String code) {
        tx(); return em.createQuery("SELECT COUNT(f) FROM FormVersion f WHERE f.code=:code AND f.status='NHAP'",Long.class).setParameter("code",code).getSingleResult()>0;
    }
    public void save(FormVersion row) {
        tx(); if (row.getId()==null) em.persist(row);
        em.flush(); em.refresh(row);
    }
    public boolean referenced(long id) {
        tx();return jdbc.queryForObject("""
            SELECT CASE WHEN EXISTS(SELECT 1 FROM dbo.hb_form_phien_ban WHERE phien_cha_id=?)
              OR EXISTS(SELECT 1 FROM dbo.hbtt_thong_bao WHERE form_id=?)
              OR EXISTS(SELECT 1 FROM dbo.hbtt_ho_so WHERE form_id=?)
              OR EXISTS(SELECT 1 FROM dbo.hbtt_lan_nop_ho_so WHERE form_id=?) THEN 1 ELSE 0 END
            """,Integer.class,id,id,id,id)==1;
    }
    public void removeDraft(FormVersion row) { tx();em.remove(row);em.flush(); }
    public CommandRecord receipt(long actor, UUID key) {
        tx(); var rows=jdbc.queryForList("SELECT du_lieu_sau FROM dbo.hb_nhat_ky WHERE nguoi_dung_id=? AND correlation_id=? AND loai_doi_tuong=N'hb_form_phien_ban'",String.class,actor,key);
        if (rows.isEmpty()) return null;
        if (rows.size()!=1) throw new HocBongFailure(409,"FORM_INTEGRITY_FAILED");
        try { return json.readValue(rows.getFirst(),CommandRecord.class); }
        catch (Exception e) { throw new HocBongFailure(409,"FORM_INTEGRITY_FAILED"); }
    }
}
