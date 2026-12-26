package pbl6.ctsv.hocbong.kkht.kysobienban;

import java.io.IOException;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.files.TepHocBongService;
import pbl6.ctsv.hocbong.tailieu.service.TaiLieuService;
import pbl6.ctsv.hocbong.tailieu.dto.TaiLieuDtos;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;
import pbl6.ctsv.shared.files.ManagedFiles;

/** Final-list upload and publication own only business binding; all signing uses the existing engine. */
public class KyDanhSachService {
    public static final String MEDIA="application/vnd.ctsv.hocbong.awards-signing-1+json";
    public static final String PUBLISH="hocbong.kkht.result.publish",READ="hocbong.kkht.result.read";
    final KyBienBanService signing;
    final JdbcTemplate jdbc;
    private final TaiLieuService documents;
    private final TepHocBongService uploads;
    private final FoundationAuthzPort authz;
    private final FoundationAccess identities;
    private final AuthAccess auth;
    private final pbl6.ctsv.hocbong.api.PhienHoiDongAccess councils;
    public KyDanhSachService(KyBienBanService signing,JdbcTemplate jdbc,TaiLieuService documents,TepHocBongService uploads,
                            FoundationAuthzPort authz,FoundationAccess identities,AuthAccess auth,pbl6.ctsv.hocbong.api.PhienHoiDongAccess councils){
        this.signing=signing;this.jdbc=jdbc;this.documents=documents;this.uploads=uploads;this.authz=authz;this.identities=identities;this.auth=auth;this.councils=councils;
    }
    public record Publication(String id,String reviewId,String roundName,String publishedAt,KyBienBanDtos.File file){}
    public record Completion(String reviewId,boolean minutesCompleted,boolean canUpload,boolean canPublish,Publication publication,String etag){}
    private void permission(long user,String permission){var d=authz.checkManagement(user,FoundationAuthzPort.SubsystemCode.HOC_BONG,permission);if(!d.allowed())throw HocBongFailure.authorization(d);}
    private boolean permitted(long user,String permission){return authz.checkManagement(user,FoundationAuthzPort.SubsystemCode.HOC_BONG,permission).allowed();}
    public Completion completion(HocBongAccess.Caller caller,Supplier<Long> parse){
        signing.access.online(caller);return signing.tx.execute(s->{var f=signing.load(parse.get(),signing.access.actor(caller),false);return completion(f);});
    }
    private Completion completion(KyBienBanService.Frame f){
        long review=f.source().review().getId();boolean minutes=signing.repo.minutesCompleted(review),cv=f.actor().cv()!=null&&f.source().review().getNguoiGuiId()==f.actor().user();
        var publication=publicationForReview(review);
        return new Completion(""+review,minutes,cv&&minutes&&f.request()==null&&permitted(f.actor().user(),QuyenHocBong.DECISION)&&permitted(f.actor().user(),QuyenHocBong.UPLOAD),
            cv&&minutes&&publication==null&&"completed".equals(signing.state(f))&&permitted(f.actor().user(),PUBLISH),publication,signing.tag(f));
    }
    public record Upload(long review,UUID key,String etag,jakarta.servlet.http.HttpServletRequest request){}
    public KyBienBanDtos.Detail upload(HocBongAccess.Caller caller,Supplier<Upload> parse)throws IOException{
        signing.access.online(caller);
        var command=Objects.requireNonNull(signing.tx.execute(s->{var a=signing.access.actor(caller);var c=parse.get();signing.repo.commandFence(a.user(),c.key());var f=signing.load(c.review(),a,true);uploadActor(f);
            uploadIntent(f,new Publish(c.review(),c.key(),c.etag()),true);
            // Replays can use the original ETag; ManagedFiles still verifies exact upload content/key.
            pbl6.ctsv.shared.files.ManagedFiles.Operation operation=null;
            try{operation=signing.files().operation(KyBienBanService.SCOPE,c.key(),a.user());}catch(pbl6.ctsv.shared.files.FileProblem missing){if(missing.status()!=404)throw missing;}
            boolean replay=operation!=null&&operation.file()!=null&&f.source().file()==operation.file().id();
            if(!replay){if(f.request()!=null)throw new HocBongFailure(409,"DOCUMENT_LOCKED");HocBongEtagGuard.match(signing.tag(f),c.etag());}
            return c;}));
        var uploaded=uploads.taiLen(caller.principal(),()->new TepHocBongService.LenhTai(command.key(),command.request()));
        return bind(caller,new Publish(command.review(),command.key(),command.etag()),Long.parseLong(uploaded.file().id()),uploaded.file().sha256());
    }
    public KyBienBanDtos.Detail bindStored(HocBongAccess.Caller caller,Supplier<Publish> parse){
        signing.access.online(caller);
        return signing.tx.execute(s->{var a=signing.access.actor(caller);var c=parse.get();signing.repo.commandFence(a.user(),c.key());var f=signing.load(c.review(),a,true);uploadActor(f);uploadIntent(f,c,false);
            var operation=signing.files().operation(KyBienBanService.SCOPE,c.key(),a.user());
            if(operation.file()==null)throw new HocBongFailure(409,"FILE_UPLOAD_PENDING");
            return bindLocal(caller,c,operation.file().id(),operation.file().sha256());});
    }
    private KyBienBanDtos.Detail bind(HocBongAccess.Caller caller,Publish command,long file,String sha){
        signing.access.online(caller);return signing.tx.execute(s->bindLocal(caller,command,file,sha));
    }
    private KyBienBanDtos.Detail bindLocal(HocBongAccess.Caller caller,Publish command,long file,String sha){
        var a=signing.access.actor(new HocBongAccess.Caller(caller.principal(),null));signing.repo.commandFence(a.user(),command.key());var f=signing.load(command.review(),a,true);uploadActor(f);uploadIntent(f,command,false);
            if(f.source().file()==file)return signing.view(f);
            if(f.request()!=null)throw new HocBongFailure(409,"DOCUMENT_LOCKED");HocBongEtagGuard.match(signing.tag(f),command.etag());
            var actor=new HocBongAccess.Actor(a.user(),null,a.cv());
            Long id=documentId(command.review());
            if(id==null){
                var revision=f.source().review().getPhienId();
                String tag=councils.canCu(f.source().review().getDotXetId(),f.source().run(),revision).etag();
                documents.taoChoHoiDong(f.source().review().getDotXetId(),f.source().run(),revision,new TaiLieuDtos.Tao("DANH_SACH_KET_QUA",new TaiLieuDtos.PhamVi("round",null,null,null),file,sha),command.key(),tag,actor);
            }else{
                var current=documents.doc(f.source().review().getDotXetId(),f.source().run(),id);
                documents.thay(f.source().review().getDotXetId(),f.source().run(),id,new TaiLieuDtos.Thay(file,sha),current.etag(),actor);
            }
            return signing.view(signing.load(command.review(),a,false));
    }
    private void uploadIntent(KyBienBanService.Frame f,Publish c,boolean create){
        if(c.etag()==null)HocBongEtagGuard.match(signing.tag(f),null);
        var rows=jdbc.queryForList("SELECT doi_tuong_id,JSON_VALUE(du_lieu_sau,'$.etag') etag FROM dbo.hb_nhat_ky WHERE nguoi_dung_id=? AND correlation_id=? AND loai_doi_tuong=N'hb_danh_sach_ky' AND hanh_dong=N'awards-upload.intent'",f.actor().user(),c.key());
        if(rows.isEmpty()){
            if(!create)throw new HocBongFailure(409,"KEY_REUSED");
            HocBongEtagGuard.match(signing.tag(f),c.etag());
            // A durable business fence precedes the independently committed Shared file upload ledger.
            signing.event(f.actor(),0,"awards-upload.intent",c.review(),c.key(),Map.of("reviewId",""+c.review(),"etag",c.etag()));
        }else if(rows.size()!=1||((Number)rows.getFirst().get("doi_tuong_id")).longValue()!=c.review()||!Objects.equals(rows.getFirst().get("etag"),c.etag()))throw new HocBongFailure(409,"KEY_REUSED");
    }
    private Long documentId(long review){return jdbc.queryForList("SELECT h.id FROM dbo.hb_tai_lieu_nghiep_vu h JOIN dbo.hb_kiem_tra_ket_qua r ON r.phien_id=h.phien_ket_qua_id WHERE r.id=? AND h.loai_tai_lieu=N'DANH_SACH_KET_QUA' AND h.loai_pham_vi=N'round'",Long.class,review).stream().findFirst().orElse(null);}
    private void uploadActor(KyBienBanService.Frame f){signing.access.requirePreparer(f.actor(),f.source());permission(f.actor().user(),QuyenHocBong.DECISION);permission(f.actor().user(),QuyenHocBong.UPLOAD);if(!signing.repo.minutesCompleted(f.source().review().getId()))throw new HocBongFailure(409,"MINUTES_NOT_SIGNED");}
    public record Publish(long review,UUID key,String etag){}
    public Publication publish(HocBongAccess.Caller caller,Supplier<Publish> parse){
        signing.access.online(caller);return signing.tx.execute(s->{var a=signing.access.actor(caller);permission(a.user(),PUBLISH);var c=parse.get();signing.repo.commandFence(a.user(),c.key());var f=signing.load(c.review(),a,true);signing.access.requirePreparer(a,f.source());
            var previous=jdbc.queryForList("SELECT kiem_tra_id FROM dbo.hb_cong_bo WHERE nguoi_cong_bo_id=? AND ma_lenh=?",Long.class,a.user(),c.key());
            if(!previous.isEmpty()){if(!java.util.Objects.equals(previous.getFirst(),c.review()))throw new HocBongFailure(409,"KEY_REUSED");return publicationForReview(c.review());}
            var existing=publicationForReview(c.review());if(existing!=null)throw new HocBongFailure(409,"ALREADY_PUBLISHED");
            HocBongEtagGuard.match(signing.tag(f),c.etag());if(!completion(f).canPublish())throw new HocBongFailure(409,"SIGNING_NOT_READY");
            var output=signing.file(f.step(KyHoSoPlan.AWARDS.size).output);var now=signing.repo.now();
            jdbc.update("INSERT dbo.hb_cong_bo(kiem_tra_id,yeu_cau_ky_danh_sach_id,tep_danh_sach_id,nguoi_cong_bo_id,ma_lenh,cong_bo_luc) VALUES(?,?,?,?,?,?)",c.review(),f.request().id,Long.parseLong(output.id()),a.user(),c.key(),now);
            signing.event(a,0,"awards.published",c.review(),c.key(),Map.of("requestId",""+f.request().id,"fileId",output.id(),"sha256",output.sha256()));
            return publicationForReview(c.review());
        });
    }
    private Publication publicationForReview(long review){return publications(" WHERE p.kiem_tra_id=?",review).stream().findFirst().orElse(null);}
    private static final String PUBLICATION_FROM=" FROM dbo.hb_cong_bo p JOIN dbo.hb_kiem_tra_ket_qua r ON r.id=p.kiem_tra_id JOIN dbo.kkht_dot_xet d ON d.id=r.dot_xet_id";
    private List<Publication> publications(String where,Object... args){return jdbc.query("SELECT p.id,p.kiem_tra_id,d.ten_dot,p.cong_bo_luc,p.tep_danh_sach_id"+PUBLICATION_FROM+where,(r,n)->new Publication(""+r.getLong(1),""+r.getLong(2),r.getString(3),r.getObject(4,java.time.OffsetDateTime.class).toInstant().toString(),signing.file(r.getLong(5))),args);}
    void reader(HocBongAccess.Caller caller){
        var i=identities.identify(caller.principal(),false);if(caller.trustedIdentity()!=null&&caller.trustedIdentity().userId()!=i.userId())throw new HocBongFailure(403,"FORBIDDEN");
        if(permitted(i.userId(),READ))return;
        if(i.studentId()!=null&&authz.checkDynamic(SubsystemContextualRoleContributor.DynamicRoleCode.SINH_VIEN,FoundationAuthzPort.SubsystemCode.HOC_BONG,READ).allowed())return;
        throw new HocBongFailure(403,"FORBIDDEN");
    }
    public record PublishedPage(List<Publication> items,int page,int size,long totalElements){}
    public record PublishedQuery(int page,int size,String academicYear,String q){
        public PublishedQuery { academicYear=pbl6.ctsv.hocbong.web.HocBongListFilters.year(academicYear);q=pbl6.ctsv.hocbong.web.HocBongListFilters.search(q); }
    }
    public PublishedPage publishedList(HocBongAccess.Caller caller,Supplier<int[]> parse){return publishedFilteredList(caller,()->{var p=parse.get();return new PublishedQuery(p[0],p[1],null,null);});}
    public PublishedPage publishedFilteredList(HocBongAccess.Caller caller,Supplier<PublishedQuery> parse){
        signing.access.online(caller);return signing.tx.execute(s->{reader(caller);var query=parse.get();var args=new java.util.ArrayList<Object>();String where=" WHERE p.kiem_tra_id IS NOT NULL";
            if(query.academicYear()!=null){
                var ids=jdbc.queryForList("SELECT DISTINCT d.hoc_ky_foundation_id"+PUBLICATION_FROM+" WHERE d.hoc_ky_foundation_id IS NOT NULL",Long.class);
                var matching=signing.repo.semestersForYear(ids,query.academicYear());
                if(matching.isEmpty())where+=" AND 1=0";
                else{where+=" AND d.hoc_ky_foundation_id IN("+String.join(",",java.util.Collections.nCopies(matching.size(),"?"))+")";args.addAll(matching);}
            }
            if(query.q()!=null){where+=" AND CHARINDEX(?,d.ten_dot COLLATE Vietnamese_100_CI_AI_SC)>0";args.add(query.q());}
            long count=jdbc.queryForObject("SELECT COUNT_BIG(*)"+PUBLICATION_FROM+where,Long.class,args.toArray());
            args.add(Math.multiplyExact(query.page(),query.size()));args.add(query.size());
            return new PublishedPage(publications(where+" ORDER BY p.id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",args.toArray()),query.page(),query.size(),count);
        });
    }
    public Publication publishedOne(HocBongAccess.Caller caller,Supplier<Long> parse){signing.access.online(caller);return signing.tx.execute(s->{reader(caller);return publication(parse.get());});}
    private Publication publication(long id){return publications(" WHERE p.id=?",id).stream().findFirst().orElseThrow(()->new HocBongFailure(404,"NOT_FOUND"));}
    public ManagedFiles.Pdf publishedPdf(HocBongAccess.Caller caller,Supplier<Long> parse){
        signing.access.online(caller);var before=signing.tx.execute(s->{reader(caller);return publication(parse.get());});
        var pdf=signing.files().read(Long.parseLong(before.file().id()));signing.access.online(caller);
        signing.tx.executeWithoutResult(s->{reader(new HocBongAccess.Caller(caller.principal(),null));if(!before.equals(publication(Long.parseLong(before.id())))||!before.file().sha256().equals(pdf.sha256()))throw new HocBongFailure(409,"FILE_INTEGRITY_FAILED");});return pdf;
    }
}
