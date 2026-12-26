package pbl6.ctsv.hocbong.kkht.kysobienban;

import java.time.*;
import java.util.*;
import java.util.function.Consumer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shared.ca.CaProviderDtos.*;
import static pbl6.ctsv.hocbong.kkht.kysobienban.KyBienBanState.*;

/** One accepted actor per dispatch. Never automatically repeat an upload/sign POST after an uncertain result. */
public class KyBienBanWorker {
    private final KyBienBanService service;
    private final KyBienBanRepository repo;
    private final ObjectProvider<CaDutClient> clients;
    private final CaSigningCheckpoint checkpoint;
    private final TransactionTemplate tx;
    private final Clock clock;
    public KyBienBanWorker(KyBienBanService service,CaSigningCheckpoint checkpoint,Clock clock) {
        this.service=service;this.repo=service.repo;this.clients=service.ca;this.checkpoint=checkpoint;tx=service.tx;this.clock=clock;
    }
    record Work(long review,long request,long step,int order,long actor,long roleId,AuthAccess.Principal principal,UUID operation,long input,String hash,
                CaPdfPreflight.Box box,UUID category,String email,UUID certificate,UUID document,String receipt,String phase,UUID lease) {}
    public boolean run(long review) {
        UUID lease=UUID.randomUUID();
        var work=tx.execute(s->{repo.lock(review);var q=repo.request(review).orElse(null);if(q==null)return null;
            var steps=repo.steps(q.id);if(steps.size()!=service.plan.size)throw new HocBongFailure(503,"SIGNING_PLAN_INVALID");int order=KyBienBanPolicy.next(steps.stream().map(b->b.phase).toList());if(order==0)return null;var step=steps.get(order-1);
            if(Set.of("waiting","completed","unknown").contains(step.phase)||step.error!=null||step.leaseUntil!=null&&step.leaseUntil.isAfter(repo.now()))return null;
            if(Set.of("upload_intent","sign_intent").contains(step.phase)){
                Optional<Receipt> recovered;
                try{recovered=step.operation==null?Optional.empty():checkpoint.read(step.operation,step.inputHash);if(recovered.isPresent())validateReceipt(step,recovered.get());}
                catch(RuntimeException invalid){stopUnknown(q,step,safe(invalid));return null;}
                if(recovered.isEmpty()){stopUnknown(q,step,"SIGNING_RESULT_UNKNOWN");return null;}
                step.receipt=service.encode(recovered.get());step.receiptId=recovered.get().id();step.phase="receipt";
            }
            step.lease=lease;step.leaseUntil=repo.now().plusMinutes(10);repo.saveStep(step);repo.touch(q);
            return new Work(review,q.id,step.id,step.order,step.actor,step.roleId,new AuthAccess.Principal(step.issuer,step.account,step.tokenVersion),step.operation,step.input,step.inputHash,service.box(step),q.category,step.email,step.certificate,step.document,step.receipt,step.phase,lease);
        });
        if(work==null)return false;
        String safePhase=work.phase();boolean posting=false;Receipt receipt=work.receipt()==null?null:service.decode(work.receipt(),Receipt.class);
        try {
            var input=service.files().read(work.input());if(!input.sha256().equals(work.hash()))throw new CaFailure("CA_INPUT_HASH_MISMATCH");
            var ca=clients.getIfAvailable();if(ca==null)throw new CaFailure("CA_NOT_CONFIGURED");
            UUID document=work.document();
            if(receipt==null) {
                authorize(work);
                var certificates=ca.certificates(work.email());var expected=work.certificate()!=null?work.certificate():service.options.certificate(service.plan.roleOrder(work.order()));
                var active=certificates.items().stream().filter(c->(expected==null||expected.equals(c.id()))&&"active".equals(c.status())&&c.valid()&&c.hasPrivateKey()
                    &&c.validFrom()!=null&&c.validTo()!=null&&!clock.instant().isBefore(c.validFrom())&&clock.instant().isBefore(c.validTo())).toList();
                if(active.size()!=1)throw new CaFailure("CA_CERTIFICATE_SELECTION_REQUIRED");var cert=active.getFirst();
                var signer=CaSignerBinding.bind(work.email(),cert.user(),cert.id(),null,certificates,new Templates(work.email(),List.of()),clock.instant());
                // E/C/E is explicitly approved for this TEST workflow; never use requireDistinct across these three roles.
                update(work,b->{if(b.certificate!=null&&!b.certificate.equals(cert.id()))throw new CaFailure("CA_BINDING_INVALID");b.certificate=cert.id();b.caUser=cert.user();b.serial=cert.serialNumber();b.name=signer.name();b.checkedCertificate=cert;});
                CaSignerBinding.requireConsent(new CaSignerBinding.Consent("CTSV minutes operation "+work.operation(),work.email(),cert.id(),work.hash(),work.order()),signer,work.hash(),work.order());
                if(document==null) {
                    dispatch(work,"upload_intent");posting=true;
                    var uploaded=ca.upload(CaPdfPreflight.inspect(input.bytes(),work.box()),(service.plan.sponsored()?(service.plan.minutes()?"Bien ban HBTT ":"Danh sach HBTT "):(service.plan.minutes()?"Bien ban KKHT ":"Danh sach KKHT "))+work.review()+" - buoc "+work.order(),work.category());
                    if(!uploaded.fileHash().equals(work.hash())||!uploaded.category().equals(work.category()))throw new CaFailure("CA_UPLOAD_MISMATCH",201,true);
                    document=uploaded.id();UUID uploadedId=document;update(work,b->{b.document=uploadedId;b.phase="uploaded";});posting=false;safePhase="uploaded";
                } else if(!CaPdfPreflight.sha256(ca.download(document)).equals(work.hash()))throw new CaFailure("CA_INPUT_HASH_MISMATCH");
                dispatch(work,"sign_intent");posting=true;
                receipt=ca.sign(document,cert.id(),signer.email(),signer.name(),work.box());
                var received=receipt;
                if(!Objects.equals(document,received.document())||!Objects.equals(cert.id(),received.certificate())||!Objects.equals(cert.serialNumber(),received.certificateSerial())
                    ||!signer.email().equals(received.signerEmail())||!signer.name().equals(received.signerName())||!work.hash().equals(received.documentHash())||!"valid".equals(received.status()))throw new CaFailure("CA_RECEIPT_MISMATCH",201,true);
                try{checkpoint.save(work.operation(),work.hash(),receipt);}catch(RuntimeException journalFailure){org.slf4j.LoggerFactory.getLogger(getClass()).warn("HB signing journal unavailable; preserving receipt in SQL for {}",work.operation());}
                update(work,b->{validateReceipt(b,received);b.receipt=service.encode(received);b.receiptId=received.id();b.phase="receipt";});posting=false;safePhase="receipt";
            }
            var committed=service.files().committed(work.operation(),work.actor(),receipt.signedPdfHash());
            byte[] output=committed.isPresent()?service.files().read(committed.get().id()).bytes():ca.download(receipt.document());
            CaSignedPdf.verify(input.bytes(),output,receipt);
            var stored=service.files().store(KyBienBanService.SCOPE,work.operation(),work.actor(),output,(service.plan.sponsored()?(service.plan.minutes()?"bien-ban-hbtt-":"danh-sach-hbtt-"):(service.plan.minutes()?"bien-ban-kkht-":"danh-sach-kkht-"))+work.review()+"-buoc-"+work.order()+".pdf");
            if(!stored.ready()||!stored.sha256().equals(receipt.signedPdfHash())||!Objects.equals(stored.owner(),work.actor()))throw new CaFailure("CA_STORED_RESULT_MISMATCH");
            var completed=receipt;
            tx.executeWithoutResult(s->{repo.lock(work.review());var b=owned(work);var q=repo.request(work.review()).orElseThrow();
                b.output=stored.id();b.outputHash=stored.sha256();b.signedAt=OffsetDateTime.ofInstant(completed.signedAt(),ZoneOffset.UTC);b.phase="completed";b.error=null;b.lease=null;b.leaseUntil=null;b.updated=repo.now();repo.saveStep(b);repo.touch(q);
                service.event(acceptedActor(work),work.order(),"minutes-signing.completed",work.review(),work.operation(),Map.of("step",work.order(),"outputFileId",""+stored.id(),"sha256",stored.sha256(),"receiptId",completed.id().toString()));
            });
            try{checkpoint.completed(work.operation());}catch(RuntimeException cleanup){org.slf4j.LoggerFactory.getLogger(getClass()).warn("HB signing receipt cleanup deferred for {}",work.operation());}return true;
        } catch(RuntimeException failure) {
            String lastSafePhase=safePhase;boolean uncertain=posting&&(!(failure instanceof CaFailure c)||c.uncertain());Receipt received=receipt;
            tx.executeWithoutResult(s->{repo.lock(work.review());var b=owned(work);var q=repo.request(work.review()).orElseThrow();
                if("completed".equals(b.phase))return;
                if(received!=null){
                    try{validateReceipt(b,received);b.receipt=service.encode(received);b.receiptId=received.id();b.phase="receipt";}
                    catch(RuntimeException invalid){b.phase="unknown";}
                } else b.phase=uncertain?"unknown":lastSafePhase;
                b.error=safe(failure);b.lease=null;b.leaseUntil=null;b.updated=repo.now();repo.saveStep(b);repo.touch(q);
                service.event(acceptedActor(work),work.order(),"minutes-signing.stopped",work.review(),work.operation(),Map.of("step",work.order(),"phase",b.phase,"code",b.error));
            });return true;
        }
    }
    private void authorize(Work w) {
        service.options.category();
        service.access.accepted(w.principal());
        tx.executeWithoutResult(s->{var a=service.access.actor(new HocBongAccess.Caller(w.principal(),null));repo.lock(w.review());var b=owned(w);var source=repo.source(w.review());
            if(a.user()!=w.actor())throw new HocBongFailure(403,"FORBIDDEN");service.access.requireSigner(a,source,w.order());
            var steps=repo.steps(w.request());if(KyBienBanPolicy.next(steps.stream().map(p->p.phase).toList())!=w.order()||!Objects.equals(b.input,w.input())||!Objects.equals(b.inputHash,w.hash()))throw new HocBongFailure(409,"SIGNING_STEP_NOT_READY");
        });
    }
    private KyBienBanAccess.Actor acceptedActor(Work w) {
        int role=service.plan.roleOrder(w.order());return new KyBienBanAccess.Actor(w.actor(),role==1?w.roleId():null,role==2?w.roleId():null,role==3?w.roleId():null);
    }
    private void stopUnknown(Request request,KyBienBanState.Step step,String code) {
        step.phase="unknown";step.error=code;step.lease=null;step.leaseUntil=null;repo.saveStep(step);repo.touch(request);
        int role=service.plan.roleOrder(step.order);var actor=new KyBienBanAccess.Actor(step.actor,role==1?step.roleId:null,role==2?step.roleId:null,role==3?step.roleId:null);
        service.event(actor,step.order,"minutes-signing.stopped",request.review,step.operation,Map.of("step",step.order,"phase","unknown","code",code));
    }
    private void dispatch(Work w,String phase) { authorize(w);update(w,b->b.phase=phase); }
    private void update(Work w,Consumer<KyBienBanState.Step> change) {
        tx.executeWithoutResult(s->{repo.lock(w.review());var b=owned(w);change.accept(b);b.updated=repo.now();b.leaseUntil=repo.now().plusMinutes(10);repo.saveStep(b);repo.touch(repo.request(w.review()).orElseThrow());});
    }
    private KyBienBanState.Step owned(Work w) {
        var q=repo.request(w.review()).orElseThrow();var b=repo.steps(q.id).get(w.order()-1);
        if(b.id!=w.step()||!Objects.equals(b.lease,w.lease()))throw new HocBongFailure(409,"SIGNING_LEASE_LOST");return b;
    }
    private static void validateReceipt(KyBienBanState.Step b,Receipt r) {
        if(!Objects.equals(b.document,r.document())||!Objects.equals(b.certificate,r.certificate())||!Objects.equals(b.serial,r.certificateSerial())
            ||!Objects.equals(b.email,r.signerEmail())||!Objects.equals(b.name,r.signerName())||!Objects.equals(b.inputHash,r.documentHash())||!"valid".equals(r.status()))throw new CaFailure("CA_RECEIPT_MISMATCH",201,true);
    }
    private static String safe(RuntimeException failure) {
        String code=failure instanceof CaFailure c?c.code():failure instanceof HocBongFailure h?h.code():"SIGNING_DEPENDENCY_FAILED";
        return code.matches("[A-Z][A-Z0-9_]{0,99}")?code:"SIGNING_DEPENDENCY_FAILED";
    }
    public void tick() { for(long review:repo.due())try{run(review);}catch(RuntimeException e){org.slf4j.LoggerFactory.getLogger(getClass()).warn("HB signing deferred for review {} ({})",review,e.getClass().getSimpleName());} }
}
