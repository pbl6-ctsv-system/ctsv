package pbl6.ctsv.hocbong.kkht.dotxet;

import java.util.*;
import org.junit.jupiter.api.*;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.repository.NhomCtdtRepository;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.validation.NhomCtdtValidator;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.kiemtra.dto.KiemTraDtos.*;
import pbl6.ctsv.hocbong.kkht.kiemtra.repository.KiemTraRepository;
import pbl6.ctsv.hocbong.kkht.kiemtra.service.KiemTraService;
import pbl6.ctsv.hocbong.kkht.xet.service.KetQuaHoanTatService;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real worker/JPA/SQL/file binding and triggers. Synthetic rollback; Auth/grants/provider STUB. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class KiemTraSqlIT {
    final HoiDongSqlIT data=new HoiDongSqlIT();
    KiemTraService service; KiemTraRepository repo; NhomCtdtRepository groups;
    HocBongSqlFixture db() { return data.h().db(); }
    @BeforeAll void setup() throws Exception {
        data.setup(); repo=new KiemTraRepository(db().em,db().jdbc); groups=new NhomCtdtRepository(db().em,db().jdbc);
        service=service(data.h().base.fund.wiring.getBean(NhatKyHocBongWriter.class));
    }
    KiemTraService service(NhatKyHocBongWriter audit) {
        return new KiemTraService(repo,data.repo,data.service,db().context.getBean(DotXetRepository.class),db().context.getBean(QuyTacApDungAccess.class),groups,
                data.data.repo,data.docs,(KetQuaHoanTatService)data.h().proofs(),data.h().read(),data.data.authz,db().json,audit);
    }
    @AfterAll void close() { data.close(); }
    record Context(TaiLieuSqlIT.Context source,long revision,String dataset,Gui command,HocBongAccess.Actor pp,HocBongAccess.Actor otherPp) {
        long round(){return source.round();} long run(){return source.run();} HocBongAccess.Actor cv(){return source.actor();}
    }
    void fixture(boolean grant,java.util.function.Consumer<Context> work) {
        fixture(f -> {},grant,work);
    }
    void fixture(java.util.function.Consumer<HsiDuLieuSqlIT.Fixture> prepare,boolean grant,java.util.function.Consumer<Context> work) {
        data.data.fixture(prepare,c -> {
            long pp=db().insert("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)","SYN-T0845-PP-"+UUID.randomUUID()+"@example.invalid");
            long other=db().insert("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)","SYN-T0845-PP-"+UUID.randomUUID()+"@example.invalid");
            long role=db().jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma=N'pho_truong_phong'",Long.class);
            when(data.data.authz.checkManagement(anyLong(),any(),anyString())).thenAnswer(i -> {
                long user=i.getArgument(0); String permission=i.getArgument(2);
                boolean allowed=user==c.actor().userId() && Set.of(QuyenHocBong.DECISION,QuyenHocBong.READ,QuyenHocBong.UPLOAD).contains(permission)
                        || (user==pp||user==other) && QuyenHocBong.CONFIRM.equals(permission);
                return allowed?FoundationAuthzPort.AuthorizationDecision.allow():FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED);
            });
            var saved=data.save(c,grant?data.all(c,null):data.command(c,null,"none",List.of(),null,List.of(),false));
            long revision=data.id(saved); var f=data.data.file("SYN-T0845-PDF");
            var doc=data.docs.taoChoHoiDong(c.round(),c.run(),revision,data.data.command(f),UUID.randomUUID(),saved.view().etag(),c.actor()).view();
            work.accept(new Context(c,revision,saved.view().body().datasetHash(),new Gui(revision,Long.parseLong(doc.body().id()),Long.parseLong(doc.body().version().id()),f.hash(),doc.etag()),new HocBongAccess.Actor(pp,null,role),new HocBongAccess.Actor(other,null,role)));
        });
    }
    DaGui send(Context c) {
        // The first send freezes the PDF and changes its ETag. A new submission must read that locked version again.
        var original=c.command();var current=data.docs.doc(c.round(),c.run(),original.documentId());
        var command=new Gui(original.revisionId(),original.documentId(),original.documentVersionId(),original.documentSha256(),current.etag());
        return service.gui(c.round(),c.run(),command,UUID.randomUUID(),service.nguCanh(c.round(),c.run(),c.cv()).workflowEtag(),c.cv());
    }
    long id(DaGui result) { return Long.parseLong(result.view().body().review().id()); }
    long effective(long revision) { return db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_ket_qua_cuoi WHERE phien_id=? AND dang_hieu_luc=1",Long.class,revision); }
    long group(Context c) { return c.source().fixture().group().groupId(); }

    @Test void submissionFreezesExactPdfButDoesNotGrantAndConfirmationAtomicallyActivatesAndFreezes() {
        fixture(true,c -> {
            String automatic=data.h().base.repo.doc(c.run()).getKetQuaCongBoJson();
            var sent=send(c); long review=id(sent);
            assertThat(sent.view().body().review().state()).isEqualTo("submitted");
            assertThat(sent.view().body().documentVersion().id()).isEqualTo(""+c.command().documentVersionId());
            assertThat(sent.view().body().documentVersion().lockedAt()).isNotNull();
            assertThat(effective(c.revision())).isZero();
            assertThat(db().context.getBean(DotXetRepository.class).dotXet(c.round()).getStatus()).isEqualTo("reviewing");
            assertThat(groups.doc(group(c)).getKhoaThanhVienLuc()).isNull();
            assertThat(data.service.nguCanh(c.round(),c.run()).canSave()).isFalse();
            var approved=service.ketLuan(review,"confirmed",null,UUID.randomUUID(),sent.view().etag(),c.pp());
            assertThat(approved.view().body().review().reviewedBy()).isEqualTo(""+c.pp().userId());
            assertThat(approved.view().body().effectivity().rowCount()).isEqualTo(approved.view().body().council().eligibleCount());
            assertThat(approved.view().body().effectivity().totalAmount()).isEqualTo(approved.view().body().council().totalAmount());
            assertThat(groups.doc(group(c)).getKhoaThanhVienLuc()).isNotNull();
            assertThat(db().context.getBean(DotXetRepository.class).dotXet(c.round()).getStatus()).isEqualTo("confirmed");
            assertThat(data.service.doc(c.round(),c.run(),c.revision()).body().datasetHash()).isEqualTo(c.dataset());
            assertThat(data.h().base.repo.doc(c.run()).getKetQuaCongBoJson()).isEqualTo(automatic);
            var configured=data.h().base.fund.hsi.groups.configured;var g=configured.doc(group(c));
            assertThatThrownBy(() -> configured.xoa(group(c),g.etag(),c.cv())).hasMessage("GROUP_MEMBERSHIP_LOCKED");
            assertThatThrownBy(() -> configured.sua(group(c),new NhomCtdtValidator.Sua(List.of(c.source().fixture().group().a()),configured.nguon(c.source().fixture().group().cohort(),c.source().fixture().group().faculty(),c.source().fixture().group().national(),group(c)).catalogRevision()),g.etag(),c.cv())).hasMessage("GROUP_MEMBERSHIP_LOCKED");
        });
    }
    @Test void noGrantStillActivatesEveryNoGrantDecisionAndLocksScope() {
        fixture(false,c -> {
            var sent=send(c);var confirmed=service.ketLuan(id(sent),"confirmed",null,UUID.randomUUID(),sent.view().etag(),c.pp()).view().body();
            assertThat(confirmed.effectivity().rowCount()).isPositive();assertThat(confirmed.effectivity().grantedCount()).isZero();assertThat(confirmed.effectivity().totalAmount()).isEqualTo("0");
            assertThat(db().jdbc.queryForList("SELECT quyet_dinh FROM dbo.hb_ket_qua_cuoi WHERE phien_id=? AND dang_hieu_luc=1",String.class,c.revision())).containsOnly("KHONG_CAP");
            assertThat(groups.doc(group(c)).getKhoaThanhVienLuc()).isNotNull();
        });
    }
    @Test void zeroEligibleStillLocksEveryScopeGroupAtConfirmation() {
        fixture(f -> db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET diem_tb_hoc_bong=NULL WHERE hoc_ky_id=?",f.base().source()),false,c -> {
            var sent=send(c);assertThat(sent.view().body().council().eligibleCount()).isZero();
            var confirmed=service.ketLuan(id(sent),"confirmed",null,UUID.randomUUID(),sent.view().etag(),c.pp()).view().body();
            assertThat(confirmed.effectivity().rowCount()).isZero();assertThat(confirmed.effectivity().totalAmount()).isEqualTo("0");
            assertThat(groups.doc(group(c)).getKhoaThanhVienLuc()).isNotNull();
        });
    }
    @Test void anyOtherAuthorizedPpCanRequestChangesThenAnotherCanConfirmNewSubmission() {
        fixture(true,c -> {
            var sent=send(c);var returned=service.ketLuan(id(sent),"changes_requested","Đối chiếu biên bản",UUID.randomUUID(),sent.view().etag(),c.otherPp());
            assertThat(returned.view().body().review().reason()).isEqualTo("Đối chiếu biên bản");assertThat(effective(c.revision())).isZero();assertThat(groups.doc(group(c)).getKhoaThanhVienLuc()).isNull();
            var file=data.data.file("SYN T0845 second PDF");var document=data.docs.taoChoHoiDong(c.round(),c.run(),c.revision(),data.data.command(file),UUID.randomUUID(),data.service.doc(c.round(),c.run(),c.revision()).etag(),c.cv()).view();
            var cmd=new Gui(c.revision(),Long.parseLong(document.body().id()),Long.parseLong(document.body().version().id()),file.hash(),document.etag());
            var second=service.gui(c.round(),c.run(),cmd,UUID.randomUUID(),service.nguCanh(c.round(),c.run(),c.cv()).workflowEtag(),c.cv());
            assertThat(id(second)).isNotEqualTo(id(sent));service.ketLuan(id(second),"confirmed",null,UUID.randomUUID(),second.view().etag(),c.pp());
            assertThat(service.doc(id(sent),c.otherPp()).body().review().state()).isEqualTo("changes_requested");
            assertThat(service.doc(id(sent),c.pp()).body().documentVersion().id()).isEqualTo(sent.view().body().documentVersion().id());
            assertThat(service.danhSach(new int[]{0,20},null,c.pp()).items().stream().filter(v->v.roundId().equals(""+c.round())).map(Vong::id)).containsExactlyInAnyOrder(""+id(sent),""+id(second));
        });
    }
    @Test void sendAndTerminalReplayKeepSingleAuditAndActorScopedReceipts() {
        fixture(true,c -> {
            var key=UUID.randomUUID();String tag=service.nguCanh(c.round(),c.run(),c.cv()).workflowEtag();
            var sent=service.gui(c.round(),c.run(),c.command(),key,tag,c.cv());long count=data.data.count("hb_nhat_ky");
            assertThat(service.gui(c.round(),c.run(),c.command(),key,"\"stale\"",c.cv()).replayed()).isTrue();assertThat(data.data.count("hb_nhat_ky")).isEqualTo(count);
            assertThat(service.lenh(key,c.cv()).reviewId()).isEqualTo(""+id(sent));assertThatThrownBy(() -> service.lenh(key,c.pp())).hasMessage("NOT_FOUND");
            UUID terminal=UUID.randomUUID();var first=service.ketLuan(id(sent),"confirmed",null,terminal,sent.view().etag(),c.pp());count=data.data.count("hb_nhat_ky");
            assertThat(service.ketLuan(id(sent),"confirmed",null,terminal,"\"stale\"",c.pp()).replayed()).isTrue();assertThat(data.data.count("hb_nhat_ky")).isEqualTo(count);
            assertThatThrownBy(() -> service.ketLuan(id(sent),"changes_requested","khác ý định",terminal,first.view().etag(),c.pp())).hasMessage("KEY_REUSED");
            assertThatThrownBy(() -> service.ketLuan(id(sent),"changes_requested","thua CAS",UUID.randomUUID(),sent.view().etag(),c.otherPp())).hasMessage("VERSION_CONFLICT");
        });
    }
    @Test void staleMembershipRejectsConfirmationButAllowsReturnWithoutFalseLock() {
        fixture(true,c -> {
            var sent=send(c);var configured=data.h().base.fund.hsi.groups.configured;var f=c.source().fixture().group();var before=configured.doc(f.groupId());
            configured.sua(f.groupId(),new NhomCtdtValidator.Sua(List.of(f.a()),configured.nguon(f.cohort(),f.faculty(),f.national(),f.groupId()).catalogRevision()),before.etag(),c.cv());
            assertThatThrownBy(() -> service.ketLuan(id(sent),"confirmed",null,UUID.randomUUID(),sent.view().etag(),c.pp())).hasMessage("PREPARED_DATA_CHANGED");
            assertThat(effective(c.revision())).isZero();assertThat(groups.doc(group(c)).getKhoaThanhVienLuc()).isNull();
            assertThat(service.ketLuan(id(sent),"changes_requested","Cập nhật phạm vi",UUID.randomUUID(),sent.view().etag(),c.pp()).view().body().review().state()).isEqualTo("changes_requested");
        });
    }
    @Test void cvCannotConfirmAndPpCannotCreateUnsentDossiersOrReadForeignResult() {
        fixture(true,c -> {
            assertThatThrownBy(() -> service.ketLuan(999,"confirmed",null,UUID.randomUUID(),"\"tag\"",c.cv())).hasMessage("PERMISSION_DENIED");
            assertThatThrownBy(() -> service.nguCanh(c.round(),c.run(),c.pp())).hasMessage("PERMISSION_DENIED");
            var sent=send(c);assertThatThrownBy(() -> service.canCu(id(sent),Long.MAX_VALUE,c.pp())).hasMessage("NOT_FOUND");
            assertThat(service.danhSachKetQua(id(sent),new int[]{0,20},null,null,null,c.pp()).totalElements()).isPositive();
        });
    }
    @Test void directActivationAndArtificialGroupFreezeAreRejectedBySql() {
        fixture(true,c -> assertThatThrownBy(() -> db().jdbc.update("UPDATE dbo.hb_ket_qua_cuoi SET dang_hieu_luc=1 WHERE phien_id=?",c.revision())).hasStackTraceContaining("EFFECTIVITY_CONFIRMATION_REQUIRED"));
        fixture(true,c -> assertThatThrownBy(() -> {groups.khoa(true);db().jdbc.update("UPDATE dbo.hb_nhom_ctdt SET khoa_thanh_vien_luc=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00') WHERE id=?",group(c));}).hasStackTraceContaining("GROUP_CONFIRMATION_REQUIRED"));
    }
    @Test void uniqueIndexProtectsBothGrantAndNoGrantAcrossRevisions() {
        fixture(true,c -> {
            var next=data.save(c.source(),data.command(c.source(),c.revision(),"none",List.of(),null,List.of(),false));
            assertThatThrownBy(() -> db().jdbc.update("UPDATE dbo.hb_ket_qua_cuoi SET dang_hieu_luc=1 WHERE phien_id IN(?,?)",c.revision(),data.id(next))).satisfies(e -> {
                var cause=org.springframework.core.NestedExceptionUtils.getMostSpecificCause(e);assertThat(cause).isInstanceOf(java.sql.SQLException.class);assertThat(((java.sql.SQLException)cause).getErrorCode()).isIn(2601,2627);
            });
        });
    }
    @Test void confirmationAuditFailureRollsBackEffectivityGroupAndReview() {
        var frozenBefore=db().jdbc.queryForList("SELECT id FROM dbo.hb_nhom_ctdt WHERE khoa_thanh_vien_luc IS NOT NULL ORDER BY id",Long.class);
        long reviews=data.data.count("hb_kiem_tra_ket_qua"),rows=data.data.count("hb_ket_qua_cuoi"),audits=data.data.count("hb_nhat_ky");
        var broken=mock(NhatKyHocBongWriter.class);doThrow(new IllegalStateException("SYN T0845 audit failure")).when(broken).ghi(any());
        assertThatThrownBy(() -> fixture(true,c -> {var sent=send(c);service(broken).ketLuan(id(sent),"confirmed",null,UUID.randomUUID(),sent.view().etag(),c.pp());})).hasMessage("SYN T0845 audit failure");
        assertThat(data.data.count("hb_kiem_tra_ket_qua")).isEqualTo(reviews);assertThat(data.data.count("hb_ket_qua_cuoi")).isEqualTo(rows);assertThat(data.data.count("hb_nhat_ky")).isEqualTo(audits);
        assertThat(db().jdbc.queryForList("SELECT id FROM dbo.hb_nhom_ctdt WHERE khoa_thanh_vien_luc IS NOT NULL ORDER BY id",Long.class)).isEqualTo(frozenBefore);
    }
    @Test void officialTotalPreservesSumOfValidAmountsBeyondSqlDecimalPrecision() {
        fixture(f -> {
            db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET diem_tb_hoc_bong=9,diem_ren_luyen_nguon=N'90',du_dieu_kien_tot_nghiep=1 WHERE id=?",f.academicB());
            long course=db().jdbc.queryForObject("SELECT TOP(1) hoc_phan_id FROM dbo.diem_ky_hoc WHERE sinh_vien_id=? AND hoc_ky_id=?",Long.class,f.a(),f.base().source());
            db().jdbc.update("INSERT dbo.diem_ky_hoc(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,hoc_ky_id,sinh_vien_id,hoc_phan_id,diem_nguon,co_hoc_lai_nguon) VALUES(?,?,?,?,?,6,N'0')",f.external(),"SYN-HB-T0845-BIG-"+UUID.randomUUID(),f.base().source(),f.b(),course);
        },true,c -> {
            var ids=data.ids(c.source());assertThat(ids).hasSize(2);var amount=new java.math.BigDecimal("9".repeat(38));
            var changes=ids.stream().map(id -> new pbl6.ctsv.hocbong.kkht.hoidong.dto.HoiDongDtos.ThayDoi(id,amount,"SYN large exact amount",true)).toList();
            var next=data.save(c.source(),data.command(c.source(),c.revision(),"previous",List.of(),null,changes,false));
            var f=data.data.file("SYN-HB-T0845-BIG");var d=data.docs.taoChoHoiDong(c.round(),c.run(),data.id(next),data.data.command(f),UUID.randomUUID(),next.view().etag(),c.cv()).view();
            var command=new Gui(data.id(next),Long.parseLong(d.body().id()),Long.parseLong(d.body().version().id()),f.hash(),d.etag());
            var sent=service.gui(c.round(),c.run(),command,UUID.randomUUID(),service.nguCanh(c.round(),c.run(),c.cv()).workflowEtag(),c.cv());
            var approved=service.ketLuan(id(sent),"confirmed",null,UUID.randomUUID(),sent.view().etag(),c.pp()).view().body();
            assertThat(approved.effectivity().totalAmount()).isEqualTo(amount.multiply(java.math.BigDecimal.valueOf(2)).toPlainString());
            assertThat(approved.council().groups().getFirst().remaining()).startsWith("-");
        });
    }
    @Test void latestListFiltersAfterGroupingAndHistoryPreservesEverySubmission() {
        fixture(true,c -> {
            var first=send(c);service.ketLuan(id(first),"changes_requested","SYN first return",UUID.randomUUID(),first.view().etag(),c.pp());
            var second=send(c);service.ketLuan(id(second),"changes_requested","SYN second return",UUID.randomUUID(),second.view().etag(),c.pp());
            var third=send(c);
            var latest=service.danhSachMoiNhat(new int[]{0,100},null,c.pp());
            assertThat(latest.items().getFirst().id()).isEqualTo(""+id(third));
            assertThat(latest.items().stream().filter(v->v.roundId().equals(""+c.round())&&v.runId().equals(""+c.run())).map(Vong::id)).containsExactly(""+id(third));
            assertThat(service.danhSachMoiNhat(new int[]{0,100},"changes_requested",c.pp()).items()).noneMatch(v->v.roundId().equals(""+c.round()));
            var history=service.lichSu(id(first),new int[]{0,20},c.pp());
            assertThat(history.roundId()).isEqualTo(""+c.round());assertThat(history.runId()).isEqualTo(""+c.run());
            assertThat(history.latestReviewId()).isEqualTo(""+id(third));assertThat(history.totalElements()).isEqualTo(3);
            assertThat(history.items().stream().map(Vong::id)).containsExactly(""+id(third),""+id(second),""+id(first));
            assertThat(history.items().get(1).reason()).isEqualTo("SYN second return");
            assertThat(history.items()).allMatch(v->v.revisionId().equals(""+c.revision())&&v.documentVersionId().equals(""+c.command().documentVersionId()));
            assertThat(service.doc(id(first),c.cv()).body().review().state()).isEqualTo("changes_requested");
            assertThatThrownBy(()->service.lichSu(Long.MAX_VALUE,new int[]{0,20},c.pp())).hasMessage("NOT_FOUND");
            assertThatThrownBy(()->service.lichSu(id(first),new int[]{0,20},new HocBongAccess.Actor(Long.MAX_VALUE,null,null))).hasMessage("PERMISSION_DENIED");
            var approved=service.ketLuan(id(third),"confirmed",null,UUID.randomUUID(),third.view().etag(),c.pp());
            assertThat(service.danhSachMoiNhat(new int[]{0,100},"confirmed",c.pp()).items().getFirst().id()).isEqualTo(approved.view().body().review().id());
            assertThat(service.lichSu(id(first),new int[]{0,20},c.pp()).items().stream().map(Vong::state)).containsExactly("confirmed","changes_requested","changes_requested");
        });
    }
    @Test void historyPagesAcrossMoreThanTwentyRoundsWhileMainListKeepsOneRow() {
        fixture(true,c -> {
            var ids=new ArrayList<String>();DaGui sent=null;
            for(int i=0;i<23;i++){
                sent=send(c);ids.add(""+id(sent));
                if(i<22)service.ketLuan(id(sent),"changes_requested","SYN return "+i,UUID.randomUUID(),sent.view().etag(),c.pp());
            }
            Collections.reverse(ids);
            var first=service.lichSu(id(sent),new int[]{0,20},c.pp());var second=service.lichSu(id(sent),new int[]{1,20},c.pp());
            assertThat(first.totalElements()).isEqualTo(23);assertThat(second.totalElements()).isEqualTo(23);
            assertThat(first.items().stream().map(Vong::id)).containsExactlyElementsOf(ids.subList(0,20));
            assertThat(second.items().stream().map(Vong::id)).containsExactlyElementsOf(ids.subList(20,23));
            assertThat(service.danhSachMoiNhat(new int[]{0,20},null,c.pp()).items().stream().filter(v->v.roundId().equals(""+c.round())).map(Vong::id)).containsExactly(ids.getFirst());
        });
    }
    @Test void latestListKeepsDifferentRunsOfOneRoundSeparate() {
        fixture(true,c -> {
            var first=send(c);service.ketLuan(id(first),"changes_requested","SYN older run",UUID.randomUUID(),first.view().etag(),c.pp());
            long next=data.h().enqueue(c.source().fixture());data.h().worker.tinh(data.h().worker.nhan(next).orElseThrow());
            var context=new TaiLieuSqlIT.Context(c.source().fixture(),next);
            var saved=data.save(context,data.all(context,null));long revision=data.id(saved);
            var file=data.data.file("SYN new run PDF");
            var document=data.docs.taoChoHoiDong(c.round(),next,revision,data.data.command(file),UUID.randomUUID(),saved.view().etag(),c.cv()).view();
            var command=new Gui(revision,Long.parseLong(document.body().id()),Long.parseLong(document.body().version().id()),file.hash(),document.etag());
            var second=service.gui(c.round(),next,command,UUID.randomUUID(),service.nguCanh(c.round(),next,c.cv()).workflowEtag(),c.cv());
            var rows=service.danhSachMoiNhat(new int[]{0,100},null,c.pp()).items().stream().filter(v->v.roundId().equals(""+c.round())).toList();
            assertThat(rows.stream().map(Vong::id)).containsExactly(""+id(second),""+id(first));
            assertThat(service.lichSu(id(first),new int[]{0,20},c.pp()).items().stream().map(Vong::runId)).containsExactly(""+c.run());
            assertThat(service.lichSu(id(second),new int[]{0,20},c.pp()).items().stream().map(Vong::runId)).containsExactly(""+next);
        });
    }
}
