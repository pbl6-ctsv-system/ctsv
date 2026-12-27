package pbl6.ctsv.hocbong.kkht.kiemtra.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.repository.NhomCtdtRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.hoidong.repository.HoiDongRepository;
import pbl6.ctsv.hocbong.kkht.hoidong.service.HoiDongService;
import pbl6.ctsv.hocbong.kkht.kiemtra.dto.KiemTraDtos.*;
import pbl6.ctsv.hocbong.kkht.kiemtra.entity.KiemTraKetQua;
import pbl6.ctsv.hocbong.kkht.kiemtra.repository.KiemTraRepository;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.tailieu.repository.TaiLieuRepository;
import pbl6.ctsv.hocbong.tailieu.service.TaiLieuService;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;

/** One caller transaction for each use case. Every PP with permission can process a submitted dossier. */
public final class KiemTraService {
    private final KiemTraRepository repo;
    private final HoiDongRepository revisions;
    private final HoiDongService council;
    private final DotXetRepository rounds;
    private final QuyTacApDungAccess rules;
    private final NhomCtdtRepository groups;
    private final TaiLieuRepository documentRows;
    private final TaiLieuService documents;
    private final KetQuaHoanTatService proofs;
    private final KetQuaService automatic;
    private final FoundationAuthzPort authz;
    private final ObjectMapper json;
    private final NhatKyHocBongWriter audit;

