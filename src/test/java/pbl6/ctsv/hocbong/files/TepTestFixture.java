package pbl6.ctsv.hocbong.files;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.sql.DataSource;
import org.apache.pdfbox.pdmodel.*;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.support.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess.Actor;
import pbl6.ctsv.hocbong.api.TepHocBongReference;
import pbl6.ctsv.shared.files.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Synthetic file fixture. Public Auth/identity/grant doubles; real SQL transactions and Shared storage code. */
public final class TepTestFixture {
 public final JdbcTemplate jdbc;public final DataSourceTransactionManager manager;public final TransactionTemplate tx;
 public final Storage storage=new Storage();public final ManagedFiles files;public final TepHocBongService service;
 public final AuthAccess auth=mock(AuthAccess.class);public final FoundationAccess identities=mock(FoundationAccess.class);public final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
 public final AuthAccess.Principal principal=new AuthAccess.Principal("SYN-HB-T071",UUID.randomUUID(),1);public final AtomicBoolean allowed=new AtomicBoolean(true);
 public final StaticListableBeanFactory beans=new StaticListableBeanFactory();public long owner,role;public final byte[] pdf;
 public TepTestFixture(DataSource ds)throws Exception{
  jdbc=new JdbcTemplate(ds);manager=new DataSourceTransactionManager(ds);tx=new TransactionTemplate(manager);files=new ManagedFiles(jdbc,provider(PrivateFileStorage.class,storage),manager);
  when(auth.verifyAccessToken("synthetic")).thenReturn(principal);when(identities.identify(principal,false)).thenAnswer(i->new FoundationAccess.Identity(owner,null,principal));
  when(roles.findActiveGlobalRole(anyLong(),eq("HOC_BONG"),eq("cv_ctsv"))).thenAnswer(i->allowed.get()?Optional.of(new FoundationRoleAccess.ActiveRole(role)):Optional.empty());
  service=new TepHocBongService(auth,identities,roles,provider(ManagedFiles.class,files),beans.getBeanProvider(TepHocBongReference.class),manager,pbl6.ctsv.hocbong.access.HocBongAuthzFixture.port(user->allowed.get()));
  try(var document=new PDDocument();var out=new ByteArrayOutputStream()){document.addPage(new PDPage());document.getDocumentInformation().setTitle("SYN-HB-T071 fixture only");document.save(out);pdf=out.toByteArray();}
 }
 public void seed(){owner=jdbc.queryForObject("INSERT dbo.nguoi_dung(dia_chi_email,ho_ten,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,N'SYN-HB-T071 fixture',1)",Long.class,"SYN-HB-T071-"+UUID.randomUUID()+"@example.invalid");role=jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma=N'hoc_bong_chuyen_vien'",Long.class);}
 public Actor actor(){return new Actor(owner,null,role);}
 public long metadata(String scope,Long user,String hash){return metadata(scope,user,hash,"available");}
 public long metadata(String scope,Long user,String hash,String state){return jdbc.queryForObject("INSERT dbo.tep_dinh_kem(ten_tep,kich_thuoc_tep,sha256,trang_thai_luu_tru,nguoi_so_huu_id,loai_tai_nguyen,kieu_phan_phoi,pham_vi_hien_thi) OUTPUT INSERTED.id VALUES(N'SYN-HB-T071 metadata-only.pdf',10,?,?,?,'raw','authenticated',?)",Long.class,hash,state,user,scope);}
 public long bind(long file){long doc=jdbc.queryForObject("INSERT dbo.van_ban(ma_van_ban,ma_phan_he,tieu_de,nguoi_tao_id) OUTPUT INSERTED.id VALUES(NEWID(),N'SYN-HB-T071',N'SYN-HB-T071 fake consumer link',?)",Long.class,owner);return jdbc.queryForObject("INSERT dbo.phien_ban_van_ban(van_ban_id,so_phien_ban,tep_goc_id) OUTPUT INSERTED.id VALUES(?,1,?)",Long.class,doc,file);}
 public TepHocBongService.DaTai upload(UUID operation)throws Exception{return service.taiLen(principal,()->new TepHocBongService.LenhTai(operation,request(pdf,"SYN-HB-T071.pdf")));}
 public static MockHttpServletRequest request(byte[] bytes,String name){try{var out=new ByteArrayOutputStream();out.write(("--t071\r\nContent-Disposition: form-data; name=\"file\"; filename=\""+name+"\"\r\nContent-Type: application/pdf\r\n\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));out.write(bytes);out.write("\r\n--t071--\r\n".getBytes());var r=new MockHttpServletRequest("POST","/api/ctsv/hoc-bong/tep");r.setContentType("multipart/form-data;boundary=t071");r.setContent(out.toByteArray());return r;}catch(IOException e){throw new UncheckedIOException(e);}}
 public static <T>org.springframework.beans.factory.ObjectProvider<T> provider(Class<T> type,T bean){var b=new StaticListableBeanFactory();b.addBean("test",bean);return b.getBeanProvider(type);}
 public static final class Storage implements PrivateFileStorage {
  public final Map<String,byte[]> data=new ConcurrentHashMap<>();public final AtomicInteger uploads=new AtomicInteger();public final AtomicBoolean lost=new AtomicBoolean(),corrupt=new AtomicBoolean(),expired=new AtomicBoolean();public volatile Runnable beforeUpload=()->{},afterDownload=()->{};
  public String cloud(){return "SYN-HB-T071-STUB";}
  private void noTx(){assertThat(TransactionSynchronizationManager.isActualTransactionActive()).as("No SQL TX across provider").isFalse();}
  public Asset upload(String key,Path file,long size){noTx();uploads.incrementAndGet();beforeUpload.run();try{data.put(key,Files.readAllBytes(file));}catch(IOException e){throw new UncheckedIOException(e);}if(lost.compareAndSet(true,false))throw FileProblem.unavailable();return new Asset(key,1);}
  public void download(String id,Path target,long max){noTx();if(expired.get())throw FileProblem.unavailable();try{Files.write(target,corrupt.get()?new byte[]{0}:data.get(id));}catch(IOException e){throw new UncheckedIOException(e);}afterDownload.run();}
  public Optional<Asset> find(String key){noTx();return data.containsKey(key)?Optional.of(new Asset(key,1)):Optional.empty();}
 }
}
