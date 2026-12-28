package pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.repository;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.entity.*;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.dto.NhomCtdtDtos.SoDu;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.entity.NhomQuy;

/** Configuration ownership only; a single transaction fence orders membership edits and readers. */
public class NhomCtdtRepository {
 private final EntityManager em;private final JdbcTemplate jdbc;
 public NhomCtdtRepository(EntityManager em,JdbcTemplate jdbc){this.em=em;this.jdbc=jdbc;}
 public void khoa(boolean write){em.flush();Integer result=jdbc.queryForObject("DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=N'hocbong:configured-groups:1',@LockMode=?,@LockOwner='Transaction',@LockTimeout=5000;SELECT @r",Integer.class,write?"Exclusive":"Shared");if(result==null||result<0)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");}
 public NhomCtdt doc(long id){var row=em.find(NhomCtdt.class,id);if(row==null)throw new HocBongFailure(404,"NOT_FOUND");return row;}
 public NhomCtdt khoaNhom(long id){em.flush();var ids=jdbc.queryForList("SELECT id FROM dbo.hb_nhom_ctdt WITH(UPDLOCK,HOLDLOCK) WHERE id=?",Long.class,id);em.clear();if(ids.isEmpty())throw new HocBongFailure(404,"NOT_FOUND");return doc(id);}
 public Optional<NhomCtdt> lenh(long actor,UUID key){return em.createQuery("from NhomCtdt where nguoiTaoId=:actor and requestId=:key",NhomCtdt.class).setParameter("actor",actor).setParameter("key",key).getResultStream().findFirst();}
 public record Page(List<NhomCtdt> rows,long total){}
 public Page page(Long cohort,Long faculty,Long programme,String query,String matches,int[] page,String requested){
  String where=" FROM dbo.hb_nhom_ctdt g WHERE g.da_xoa=0";
  var args=new ArrayList<Object>();
  if(requested!=null){
   where+=" AND g.id IN (SELECT id FROM OPENJSON(?) WITH(id bigint '$'))";
   args.add(requested);
  }
  if(cohort!=null){where+=" AND g.khoa_hoc_id=?";args.add(cohort);}
  if(faculty!=null){where+=" AND g.don_vi_id=?";args.add(faculty);}
  if(programme!=null){
   where+=" AND EXISTS(SELECT 1 FROM dbo.hb_nhom_ctdt_thanh_vien m WHERE m.nhom_ctdt_id=g.id AND m.chuong_trinh_dao_tao_id=?)";
   args.add(programme);
  }
  if(query!=null){
   where+=" AND (CHARINDEX(?,g.ten COLLATE Vietnamese_100_CI_AS_SC)>0 ";
   args.add(query);
   if(matches!=null){
    where+="""
      OR EXISTS(SELECT 1 FROM OPENJSON(?) WITH(kind char(1) '$[0]', ref bigint '$[1]') x
       WHERE (x.kind='c' AND x.ref=g.khoa_hoc_id) OR (x.kind='f' AND x.ref=g.don_vi_id)
        OR (x.kind='p' AND EXISTS(SELECT 1 FROM dbo.hb_nhom_ctdt_thanh_vien m
           WHERE m.nhom_ctdt_id=g.id AND m.chuong_trinh_dao_tao_id=x.ref)))
      """;
    args.add(matches);
   }
   where+=")";
  }
  long total=jdbc.queryForObject("SELECT COUNT_BIG(*)"+where,Long.class,args.toArray());
  int offset=Math.multiplyExact(page[0],page[1]);
  if(offset>=total)return new Page(List.of(),total);
  args.add(offset);args.add(page[1]);
  var ids=jdbc.queryForList("SELECT g.id"+where+" ORDER BY g.id OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",Long.class,args.toArray());
  return new Page(em.createQuery("from NhomCtdt where id in :ids order by id",NhomCtdt.class).setParameter("ids",ids).getResultList(),total);
 }
 public List<ThanhVienNhomCtdt> members(List<Long> ids){
  if(ids.isEmpty())return List.of();
  return em.createQuery("from ThanhVienNhomCtdt where nhomId in :ids order by chuongTrinhId",ThanhVienNhomCtdt.class)
    .setParameter("ids",ids).getResultList();
 }
 public Map<Long,SoDu> balances(String ids){
  var result=new HashMap<Long,SoDu>();
  jdbc.query("""
   SELECT g.id,q.hoc_ky_id,h.ma,h.ten,q.so_du_ky_truoc
   FROM OPENJSON(?) WITH(id bigint '$') g CROSS APPLY
    (SELECT TOP (1) hoc_ky_id,so_du_ky_truoc FROM dbo.kkht_nhom_quy WHERE nhom_ctdt_id=g.id ORDER BY id) q
   JOIN dbo.hoc_ky h ON h.id=q.hoc_ky_id
   """,(org.springframework.jdbc.core.RowCallbackHandler)r->{
    var amount=r.getBigDecimal(5);
    result.put(r.getLong(1),new SoDu(r.getString(2),r.getString(3),r.getString(4),amount==null?null:amount.stripTrailingZeros().toPlainString()));
   },ids);
  return result;
 }
 // A single revision for all pages, independent of the current filter.
 public String scopeStamp(){
  return jdbc.queryForObject("""
   SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',COALESCE((SELECT id,phien_ban_ky_thuat
     FROM dbo.hb_nhom_ctdt ORDER BY id FOR JSON PATH),N'[]')),2)
    +CONVERT(varchar(64),HASHBYTES('SHA2_256',COALESCE((SELECT nhom_ctdt_id,chuong_trinh_dao_tao_id
     FROM dbo.hb_nhom_ctdt_thanh_vien ORDER BY nhom_ctdt_id,chuong_trinh_dao_tao_id FOR JSON PATH),N'[]')),2)
   """,String.class);
 }
 public List<NhomCtdt> tatCa(){return em.createQuery("from NhomCtdt order by id",NhomCtdt.class).getResultList();}
 public List<ThanhVienNhomCtdt> thanhVien(){return em.createQuery("from ThanhVienNhomCtdt order by chuongTrinhId",ThanhVienNhomCtdt.class).getResultList();}
 public List<Long> thanhVien(long group){return em.createQuery("select t.chuongTrinhId from ThanhVienNhomCtdt t where nhomId=:id order by chuongTrinhId",Long.class).setParameter("id",group).getResultList();}
 public void them(NhomCtdt row,List<Long> members,long term,BigDecimal opening,String basis){em.persist(row);em.flush();for(long programme:members)em.persist(new ThanhVienNhomCtdt(row.getId(),programme));em.persist(new NhomQuy(term,row.getKhoaHocId(),row.getId(),opening,basis));em.flush();em.refresh(row);}
 public void sua(NhomCtdt old,List<Long> members,boolean deleted,Long faculty,OffsetDateTime now){
  em.flush();int changed=jdbc.update("UPDATE dbo.hb_nhom_ctdt SET don_vi_id=COALESCE(don_vi_id,?),phien_thanh_vien=phien_thanh_vien+1,da_xoa=?,sua_luc=? WHERE id=? AND phien_ban_ky_thuat=? AND da_xoa=0 AND khoa_thanh_vien_luc IS NULL AND phien_thanh_vien<2147483647 AND (? IS NULL OR don_vi_id IS NULL OR don_vi_id=?)",faculty,deleted,now,old.getId(),old.getPhienBan(),faculty,faculty);
  if(changed!=1)throw new HocBongFailure(409,"GROUP_MEMBERSHIP_LOCKED");
  jdbc.update("DELETE FROM dbo.hb_nhom_ctdt_thanh_vien WHERE nhom_ctdt_id=?",old.getId());em.clear();for(long id:members)em.persist(new ThanhVienNhomCtdt(old.getId(),id));em.flush();em.clear();
 }
 public SoDu soDu(long group){var rows=jdbc.query("SELECT q.hoc_ky_id,h.ma,h.ten,q.so_du_ky_truoc FROM dbo.kkht_nhom_quy q JOIN dbo.hoc_ky h ON h.id=q.hoc_ky_id WHERE q.nhom_ctdt_id=? ORDER BY q.id",(r,n)->new SoDu(""+r.getLong(1),r.getString(2),r.getString(3),r.getBigDecimal(4)==null?null:r.getBigDecimal(4).stripTrailingZeros().toPlainString()),group);return rows.isEmpty()?null:rows.getFirst();}
}
