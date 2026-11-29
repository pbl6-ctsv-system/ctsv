package pbl6.ctsv.mghp.configuration;

import java.util.*;
import pbl6.ctsv.mghp.configuration.entity.PolicyCatalogEntities;

/** Typed catalog persistence plus SQL Server aggregate fences and reference projections. */
final class PolicyCatalogRepository {
 final ConfigurationRepository r;
 PolicyCatalogRepository(ConfigurationRepository r){this.r=r;}
 PolicyCatalogEntities.Root root(long id){r.policy(id);return r.find(PolicyCatalogEntities.Root.class,id);}
 PolicyCatalogEntities.Version version(long policy,int number){root(policy);return r.em.createQuery("from PolicyVersionConfig where policyId=:p and number=:n",PolicyCatalogEntities.Version.class).setParameter("p",policy).setParameter("n",number).getResultStream().findFirst().orElseThrow(()->new ConfigFailure(404,"NOT_FOUND"));}
 List<PolicyCatalogEntities.Version> versions(long policy){return r.em.createQuery("from PolicyVersionConfig where policyId=:p order by number desc",PolicyCatalogEntities.Version.class).setParameter("p",policy).getResultList();}
 byte[] rootFence(long id){r.em.flush();return r.jdbc.queryForObject("SELECT fence FROM dbo.mghp_policy_catalog_root WITH(UPDLOCK,HOLDLOCK) WHERE policy_id=?",byte[].class,id);}
 byte[] versionFence(long id){r.em.flush();return r.jdbc.queryForObject("SELECT fence FROM dbo.mghp_policy_version_config WITH(UPDLOCK,HOLDLOCK) WHERE id=?",byte[].class,id);}
 List<Long> physicalIds(long config){return r.jdbc.queryForList("SELECT physical_id FROM dbo.mghp_policy_content_revision WHERE configuration_id=? ORDER BY physical_id",Long.class,config);}
 List<Map<String,Object>> rounds(long policy,Long config,boolean unfinished){
  return r.rows("SELECT DISTINCT d.id,d.ma_dot_xet code,d.ten name,d.hoc_ky_id semesterId,d.trang_thai status FROM dbo.mghp_dot_xet d JOIN dbo.mghp_chinh_sach_dot_xet b ON b.dot_xet_id=d.id JOIN dbo.mghp_phien_ban_chinh_sach p ON p.id=b.phien_ban_chinh_sach_id JOIN dbo.mghp_policy_content_revision c ON c.physical_id=p.id WHERE p.chinh_sach_id=?"+(config==null?"":" AND c.configuration_id=?")+(unfinished?" AND (d.trang_thai IS NULL OR d.trang_thai<>N'completed')":"")+" ORDER BY d.id",config==null?new Object[]{policy}:new Object[]{policy,config});
 }
 boolean codeTaken(String code,long except){return r.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_chinh_sach WITH(UPDLOCK,HOLDLOCK) WHERE ma=? AND id<>?",Integer.class,code,except)>0;}
 /** Inspect every enforced external FK, including references through criteria/requirements. Identifiers come only from SQL metadata. */
 boolean referenced(String table,long id,Set<String> internal){
  var fks=r.rows("SELECT OBJECT_SCHEMA_NAME(f.parent_object_id) schemaName,OBJECT_NAME(f.parent_object_id) tableName,COL_NAME(f.parent_object_id,f.parent_column_id) columnName FROM sys.foreign_key_columns f WHERE f.referenced_object_id=OBJECT_ID(?)", "dbo."+table);
  for(var f:fks){String child=(String)f.get("tableName");if(internal.contains(child))continue;String schema=quote((String)f.get("schemaName")),column=quote((String)f.get("columnName"));if(r.jdbc.queryForObject("SELECT COUNT_BIG(*) FROM "+schema+"."+quote(child)+" WITH(HOLDLOCK) WHERE "+column+"=?",Long.class,id)>0)return true;}
  return false;
 }
 static String quote(String name){return "["+name.replace("]","]]")+"]";}
 boolean physicalUsed(long id){
  if(referenced("mghp_phien_ban_chinh_sach",id,Set.of("mghp_policy_content_revision","mghp_policy_version_config","mghp_tieu_chi_chinh_sach","mghp_nhom_yeu_cau_giay_to")))return true;
  for(long c:r.jdbc.queryForList("SELECT id FROM dbo.mghp_tieu_chi_chinh_sach WHERE phien_ban_chinh_sach_id=?",Long.class,id))if(referenced("mghp_tieu_chi_chinh_sach",c,Set.of()))return true;
  for(long g:r.jdbc.queryForList("SELECT id FROM dbo.mghp_nhom_yeu_cau_giay_to WHERE phien_ban_chinh_sach_id=?",Long.class,id)){
   if(referenced("mghp_nhom_yeu_cau_giay_to",g,Set.of("mghp_giay_to_bat_buoc")))return true;
   for(long d:r.jdbc.queryForList("SELECT id FROM dbo.mghp_giay_to_bat_buoc WHERE nhom_id=?",Long.class,g))if(referenced("mghp_giay_to_bat_buoc",d,Set.of()))return true;
  }
  return false;
 }
 boolean versionUsed(long config){return physicalIds(config).stream().anyMatch(this::physicalUsed);}
 boolean rootUsed(long policy){return referenced("mghp_chinh_sach",policy,Set.of("mghp_phien_ban_chinh_sach","mghp_policy_catalog_root"))||versions(policy).stream().anyMatch(v->versionUsed(v.id));}
 int allocate(long policy,boolean business){r.em.flush();String column=business?"next_business_number":"next_physical_number";int next=r.jdbc.queryForObject("UPDATE dbo.mghp_policy_catalog_root SET "+column+"="+column+"+1 OUTPUT deleted."+column+" WHERE policy_id=?",Integer.class,policy);r.em.clear();return next;}
 void updateCurrent(long config,long physical,int revision,byte[] fence){r.em.flush();if(r.jdbc.update("UPDATE dbo.mghp_policy_version_config SET current_physical_id=?,content_revision=? WHERE id=? AND fence=?",physical,revision,config,fence)!=1)throw new ConfigFailure(412,"VERSION_CONFLICT");r.em.clear();}
 void retire(long config,byte[] fence){r.em.flush();if(r.jdbc.update("UPDATE dbo.mghp_policy_version_config SET active=0 WHERE id=? AND fence=?",config,fence)!=1)throw new ConfigFailure(412,"VERSION_CONFLICT");r.em.clear();}
 void deleteVersion(long config){
  if(versionUsed(config))throw new ConfigFailure(409,"POLICY_REFERENCED");var ids=physicalIds(config);r.em.flush();
  r.jdbc.update("DELETE dbo.mghp_policy_content_revision WHERE configuration_id=?",config);r.jdbc.update("DELETE dbo.mghp_policy_version_config WHERE id=?",config);
  for(long id:ids){r.jdbc.update("DELETE d FROM dbo.mghp_giay_to_bat_buoc d JOIN dbo.mghp_nhom_yeu_cau_giay_to g ON g.id=d.nhom_id WHERE g.phien_ban_chinh_sach_id=?",id);r.jdbc.update("DELETE dbo.mghp_nhom_yeu_cau_giay_to WHERE phien_ban_chinh_sach_id=?",id);r.jdbc.update("DELETE dbo.mghp_tieu_chi_chinh_sach WHERE phien_ban_chinh_sach_id=?",id);r.jdbc.update("DELETE dbo.mghp_phien_ban_chinh_sach WHERE id=?",id);}r.em.clear();
 }
 void requireCurrent(long physical){
  var v=r.rows("SELECT c.current_physical_id currentId,c.active,p.dang_hoat_dong rootActive,v.trang_thai state,v.thoi_diem_khoa lockedAt,v.tinh_trang_xac_nhan_quy_tac verification FROM dbo.mghp_policy_content_revision r JOIN dbo.mghp_phien_ban_chinh_sach v ON v.id=r.physical_id JOIN dbo.mghp_policy_version_config c ON c.id=r.configuration_id JOIN dbo.mghp_chinh_sach p ON p.id=c.policy_id WHERE r.physical_id=?",physical);
  if(v.size()!=1||!Long.toString(physical).equals(v.getFirst().get("currentId")))throw new ConfigFailure(409,"POLICY_REVISION_CHANGED");
  if(!Boolean.TRUE.equals(v.getFirst().get("active"))||!Boolean.TRUE.equals(v.getFirst().get("rootActive")))throw new ConfigFailure(409,"POLICY_INACTIVE");
  if(!"locked".equals(v.getFirst().get("state"))||v.getFirst().get("lockedAt")==null||v.getFirst().get("verification")==null)throw new ConfigFailure(409,"POLICY_NOT_READY");
 }
}
