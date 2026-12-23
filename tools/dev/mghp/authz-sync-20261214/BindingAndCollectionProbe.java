import java.util.*;

import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.shared.files.*;


import java.time.*;
/** Guarded clone fixture transactions always ROLLBACK. No cloud/CA/API calls or DEV connection. */
public final class BindingAndCollectionProbe {
 static void require(boolean ok,String text){if(!ok)throw new IllegalStateException(text);}
 public static void main(String[] args)throws Exception{
  var source=UpgradeAuthz.guardedSource();var jdbc=new JdbcTemplate(source);var manager=new DataSourceTransactionManager(source);var beans=new StaticListableBeanFactory();var files=new ManagedFiles(jdbc,beans.getBeanProvider(PrivateFileStorage.class),manager);
  var intake=Class.forName("pbl6.ctsv.mghp.repository.intake.IntakeRepository");var ctor=intake.getDeclaredConstructor(JdbcTemplate.class);ctor.setAccessible(true);var repo=ctor.newInstance(jdbc);var dashboard=Class.forName("pbl6.ctsv.mghp.service.evidence.EvidenceDashboard");var dashboardRepository=new pbl6.ctsv.mghp.repository.evidence.EvidenceDashboardRepository((pbl6.ctsv.mghp.repository.intake.IntakeRepository)repo);ctor=dashboard.getDeclaredConstructor(pbl6.ctsv.mghp.repository.evidence.EvidenceDashboardRepository.class,Clock.class);ctor.setAccessible(true);var view=ctor.newInstance(dashboardRepository,Clock.systemUTC());var own=dashboard.getDeclaredMethod("own",long.class,int.class,int.class);own.setAccessible(true);
  new TransactionTemplate(manager).executeWithoutResult(s->{try{
   files.requireBindingScope("module:mghp",30068);
   long document=jdbc.queryForObject("DECLARE @ids TABLE(id bigint);INSERT dbo.van_ban(ma_van_ban,ma_phan_he,loai_van_ban,tieu_de,nguoi_tao_id,thoi_diem_tao) OUTPUT inserted.id INTO @ids VALUES(NEWID(),'SHCN','bien_ban',N'AUTHZ clone archived foreign preview',3,SYSUTCDATETIME());SELECT id FROM @ids",Long.class);
   jdbc.update("INSERT dbo.phien_ban_van_ban(van_ban_id,so_phien_ban,tieu_de_tai_thoi_diem_chot,tep_goc_id,ma_tham_chieu_nghiep_vu,lan_sua_doi_nghiep_vu,sha256_tap_du_lieu,trang_thai_noi_dung,nguoi_chot_id,thoi_diem_chot,nguoi_tao_id,thoi_diem_tao) VALUES(?,1,N'AUTHZ clone archived foreign preview',30068,N'AUTHZ clone immutable file boundary',1,?,'locked',3,SYSUTCDATETIME(),3,SYSUTCDATETIME())",document,"a".repeat(64));
   try{files.requireBindingScope("module:mghp",30068);throw new IllegalStateException("Archived foreign document escaped module boundary");}catch(FileProblem e){require(e.status()==404,"Foreign binding must be404");}
   System.out.println("REAL_SQL_ARCHIVED_FOREIGN_BINDING_PASS current-root-pointer=NONE ownership-hook=NONE immutable-ancestry=SHCN deny=404");
  }finally{s.setRollbackOnly();}});
  new TransactionTemplate(manager).executeWithoutResult(s->{try{
   @SuppressWarnings("unchecked")var before=(Map<String,Object>)own.invoke(view,18L,0,100);
   require(before.get("items").toString().contains("20021"),"Expected existing owned request20021 before fixture");
   long semester=jdbc.queryForObject("SELECT hoc_ky_id FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung WHERE id=10007",Long.class);
   long round=jdbc.queryForObject("DECLARE @ids TABLE(id bigint);INSERT dbo.mghp_dot_xet(ma_dot_xet,hoc_ky_id,ten,trang_thai,cho_phep_truy_linh,nguoi_tao_id,thoi_diem_tao,thoi_diem_cap_nhat) OUTPUT inserted.id INTO @ids VALUES(N'AUTHZ-CLONE-DRAFT-VISIBILITY',?,N'AUTHZ clone draft visibility','draft',1,3,SYSUTCDATETIME(),SYSUTCDATETIME());SELECT id FROM @ids",Long.class,semester);
   jdbc.update("UPDATE dbo.mghp_ngu_canh_cap_nhat_minh_chung SET dot_xet_id=? WHERE id=10007",round);
   @SuppressWarnings("unchecked")var after=(Map<String,Object>)own.invoke(view,18L,0,100);
   require(!after.get("items").toString().contains("20021"),"Draft request leaked through owned collection");
   require(Long.parseLong(after.get("totalElements").toString())==Long.parseLong(before.get("totalElements").toString())-1,"Page/count visibility differs");
   System.out.println("REAL_SQL_OWN_EVIDENCE_DRAFT_VISIBILITY_PASS existing-own-request=VISIBLE draft-context-request=HIDDEN page=count");
  }catch(ReflectiveOperationException e){throw new IllegalStateException(e);}finally{s.setRollbackOnly();}});
  System.out.println("ALL_FIXTURE_TRANSACTIONS_ROLLED_BACK: no business/file records retained, no network calls, DEV untouched");
 }
}
