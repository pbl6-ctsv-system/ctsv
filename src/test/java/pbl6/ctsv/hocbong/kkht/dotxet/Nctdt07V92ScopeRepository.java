package pbl6.ctsv.hocbong.kkht.dotxet;

import jakarta.persistence.EntityManager;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import pbl6.ctsv.hocbong.kkht.phamvi.entity.*;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;

/** Test fixture writer for the exact existing V92 schema: writes explicit format5,
 * as the V92 application did. No ALTER/default/trigger relaxation; production guards execute.
 * Used only before upgrade, never as a production compatibility reader/writer. */
final class Nctdt07V92ScopeRepository extends PhamViRepository {
 final EntityManager em;final JdbcTemplate jdbc;
 Nctdt07V92ScopeRepository(EntityManager em,JdbcTemplate jdbc){super(em);this.em=em;this.jdbc=jdbc;}
 @Override public List<NhomPhamVi> cacNhomPhamVi(long id){
  // Exact pre-retirement read order, independent of the production repository under test.
  return jdbc.queryForList("SELECT id FROM dbo.kkht_nhom_pham_vi WHERE pham_vi_id=? ORDER BY khoa_hoc_id,nganh_noi_bo_id,nganh_quoc_gia_id,chuong_trinh_dao_tao_id",Long.class,id).stream().map(key->em.find(NhomPhamVi.class,key)).toList();
 }
 @Override public void persist(Object entity){
  var row=new LinkedHashMap<String,Object>();String table;
  if(entity instanceof PhienPhamViDotXet p){table="kkht_pham_vi_dot";row.put("dot_xet_id",p.getDotXetId());row.put("phien_ban",p.getRevision());row.put("cach_chon",p.getMode());row.put("phien_nguon",p.getCatalogRevision());row.put("phien_thanh_vien_nguon",p.getMembershipRevision());row.put("tao_boi",p.getCreatedBy());row.put("tao_luc",p.getCreatedAt());}
  else if(entity instanceof NhomPhamVi p){table="kkht_nhom_pham_vi";row.put("pham_vi_id",p.getPhamViId());row.put("khoa_hoc_id",p.getCohortId());row.put("nganh_quoc_gia_id",p.getNationalMajorId());row.put("ma_khoa_snapshot",p.getCohortCode());row.put("don_vi_id",p.getFacultyId());row.put("ma_don_vi_snapshot",p.getFacultyCode());row.put("ten_don_vi_snapshot",p.getFacultyName());row.put("ma_nganh_quoc_gia_snapshot",p.getNationalMajorCode());row.put("ten_nganh_quoc_gia_snapshot",p.getNationalMajorName());row.put("nam_tuyen_sinh_snapshot",p.getAdmissionYear());row.put("ctdt_json",p.getProgrammesJson());row.put("nhom_ctdt_id",p.getGroupId());row.put("phien_thanh_vien",p.getMembershipRevision());row.put("ten_nhom_snapshot",p.getGroupName());}
  else throw new AssertionError("Unexpected V92 scope fixture entity");
  row.put("dinh_dang_pham_vi",5);em.flush();
  long id=jdbc.queryForObject("DECLARE @ids TABLE(id bigint);INSERT dbo."+table+"("+String.join(",",row.keySet())+") OUTPUT INSERTED.id INTO @ids VALUES("+String.join(",",Collections.nCopies(row.size(),"?"))+");SELECT id FROM @ids",Long.class,row.values().toArray());
  ReflectionTestUtils.setField(entity,"id",id);
 }
}
