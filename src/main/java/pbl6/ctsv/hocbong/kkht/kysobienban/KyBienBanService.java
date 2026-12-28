package pbl6.ctsv.hocbong.kkht.kysobienban;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shared.files.ManagedFiles;
import static pbl6.ctsv.hocbong.kkht.kysobienban.KyBienBanState.*;
import static pbl6.ctsv.hocbong.kkht.kysobienban.KyBienBanDtos.*;

/** Short SQL transactions end before every CA/storage network operation. */
public class KyBienBanService {
    public static final String SCOPE="module:hoc_bong";
    protected final KyBienBanRepository repo;
    protected final KyHoSoPlan plan;
    protected final KyBienBanAccess access;
    protected final KyBienBanOptions options;
    protected final ObjectProvider<ManagedFiles> storage;
    protected final ObjectProvider<CaDutClient> ca;
    protected final ObjectMapper json;
    protected final NhatKyHocBongWriter audit;
    protected final TransactionTemplate tx;
    public KyBienBanService(KyBienBanRepository repo,KyBienBanAccess access,KyBienBanOptions options,ObjectProvider<ManagedFiles> storage,
                           ObjectProvider<CaDutClient> ca,ObjectMapper json,NhatKyHocBongWriter audit,PlatformTransactionManager manager) {
        this.repo=repo;this.plan=repo.plan()==null?KyHoSoPlan.MINUTES:repo.plan();this.access=access;this.options=options;this.storage=storage;this.ca=ca;this.json=json;this.audit=audit;tx=new TransactionTemplate(manager);
    }
    protected record Frame(KyBienBanAccess.Actor actor,KyBienBanRepository.Source source,Request request,List<KyBienBanState.Step> steps) {
        int current() { return steps.isEmpty()?1:KyBienBanPolicy.next(steps.stream().map(s->s.phase).toList()); }
        KyBienBanState.Step step(int order) { return steps.get(order-1); }
    }
    protected Frame load(long id,KyBienBanAccess.Actor actor,boolean lock) {
        if(lock)repo.lock(id);
        var source=repo.source(id);var q=repo.request(id).orElse(null);var steps=q==null?List.<KyBienBanState.Step>of():repo.steps(q.id);
        if(q!=null&&steps.size()!=plan.size)throw new HocBongFailure(503,"SIGNING_PLAN_INVALID");
        access.read(actor,source,steps);return new Frame(actor,source,q,steps);
    }
    public Page list(HocBongAccess.Caller caller,Supplier<int[]> parse) {
        return listFiltered(caller,()->SigningListQuery.all(parse.get()));
    }
    public Page listFiltered(HocBongAccess.Caller caller,Supplier<SigningListQuery> parse) {
        access.online(caller);return tx.execute(s->{var a=access.actor(caller);var query=parse.get();
            var filtered=query.filtered()?repo.readFiltered(a,query):null;
            var sources=filtered!=null?filtered.items():repo.list(a,query.paging());
            var grouped=repo.pageSteps(sources);
            var items=sources.stream().map(source->{
                var steps=grouped.getOrDefault(source.context().id(),List.of());
                if(!steps.isEmpty()&&steps.size()!=plan.size)throw new HocBongFailure(503,"SIGNING_PLAN_INVALID");
                access.read(a,source,steps);
                int current=steps.isEmpty()?1:KyBienBanPolicy.next(steps.stream().map(step->step.phase).toList());
                return new Item(""+source.context().id(),""+source.context().round(),""+source.run(),source.name(),state(steps,current),current);
            }).toList();
            return new Page(items,query.page(),query.size(),filtered!=null?filtered.total():repo.count(a));});
    }
    public Detail read(HocBongAccess.Caller caller,Supplier<Long> parse) {
        access.online(caller);return tx.execute(s->{var a=access.actor(caller);return view(load(parse.get(),a,false));});
    }
    public Receipt receipt(HocBongAccess.Caller caller,Supplier<UUID> parse) {
        access.online(caller);return tx.execute(s->{var a=access.actor(caller);var key=parse.get();var q=repo.prepared(a.user(),key);var b=repo.command(a.user(),key);
            if(q.isEmpty()&&b.isEmpty())throw new HocBongFailure(404,"NOT_FOUND");long review=q.isPresent()?q.get().review:repo.reviewOf(b.orElseThrow().request);
            load(review,a,false);return new Receipt(key.toString(),""+review,q.isPresent()?0:b.orElseThrow().order);
        });
    }
    public record Prepare(long review,UUID key,String etag) {}
    public Saved prepare(HocBongAccess.Caller caller,Supplier<Prepare> parse) {
        access.online(caller);return tx.execute(s->{var a=access.actor(caller);var c=parse.get();repo.commandFence(a.user(),c.key());var f=load(c.review(),a,true);access.requirePreparer(a,f.source());if(f.source().file()==0)throw new HocBongFailure(409,"LIST_PDF_REQUIRED");
            if(repo.command(a.user(),c.key()).isPresent())throw new HocBongFailure(409,"KEY_REUSED");
            var old=repo.prepared(a.user(),c.key());if(old.isPresent()){
                if(old.get().review!=c.review())throw new HocBongFailure(409,"KEY_REUSED");return new Saved(view(f),true);
            }
            HocBongEtagGuard.match(tag(f),c.etag());if(f.request()!=null)throw new HocBongFailure(409,"SIGNING_ALREADY_PREPARED");
            var q=new Request();q.review=c.review();q.category=options.category();q.mode="TEST";q.actor=a.user();q.key=c.key();q.created=repo.now();q.updated=q.created;repo.save(q);
            for(int order=1;order<=plan.size;order++){var step=new KyBienBanState.Step();step.request=q.id;step.order=order;step.role=plan.role(order);step.phase="waiting";step.created=q.created;step.updated=q.created;repo.save(step);}
            repo.touch(q);event(a,plan.minutes()?1:0,"minutes-signing.prepared",c.review(),c.key(),Map.of("reviewId",""+c.review(),"mode","TEST"));
            return new Saved(view(load(c.review(),a,false)),false);
        });
    }
    public record Sign(long review,int order,Command command,UUID key,String etag) {}
    private record Prepared(Sign command,long actor,String email,long input,String hash,String etag,boolean replayed,Detail detail) {}
    public Saved sign(HocBongAccess.Caller caller,Supplier<Sign> parse) {
        access.online(caller);
        var before=Objects.requireNonNull(tx.execute(s->{var a=access.actor(caller);var c=parse.get();repo.commandFence(a.user(),c.key());var f=load(c.review(),a,true);access.requireSigner(a,f.source(),c.order());
            var previous=repo.command(a.user(),c.key());
            if(previous.isPresent()){
                replay(f,previous.get(),c);return new Prepared(c,a.user(),previous.get().email,previous.get().input,previous.get().inputHash,tag(f),true,view(f));
            }
            if(repo.prepared(a.user(),c.key()).isPresent())throw new HocBongFailure(409,"KEY_REUSED");
            HocBongEtagGuard.match(tag(f),c.etag());ready(f,c.order());var file=input(f);
            return new Prepared(c,a.user(),access.signingEmail(a.user(),caller.principal().accountId()),Long.parseLong(file.id()),file.sha256(),tag(f),false,null);
        }));
        if(before.replayed())return new Saved(before.detail(),true);
        var pdf=files().read(before.input());if(!pdf.sha256().equals(before.hash()))throw new HocBongFailure(409,"FILE_INTEGRITY_FAILED");
        try{CaPdfPreflight.inspect(pdf.bytes(),before.command().command().geometry());}catch(CaFailure e){throw HocBongFailure.invalid("geometry");}
        access.online(caller);
        return tx.execute(s->{var a=access.actor(new HocBongAccess.Caller(caller.principal(),null));var c=before.command();repo.commandFence(a.user(),c.key());var f=load(c.review(),a,true);
            if(a.user()!=before.actor())throw new HocBongFailure(403,"FORBIDDEN");access.requireSigner(a,f.source(),c.order());
            var previous=repo.command(a.user(),c.key());if(previous.isPresent()){replay(f,previous.get(),c);return new Saved(view(f),true);}
            if(repo.prepared(a.user(),c.key()).isPresent())throw new HocBongFailure(409,"KEY_REUSED");
            HocBongEtagGuard.match(tag(f),before.etag());ready(f,c.order());var file=input(f);
            if(!file.id().equals(""+before.input())||!file.sha256().equals(before.hash()))throw new HocBongFailure(412,"VERSION_CONFLICT");
            for(var prior:f.steps())if(prior.order<c.order()&&overlap(box(prior),c.command().geometry()))throw new HocBongFailure(400,"CA_GEOMETRY_OVERLAP","geometry");
            var step=f.step(c.order());
            String email=access.signingEmail(a.user(),caller.principal().accountId());
            if (!email.equals(before.email()) || step.email != null)
                throw new HocBongFailure(409,"SIGNING_STEP_NOT_READY");
            step.email=email;
            step.actor=a.user();step.roleId=a.role(plan.roleOrder(c.order()));step.issuer=caller.principal().issuer();step.account=caller.principal().accountId();step.tokenVersion=caller.principal().tokenVersion();
            step.key=c.key();step.operation=UUID.randomUUID();step.intent=hash(c);step.geometry=encode(c.command().geometry());step.input=before.input();step.inputHash=before.hash();step.phase="queued";step.updated=repo.now();repo.saveStep(step);repo.touch(f.request());
            event(a,c.order(),"minutes-signing.accepted",c.review(),c.key(),Map.of("step",c.order(),"inputHash",before.hash(),"geometry",c.command().geometry()));
            return new Saved(view(f),false);
        });
    }
    private void replay(Frame f,KyBienBanState.Step step,Sign c) {
        if(f.request()==null||step.request!=f.request().id||step.order!=c.order()||!Arrays.equals(step.intent,hash(c)))throw new HocBongFailure(409,"KEY_REUSED");
    }
    public record Recover(long review,String etag) {}
    public Detail recover(HocBongAccess.Caller caller,Supplier<Recover> parse) {
        access.online(caller);return tx.execute(s->{var a=access.actor(caller);var c=parse.get();var f=load(c.review(),a,true);
            int order=f.current();if(order<1||f.request()==null)throw new HocBongFailure(409,"SIGNING_NOT_READY");access.requireSigner(a,f.source(),order);
            var step=f.step(order);if(!Objects.equals(step.actor,a.user()))throw new HocBongFailure(403,"FORBIDDEN");HocBongEtagGuard.match(tag(f),c.etag());
            if(step.leaseUntil!=null&&step.leaseUntil.isAfter(repo.now()))throw new HocBongFailure(409,"SIGNING_IN_PROGRESS");
            if(step.error==null||!KyBienBanPolicy.resumable(step.phase,step.receipt!=null))throw new HocBongFailure(409,"SIGNING_RECONCILIATION_REQUIRED");
            step.error=null;step.lease=null;step.leaseUntil=null;step.updated=repo.now();repo.saveStep(step);repo.touch(f.request());
            event(a,order,"minutes-signing.recovery-requested",c.review(),UUID.randomUUID(),Map.of("step",order,"phase",step.phase));return view(f);
        });
    }
    public record Download(long review,long file) {}
    public ManagedFiles.Pdf pdf(HocBongAccess.Caller caller,Supplier<Download> parse) {
        access.online(caller);
        record Snapshot(Download command,long actor,File file) {}
        var before=Objects.requireNonNull(tx.execute(s->{var a=access.actor(caller);var c=parse.get();var f=load(c.review(),a,false);return new Snapshot(c,a.user(),bound(f,c.file()));}));
        var pdf=files().read(Long.parseLong(before.file().id()));access.online(caller);
        tx.executeWithoutResult(s->{var a=access.actor(new HocBongAccess.Caller(caller.principal(),null));var f=load(before.command().review(),a,false);var after=bound(f,before.command().file());
            if(a.user()!=before.actor()||!before.file().equals(after)||!after.sha256().equals(pdf.sha256()))throw new HocBongFailure(409,"FILE_INTEGRITY_FAILED");});return pdf;
    }
    File bound(Frame f,long file) {
        if(f.source().file()!=file&&f.steps().stream().noneMatch(s->s.input!=null&&s.input==file||s.output!=null&&s.output==file))throw new HocBongFailure(404,"NOT_FOUND");return file(file);
    }
    File file(long file) {
        var info=files().describeScoped(file);if(!SCOPE.equals(info.scope())||!info.file().ready())throw new HocBongFailure(409,"FILE_NOT_READY");
        return new File(""+file,info.file().name(),info.file().sha256());
    }
    protected ManagedFiles files() { var f=storage.getIfAvailable();if(f==null)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");return f; }
    File input(Frame f) { int order=f.current();return order<=1?file(f.source().file()):file(f.step(order-1).output); }
    private void ready(Frame f,int order) {
        if(f.request()==null||f.current()!=order||!"waiting".equals(f.step(order).phase))throw new HocBongFailure(409,"SIGNING_STEP_NOT_READY");
        if(!options.configured()||!options.workerEnabled()||ca.getIfAvailable()==null)throw new HocBongFailure(503,"SIGNING_CONFIGURATION_REQUIRED");
    }
    String state(Frame f) { return state(f.steps(),f.current()); }
    private String state(List<KyBienBanState.Step> steps,int current){
        if(steps.isEmpty())return "unprepared";
        if(current==0)return "completed";
        var step=steps.get(current-1);return step.error!=null?"stopped":step.phase;
    }
    protected String tag(Frame f) {
        byte[] version=f.request()==null?repo.contextVersion(f.source()):f.request().version;
        return "\""+plan.etag+"-"+f.source().context().id()+"-"+(f.request()==null?"new-":"")+Base64.getUrlEncoder().withoutPadding().encodeToString(version)+"\"";
    }
    protected Detail view(Frame f) {
        int current=f.current();var active=current==0||f.steps().isEmpty()?null:f.step(current);
        boolean configured=options.configured()&&options.workerEnabled()&&ca.getIfAvailable()!=null&&storage.getIfAvailable()!=null;
        boolean signer=current>0&&access.signer(f.actor(),f.source(),current);
        var steps=f.steps().stream().map(s->new KyBienBanDtos.Step(s.order,s.role,s.email,s.phase,s.actor==null?null:s.actor.toString(),s.signedAt==null?null:s.signedAt.toInstant().toString(),s.output==null?null:file(s.output),box(s),s.error)).toList();
        return new Detail(""+f.source().context().id(),""+f.source().context().round(),""+f.source().run(),f.source().name(),f.request()==null?null:f.request().id.toString(),"TEST",state(f),tag(f),current,
            f.request()==null&&f.source().file()>0&&f.actor().cv()!=null&&f.source().context().sender()==f.actor().user(),configured&&active!=null&&signer&&"waiting".equals(active.phase),active!=null&&signer&&Objects.equals(active.actor,f.actor().user())&&active.error!=null&&KyBienBanPolicy.resumable(active.phase,active.receipt!=null),configured,
            f.source().file()==0?null:file(f.source().file()),f.source().file()==0?null:current==0?file(f.step(plan.size).output):input(f),steps);
    }
    CaPdfPreflight.Box box(KyBienBanState.Step step) { return step.geometry==null?null:decode(step.geometry,CaPdfPreflight.Box.class); }
    private static boolean overlap(CaPdfPreflight.Box a,CaPdfPreflight.Box b) { return a!=null&&a.page()==b.page()&&a.x()<b.x()+b.width()&&b.x()<a.x()+a.width()&&a.y()<b.y()+b.height()&&b.y()<a.y()+a.height(); }
    byte[] hash(Sign c) { return HexFormat.of().parseHex(CaPdfPreflight.sha256(encode(List.of(plan.sponsored()?plan.adapter:plan==KyHoSoPlan.MINUTES?"hb:minutes-sign:1":"hb:awards-sign:1",c.review(),c.order(),c.command())).getBytes(java.nio.charset.StandardCharsets.UTF_8))); }
    String encode(Object value) { try{return json.writeValueAsString(value);}catch(java.io.IOException e){throw new IllegalStateException("Cannot encode signing state",e);} }
    <T>T decode(String value,Class<T> type) { try{return json.readValue(value,type);}catch(java.io.IOException e){throw new IllegalStateException("Invalid persisted signing state",e);} }
    protected void event(KyBienBanAccess.Actor a,int order,String action,long id,UUID correlation,Object data) {
        audit.ghi(new NhatKyHocBongWriter.SuKien(a.user(),a.role(order==0?1:plan.roleOrder(order)),plan.minutes()?"hb_ky_bien_ban":"hb_danh_sach_ky",id,"HOC_BONG",action.replace("minutes-signing",plan.event),null,data,repo.now(),correlation));
    }
}
