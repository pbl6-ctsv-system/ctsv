package pbl6.ctsv.hocbong.sponsorship.notice;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import pbl6.ctsv.hocbong.api.ThongBaoTaiTroAccess.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.sponsorship.notice.entity.*;

public class NoticeRepository {
    public record CommandRecord(String requestHash,NoticeDtos.Receipt receipt) {}
    private final EntityManager em;private final JdbcTemplate jdbc;private final ObjectMapper json;
    public NoticeRepository(EntityManager em,JdbcTemplate jdbc,ObjectMapper json){this.em=em;this.jdbc=jdbc;this.json=json;}
    private void tx(){if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("HBTT requires caller transaction");}
    public void commandLock(long actor,UUID key){lock("ctsv:hb:tt:command:"+actor+":"+key);}
    private void lock(String resource){
        tx();em.flush();Integer r=jdbc.queryForObject("""
            DECLARE @r int; EXEC @r=sys.sp_getapplock @Resource=?,@LockMode=N'Exclusive',@LockOwner=N'Transaction',@LockTimeout=5000; SELECT @r
            """,Integer.class,resource);
        if(r==null||r<0)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
    }
    public Sponsor sponsor(long id,boolean lock){return find(Sponsor.class,"hbtt_nha_tai_tro",id,lock);}
    public SponsoredNotice notice(long id,boolean lock){if(lock)lock("ctsv:hb:tt:notice:"+id);return find(SponsoredNotice.class,"hbtt_thong_bao",id,lock);}
    private <T>T find(Class<T> type,String table,long id,boolean lock){
        tx();if(lock){em.flush();if(jdbc.queryForList("SELECT id FROM dbo."+table+" WITH(UPDLOCK,HOLDLOCK) WHERE id=?",Long.class,id).isEmpty())throw new HocBongFailure(404,"NOT_FOUND");em.clear();}
        var row=em.find(type,id);if(row==null)throw new HocBongFailure(404,"NOT_FOUND");return row;
    }
    public void save(Object row){tx();em.persist(row);em.flush();em.refresh(row);}
    public List<Sponsor> sponsors(int page,int size){tx();return em.createQuery("SELECT s FROM Sponsor s ORDER BY s.id DESC",Sponsor.class).setFirstResult(Math.multiplyExact(page,size)).setMaxResults(size).getResultList();}
    public long sponsorCount(){tx();return em.createQuery("SELECT COUNT(s) FROM Sponsor s",Long.class).getSingleResult();}
    private String where(String status,String query){return " WHERE 1=1"+(status==null?"":" AND n.status=:status")+(query==null||query.isBlank()?"":" AND LOCATE(:query,LOWER(n.title))>0");}
    public DanhMucHoSo catalog(int page,int size,String year){
        tx();
        String scope=" FROM dbo.hbtt_thong_bao"+(year==null?"":" WHERE nam_hoc=?");
        var args=new java.util.ArrayList<Object>();
        if(year!=null)args.add(year);
        long total=jdbc.queryForObject("SELECT COUNT_BIG(*)"+scope,Long.class,args.toArray());
        args.add(Math.multiplyExact(page,size));args.add(size);
        var items=jdbc.query("SELECT id,ten_hb,nam_hoc"+scope+" ORDER BY id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
            (r,n)->new LuaChonHoSo(r.getString(1),r.getString(2),r.getString(3)),args.toArray());
        return new DanhMucHoSo(items,page,size,total);
    }
    public List<SponsoredNotice> notices(String status,String query,int page,int size){
        tx();var q=em.createQuery("SELECT n FROM SponsoredNotice n"+where(status,query)+" ORDER BY n.id DESC",SponsoredNotice.class);
        if(status!=null)q.setParameter("status",status);if(query!=null&&!query.isBlank())q.setParameter("query",query.toLowerCase(Locale.ROOT));
        return q.setFirstResult(Math.multiplyExact(page,size)).setMaxResults(size).getResultList();
    }
    public long noticeCount(String status,String query){
        tx();var q=em.createQuery("SELECT COUNT(n) FROM SponsoredNotice n"+where(status,query),Long.class);
        if(status!=null)q.setParameter("status",status);if(query!=null&&!query.isBlank())q.setParameter("query",query.toLowerCase(Locale.ROOT));return q.getSingleResult();
    }
    public CommandRecord receipt(long actor,UUID key){
        tx();var rows=jdbc.queryForList("SELECT du_lieu_sau FROM dbo.hb_nhat_ky WHERE nguoi_dung_id=? AND correlation_id=? AND loai_doi_tuong=N'hbtt_notice_command'",String.class,actor,key);
        if(rows.isEmpty())return null;if(rows.size()!=1)throw new HocBongFailure(409,"NOTICE_INTEGRITY_FAILED");
        try{return json.readValue(rows.getFirst(),CommandRecord.class);}catch(Exception e){throw new HocBongFailure(409,"NOTICE_INTEGRITY_FAILED");}
    }
}
