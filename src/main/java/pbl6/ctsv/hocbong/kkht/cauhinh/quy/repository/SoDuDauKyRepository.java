package pbl6.ctsv.hocbong.kkht.cauhinh.quy.repository;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.entity.NhomQuy;

/** Used under rule -> round -> configured-group -> fund transaction fences. */
public class SoDuDauKyRepository {
 private final EntityManager em;private final JdbcTemplate jdbc;
 public SoDuDauKyRepository(EntityManager em,JdbcTemplate jdbc){this.em=em;this.jdbc=jdbc;}
 public List<Long> cacKy(long group){em.flush();return jdbc.queryForList("SELECT hoc_ky_id FROM dbo.kkht_nhom_quy WHERE nhom_ctdt_id=? ORDER BY hoc_ky_id",Long.class,group);}
 public java.util.Map<Long,String> lyDoTheoKy(long group){
  var result=new java.util.HashMap<Long,String>();
  jdbc.query("""
   SELECT r.hoc_ky_foundation_id,MAX(CASE WHEN r.trang_thai=N'confirmed' THEN 1 ELSE 0 END)
   FROM dbo.kkht_dot_xet r JOIN dbo.kkht_nhom_pham_vi s ON s.pham_vi_id=r.pham_vi_hien_tai_id
   WHERE s.nhom_ctdt_id=? AND r.trang_thai IN(N'confirmed',N'reviewing') GROUP BY r.hoc_ky_foundation_id
   """,(org.springframework.jdbc.core.RowCallbackHandler)r->{result.put(r.getLong(1),r.getInt(2)==1?"FUND_BALANCE_LOCKED":"ROUND_REVIEW_IN_PROGRESS");},group);
  return result;
 }
 public String khoaLyDo(long group,long term){
  var statuses=jdbc.queryForList("""
   SELECT DISTINCT r.trang_thai FROM dbo.kkht_dot_xet r
   JOIN dbo.kkht_nhom_pham_vi s ON s.pham_vi_id=r.pham_vi_hien_tai_id
   WHERE r.hoc_ky_foundation_id=? AND s.nhom_ctdt_id=? AND r.trang_thai IN(N'confirmed',N'reviewing')
   """,String.class,term,group);
  return statuses.contains("confirmed")?"FUND_BALANCE_LOCKED":statuses.contains("reviewing")?"ROUND_REVIEW_IN_PROGRESS":null;
 }
 public void luu(NhomQuy root,long term,long cohort,long group,BigDecimal amount,String basis){
  em.flush();
  if(root==null)em.persist(new NhomQuy(term,cohort,group,amount,basis));
  else if(jdbc.update("UPDATE dbo.kkht_nhom_quy SET so_du_ky_truoc=?,can_cu_so_du=? WHERE id=? AND phien_ban_ky_thuat=?",amount,basis,root.getId(),root.getPhienBan())!=1)throw new HocBongFailure(412,"VERSION_CONFLICT");
  em.flush();em.clear();
 }
}
