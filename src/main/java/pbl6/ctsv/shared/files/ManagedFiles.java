package pbl6.ctsv.shared.files;

import java.io.IOException;
import java.nio.file.Files;
import java.util.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Internal application boundary. Caller must authorize its business object before reading bytes.
 * Uses the existing private storage and upload ledger, never public URLs or SQL file bodies. */
@Service @ConditionalOnProperty(name="ctsv.files.enabled",havingValue="true")
public final class ManagedFiles {
 public record Info(long id,Long owner,String name,long size,String sha256,boolean ready){}
 public record Scoped(Info file,String scope,boolean bound){}
 public record Uploaded(Info file,boolean replay){}
 public record Operation(UUID requestId,String state,Info file){}
 public record Pdf(long id,String name,String sha256,byte[] bytes){
  public Pdf{bytes=bytes.clone();}
  @Override public byte[] bytes(){return bytes.clone();}
 }
 private final JdbcTemplate jdbc;private final FileMetadata metadata;private final UploadLedger ledger;
 private final ObjectProvider<PrivateFileStorage> storage;private final TransactionTemplate tx;private final PdfSpool spool=new PdfSpool();
 private final ObjectProvider<FileReadPolicy> policies;
 public ManagedFiles(JdbcTemplate jdbc,ObjectProvider<PrivateFileStorage> storage,PlatformTransactionManager manager){
  this(jdbc,storage,manager,null);
 }
 @org.springframework.beans.factory.annotation.Autowired
 public ManagedFiles(JdbcTemplate jdbc,ObjectProvider<PrivateFileStorage> storage,PlatformTransactionManager manager,ObjectProvider<FileReadPolicy> policies){this.jdbc=jdbc;this.storage=storage;this.tx=new TransactionTemplate(manager);this.metadata=new FileMetadata(jdbc);this.ledger=new UploadLedger(jdbc);this.policies=policies;}
 /** New links may not launder an existing legacy document out of its owning module. */
 public void requireBindingScope(String scope,long id){moduleScope(scope);var stored=describeScoped(id);if(stored.scope()!=null&&stored.scope().startsWith("module:")&&!scope.equals(stored.scope()))throw FileProblem.notFound();if(metadata.foreignDocumentBinding(id,scope.substring(7).toUpperCase(Locale.ROOT)))throw FileProblem.notFound();if(policies!=null&&policies.orderedStream().anyMatch(p->!scope.equals(p.scope())&&p.ownsLegacy(id)))throw FileProblem.notFound();}
 public Info describe(long id){return info(metadata.get(id).orElseThrow(FileProblem::notFound));}
 /** Metadata only. The caller must verify each business binding and access policy separately. */
 public Map<Long,Info> describeInScope(String scope,Collection<Long> fileIds){
  moduleScope(scope);
  var ids=List.copyOf(new LinkedHashSet<>(fileIds));
  if(ids.isEmpty())return Map.of();
  var result=new HashMap<Long,Info>();
  jdbc.query("""
   SELECT f.id,f.nguoi_so_huu_id,f.ten_tep,f.kich_thuoc_tep,f.sha256,f.thoi_diem_xoa,
          f.trang_thai_luu_tru,f.kieu_phan_phoi,f.loai_tai_nguyen,f.pham_vi_hien_thi
   FROM dbo.tep_dinh_kem f JOIN OPENJSON(?) WITH(id bigint '$') requested ON requested.id=f.id
   WHERE f.pham_vi_hien_thi=?
   """,(org.springframework.jdbc.core.RowCallbackHandler)r->{
    if(!scope.equals(r.getString(10)))throw FileProblem.notFound();
    long id=r.getLong(1);
    result.put(id,new Info(id,r.getObject(2,Long.class),r.getString(3),r.getLong(4),r.getString(5),
     ready(r.getObject(6)!=null,r.getString(7),r.getString(8),r.getString(9))));
   },ids.toString(),scope);
  if(result.size()!=ids.size())throw FileProblem.notFound();
  return Map.copyOf(result);
 }
 public Scoped describeScoped(long id){var file=describe(id);return new Scoped(file,metadata.scope(id),metadata.links(id,null).bound()||metadata.otherBindings(id));}
 /** Called after the business root authorization/lock. Caller writes its actual FK in this same TX. */
 public Scoped forBinding(String scope,long id){
  if(!org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("File binding requires the caller transaction");
  var ids=jdbc.queryForList("SELECT id FROM dbo.tep_dinh_kem WITH(UPDLOCK,HOLDLOCK) WHERE id=?",Long.class,id);
  if(ids.isEmpty())throw FileProblem.notFound();var file=describeScoped(id);if(!Objects.equals(scope,file.scope()))throw FileProblem.notFound();return file;
 }
 public Operation operation(String scope,UUID operation,long owner){
  moduleScope(scope);var key=objectName(scope,operation);
  var rows=jdbc.queryForList("SELECT tep_id,ma_cong_khai FROM dbo.luot_tai_tep WHERE id=? AND nguoi_dung_id=?",operation.toString(),owner);
  if(rows.isEmpty())throw FileProblem.notFound();var row=rows.getFirst();String stored=(String)row.get("ma_cong_khai");
  if(stored==null||!(stored.equals(key)||stored.endsWith("/"+key)))throw FileProblem.notFound();var id=(Number)row.get("tep_id");
  if(id==null)return new Operation(operation,"pending",null);
  var file=describeScoped(id.longValue());if(!scope.equals(file.scope())||!Objects.equals(file.file().owner(),owner))throw FileProblem.notFound();
  return new Operation(operation,"ready",file.file());
 }
 /** Ready scoped evidence uploaded by this owner, locked for an actual student application FK. */
 public Scoped forEvidenceBinding(String scope,long id,long owner){
  var file=forBinding(scope,id);
  if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT CAST(CASE WHEN EXISTS(SELECT 1 FROM dbo.luot_tai_tep WHERE tep_id=? AND nguoi_dung_id=? AND loai_tep=N'evidence' AND trang_thai=N'committed') THEN 1 ELSE 0 END AS bit)",Boolean.class,id,owner)))throw FileProblem.notFound();
  return file;
 }
 /** Recover a committed output without consulting the provider that originally signed it. */
 public Optional<Info> committed(UUID operation,long owner,String hash){
  var rows=jdbc.queryForList("SELECT tep_id FROM dbo.luot_tai_tep WHERE id=? AND nguoi_dung_id=? AND sha256=? AND trang_thai='committed' AND tep_id IS NOT NULL",Long.class,operation.toString(),owner,hash);
  if(rows.isEmpty())return Optional.empty();var f=describe(rows.getFirst());if(!f.ready()||!Objects.equals(f.owner(),owner)||!hash.equals(f.sha256()))throw FileProblem.integrity();return Optional.of(f);
 }
 private static boolean ready(boolean deleted,String state,String delivery,String resource){
  return !deleted&&"available".equals(state)&&"authenticated".equals(delivery)&&"raw".equals(resource);
 }
 private Info info(FileMetadata.Stored f){return new Info(f.id(),f.owner(),f.name(),f.bytes(),f.hash(),ready(f.deleted(),f.state(),f.delivery(),f.resource()));}
 private PrivateFileStorage remote(){var r=storage.getIfAvailable();if(r==null)throw FileProblem.unavailable();return r;}
 public Pdf read(long id){
  noNetworkTransaction();var file=metadata.get(id).orElseThrow(FileProblem::notFound);if(!info(file).ready())throw new IllegalStateException("FILE_NOT_READY");
  var r=remote();if(!r.cloud().equals(file.cloud())||file.asset()==null||file.bytes()<1||file.bytes()>PdfSpool.DOWNLOAD_LIMIT)throw FileProblem.integrity();
  try(var lease=spool.open()){
   r.download(file.asset(),lease.path,file.bytes());if(Files.size(lease.path)!=file.bytes()||!PdfSpool.sha256(lease.path).equals(file.hash()))throw FileProblem.integrity();
   return new Pdf(id,file.name(),file.hash(),Files.readAllBytes(lease.path));
  }catch(IOException e){throw FileProblem.unavailable();}
 }
 public Uploaded upload(String scope,UUID operation,long owner,jakarta.servlet.http.HttpServletRequest request)throws IOException{
  return upload(scope,operation,owner,request,"document",false);
 }
 /** Explicit resubmission of the same document. A failed lookup never authorizes a second upload. */
 public Uploaded uploadOrRetryMissing(String scope,UUID operation,long owner,jakarta.servlet.http.HttpServletRequest request)throws IOException{
  return upload(scope,operation,owner,request,"document",true);
 }
 /** Same storage/ledger contract, but preserves the distinction used when binding student evidence. */
 public Uploaded uploadEvidence(String scope,UUID operation,long owner,jakarta.servlet.http.HttpServletRequest request)throws IOException{
  return upload(scope,operation,owner,request,"evidence",false);
 }
 private Uploaded upload(String scope,UUID operation,long owner,jakarta.servlet.http.HttpServletRequest request,String kind,boolean retryMissing)throws IOException{
  noNetworkTransaction();moduleScope(scope);Objects.requireNonNull(operation);
  try{if(request.getContentType()==null||!org.springframework.http.MediaType.MULTIPART_FORM_DATA.includes(org.springframework.http.MediaType.parseMediaType(request.getContentType())))throw new FileProblem(415,"UNSUPPORTED_MEDIA_TYPE");}
  catch(org.springframework.http.InvalidMediaTypeException e){throw new FileProblem(415,"UNSUPPORTED_MEDIA_TYPE");}
  try(var lease=spool.open()){
   var input=FileService.receive(request,lease,PdfSpool.UPLOAD_LIMIT);int pages=PdfValidation.pages(lease.path);
   return persist(operation,owner,lease.path,input.bytes(),PdfSpool.sha256(lease.path),pages,input.name(),scope,remote(),kind,retryMissing);
  }
 }
 public Info store(UUID operation,long owner,byte[] bytes,String name){
  return storeBytes(null,operation,owner,bytes,name).file();
 }
 public Info store(String scope,UUID operation,long owner,byte[] bytes,String name){
  return storeWithReceipt(scope,operation,owner,bytes,name).file();
 }
 /** Return the replay decision made under the upload ledger lock. */
 public Uploaded storeWithReceipt(String scope,UUID operation,long owner,byte[] bytes,String name){
  moduleScope(scope);
  return storeBytes(scope,operation,owner,bytes,name);
 }
 private Uploaded storeBytes(String scope,UUID operation,long owner,byte[] bytes,String name){
  noNetworkTransaction();Objects.requireNonNull(operation);Objects.requireNonNull(bytes);String label=FileService.label(name);
  if(bytes.length==0||bytes.length>PdfSpool.UPLOAD_LIMIT)throw FileProblem.tooLarge();
  var r=remote();try(var lease=spool.open()){
   Files.write(lease.path,bytes);int pages=PdfValidation.pages(lease.path);String hash=PdfSpool.sha256(lease.path);
   return persist(operation,owner,lease.path,bytes.length,hash,pages,label,scope,r);
  }catch(IOException e){throw FileProblem.unavailable();}
 }
 private Uploaded persist(UUID operation,long owner,java.nio.file.Path path,long size,String hash,int pages,String label,String scope,PrivateFileStorage r)throws IOException{
  return persist(operation,owner,path,size,hash,pages,label,scope,r,"document",false);
 }
 private Uploaded persist(UUID operation,long owner,java.nio.file.Path path,long size,String hash,int pages,String label,String scope,PrivateFileStorage r,String kind,boolean retryMissing)throws IOException{
   var a=new UploadLedger.Attempt(operation,owner,r.cloud(),objectKey(r,scope,operation),kind,size,hash);
   var existing=tx.execute(s->{
    lock(operation);var rows=jdbc.queryForList("SELECT nguoi_dung_id owner,ten_cloud cloud,ma_cong_khai objectKey,kich_thuoc size,sha256 hash,tep_id fileId,loai_tep kind FROM dbo.luot_tai_tep WITH(UPDLOCK,HOLDLOCK) WHERE id=?",operation.toString());
    if(rows.isEmpty()){ledger.start(a);return null;}
    var row=rows.getFirst();if(((Number)row.get("owner")).longValue()!=owner||!a.cloud().equals(row.get("cloud"))||!a.key().equals(row.get("objectKey"))||((Number)row.get("size")).longValue()!=size||!hash.equals(row.get("hash"))||!kind.equals(row.get("kind"))){if(scope!=null)throw new FileProblem(409,"KEY_REUSED");throw new IllegalStateException("FILE_OPERATION_CONFLICT");}
    return row;
   });
   if(existing!=null&&existing.get("fileId")!=null)return new Uploaded(result(((Number)existing.get("fileId")).longValue(),scope,owner,hash),true);
   PrivateFileStorage.Asset recovered=null;
   if(existing!=null&&retryMissing){
    recovered=r.find(a.key()).orElse(null);
    // Keep a losing caller out of uncertain(): it must not reset another caller's claim.
    if(recovered==null&&!Boolean.TRUE.equals(tx.execute(s->ledger.restartMissing(operation))))
     throw new FileProblem(409,"FILE_UPLOAD_PENDING");
   }
   try{
    final PrivateFileStorage.Asset asset;
    if(recovered!=null)asset=recovered;
    else if(existing==null||retryMissing)asset=r.upload(a.key(),path,a.bytes());
    else asset=r.find(a.key()).orElseThrow(()->scope==null?new IllegalStateException("FILE_UPLOAD_PENDING"):new FileProblem(409,"FILE_UPLOAD_PENDING"));
    r.download(asset.id(),path,a.bytes());if(Files.size(path)!=a.bytes()||!PdfSpool.sha256(path).equals(hash))throw FileProblem.integrity();
    return tx.execute(s->{lock(operation);
     var linked=jdbc.queryForObject("SELECT tep_id FROM dbo.luot_tai_tep WHERE id=?",Long.class,operation.toString());if(linked!=null)return new Uploaded(result(linked,scope,owner,hash),true);
     var view=metadata.save(a,asset,pages,label,scope);ledger.complete(a,Long.parseLong(view.id()),asset);return new Uploaded(describe(Long.parseLong(view.id())),false);
    });
   }catch(RuntimeException e){tx.executeWithoutResult(s->ledger.uncertain(a));throw e;}
 }
 private Info result(long id,String scope,long owner,String hash){var file=describe(id);if(scope!=null&&(!scope.equals(metadata.scope(id))||!Objects.equals(file.owner(),owner)||!file.ready()||!hash.equals(file.sha256())))throw FileProblem.integrity();return file;}
 private static void moduleScope(String scope){if(scope==null||!scope.matches("module:[a-z][a-z0-9_]{0,63}"))throw FileProblem.invalid();}
 private static String objectName(String scope,UUID id){return (scope==null?"ctsv-result-":"ctsv-module-"+scope.substring(7)+"-")+id+".pdf";}
 private static String objectKey(PrivateFileStorage remote,String scope,UUID id){return remote.publicId(objectName(scope,id));}
 private void lock(UUID id){
  // JDBC defers BEGIN until a table statement; start the owner-bound range lock before applock.
  jdbc.queryForObject("SELECT COUNT(*) FROM dbo.luot_tai_tep WITH(UPDLOCK,HOLDLOCK) WHERE id=?",Integer.class,id.toString());
  Integer result=jdbc.queryForObject("DECLARE @r int; EXEC @r=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000; SELECT @r",Integer.class,"ctsv-file-operation:"+id);
  if(result==null||result<0)throw FileProblem.unavailable();
 }
 private static void noNetworkTransaction(){if(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("File network call cannot run inside a SQL transaction");}
}
