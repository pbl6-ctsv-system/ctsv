package pbl6.ctsv.hocbong.kkht.snapshot.repository;

import jakarta.persistence.EntityManager;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.snapshot.entity.LanDongBoHocBong;

/** Sealed manifest reads and the fenced root CAS; no HTTP representation or source network calls. */
public class DuLieuChuanBiRepository {
    private final EntityManager em;private final JdbcTemplate jdbc;
    public DuLieuChuanBiRepository(EntityManager em,JdbcTemplate jdbc){this.em=em;this.jdbc=jdbc;}
    public Optional<LanDongBoHocBong> receipt(long actor,UUID key){return em.createQuery("from LanDongBoHocBong where nguoiTaoId=:actor and requestId=:key",LanDongBoHocBong.class).setParameter("actor",actor).setParameter("key",key).getResultList().stream().findFirst();}
    public LanDongBoHocBong header(long round,long id){var b=em.find(LanDongBoHocBong.class,id);if(b==null||b.getDotXetId()!=round||!"DAU_VAO_DOT".equals(b.getLoai())||!"READY".equals(b.getTrangThai()))throw new HocBongFailure(404,"NOT_FOUND");return b;}
    public void publish(long round,byte[] version,long batch){
        em.flush();int changed=jdbc.update("UPDATE dbo.kkht_dot_xet SET bo_du_lieu_hien_tai_id=? WHERE id=? AND phien_ban_ky_thuat=?",batch,round,version);
        if(changed!=1)throw new HocBongFailure(412,"VERSION_CONFLICT");em.clear();
    }
}
