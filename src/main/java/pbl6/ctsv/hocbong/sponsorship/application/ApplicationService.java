package pbl6.ctsv.hocbong.sponsorship.application;

import com.fasterxml.jackson.databind.*;
import java.time.*;
import java.security.MessageDigest;
import java.util.*;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess.Actor;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.sponsorship.application.entity.*;
import pbl6.ctsv.hocbong.sponsorship.notice.NoticeDtos.FormReference;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;
import static pbl6.ctsv.hocbong.sponsorship.application.ApplicationDtos.*;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.SINH_VIEN;

public class ApplicationService implements TepHocBongReference.Evidence {
    private final ApplicationRepository repo;private final ObjectMapper json;private final ThongBaoTaiTroAccess notices;
    private final BieuMauAccess forms;private final TepHocBongAccess files;private final StudentClassSource profiles;
    private final FoundationAuthzPort authz;private final FoundationRoleAccess roles;private final NhatKyHocBongWriter audit;private final Clock clock;
    public ApplicationService(ApplicationRepository repo,ObjectMapper json,ThongBaoTaiTroAccess notices,BieuMauAccess forms,TepHocBongAccess files,StudentClassSource profiles,FoundationAuthzPort authz,FoundationRoleAccess roles,NhatKyHocBongWriter audit,Clock clock){this.repo=repo;this.json=json;this.notices=notices;this.forms=forms;this.files=files;this.profiles=profiles;this.authz=authz;this.roles=roles;this.audit=audit;this.clock=clock;}
    public void require(Actor a,boolean write){
        if(a.studentId()==null)throw new HocBongFailure(403,"FORBIDDEN");
        var read=authz.checkDynamic(SINH_VIEN,FoundationAuthzPort.SubsystemCode.HOC_BONG,READ);if(!read.allowed())throw HocBongFailure.authorization(read);
        if(write){var d=authz.checkDynamic(SINH_VIEN,FoundationAuthzPort.SubsystemCode.HOC_BONG,INTERACT);if(!d.allowed())throw HocBongFailure.authorization(d);}
    }
    public Page list(int page,int size,Actor a){require(a,false);return new Page(repo.list(a.studentId(),page,size).stream().map(this::item).toList(),page,size,repo.count(a.studentId()));}
    public Detail get(long id,Actor a){require(a,false);return detail(repo.own(id,a.studentId(),false),a);}
    public Detail byNotice(long id,Actor a){require(a,false);return detail(repo.byNotice(id,a.studentId()).orElseThrow(()->new HocBongFailure(404,"NOT_FOUND")),a);}
    public Receipt lookup(UUID key,Actor a){require(a,true);var r=repo.receipt(a.userId(),key);if(r==null)throw new HocBongFailure(404,"NOT_FOUND");ownReceipt(r.receipt(),a);return r.receipt();}
    public Written submit(long noticeId,Submit c,UUID key,Actor a){
        require(a,true);String hash=hash("submit",noticeId,null,c);repo.commandLock(a.userId(),key);var old=replay(hash,key,a);if(old!=null)return old;
        var basis=notices.chotCanCuTiepNhan(noticeId);
        if(basis.formId()!=c.formId())throw new HocBongFailure(409,"FORM_CHANGED");
        if(repo.exists(noticeId,a.studentId()))throw new HocBongFailure(409,"APPLICATION_EXISTS");
        var form=forms.banPhatHanh(c.formId(),"TAI_TRO_HO_SO");var validation=forms.kiemTra(c.formId(),"TAI_TRO_HO_SO",c.answers());
        if(!validation.valid())throw HocBongFailure.invalid(validation.issues().isEmpty()?"answers":validation.issues().getFirst().field());
        ApplicationRules.fileAnswers(tree(form.dinhNghiaJson()),c);
        // Consistent file lock order across notices; notice fence already held by the public port.
        c.files().stream().sorted(Comparator.comparingLong(FileInput::fileId)).forEach(f->files.requireBindableForStudent(a,f.fileId(),f.sha256()));
        var p=profiles.profile(a.studentId());if(p.studentId()!=a.studentId()||!p.present()||p.mssv()==null||p.mssv().isBlank()||p.mssv().length()>64)throw new HocBongFailure(409,"STUDENT_PROFILE_UNAVAILABLE");
        var row=new SponsoredApplication();row.setNoticeId(noticeId);row.setStudentId(a.studentId());row.setOwner(a.userId());row.setFormId(c.formId());row.setStudentCode(p.mssv());row.setTitle(basis.title());row.setStatus("DA_NOP");row.setSubmittedAt(OffsetDateTime.now(clock));repo.save(row);
        var submission=new ApplicationSubmission();submission.setApplicationId(row.getId());submission.setNumber(1);submission.setFormId(c.formId());submission.setAnswers(c.answers().toString());submission.setSubmittedAt(row.getSubmittedAt());
        submission.setProfile(encode(new Profile(Long.toString(p.studentId()),p.mssv(),p.fullName(),p.className(),p.facultyName())));
        var b=json.createObjectNode().put("noticeId",Long.toString(noticeId)).put("formId",Long.toString(c.formId())).put("title",basis.title()).put("sponsorName",basis.sponsorName()).put("academicYear",basis.academicYear()).put("awardAmount",basis.awardAmount()).put("annualThreshold",basis.annualThreshold());b.set("conditions",tree(basis.conditionsJson()));submission.setBasis(b.toString());repo.save(submission);
        for(var f:c.files()){var link=new ApplicationAttachment();link.setSubmissionId(submission.getId());link.setFieldCode(f.fieldCode());link.setFileId(f.fileId());repo.save(link);}
        return record("submit",Long.toString(noticeId),null,detail(row,a),hash,key,a);
    }
    public Written withdraw(long id,String reason,UUID key,String etag,Actor a){
        require(a,true);String hash=hash("withdraw",id,etag,reason);repo.commandLock(a.userId(),key);var old=replay(hash,key,a);if(old!=null)return old;
        var current=repo.own(id,a.studentId(),false);notices.kiemTraDuocRut(current.getNoticeId());
        var row=repo.own(id,a.studentId(),true);var before=detail(row,a);HocBongEtagGuard.match(before.etag(),etag);
        if(!row.getStatus().equals("DA_NOP"))throw new HocBongFailure(409,"APPLICATION_STATE_CONFLICT");
        row.setStatus("DA_RUT");row.setWithdrawnAt(OffsetDateTime.now(clock));row.setReason(reason);repo.save(row);
        return record("withdraw",Long.toString(id),before,detail(row,a),hash,key,a);
    }
    @Override public Map<Long,Boolean> canReadBatch(Set<Long> ids,Actor actor){
        var owners=repo.boundStudents(ids);
        if(owners.isEmpty())return Map.of();
        boolean self=actor.studentId()!=null&&owners.containsValue(actor.studentId())&&
            authz.checkDynamic(SINH_VIEN,FoundationAuthzPort.SubsystemCode.HOC_BONG,READ).allowed();
        var result=new HashMap<Long,Boolean>();
        Boolean staff=null;
        for(var entry:owners.entrySet()){
            boolean own=self&&entry.getValue().equals(actor.studentId());
            if(!own&&staff==null){
                var grant=authz.checkManagement(actor.userId(),FoundationAuthzPort.SubsystemCode.HOC_BONG,SupplementDtos.MANAGE);
                staff=grant!=null&&grant.allowed();
            }
            result.put(entry.getKey(),own||Boolean.TRUE.equals(staff));
        }
        return result;
    }
    @Override public Optional<Boolean> canRead(long fileId,Actor a){
        var owner=repo.boundStudent(fileId);if(owner.isEmpty())return Optional.empty();
        if(a.studentId()!=null&&owner.get().equals(a.studentId())&&authz.checkDynamic(SINH_VIEN,FoundationAuthzPort.SubsystemCode.HOC_BONG,READ).allowed())return Optional.of(true);
        var management=authz.checkManagement(a.userId(),FoundationAuthzPort.SubsystemCode.HOC_BONG,SupplementDtos.MANAGE);
        return Optional.of(management!=null&&management.allowed());
    }
    private Written replay(String hash,UUID key,Actor a){var r=repo.receipt(a.userId(),key);if(r==null)return null;ownReceipt(r.receipt(),a);if(!r.requestHash().equals(hash))throw new HocBongFailure(409,"KEY_REUSED");return new Written(r.receipt().detail(),true);}
    private void ownReceipt(Receipt r,Actor a){if(!Long.toString(a.studentId()).equals(r.detail().studentId()))throw new HocBongFailure(404,"NOT_FOUND");repo.own(Long.parseLong(r.detail().id()),a.studentId(),false);}
    private Written record(String operation,String target,Detail before,Detail after,String hash,UUID key,Actor a){
        long role=roles.findActiveDynamicRole(SINH_VIEN).orElseThrow(()->new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE")).roleId();
        audit.ghi(new NhatKyHocBongWriter.SuKien(a.userId(),role,"hbtt_application_command",Long.parseLong(after.id()),"CA_NHAN",operation,before,new ApplicationRepository.CommandRecord(hash,new Receipt(operation,target,after)),OffsetDateTime.now(clock),key));return new Written(after,false);
    }
    List<Attachment> attachments(ApplicationSubmission submission,Actor actor,boolean management){
        var links=repo.attachments(submission.getId());
        if(links.isEmpty())return List.of();
        var ids=new LinkedHashSet<Long>();
        links.forEach(link->ids.add(link.getFileId()));
        var metadata=files.describeEvidence(actor,Set.copyOf(ids),management);
        return links.stream().map(link->{
            var file=metadata.get(link.getFileId());
            if(file==null)throw new HocBongFailure(404,"NOT_FOUND");
            return new Attachment(link.getFieldCode(),file);
        }).toList();
    }
    Detail detail(SponsoredApplication a,Actor actor){return detail(a,actor,false);}
    Detail detail(SponsoredApplication a,Actor actor,boolean management){
        var s=repo.latest(a.getId());var f=forms.banPhatHanh(s.getFormId(),"TAI_TRO_HO_SO");
        Profile profile;try{profile=json.readValue(s.getProfile(),Profile.class);}catch(Exception e){throw new HocBongFailure(409,"APPLICATION_INTEGRITY_FAILED");}
        var links=attachments(s,actor,management);
        return new Detail(a.getId().toString(),Long.toString(a.getNoticeId()),Long.toString(a.getStudentId()),a.getTitle(),a.getStatus(),time(a.getSubmittedAt()),time(a.getWithdrawnAt()),a.getReason(),Long.toString(s.getFormId()),new FormReference(Long.toString(f.id()),f.loai(),f.ten(),f.phienBan(),f.dinhNghiaJson(),f.quyTacJson()),tree(s.getAnswers()),profile,tree(s.getBasis()),links,a.getStatus().equals("DA_NOP")&&!notices.daKhoaRut(a.getNoticeId()),tag(a));
    }
    private Item item(SponsoredApplication a){return new Item(a.getId().toString(),Long.toString(a.getNoticeId()),a.getTitle(),a.getStatus(),time(a.getSubmittedAt()),time(a.getWithdrawnAt()),tag(a));}
    private JsonNode tree(String value){try{return json.readTree(value);}catch(Exception e){throw new HocBongFailure(409,"APPLICATION_INTEGRITY_FAILED");}}
    private String encode(Object value){try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException(e);}}
    private String hash(String op,long id,String etag,Object input){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(List.of(op,Long.toString(id),etag==null?"":etag,input))));}catch(Exception e){throw new IllegalStateException(e);}}
    private static String tag(SponsoredApplication a){return "\"hbttapp_"+Base64.getUrlEncoder().withoutPadding().encodeToString(a.getRowVersion())+"\"";}
    private static String time(OffsetDateTime t){return t==null?null:t.toInstant().toString();}
}
