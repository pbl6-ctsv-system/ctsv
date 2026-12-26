package pbl6.ctsv.hocbong.forms;

import com.fasterxml.jackson.databind.*;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.BieuMauAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.forms.entity.FormVersion;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;
import static pbl6.ctsv.hocbong.forms.FormDtos.*;

public class FormService implements BieuMauAccess {
    private final FormRepository repo;
    private final FormCodec codec;
    private final ObjectMapper json;
    private final FoundationAuthzPort authz;
    private final FoundationRoleAccess roles;
    private final NhatKyHocBongWriter audit;
    private final Clock clock;
    public FormService(FormRepository repo,ObjectMapper json,FoundationAuthzPort authz,FoundationRoleAccess roles,NhatKyHocBongWriter audit,Clock clock) {
        this.repo=repo; this.codec=new FormCodec(json); this.json=json.copy().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
        this.authz=authz; this.roles=roles; this.audit=audit; this.clock=clock;
    }
    public void requireAny(HocBongAccess.Actor actor) {
        for (var kind:Kind.values()) if (authz.checkManagement(actor.userId(),FoundationAuthzPort.SubsystemCode.HOC_BONG,kind.permission).allowed()) return;
        require(actor,Kind.TAI_TRO_HO_SO);
    }
    private void require(HocBongAccess.Actor actor,Kind kind) {
        var decision=authz.checkManagement(actor.userId(),FoundationAuthzPort.SubsystemCode.HOC_BONG,kind.permission);
        if (!decision.allowed()) throw HocBongFailure.authorization(decision);
    }
    public Page list(Kind kind,int page,int size,HocBongAccess.Actor actor) {
        require(actor,kind);
        return new Page(repo.list(kind,page,size).stream().map(codec::item).toList(),page,size,repo.count(kind));
    }
    public Detail get(long id,HocBongAccess.Actor actor) {
        var row=repo.get(id); require(actor,Kind.valueOf(row.getKind())); return codec.detail(row);
    }
    public Receipt lookup(Kind kind,UUID key,HocBongAccess.Actor actor) {
        require(actor,kind); var record=repo.receipt(actor.userId(),key);
        if (record==null || record.receipt().detail().kind()!=kind) throw new HocBongFailure(404,"NOT_FOUND");
        return record.receipt();
    }
    public Validation preview(Kind kind,List<Field> fields,JsonNode answers,HocBongAccess.Actor actor) {
        require(actor,kind); return FormSchema.validate(fields,answers);
    }
    public Validation previewInput(Kind kind,List<InputField> fields,JsonNode answers,HocBongAccess.Actor actor) {
        return preview(kind,fields.stream().map(InputField::field).toList(),answers,actor);
    }
    public Written create(Create command,UUID key,HocBongAccess.Actor actor) {
        // Preserve the old request hash for already accepted commands. Legacy hints never select new DB codes.
        return create(command.kind(),command.name(),command.fields().stream().map(f->new InputField(f.code(),f)).toList(),
                hash("create",null,null,command),key,actor);
    }
    public Written create(NewCreate command,UUID key,HocBongAccess.Actor actor) {
        return create(command.kind(),command.name(),command.fields(),hash("create",null,null,command),key,actor);
    }
    private Written create(Kind kind,String name,List<InputField> fields,String hash,UUID key,HocBongAccess.Actor actor) {
        require(actor,kind);repo.commandLock(actor.userId(),key);
        var previous=replay(hash,key,actor); if (previous!=null) return previous;
        String code=null;
        for(int attempt=0;attempt<5;attempt++){
            String candidate="bm_"+UUID.randomUUID().toString().replace("-","");repo.familyLock(candidate);
            if(repo.nextNumber(candidate)==1){code=candidate;break;}
        }
        if(code==null)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
        var row=new FormVersion(); row.setCode(code); row.setKind(kind.name());
        row.setNumber(1); row.setName(name); row.setCreator(actor.userId()); row.setStatus("NHAP");
        row.setCreatedAt(OffsetDateTime.now(clock)); row.setUpdatedAt(row.getCreatedAt()); codec.apply(row,allocate(fields,List.of())); repo.save(row);
        return record("create",null,hash,key,actor,null,codec.detail(row));
    }
    public Written update(long id,Edit command,UUID key,String etag,HocBongAccess.Actor actor) {
        return update(id,command.name(),command.fields().stream().map(f->new InputField(null,f)).toList(),
                hash("update",""+id,etag,command),key,etag,actor);
    }
    public Written update(long id,NewEdit command,UUID key,String etag,HocBongAccess.Actor actor) {
        return update(id,command.name(),command.fields(),hash("update",""+id,etag,command),key,etag,actor);
    }
    private Written update(long id,String name,List<InputField> input,String hash,UUID key,String etag,HocBongAccess.Actor actor) {
        requireAny(actor);
        repo.commandLock(actor.userId(),key);
        var previous=replay(hash,key,actor); if (previous!=null) return previous;
        var current=repo.get(id); require(actor,Kind.valueOf(current.getKind()));
        repo.familyLock(current.getCode()); var row=repo.locked(id); var before=codec.detail(row);
        HocBongEtagGuard.match(before.etag(),etag); draft(row);
        var fields=allocate(input,before.fields());
        if (!row.getName().equals(name) || !before.fields().equals(fields)) {
            row.setName(name); codec.apply(row,fields); row.setUpdatedAt(OffsetDateTime.now(clock)); repo.save(row);
        }
        return record("update",""+id,hash,key,actor,before,codec.detail(row));
    }
    public Written delete(long id,UUID key,String etag,HocBongAccess.Actor actor) {
        requireAny(actor);String hash=hash("delete",""+id,etag,Map.of());repo.commandLock(actor.userId(),key);
        // Replay precedes the row read: the original successful command removed that row.
        var previous=replay(hash,key,actor);if(previous!=null)return previous;
        var current=repo.get(id);require(actor,Kind.valueOf(current.getKind()));
        repo.familyLock(current.getCode());var row=repo.locked(id);var before=codec.detail(row);
        HocBongEtagGuard.match(before.etag(),etag);draft(row);
        if(repo.referenced(id))throw new HocBongFailure(409,"FORM_IN_USE");
        repo.removeDraft(row);
        // The immutable command receipt retains the deleted draft's exact last saved representation.
        return record("delete",""+id,hash,key,actor,before,before);
    }
    private List<Field> allocate(List<InputField> input,List<Field> existing) {
        var known=new HashSet<String>();existing.forEach(f->known.add(f.code()));var used=new HashSet<>(known);
        var result=new ArrayList<Field>();
        for(var item:input){
            var f=item.field();String code=f.code();
            if(item.clientId()!=null || !known.contains(code)){
                do{code="f_"+UUID.randomUUID().toString().replace("-","");}while(!used.add(code));
            }
            result.add(new Field(code,f.label(),f.type(),f.required(),f.help(),f.options(),f.rules()));
        }
        return List.copyOf(result);
    }
    public Written release(long id,UUID key,String etag,HocBongAccess.Actor actor) {
        var current=repo.get(id); require(actor,Kind.valueOf(current.getKind()));
        String hash=hash("release",""+id,etag,Map.of()); repo.commandLock(actor.userId(),key);
        var previous=replay(hash,key,actor); if (previous!=null) return previous;
        repo.familyLock(current.getCode()); var row=repo.locked(id); var before=codec.detail(row);
        HocBongEtagGuard.match(before.etag(),etag); draft(row); codec.fields(row);
        row.setStatus("PHAT_HANH"); row.setReleaser(actor.userId()); row.setReleasedAt(OffsetDateTime.now(clock)); row.setUpdatedAt(row.getReleasedAt()); repo.save(row);
        return record("release",""+id,hash,key,actor,before,codec.detail(row));
    }
    public Written inherit(long id,UUID key,String etag,HocBongAccess.Actor actor) {
        var current=repo.get(id); require(actor,Kind.valueOf(current.getKind()));
        String hash=hash("inherit",""+id,etag,Map.of()); repo.commandLock(actor.userId(),key);
        var previous=replay(hash,key,actor); if (previous!=null) return previous;
        repo.familyLock(current.getCode()); var parent=repo.locked(id); var before=codec.detail(parent);
        HocBongEtagGuard.match(before.etag(),etag);
        if (!"PHAT_HANH".equals(parent.getStatus())) throw new HocBongFailure(409,"FORM_IMMUTABLE");
        if (repo.hasDraft(parent.getCode())) throw new HocBongFailure(409,"FORM_DRAFT_EXISTS");
        var row=new FormVersion(); row.setCode(parent.getCode()); row.setKind(parent.getKind()); row.setName(parent.getName());
        row.setNumber(repo.nextNumber(parent.getCode())); row.setParentId(id); row.setStatus("NHAP");
        row.setDefinition(parent.getDefinition()); row.setRules(parent.getRules()); row.setCreator(actor.userId());
        row.setCreatedAt(OffsetDateTime.now(clock)); row.setUpdatedAt(row.getCreatedAt()); repo.save(row);
        return record("inherit",""+id,hash,key,actor,before,codec.detail(row));
    }
    private Written replay(String hash,UUID key,HocBongAccess.Actor actor) {
        var previous=repo.receipt(actor.userId(),key);
        if (previous==null) return null;
        require(actor,previous.receipt().detail().kind());
        if (!hash.equals(previous.requestHash())) throw new HocBongFailure(409,"KEY_REUSED");
        return new Written(previous.receipt().detail(),true);
    }
    private Written record(String operation,String target,String hash,UUID key,HocBongAccess.Actor actor,Detail before,Detail after) {
        // Audit role is provenance. The exact kind capability above is the authorization decision.
        long role=roles.findActiveGlobalRole(actor.userId(),"HOC_BONG","cv_ctsv")
                .orElseThrow(() -> new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE")).roleId();
        var receipt=new FormRepository.CommandRecord(hash,new Receipt(operation,target,after));
        audit.ghi(new NhatKyHocBongWriter.SuKien(actor.userId(),role,"hb_form_phien_ban",Long.parseLong(after.id()),"HOC_BONG",
                "form."+operation,before,receipt,OffsetDateTime.now(clock),key));
        return new Written(after,false);
    }
    private String hash(String operation,String target,String etag,Object command) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(
                    List.of(operation,target==null?"":target,etag==null?"":etag,command))));
        } catch (Exception e) { throw new IllegalStateException("Cannot encode form command",e); }
    }
    private static void draft(FormVersion row) { if (!"NHAP".equals(row.getStatus())) throw new HocBongFailure(409,"FORM_IMMUTABLE"); }
    private FormVersion published(long id,String kind) {
        var row=repo.get(id);
        if (!row.getKind().equals(FormSchema.kind(kind).name()) || !"PHAT_HANH".equals(row.getStatus())) throw new HocBongFailure(409,"FORM_NOT_PUBLISHED");
        codec.fields(row); return row;
    }
    @Override public BanPhatHanh banPhatHanh(long id,String kind) {
        var row=published(id,kind);
        return new BanPhatHanh(id,row.getKind(),row.getCode(),row.getName(),row.getNumber(),row.getDefinition(),row.getRules());
    }
    @Override public KiemTra kiemTra(long id,String kind,JsonNode answers) {
        var row=published(id,kind); var result=FormSchema.validate(codec.fields(row),answers);
        return new KiemTra(result.valid(),result.issues().stream().map(i -> new Loi(i.field(),i.code(),i.message())).toList());
    }
}
