package pbl6.ctsv.mghp.configuration;

import com.fasterxml.jackson.databind.*;import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.*;import java.util.*;
import pbl6.ctsv.mghp.configuration.entity.*;

/** Direct-save catalog. Every edit appends a typed content revision; applied physical IDs never change. */
final class PolicyCatalogService {
 final ConfigurationRepository r;final PolicyCatalogRepository c;final ObjectMapper json;final Clock clock;
 PolicyCatalogService(ConfigurationRepository r,ObjectMapper json,Clock clock){this.r=r;this.c=new PolicyCatalogRepository(r);this.json=json;this.clock=clock;}
 List<Map<String,Object>> list(){return r.policies().stream().map(p->rootBody(Long.parseLong(p.get("id").toString()))).toList();}
 Map<String,Object> rootBody(long id){
  c.root(id);var p=r.find(MghpChinhSach.class,id);var b=new LinkedHashMap<String,Object>();
  b.put("id",Long.toString(id));b.put("code",p.getMa());b.put("name",p.getTen());b.put("group",p.getNhomChinhSach());b.put("active",Boolean.TRUE.equals(p.getDangHoatDong()));b.put("versionCount",c.versions(id).size());
  var refs=c.rounds(id,null,true);b.put("unfinishedRounds",refs);b.put("canEdit",refs.isEmpty());b.put("canDelete",!c.rootUsed(id));return b;
 }
 PolicyService.View root(long id){c.root(id);var fence=c.rootFence(id);var b=rootBody(id);return new PolicyService.View(b,ConfigRules.tag("policy-root:"+id,fence,b,json));}
 List<Map<String,Object>> versions(long policy){c.root(policy);return c.versions(policy).stream().map(v->{var b=versionBody(v);var content=(Map<?,?>)b.remove("content");b.put("id",b.get("policyVersionId"));for(var key:List.of("name","rate","scopeCode","effectiveFrom","effectiveUntil","status","ruleVerificationStatus"))b.put(key,key.equals("status")?"locked":content.get(key));return b;}).toList();}
 Map<String,Object> versionBody(PolicyCatalogEntities.Version v){
  var content=content(v.physicalId);var b=new LinkedHashMap<String,Object>();b.put("configurationId",v.id.toString());b.put("policyId",v.policyId.toString());b.put("version",v.number);b.put("revision",v.revision);b.put("policyVersionId",v.physicalId.toString());b.put("active",v.active);
  var raw=r.policyView(v.physicalId);boolean ready="locked".equals(raw.get("status"))&&raw.get("lockedAt")!=null&&raw.get("ruleVerificationStatus")!=null;
  b.put("selectable",v.active&&Boolean.TRUE.equals(r.find(MghpChinhSach.class,v.policyId).getDangHoatDong())&&ready);
  var refs=c.rounds(v.policyId,v.id,true);b.put("unfinishedRounds",refs);b.put("referencedRounds",c.rounds(v.policyId,v.id,false));b.put("canEdit",refs.isEmpty());b.put("canDelete",!c.versionUsed(v.id));b.put("content",json.convertValue(content,LinkedHashMap.class));return b;
 }
 PolicyService.View version(long policy,int number){var v=c.version(policy,number);var f=c.versionFence(v.id);var b=versionBody(v);return new PolicyService.View(b,ConfigRules.tag("policy-config:"+v.id,f,b,json));}
 ObjectNode content(long physical){
  var old=r.policyView(physical);var n=json.createObjectNode();for(String k:PolicyRules.FIELDS.split(","))n.set(k,json.valueToTree(old.get(k)));
  for(var item:n.path("criteria"))((ObjectNode)item).remove("id");for(var group:n.path("documentGroups")){((ObjectNode)group).remove("id");for(var d:group.path("documents"))((ObjectNode)d).remove("id");}return n;
 }
 PolicyService.View createRoot(JsonNode n,long actor){
  ConfigRules.shape(n,"code,name");String code=PolicyCatalogRules.rootCode(ConfigRules.text(n,"code",128,true)),name=PolicyCatalogRules.rootName(ConfigRules.text(n,"name",512,true));if(c.codeTaken(code,0))throw new ConfigFailure(409,"POLICY_CODE_CONFLICT");
  var p=new MghpChinhSach();p.setMa(code);p.setTen(name);p.setNhomChinhSach("CAU_HINH");p.setDangHoatDong(true);p.setThoiDiemTao(now());r.em.persist(p);r.em.flush();
  var meta=new PolicyCatalogEntities.Root();meta.id=p.getId();meta.ruleCode="STANDARD";meta.nextBusiness=1;meta.nextPhysical=1;r.em.persist(meta);r.em.flush();var result=root(p.getId());audit(actor,"POLICY_ROOT_CREATE",p.getId(),null,result.body());return result;
 }
 PolicyService.View updateRoot(long id,JsonNode n,String tag,long actor){
  var old=root(id);ConfigRules.match(old.tag(),tag);ensureEditable(c.rounds(id,null,true));ConfigRules.shape(n,"code,name");String code=PolicyCatalogRules.rootCode(ConfigRules.text(n,"code",128,true)),name=PolicyCatalogRules.rootName(ConfigRules.text(n,"name",512,true));if(c.codeTaken(code,id))throw new ConfigFailure(409,"POLICY_CODE_CONFLICT");
  var p=r.find(MghpChinhSach.class,id);boolean rename=!code.equals(p.getMa());p.setMa(code);p.setTen(name);r.em.flush();
  // A label change also appends current content snapshots; previously applied revisions keep their old labels.
  if(rename)for(var v:new ArrayList<>(c.versions(id))){var original=r.policyView(v.physicalId);var body=content(v.physicalId);var f=c.versionFence(v.id);long next=physical(id,body,actor,false,false);r.jdbc.update("UPDATE dbo.mghp_phien_ban_chinh_sach SET trang_thai=?,thoi_diem_khoa=?,tinh_trang_xac_nhan_quy_tac=? WHERE id=?",original.get("status"),original.get("lockedAt"),original.get("ruleVerificationStatus"),next);r.em.clear();append(v.id,next,v.revision+1,id);c.updateCurrent(v.id,next,v.revision+1,f);}
  r.jdbc.update("UPDATE dbo.mghp_policy_catalog_root SET next_business_number=next_business_number WHERE policy_id=?",id);r.em.clear();var result=root(id);audit(actor,"POLICY_ROOT_UPDATE",id,old.body(),result.body());return result;
 }
 PolicyService.View createVersion(long policy,JsonNode n,String tag,long actor){
  ConfigRules.match(root(policy).tag(),tag);
  var meta=c.root(policy);if(!Boolean.TRUE.equals(r.find(MghpChinhSach.class,policy).getDangHoatDong()))throw new ConfigFailure(409,"POLICY_INACTIVE");PolicyRules.confirm(n,meta.ruleCode);
  int number=c.allocate(policy,true);long physical=physical(policy,n,actor,true,true);var v=new PolicyCatalogEntities.Version();v.policyId=policy;v.number=number;v.physicalId=physical;v.revision=1;v.active=true;r.em.persist(v);r.em.flush();append(v.id,physical,1,policy);var result=version(policy,number);audit(actor,"POLICY_VERSION_CREATE",v.id,null,result.body());return result;
 }
 PolicyService.View updateVersion(long policy,int number,JsonNode n,String tag,long actor){
  var old=version(policy,number);ConfigRules.match(old.tag(),tag);var v=c.version(policy,number);ensureEditable(c.rounds(policy,v.id,true));PolicyRules.confirm(n,c.root(policy).ruleCode);byte[] fence=c.versionFence(v.id);long next=physical(policy,n,actor,true,true);append(v.id,next,v.revision+1,policy);c.updateCurrent(v.id,next,v.revision+1,fence);var result=version(policy,number);audit(actor,"POLICY_VERSION_UPDATE",v.id,old.body(),result.body());return result;
 }
 long physical(long policy,JsonNode n,long actor,boolean locked,boolean validate){
  if(validate)PolicyRules.confirm(n,c.root(policy).ruleCode);int number=c.allocate(policy,false);var values=ConfigurationRepository.values(n,ConfigurationRepository.POLICY);values.put("chinh_sach_id",policy);values.put("phien_ban",number);values.put("trang_thai","draft");values.put("nguoi_tao_id",actor);values.put("thoi_diem_tao",now());long id=r.insert("mghp_phien_ban_chinh_sach",values);r.children(id,n,false);
  if(locked){r.jdbc.update("UPDATE dbo.mghp_phien_ban_chinh_sach SET trang_thai=N'locked',thoi_diem_khoa=?,tinh_trang_xac_nhan_quy_tac=? WHERE id=?",now(),"M9".equals(c.root(policy).ruleCode)?"quy_uoc_do_an":"da_doi_chieu_nguon",id);r.em.clear();}return id;
 }
 void append(long config,long physical,int revision,long policy){var s=new PolicyCatalogEntities.Revision();s.physicalId=physical;s.configurationId=config;s.revision=revision;s.code=r.find(MghpChinhSach.class,policy).getMa();s.ruleCode=c.root(policy).ruleCode;r.em.persist(s);r.em.flush();}
 void deleteVersion(long policy,int number,String tag,long actor){var old=version(policy,number);ConfigRules.match(old.tag(),tag);var v=c.version(policy,number);c.deleteVersion(v.id);audit(actor,"POLICY_VERSION_DELETE",v.id,old.body(),null);}
 void deleteRoot(long policy,String tag,long actor){var old=root(policy);ConfigRules.match(old.tag(),tag);if(c.rootUsed(policy))throw new ConfigFailure(409,"POLICY_REFERENCED");for(var v:new ArrayList<>(c.versions(policy)))c.deleteVersion(v.id);r.em.flush();r.jdbc.update("DELETE dbo.mghp_policy_catalog_root WHERE policy_id=?",policy);r.jdbc.update("DELETE dbo.mghp_chinh_sach WHERE id=?",policy);r.em.clear();audit(actor,"POLICY_ROOT_DELETE",policy,old.body(),null);}
 PolicyService.View retireRoot(long policy,String tag,long actor){var old=root(policy);ConfigRules.match(old.tag(),tag);var p=r.find(MghpChinhSach.class,policy);p.setDangHoatDong(false);r.em.flush();r.jdbc.update("UPDATE dbo.mghp_policy_catalog_root SET next_business_number=next_business_number WHERE policy_id=?",policy);r.em.clear();var result=root(policy);audit(actor,"POLICY_ROOT_RETIRE",policy,old.body(),result.body());return result;}
 PolicyService.View retireVersion(long policy,int number,String tag,long actor){var old=version(policy,number);ConfigRules.match(old.tag(),tag);var v=c.version(policy,number);c.retire(v.id,c.versionFence(v.id));var result=version(policy,number);audit(actor,"POLICY_VERSION_RETIRE",v.id,old.body(),result.body());return result;}
 void ensureEditable(List<?> unfinished){if(!unfinished.isEmpty())throw new ConfigFailure(409,"POLICY_UNFINISHED_ROUND");}
 void audit(long actor,String action,long id,Object before,Object after){var n=json.createObjectNode();n.set("before",json.valueToTree(before));n.set("after",json.valueToTree(after));r.audit(actor,action,"mghp_policy_catalog",id,n.toString());}
 OffsetDateTime now(){return OffsetDateTime.ofInstant(clock.instant(),ZoneOffset.UTC);}
}
