package pbl6.ctsv.hocbong.sponsorship.council;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.kysobienban.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;
import pbl6.ctsv.shared.ca.CaDutClient;
import pbl6.ctsv.shared.files.ManagedFiles;

public class SponsoredSigningService extends KyBienBanService {
 final SponsoredSigningRepository tt;final FoundationAuthzPort authz;
 public SponsoredSigningService(SponsoredSigningRepository r,KyBienBanAccess a,KyBienBanOptions o,ObjectProvider<ManagedFiles> files,ObjectProvider<CaDutClient> ca,ObjectMapper json,NhatKyHocBongWriter audit,PlatformTransactionManager manager,FoundationAuthzPort authz){super(r,a,o,files,ca,json,audit,manager);tt=r;this.authz=authz;}
 public record Upload(long id,UUID key,String etag,jakarta.servlet.http.HttpServletRequest request){}
 public record Capability(boolean canUpload,boolean minutesCompleted){}
 public Capability capability(HocBongAccess.Caller caller,java.util.function.Supplier<Long> parse){access.online(caller);return tx.execute(s->{var actor=access.actor(caller);var f=load(parse.get(),actor,false);boolean allowed=true;try{uploader(f);}catch(HocBongFailure denied){if(denied.status()!=403&&denied.status()!=409)throw denied;allowed=false;}return new Capability(allowed&&f.request()==null,plan.minutes()||tt.minutesCompleted(f.source().context().id()));});}
 private void uploader(Frame f){access.requirePreparer(f.actor(),f.source());for(var permission:List.of(CouncilDtos.MANAGE,"ctsv.files.uploadDocument")){var d=authz.checkManagement(f.actor().user(),FoundationAuthzPort.SubsystemCode.HOC_BONG,permission);if(!d.allowed())throw HocBongFailure.authorization(d);}if(!plan.minutes()&&!tt.minutesCompleted(f.source().context().id()))throw new HocBongFailure(409,"MINUTES_NOT_SIGNED");}
 private String action(){return plan.event+".upload-intent";}
 private void intent(Frame f,Upload c,boolean create){var rows=tt.councils.jdbc.queryForList("SELECT doi_tuong_id,JSON_VALUE(du_lieu_sau,'$.etag') etag FROM dbo.hb_nhat_ky WHERE nguoi_dung_id=? AND correlation_id=? AND hanh_dong=?",f.actor().user(),c.key(),action());if(rows.isEmpty()){if(!create)throw new HocBongFailure(404,"NOT_FOUND");HocBongEtagGuard.match(tag(f),c.etag());if(f.request()!=null)throw new HocBongFailure(409,"DOCUMENT_LOCKED");event(f.actor(),0,"minutes-signing.upload-intent",c.id(),c.key(),Map.of("etag",c.etag()));}else if(rows.size()!=1||((Number)rows.getFirst().get("doi_tuong_id")).longValue()!=c.id()||!Objects.equals(rows.getFirst().get("etag"),c.etag()))throw new HocBongFailure(409,"KEY_REUSED");}
 public KyBienBanDtos.Detail upload(HocBongAccess.Caller caller,java.util.function.Supplier<Upload> parse)throws java.io.IOException{
  access.online(caller);var c=Objects.requireNonNull(tx.execute(s->{var a=access.actor(caller);var command=parse.get();repo.commandFence(a.user(),command.key());var f=load(command.id(),a,true);uploader(f);intent(f,command,true);return command;}));
  long actor=Objects.requireNonNull(tx.execute(s->access.actor(caller).user()));
  files().uploadOrRetryMissing(SCOPE,c.key(),actor,c.request());return bind(caller,()->c);
 }
 public KyBienBanDtos.Detail bind(HocBongAccess.Caller caller,java.util.function.Supplier<Upload> parse){access.online(caller);return tx.execute(s->{var a=access.actor(new HocBongAccess.Caller(caller.principal(),null));var c=parse.get();repo.commandFence(a.user(),c.key());var f=load(c.id(),a,true);uploader(f);intent(f,c,false);var operation=files().operation(SCOPE,c.key(),a.user());if(operation.file()==null)throw new HocBongFailure(409,"FILE_UPLOAD_PENDING");long file=operation.file().id();var info=files().describeScoped(file);if(!SCOPE.equals(info.scope())||!info.file().ready()||!Objects.equals(info.file().owner(),a.user()))throw new HocBongFailure(409,"FILE_NOT_READY");if(f.source().file()==file)return view(f);if(f.request()!=null)throw new HocBongFailure(409,"DOCUMENT_LOCKED");HocBongEtagGuard.match(tag(f),c.etag());tt.bind(c.id(),a.user(),c.key(),info.file().sha256(),file);return view(load(c.id(),a,false));});}
}
