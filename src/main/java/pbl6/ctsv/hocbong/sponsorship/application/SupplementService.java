package pbl6.ctsv.hocbong.sponsorship.application;

import com.fasterxml.jackson.databind.*;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess.Actor;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.sponsorship.application.entity.*;
import pbl6.ctsv.hocbong.sponsorship.notice.NoticeDtos.FormReference;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;
import static pbl6.ctsv.hocbong.sponsorship.application.SupplementDtos.*;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.SINH_VIEN;

public class SupplementService {
    private final SponsoredAcademicReader academicReader;
    private final SupplementRepository repo;private final ApplicationRepository applications;private final ApplicationService views;
    private final ObjectMapper json;private final ThongBaoTaiTroAccess notices;private final BieuMauAccess forms;private final TepHocBongAccess files;
    private final StudentClassSource profiles;private final FoundationAuthzPort authz;private final FoundationRoleAccess roles;private final NhatKyHocBongWriter audit;private final Clock clock;
    public SupplementService(SupplementRepository repo,ApplicationRepository applications,ApplicationService views,ObjectMapper json,ThongBaoTaiTroAccess notices,BieuMauAccess forms,TepHocBongAccess files,StudentClassSource profiles,FoundationAuthzPort authz,FoundationRoleAccess roles,NhatKyHocBongWriter audit,Clock clock,SponsoredAcademicReader academicReader){this.academicReader=academicReader;this.repo=repo;this.applications=applications;this.views=views;this.json=json;this.notices=notices;this.forms=forms;this.files=files;this.profiles=profiles;this.authz=authz;this.roles=roles;this.audit=audit;this.clock=clock;}
    public void require(Actor actor,boolean management,boolean write){
        if(management){var d=authz.checkManagement(actor.userId(),FoundationAuthzPort.SubsystemCode.HOC_BONG,MANAGE);if(!d.allowed())throw HocBongFailure.authorization(d);}
        else views.require(actor,write);
    }
    private SponsoredApplication root(long id,Actor actor,boolean management,boolean lock){return management?repo.root(id,lock):applications.own(id,actor.studentId(),lock);}
    public Workspace get(long id,Actor actor,boolean management){require(actor,management,false);return workspace(root(id,actor,management,false),actor,management);}
    public ApplicationContextDtos.Context context(long id,Actor actor,boolean management){
        require(actor,management,false);var application=root(id,actor,management,false);
        var academic=academicReader.read(List.of(application)).get(Long.toString(id));
        var notice=notices.noiDungHoSo(application.getNoticeId());
        return new ApplicationContextDtos.Context(Long.toString(id),academic,new ApplicationContextDtos.Notice(notice.content(),notice.conditions()));
    }
    public ThongBaoTaiTroAccess.DanhMucHoSo scholarships(int page,int size,Actor actor){return scholarships(page,size,null,actor);}
    public ThongBaoTaiTroAccess.DanhMucHoSo scholarships(int page,int size,String year,Actor actor){require(actor,true,false);return notices.danhMucHoSo(page,size,year,actor);}
    public Page list(String q,int page,int size,Actor actor){return list(q,null,page,size,actor);}
    public Page list(String q,Long noticeId,int page,int size,Actor actor){
        require(actor,true,false);return describeManagementRows(repo.list(q,noticeId,page,size),page,size,repo.count(q,noticeId),actor);
    }
    public Page managementPage(String q,Long noticeId,int page,int size,long total,Actor actor){
        require(actor,true,false);
        return describeManagementRows(repo.list(q,noticeId,page,size),page,size,total,actor);
    }
    public Page describeManagementRows(List<SponsoredApplication> selected,int page,int size,long total,Actor actor){
        require(actor,true,false);
        var profiles=applications.latestProfiles(selected.stream().map(SponsoredApplication::getId).toList());
        var rows=selected.stream().map(a->{var d=new ApplicationDtos.Item(a.getId().toString(),Long.toString(a.getNoticeId()),a.getTitle(),a.getStatus(),time(a.getSubmittedAt()),time(a.getWithdrawnAt()),tag(a));return new ManagedItem(d,parseProfile(profiles.get(a.getId())));}).toList();
        return new Page(rows,page,size,total);
    }
    public Snapshot snapshot(long id,int number,Actor actor,boolean management){require(actor,management,false);root(id,actor,management,false);return snapshot(repo.submission(id,number),actor,management);}
    public Receipt lookup(UUID key,Actor actor,boolean management){require(actor,management,!management);var r=repo.receipt(actor.userId(),key);if(r==null)throw new HocBongFailure(404,"NOT_FOUND");checkReceipt(r.receipt(),actor,management);return r.receipt();}
    public Written request(long id,SupplementRules.Request input,UUID key,String etag,Actor actor){
        require(actor,true,true);repo.commandLock(actor.userId(),key);String hash=hash("request",id,etag,input);var replay=replay(hash,key,actor,true);if(replay!=null)return replay;
        var current=root(id,actor,true,false);notices.kiemTraDuocRut(current.getNoticeId());var row=root(id,actor,true,true);
        HocBongEtagGuard.match(tag(row),etag);active(row);var now=now();if(!input.deadline().isAfter(now))throw HocBongFailure.invalid("deadline");
        for(var previous:repo.requests(id))if(previous.getStatus().equals("CHO_BO_SUNG")){
            if(now.isBefore(previous.getDeadline()))throw new HocBongFailure(409,"SUPPLEMENT_PENDING");
            previous.setStatus("HET_HAN");applications.save(previous);
        }
        var r=new SupplementRequest();r.setApplicationId(id);r.setBaseSubmissionId(applications.latest(id).getId());r.setContent(input.content());r.setDeadline(input.deadline());r.setRequesterId(actor.userId());r.setRequestedAt(now);r.setStatus("CHO_BO_SUNG");applications.save(r);
        row.advanceSupplement();applications.save(row);return record("request",id,workspace(row,actor,true),hash,key,actor,true);
    }
    public Written supplement(long id,long requestId,ApplicationDtos.Submit input,UUID key,String etag,Actor actor){
        require(actor,false,true);repo.commandLock(actor.userId(),key);String hash=hash("supplement",id,etag,List.of(Long.toString(requestId),input));var replay=replay(hash,key,actor,false);if(replay!=null)return replay;
        var current=root(id,actor,false,false);notices.kiemTraDuocRut(current.getNoticeId());var row=root(id,actor,false,true);HocBongEtagGuard.match(tag(row),etag);active(row);
        var r=repo.requests(id).stream().filter(v->v.getId()==requestId).findFirst().orElseThrow(()->new HocBongFailure(404,"NOT_FOUND"));
        if(!r.getStatus().equals("CHO_BO_SUNG"))throw new HocBongFailure(409,"SUPPLEMENT_CLOSED");var now=now();
        if(!now.isBefore(r.getDeadline()))throw new HocBongFailure(409,"SUPPLEMENT_EXPIRED");
        var last=applications.latest(id);if(last.getId()!=r.getBaseSubmissionId())throw new HocBongFailure(409,"APPLICATION_INTEGRITY_FAILED");
        if(input.formId()!=row.getFormId())throw new HocBongFailure(409,"FORM_CHANGED");
        var f=forms.banPhatHanh(input.formId(),"TAI_TRO_HO_SO");var validation=forms.kiemTra(input.formId(),"TAI_TRO_HO_SO",input.answers());
        if(!validation.valid())throw HocBongFailure.invalid(validation.issues().isEmpty()?"answers":validation.issues().getFirst().field());ApplicationRules.fileAnswers(tree(f.dinhNghiaJson()),input);
        input.files().stream().sorted(Comparator.comparingLong(ApplicationDtos.FileInput::fileId)).forEach(link->{
            if(repo.hasFile(id,link.fileId())){var file=files.describeForStudent(actor,link.fileId());if(!file.sha256().equals(link.sha256()))throw new HocBongFailure(409,"FILE_INTEGRITY_FAILED");}
            else files.requireBindableForStudent(actor,link.fileId(),link.sha256());
        });
        var p=profiles.profile(actor.studentId());if(p.studentId()!=actor.studentId()||!p.present()||p.mssv()==null||p.mssv().isBlank()||!p.mssv().equals(row.getStudentCode()))throw new HocBongFailure(409,"STUDENT_PROFILE_UNAVAILABLE");
        var s=new ApplicationSubmission();s.setApplicationId(id);s.setNumber(Math.incrementExact(last.getNumber()));s.setRequestId(requestId);s.setFormId(input.formId());s.setAnswers(input.answers().toString());s.setBasis(last.getBasis());s.setProfile(encode(new ApplicationDtos.Profile(Long.toString(p.studentId()),p.mssv(),p.fullName(),p.className(),p.facultyName())));s.setSubmittedAt(now);applications.save(s);
        for(var link:input.files()){var l=new ApplicationAttachment();l.setSubmissionId(s.getId());l.setFieldCode(link.fieldCode());l.setFileId(link.fileId());applications.save(l);}
        r.setStatus("DA_BO_SUNG");r.setRespondedAt(now);applications.save(r);row.advanceSupplement();applications.save(row);
        return record("supplement",id,workspace(row,actor,false),hash,key,actor,false);
    }
    private void active(SponsoredApplication row){if(!row.getStatus().equals("DA_NOP"))throw new HocBongFailure(409,"APPLICATION_STATE_CONFLICT");}
    private Workspace workspace(SponsoredApplication row,Actor actor,boolean management){
        boolean active=row.getStatus().equals("DA_NOP")&&!notices.daKhoaRut(row.getNoticeId());var now=now();var requests=repo.requests(row.getId());
        return new Workspace(views.detail(row,actor,management),requests.stream().map(r->new RequestView(r.getId().toString(),Long.toString(r.getBaseSubmissionId()),r.getContent(),time(r.getDeadline()),time(r.getRequestedAt()),r.getStatus(),time(r.getRespondedAt()),!management&&active&&r.getStatus().equals("CHO_BO_SUNG")&&!now.isBefore(r.getRequestedAt())&&now.isBefore(r.getDeadline()))).toList(),repo.submissions(row.getId()),management&&active&&requests.stream().noneMatch(r->r.getStatus().equals("CHO_BO_SUNG")&&now.isBefore(r.getDeadline())));
    }
    private Snapshot snapshot(ApplicationSubmission s,Actor actor,boolean management){var f=forms.banPhatHanh(s.getFormId(),"TAI_TRO_HO_SO");return new Snapshot(s.getId().toString(),s.getNumber(),s.getRequestId()==null?null:s.getRequestId().toString(),time(s.getSubmittedAt()),new FormReference(Long.toString(f.id()),f.loai(),f.ten(),f.phienBan(),f.dinhNghiaJson(),f.quyTacJson()),tree(s.getAnswers()),profile(s),tree(s.getBasis()),views.attachments(s,actor,management));}
    private ApplicationDtos.Profile profile(ApplicationSubmission s){return parseProfile(s.getProfile());}
    private ApplicationDtos.Profile parseProfile(String raw){try{return json.readValue(raw,ApplicationDtos.Profile.class);}catch(Exception e){throw new HocBongFailure(409,"APPLICATION_INTEGRITY_FAILED");}}
    private Written replay(String hash,UUID key,Actor actor,boolean management){var r=repo.receipt(actor.userId(),key);if(r==null)return null;checkReceipt(r.receipt(),actor,management);if(!hash.equals(r.requestHash()))throw new HocBongFailure(409,"KEY_REUSED");return new Written(r.receipt().workspace(),true);}
    private void checkReceipt(Receipt r,Actor actor,boolean management){if(management!=r.operation().equals("request"))throw new HocBongFailure(404,"NOT_FOUND");root(Long.parseLong(r.targetId()),actor,management,false);}
    private Written record(String operation,long id,Workspace result,String hash,UUID key,Actor actor,boolean management){
        long role=(management?roles.findActiveGlobalRole(actor.userId(),"HOC_BONG","cv_ctsv"):roles.findActiveDynamicRole(SINH_VIEN)).orElseThrow(()->new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE")).roleId();
        audit.ghi(new NhatKyHocBongWriter.SuKien(actor.userId(),role,"hbtt_supplement_command",id,management?"HOC_BONG":"CA_NHAN",operation,null,new SupplementRepository.CommandRecord(hash,new Receipt(operation,Long.toString(id),result)),now(),key));return new Written(result,false);
    }
    private JsonNode tree(String v){try{return json.readTree(v);}catch(Exception e){throw new HocBongFailure(409,"APPLICATION_INTEGRITY_FAILED");}}
    private String encode(Object v){try{return json.writeValueAsString(v);}catch(Exception e){throw new IllegalStateException(e);}}
    private String hash(String operation,long id,String etag,Object input){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(List.of(operation,Long.toString(id),etag==null?"":etag,input))));}catch(Exception e){throw new IllegalStateException(e);}}
    private static String tag(SponsoredApplication a){return "\"hbttapp_"+Base64.getUrlEncoder().withoutPadding().encodeToString(a.getRowVersion())+"\"";}
    private OffsetDateTime now(){return OffsetDateTime.now(clock);}
    private static String time(OffsetDateTime v){return v==null?null:v.toInstant().toString();}
}