    public KiemTraService(KiemTraRepository repo, HoiDongRepository revisions, HoiDongService council,
                         DotXetRepository rounds, QuyTacApDungAccess rules, NhomCtdtRepository groups,
                         TaiLieuRepository documentRows, TaiLieuService documents, KetQuaHoanTatService proofs,
                         KetQuaService automatic, FoundationAuthzPort authz, ObjectMapper json, NhatKyHocBongWriter audit) {
        this.repo=repo; this.revisions=revisions; this.council=council; this.rounds=rounds; this.rules=rules;
        this.groups=groups; this.documentRows=documentRows; this.documents=documents; this.proofs=proofs;
        this.automatic=automatic; this.authz=authz; this.json=json; this.audit=audit;
    }
    private void permission(HocBongAccess.Actor actor, String code) {
        var decision=authz.checkManagement(actor.userId(), FoundationAuthzPort.SubsystemCode.HOC_BONG, code);
        if (!decision.allowed()) throw HocBongFailure.authorization(decision);
    }
    private void reader(HocBongAccess.Actor actor) {
        var decision=authz.checkManagement(actor.userId(), FoundationAuthzPort.SubsystemCode.HOC_BONG, QuyenHocBong.DECISION);
        if (!decision.allowed()) permission(actor, QuyenHocBong.CONFIRM);
    }
    private void locks(long run) {
        revisions.khoa(run,true);
        groups.khoa(true);
        documentRows.khoa(run);
    }
    private List<String> blocking(long round, long run, Long revision) {
        if (!"draft".equals(rounds.dotXet(round).getStatus())) return List.of("ROUND_NOT_EDITABLE");
        if (revision==null) return List.of("RESULT_NOT_AVAILABLE");
        if (proofs.lanHoanTatMoiNhat(round).filter(p -> p.runId()==run).isEmpty()) return List.of("PREPARED_DATA_CHANGED");
        return List.of();
    }
    public NguCanh nguCanh(long round, long run, HocBongAccess.Actor actor) {
        permission(actor,QuyenHocBong.DECISION); rules.khoaGhi(); rounds.khoaGhi(); revisions.khoa(run,false);
        var c=council.nguCanh(round,run); var latest=repo.moiNhat(round).orElse(null);
        Long revision=c.current()==null?null:Long.valueOf(c.current().id());
        var reasons=blocking(round,run,revision);
        String etag="\"hb-review-context-"+hash(Arrays.asList("review-context-1",round,run,rounds.dotXet(round).getVersion(),c.councilEtag(),latest==null?null:tag(latest)))+"\"";
        return new NguCanh(""+round,""+run,revision==null?null:revision.toString(),latest==null?null:summary(latest),etag,reasons.isEmpty(),reasons);
    }
    public DaGui gui(long round, long run, Gui command, UUID request, String etag, HocBongAccess.Actor actor) {
        permission(actor,QuyenHocBong.DECISION); rules.khoaGhi(); rounds.khoaGhi(); repo.khoaLenh(actor.userId(),request);
        String intent=hash(List.of("review-submit-1",round,run,command));
        var previous=repo.lenh(actor.userId(),request);
        if (previous.isPresent()) return replay(previous.get(),intent);
        locks(run);
        var context=nguCanh(round,run,actor); HocBongEtagGuard.match(context.workflowEtag(),etag);
        if (!context.canSubmit()) throw new HocBongFailure(409,context.blockingReasons().getFirst());
        if (!Long.toString(command.revisionId()).equals(context.revisionId())) throw new HocBongFailure(412,"VERSION_CONFLICT");
        var d=documentRows.doc(command.documentId());
        if (d.getDotXetId()!=round || d.getLanXetId()!=run || !Objects.equals(d.getPhienKetQuaId(),command.revisionId())
                || !"BIEN_BAN_HOI_DONG".equals(d.getLoaiTaiLieu()) || !"round".equals(d.getLoaiPhamVi())) throw new HocBongFailure(409,"DOCUMENT_REQUIRED");
        documents.khoa(round,run,command.documentId(),command.documentVersionId(),command.documentSha256(),command.documentEtag(),actor);
        var now=repo.bayGio();
        var row=new KiemTraKetQua(round,command.revisionId(),command.documentId(),command.documentVersionId(),actor.userId(),now,request,intent);
        repo.them(row); var after=view(repo.doc(row.getId()));
        event(actor,"review.submitted",row.getId(),null,after.body(),now,request);
        return new DaGui(after,false);
    }
    public DaGui ketLuan(long id, String state, String reason, UUID request, String etag, HocBongAccess.Actor actor) {
        permission(actor,QuyenHocBong.CONFIRM); rules.khoaGhi(); rounds.khoaGhi(); repo.khoaLenh(actor.userId(),request);
        String intent=hash(Arrays.asList("review-terminal-1",id,state,reason));
        var previous=repo.lenh(actor.userId(),request);
        if (previous.isPresent()) return replay(previous.get(),intent);
        if (!Set.of("confirmed","changes_requested").contains(state) || ("changes_requested".equals(state) && (reason==null||reason.isBlank()))) throw HocBongFailure.invalid("state");
        var row=repo.doc(id); var h=revisions.doc(row.getPhienId()); locks(h.getLanXetId());
        var before=view(row); HocBongEtagGuard.match(before.etag(),etag);
        if (!"submitted".equals(row.getTrangThai()) || !"reviewing".equals(rounds.dotXet(row.getDotXetId()).getStatus())) throw new HocBongFailure(409,"REVIEW_STATE_CONFLICT");
        if ("confirmed".equals(state)) {
            if (proofs.lanHoanTatMoiNhat(row.getDotXetId()).filter(p -> p.runId()==h.getLanXetId()).isEmpty()) throw new HocBongFailure(409,"PREPARED_DATA_CHANGED");
            if (!Objects.equals(revisions.moiNhat(h.getLanXetId()).map(v -> v.getId()).orElse(null),row.getPhienId())) throw new HocBongFailure(409,"PREPARED_DATA_CHANGED");
        }
        var now=repo.bayGio();
        var changed=repo.ketLuan(row,state,reason,actor.userId(),request,intent,now);
        var after=view(changed); event(actor,"review."+state,id,before.body(),after.body(),now,request);
        return new DaGui(after,false);
    }
    private DaGui replay(KiemTraRepository.Receipt receipt, String intent) {
        if (!intent.equals(receipt.hash())) throw new HocBongFailure(409,"KEY_REUSED");
        return new DaGui(view(receipt.review()),true);
    }
    public BienNhan lenh(UUID request, HocBongAccess.Actor actor) {
        reader(actor); var receipt=repo.lenh(actor.userId(),request).orElseThrow(() -> new HocBongFailure(404,"NOT_FOUND"));
        return new BienNhan(request.toString(),receipt.review().getId().toString(),receipt.command());
    }
    public Trang danhSach(int[] page, String state, HocBongAccess.Actor actor) {
        reader(actor); return new Trang(repo.danhSach(page,state).stream().map(v -> hienThi(summary(v.review(),v.runId()),v.nhan())).toList(),page[0],page[1],repo.dem(state));
    }
    public Trang danhSachMoiNhat(int[] page,String state,HocBongAccess.Actor actor) {
        reader(actor);return new Trang(repo.danhSachMoiNhat(page,state).stream().map(v -> hienThi(summary(v.review(),v.runId()),v.nhan())).toList(),page[0],page[1],repo.demMoiNhat(state));
    }
    public Trang danhSachMoiNhat(int[] page,String state,String year,HocBongAccess.Actor actor) {
        reader(actor);var result=repo.danhSachMoiNhat(page,state,year);
        return new Trang(result.items().stream().map(v->hienThi(summary(v.review(),v.runId()),v.nhan())).toList(),page[0],page[1],result.totalElements());
    }
    public LichSu lichSu(long id,int[] page,HocBongAccess.Actor actor) {
        reader(actor);var anchor=repo.doc(id);long round=anchor.getDotXetId(),run=revisions.doc(anchor.getPhienId()).getLanXetId();
        return new LichSu(""+round,""+run,""+repo.moiNhatTrongLanXet(round,run),
                repo.lichSu(round,run,page).stream().map(v -> hienThi(summary(v.review(),v.runId()),v.nhan())).toList(),
                page[0],page[1],repo.demLichSu(round,run));
    }
    public View doc(long id, HocBongAccess.Actor actor) {
        reader(actor); var row=repo.doc(id);
        // Resolve immutable run identity first, then refresh the mutable review under its read fence.
        // A confirmation may have committed between the first SELECT and acquiring this fence.
        documentRows.docNhatQuan(revisions.doc(row.getPhienId()).getLanXetId());
        var value=view(repo.napLai(row));var detail=value.body();
        return new View(new ChiTiet(hienThi(detail.review(),repo.nhan(row.getDotXetId(),Long.parseLong(detail.review().runId()))),detail.council(),detail.documentVersion(),detail.effectivity()),value.etag());
    }
    public record CanCuPdf(long fileId, String sha256, long versionId) {}
    public CanCuPdf bienBan(long id, HocBongAccess.Actor actor) {
        reader(actor); var row=repo.doc(id); var h=revisions.doc(row.getPhienId());
        var version=documents.phien(row.getDotXetId(),h.getLanXetId(),row.getTaiLieuId(),repo.soPhienVanBan(row.getPhienVanBanId()));
        if (!Long.toString(row.getPhienVanBanId()).equals(version.id()) || version.lockedAt()==null) throw new HocBongFailure(409,"FILE_INTEGRITY_FAILED");
        return new CanCuPdf(Long.parseLong(version.file().id()),version.file().sha256(),row.getPhienVanBanId());
    }
    public pbl6.ctsv.hocbong.kkht.hoidong.dto.HoiDongDtos.Trang<pbl6.ctsv.hocbong.kkht.hoidong.dto.HoiDongDtos.SinhVien> danhSachKetQua(long id,int[] page,String decision,Long group,String query,HocBongAccess.Actor actor) {
        reader(actor); var v=repo.doc(id); var h=revisions.doc(v.getPhienId());
        return council.danhSach(v.getDotXetId(),h.getLanXetId(),v.getPhienId(),page,decision,group,query);
    }
    public pbl6.ctsv.hocbong.kkht.xet.dto.KetQuaDtos.ChiTiet canCu(long id,long result,HocBongAccess.Actor actor) {
        reader(actor); var v=repo.doc(id); if (!repo.coKetQua(v.getPhienId(),result)) throw new HocBongFailure(404,"NOT_FOUND");
        return automatic.doc(v.getDotXetId(),revisions.doc(v.getPhienId()).getLanXetId(),result);
    }
    private Vong summary(KiemTraKetQua v) {
        return summary(v,revisions.doc(v.getPhienId()).getLanXetId());
    }
    private Vong summary(KiemTraKetQua v,long run) {
        return new Vong(v.getId().toString(),""+v.getDotXetId(),""+run,""+v.getPhienId(),""+v.getTaiLieuId(),""+v.getPhienVanBanId(),v.getTrangThai(),""+v.getNguoiGuiId(),v.getGuiLuc().toInstant().toString(),v.getNguoiKiemTraId()==null?null:v.getNguoiKiemTraId().toString(),v.getKiemTraLuc()==null?null:v.getKiemTraLuc().toInstant().toString(),v.getNoiDungCanSua(),null);
    }
    private Vong hienThi(Vong v,KiemTraRepository.Nhan n) {
        return new Vong(v.id(),v.roundId(),v.runId(),v.revisionId(),v.documentId(),v.documentVersionId(),v.state(),v.submittedBy(),v.submittedAt(),v.reviewedBy(),v.reviewedAt(),v.reason(),new NhanHoSo(n.tenDot(),n.soDot(),n.soLanXet(),n.academicYear()));
    }
    private View view(KiemTraKetQua row) {
        var s=summary(row); var c=council.doc(row.getDotXetId(),Long.parseLong(s.runId()),row.getPhienId()).body();
        var document=documents.phien(row.getDotXetId(),Long.parseLong(s.runId()),row.getTaiLieuId(),repo.soPhienVanBan(row.getPhienVanBanId()));
        if (!document.id().equals(s.documentVersionId()) || document.lockedAt()==null) throw new HocBongFailure(409,"FILE_INTEGRITY_FAILED");
        var effective=repo.hieuLuc(row.getPhienId());
        return new View(new ChiTiet(s,c,document,new HieuLuc(effective.soDong(),effective.soCap(),TienHocBong.canonical(effective.soTien()))),tag(row));
    }
    private String tag(KiemTraKetQua row) { return "\"hb-review-"+row.getId()+"-"+Base64.getUrlEncoder().withoutPadding().encodeToString(row.getPhienBan())+"\""; }
    private String hash(Object value) { return HoanTatLanXetService.hash(json,value); }
    private void event(HocBongAccess.Actor actor,String action,long id,Object before,Object after,java.time.OffsetDateTime now,UUID request) {
        audit.ghi(new NhatKyHocBongWriter.SuKien(actor.userId(),actor.roleId(),"hb_kiem_tra_ket_qua",id,"HOC_BONG",action,before,after,now,request));
    }
}
