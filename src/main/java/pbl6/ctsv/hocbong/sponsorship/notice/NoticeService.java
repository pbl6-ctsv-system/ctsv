package pbl6.ctsv.hocbong.sponsorship.notice;

import com.fasterxml.jackson.databind.*;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess.Actor;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.sponsorship.notice.entity.*;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;
import static pbl6.ctsv.hocbong.sponsorship.notice.NoticeDtos.*;

public class NoticeService implements ThongBaoTaiTroAccess {
    private final NoticeRepository repo;private final ObjectMapper json;private final BieuMauAccess forms;
    private final FoundationAuthzPort authz;private final FoundationRoleAccess roles;private final NhatKyHocBongWriter audit;private final Clock clock;
    public NoticeService(NoticeRepository repo,ObjectMapper json,BieuMauAccess forms,FoundationAuthzPort authz,
            FoundationRoleAccess roles,NhatKyHocBongWriter audit,Clock clock){
        this.repo=repo;this.json=json.copy().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
        this.forms=forms;this.authz=authz;this.roles=roles;this.audit=audit;this.clock=clock;
    }
    public void require(Actor actor,String permission){var d=authz.checkManagement(actor.userId(),FoundationAuthzPort.SubsystemCode.HOC_BONG,permission);if(!d.allowed())throw HocBongFailure.authorization(d);}
    public void requireStudent(Actor actor){
        if(actor.studentId()==null)throw new HocBongFailure(403,"FORBIDDEN");
        var d=authz.checkDynamic(SubsystemContextualRoleContributor.DynamicRoleCode.SINH_VIEN,FoundationAuthzPort.SubsystemCode.HOC_BONG,SELF);
        if(!d.allowed())throw HocBongFailure.authorization(d);
    }
    public Page<SponsorDetail> sponsors(int page,int size,Actor a){require(a,MANAGE);return new Page<>(repo.sponsors(page,size).stream().map(this::detail).toList(),page,size,repo.sponsorCount());}
    public SponsorDetail sponsor(long id,Actor a){require(a,MANAGE);return detail(repo.sponsor(id,false));}
    public Page<NoticeItem> notices(String status,String q,int page,int size,Actor a){require(a,MANAGE);return new Page<>(repo.notices(status,q,page,size).stream().map(this::item).toList(),page,size,repo.noticeCount(status,q));}
    public NoticeDetail notice(long id,Actor a){require(a,MANAGE);return detail(repo.notice(id,false));}
    public Page<PublicNotice> publicList(String q,int page,int size,Actor a){requireStudent(a);return new Page<>(repo.notices("DANG_HIEN",q,page,size).stream().map(n->publicDetail(n,false)).toList(),page,size,repo.noticeCount("DANG_HIEN",q));}
    public PublicNotice publicOne(long id,Actor a){requireStudent(a);var n=repo.notice(id,false);if(!n.getStatus().equals("DANG_HIEN"))throw new HocBongFailure(404,"NOT_FOUND");return publicDetail(n,true);}
    public Receipt lookup(UUID key,Actor a){require(a,MANAGE);var r=repo.receipt(a.userId(),key);if(r==null)throw new HocBongFailure(404,"NOT_FOUND");authorizeReceipt(r.receipt(),a);return r.receipt();}
    public Written saveSponsor(Long id,SponsorInput input,UUID key,String etag,Actor a){
        require(a,MANAGE);String hash=hash("sponsor",id==null?"create":"update",id,etag,input);repo.commandLock(a.userId(),key);
        var previous=replay(hash,key,a);if(previous!=null)return previous;
        Sponsor row;SponsorDetail before=null;
        if(id==null){row=new Sponsor();row.setCreator(a.userId());row.setCreatedAt(now());}
        else{row=repo.sponsor(id,true);before=detail(row);HocBongEtagGuard.match(before.etag(),etag);}
        row.setName(input.name());row.setContact(input.contact());row.setActive(input.active());row.setUpdatedAt(now());repo.save(row);
        return record(new Receipt("sponsor",id==null?"create":"update",id==null?null:id.toString(),detail(row),null),before,hash,key,a);
    }
    public Written saveNotice(Long id,NoticeInput input,UUID key,String etag,Actor a){
        require(a,MANAGE);String hash=hash("notice",id==null?"create":"update",id,etag,input);repo.commandLock(a.userId(),key);
        var previous=replay(hash,key,a);if(previous!=null)return previous;
        // Lock sponsor first: no managed notice may survive the repository clear at this fence.
        var sponsor=repo.sponsor(input.sponsorId(),true);String sponsorName=sponsor.getName();boolean active=sponsor.getActive();
        SponsoredNotice row;NoticeDetail before=null;
        if(id==null){row=new SponsoredNotice();row.setCreator(a.userId());row.setCreatedAt(now());row.setStatus("NHAP");}
        else{row=repo.notice(id,true);before=detail(row);HocBongEtagGuard.match(before.etag(),etag);if(row.getUsedAt()!=null)throw new HocBongFailure(409,"NOTICE_IN_USE");}
        if(!active)throw new HocBongFailure(409,"SPONSOR_INACTIVE");
        forms.banPhatHanh(input.formId(),"TAI_TRO_HO_SO");
        row.setTitle(input.title());row.setContent(input.content());row.setConditions(json.createObjectNode().put("schemaVersion",1).put("text",input.conditions()).toString());
        row.setSponsorId(input.sponsorId());row.setSponsorName(sponsorName);row.setAcademicYear(input.academicYear());
        row.setAwardAmount(new BigDecimal(input.awardAmount()));row.setAnnualThreshold(new BigDecimal(input.annualThreshold()));row.setFormId(input.formId());
        row.setOpensAt(input.opensAt());row.setClosesAt(input.closesAt());row.setUpdatedAt(now());repo.save(row);
        return record(new Receipt("notice",id==null?"create":"update",id==null?null:id.toString(),null,detail(row)),before,hash,key,a);
    }
    public Written visibility(long id,boolean show,UUID key,String etag,Actor a){
        require(a,MANAGE);require(a,PUBLISH);String operation=show?"publish":"hide";String hash=hash("notice",operation,id,etag,Map.of());repo.commandLock(a.userId(),key);
        var previous=replay(hash,key,a);if(previous!=null)return previous;
        var current=repo.notice(id,false);var sponsor=repo.sponsor(current.getSponsorId(),true);boolean active=sponsor.getActive();
        var row=repo.notice(id,true);var before=detail(row);HocBongEtagGuard.match(before.etag(),etag);
        if(show){
            if(!Set.of("NHAP","DA_AN").contains(row.getStatus()))throw new HocBongFailure(409,"NOTICE_STATE_CONFLICT");
            if(!active)throw new HocBongFailure(409,"SPONSOR_INACTIVE");
            if(!now().isBefore(row.getClosesAt()))throw new HocBongFailure(409,"NOTICE_DEADLINE_PASSED");
            forms.banPhatHanh(row.getFormId(),"TAI_TRO_HO_SO");row.setStatus("DANG_HIEN");if(row.getPublishedAt()==null)row.setPublishedAt(now());
        }else{if(!row.getStatus().equals("DANG_HIEN"))throw new HocBongFailure(409,"NOTICE_STATE_CONFLICT");row.setStatus("DA_AN");}
        row.setUpdatedAt(now());repo.save(row);return record(new Receipt("notice",operation,Long.toString(id),null,detail(row)),before,hash,key,a);
    }
    @Override public DanhMucHoSo danhMucHoSo(int page,int size,Actor actor){
        require(actor,"hocbong.taitro.record.manage");
        return new DanhMucHoSo(repo.notices(null,null,page,size).stream().map(n->new LuaChonHoSo(n.getId().toString(),n.getTitle(),n.getAcademicYear())).toList(),page,size,repo.noticeCount(null,null));
    }
    @Override public NoiDungHoSo noiDungHoSo(long id){var row=repo.notice(id,false);return new NoiDungHoSo(row.getContent(),conditions(row));}
    @Override public CanCu chotCanCuTiepNhan(long id){
        var row=repo.notice(id,true);
        if(row.getWithdrawalLockedAt()!=null)throw new HocBongFailure(409,"WITHDRAWAL_LOCKED");
        if(!NoticeRules.accepting(row.getStatus(),row.getOpensAt(),row.getClosesAt(),now()))throw new HocBongFailure(409,"NOTICE_NOT_ACCEPTING");
        forms.banPhatHanh(row.getFormId(),"TAI_TRO_HO_SO");
        if(row.getUsedAt()==null){row.setUsedAt(now());row.setUpdatedAt(now());repo.save(row);}
        return new CanCu(id,row.getFormId(),row.getAcademicYear(),money(row.getAwardAmount()),money(row.getAnnualThreshold()),row.getConditions(),row.getTitle(),row.getSponsorName());
    }
    @Override public void kiemTraDuocRut(long id){if(repo.notice(id,true).getWithdrawalLockedAt()!=null)throw new HocBongFailure(409,"WITHDRAWAL_LOCKED");}
    @Override public boolean daKhoaRut(long id){return repo.notice(id,false).getWithdrawalLockedAt()!=null;}
    @Override public void khoaRut(long id,Actor a){
        if(!authz.checkManagement(a.userId(),FoundationAuthzPort.SubsystemCode.HOC_BONG,MANAGE).allowed())require(a,"hocbong.taitro.decision.manage");var row=repo.notice(id,true);if(row.getWithdrawalLockedAt()!=null)return;
        var before=detail(row);row.setWithdrawalLockedAt(now());row.setWithdrawalLocker(a.userId());row.setUpdatedAt(now());repo.save(row);
        long role=roles.findActiveGlobalRole(a.userId(),"HOC_BONG","cv_ctsv").orElseThrow(()->new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE")).roleId();
        audit.ghi(new NhatKyHocBongWriter.SuKien(a.userId(),role,"hbtt_thong_bao",id,"HOC_BONG","withdrawal.lock",before,Map.of("lockedAt",time(row.getWithdrawalLockedAt())),now(),UUID.randomUUID()));
    }
    private Written replay(String hash,UUID key,Actor a){
        var r=repo.receipt(a.userId(),key);if(r==null)return null;authorizeReceipt(r.receipt(),a);
        if(!hash.equals(r.requestHash()))throw new HocBongFailure(409,"KEY_REUSED");return new Written(r.receipt(),true);
    }
    private void authorizeReceipt(Receipt r,Actor a){require(a,MANAGE);if(Set.of("publish","hide").contains(r.operation()))require(a,PUBLISH);}
    private Written record(Receipt receipt,Object before,String hash,UUID key,Actor a){
        long role=roles.findActiveGlobalRole(a.userId(),"HOC_BONG","cv_ctsv").orElseThrow(()->new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE")).roleId();
        String id=receipt.sponsor()==null?receipt.notice().id():receipt.sponsor().id();
        audit.ghi(new NhatKyHocBongWriter.SuKien(a.userId(),role,"hbtt_notice_command",Long.parseLong(id),"HOC_BONG",
                receipt.resource()+"."+receipt.operation(),before,new NoticeRepository.CommandRecord(hash,receipt),now(),key));return new Written(receipt,false);
    }
    private String hash(String resource,String operation,Long id,String etag,Object input){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(List.of(resource,operation,id==null?"":id.toString(),etag==null?"":etag,input))));}
        catch(Exception e){throw new IllegalStateException("Cannot encode HBTT command",e);}
    }
    private SponsorDetail detail(Sponsor s){return new SponsorDetail(s.getId().toString(),s.getName(),s.getContact(),s.getActive(),time(s.getUpdatedAt()),tag(s.getRowVersion()));}
    private NoticeItem item(SponsoredNotice n){return new NoticeItem(n.getId().toString(),n.getTitle(),n.getSponsorName(),n.getAcademicYear(),money(n.getAwardAmount()),n.getStatus(),time(n.getOpensAt()),time(n.getClosesAt()),accepting(n),n.getUsedAt()!=null,tag(n.getRowVersion()));}
    private String conditions(SponsoredNotice n){try{var v=json.readTree(n.getConditions());if(v.path("schemaVersion").asInt()!=1||!v.path("text").isTextual())throw new IllegalStateException();return v.get("text").textValue();}catch(Exception e){throw new HocBongFailure(409,"NOTICE_INTEGRITY_FAILED");}}
    private NoticeDetail detail(SponsoredNotice n){return new NoticeDetail(n.getId().toString(),n.getTitle(),n.getContent(),conditions(n),Long.toString(n.getSponsorId()),n.getSponsorName(),n.getAcademicYear(),money(n.getAwardAmount()),money(n.getAnnualThreshold()),Long.toString(n.getFormId()),form(n.getFormId()),n.getStatus(),time(n.getOpensAt()),time(n.getClosesAt()),accepting(n),time(n.getUsedAt()),time(n.getPublishedAt()),time(n.getUpdatedAt()),tag(n.getRowVersion()));}
    private PublicNotice publicDetail(SponsoredNotice n,boolean withForm){return new PublicNotice(n.getId().toString(),n.getTitle(),n.getContent(),conditions(n),n.getSponsorName(),n.getAcademicYear(),money(n.getAwardAmount()),Long.toString(n.getFormId()),withForm?form(n.getFormId()):null,time(n.getOpensAt()),time(n.getClosesAt()),accepting(n));}
    private FormReference form(long id){var f=forms.banPhatHanh(id,"TAI_TRO_HO_SO");return new FormReference(Long.toString(f.id()),f.loai(),f.ten(),f.phienBan(),f.dinhNghiaJson(),f.quyTacJson());}
    private boolean accepting(SponsoredNotice n){return n.getWithdrawalLockedAt()==null&&NoticeRules.accepting(n.getStatus(),n.getOpensAt(),n.getClosesAt(),now());}
    private OffsetDateTime now(){return OffsetDateTime.now(clock);}
    private static String money(BigDecimal v){return v.toPlainString();}
    private static String time(OffsetDateTime v){return v==null?null:v.toInstant().toString();}
    private static String tag(byte[] v){return "\"hbtt_"+Base64.getUrlEncoder().withoutPadding().encodeToString(v)+"\"";}
}
