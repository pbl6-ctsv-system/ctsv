package pbl6.ctsv.hocbong.kkht.dotxet;

import java.io.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import pbl6.ctsv.hocbong.kkht.hocphi.config.HocPhiConfiguration;
import pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiChuanBiDtos.*;
import pbl6.ctsv.hocbong.kkht.hocphi.nhapfile.*;
import pbl6.ctsv.hocbong.kkht.hocphi.service.HocPhiPreviewService;
import pbl6.ctsv.hocbong.kkht.snapshot.config.ChuanBiDuLieuConfiguration;
import pbl6.ctsv.hocbong.kkht.snapshot.dto.DuLieuChuanBiDtos.*;
import pbl6.ctsv.hocbong.kkht.snapshot.service.*;
import pbl6.ctsv.hocbong.kkht.snapshot.validation.DuLieuHocPhiFailure;
import static org.assertj.core.api.Assertions.*;

/** Legacy V58 fixture/schema/read/replay regression (production fresh writes retired). Test-only XLSX parsed before any fixture transaction;
 * all business writes roll back. Does not claim finance HTTP/JWT/committed race. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ChotDuLieuSqlIT {
    final SnapshotHocVuSqlIT academic=new SnapshotHocVuSqlIT();AnnotationConfigApplicationContext wiring;
    NguCanhHocPhiService contexts;LegacyPreparedFixture service;HocPhiPreviewService preview;
    pbl6.ctsv.hocbong.kkht.hocphi.service.LegacyTuitionFixture legacyFees;
    byte[] bytes;HocPhiExcelDtos.KetQua file;
    ChuanBiDotXetSqlIT db(){return academic.source.db;}
    @BeforeAll void setup() throws Exception {
        bytes=fileBytes();file=new HocPhiExcelParser().doc(bytes); // before any SQL/TX
        academic.setup();wiring=new AnnotationConfigApplicationContext();wiring.setParent(academic.wiring);
        wiring.getEnvironment().getPropertySources().addFirst(new MapPropertySource("fixture",Map.of("ctsv.foundation.enabled","true")));
        wiring.registerBean(pbl6.ctsv.foundation.api.HocVuHocBongSource.class,()->academic.source.source);
        wiring.register(HocPhiConfiguration.class,ChuanBiDuLieuConfiguration.class);wiring.refresh();
        contexts=wiring.getBean(NguCanhHocPhiService.class);legacyFees=new pbl6.ctsv.hocbong.kkht.hocphi.service.LegacyTuitionFixture(wiring.getBean(pbl6.ctsv.hocbong.kkht.hocphi.repository.HocPhiPhienRepository.class),Clock.systemUTC());service=new LegacyPreparedFixture(db().context.getBean(pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository.class),db().query,db().context.getBean(pbl6.ctsv.hocbong.api.QuyTacApDungAccess.class),academic.wiring.getBean(pbl6.ctsv.hocbong.kkht.snapshot.repository.SnapshotHocVuRepository.class),wiring.getBean(pbl6.ctsv.hocbong.kkht.snapshot.repository.DuLieuChuanBiRepository.class),wiring.getBean(NguCanhHocPhiService.class),wiring.getBean(HocPhiPreviewService.class),legacyFees,db().context.getBean(pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter.class),db().json,Clock.systemUTC());preview=wiring.getBean(HocPhiPreviewService.class);
    }
    @AfterAll void close(){if(wiring!=null)wiring.close();academic.close();}
    byte[] fileBytes() throws Exception {
        try(var book=new XSSFWorkbook();var out=new ByteArrayOutputStream()){
            var sheet=book.createSheet("Sheet1");var h=sheet.createRow(0);String[] columns={"MaSinhVien","MaHocKy","HocPhiDaNop"};for(int i=0;i<3;i++)h.createCell(i).setCellValue(columns[i]);
            for(int i=0;i<2;i++){var r=sheet.createRow(i+1);r.createCell(0).setCellValue(i==0?"SYN-T044-A":"SYN-T044-B");r.createCell(1).setCellValue(881);r.createCell(2).setCellValue(i==0?"123.1234567890":"-");}
            book.write(out);return out.toByteArray();
        }
    }
    record Fixture(HocVuNguonSqlIT.Fixture base,long academicId,String tag,NguCanh context){}
    void fixture(Consumer<Fixture> work){academic.source.fixture(f->{
        // Only this transaction's new SYN students, never CSV/user data. Known codes allow parsing outside TX.
        db().jdbc.update("UPDATE dbo.sinh_vien SET mssv=N'SYN-T044-A' WHERE id=?",f.student());db().jdbc.update("UPDATE dbo.sinh_vien SET mssv=N'SYN-T044-B' WHERE id=?",f.nullStudent());
        academic.graduation(f);
        db().jdbc.update("UPDATE dbo.kkht_ho_so_ky SET moc_tot_nghiep='2026-12-01T00:00:00.1234567+00:00' WHERE sinh_vien_id=?",f.student());
        var catalog=db().phamVi.catalog(f.base().source(),null,null,null,new int[]{0,100});var root=db().query.detail(f.round());
        var selection=new pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViValidator.ProgramSelection("groups",List.of(new pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViValidator.ProgramKey(f.base().source()>0?Long.parseLong(catalog.items().stream().filter(p->p.programId().equals(""+f.program())).findFirst().orElseThrow().nationalMajorId()):0,f.program())));
        var updated=db().writer.capNhat(f.round(),new pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoDotXetValidator.UpdateV3(catalog.catalogRevision(),selection,f.base().rule(),true,"KHONG_LOC"),root.etag(),f.base().actor());
        var a=academic.service.chup(f.round(),updated.etag(),UUID.randomUUID(),f.base().actor()).body();long id=Long.parseLong(a.id());
        work.accept(new Fixture(f,id,a.roundEtag(),contexts.doc(f.round(),a.roundEtag(),id)));
    });}
    Created confirm(Fixture f,HocPhiExcelDtos.KetQua input,byte[] content,UUID key){
        var plan=preview.xem(contexts.doc(f.base().round(),f.tag(),f.academicId()),input,new int[]{0,100});
        var cmd=new Lenh(f.academicId(),content,plan.body().previewRevision(),new int[]{0,100});
        return service.xacNhan(f.base().round(),f.tag(),key,cmd,ChuanBiDuLieuFacade.requestHash(f.base().round(),f.tag(),cmd,content),input,f.base().base().actor());
    }
    @Test void confirmsFullInputCopiesExactAcademicAndMoneyForEveryStudent(){fixture(f->{
        long academicRows=db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_snapshot_sinh_vien",Long.class);
        var made=confirm(f,file,bytes,UUID.randomUUID());long id=Long.parseLong(made.body().preparedInput().id());var b=made.body().preparedInput();
        assertThat(made.replayed()).isFalse();assertThat(b.studentCount()).isEqualTo(2);assertThat(b.tuitionCount()).isEqualTo(2);assertThat(b.notAssessedCount()).isEqualTo(1);assertThat(b.courseCount()).isEqualTo(2);
        assertThat(made.body().roundEtag()).isNotEqualTo(f.tag());assertThat(db().query.detail(f.base().round()).body().inputRevision()).isEqualTo(f.context().dot().dotXet().inputRevision());
        var students=service.sinhVien(f.base().round(),id,new int[]{0,20});assertThat(students.items()).hasSize(2);assertThat(students.items().getFirst().paidTuition()).isEqualTo("123.123456789");
        assertThat(students.items().getLast().paidTuition()).isEqualTo("0");assertThat(students.items().getLast().academicAverage()).isNull();assertThat(students.items().getLast().notAssessedReason()).isEqualTo("Không xét: chưa có điểm trung bình học bổng");
        assertThat(service.hocPhan(f.base().round(),id,f.base().student(),new int[]{0,20}).items()).extracting(h->h.grade()).containsExactly("4.5","8.5");
        assertThat(service.hienHanh(f.base().round()).current()).isEqualTo(b);assertThat(db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_snapshot_sinh_vien",Long.class)).isEqualTo(academicRows+2);
        assertThat(db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_hoc_phi_sinh_vien_ky",Long.class)).isEqualTo(2);
        assertThat(db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_snapshot_hoc_phan",Long.class)).isEqualTo(2);
    });}
    @Test void replayAndReceiptKeepSameManifestAndDoNotCreateExtraFeesOrAudit(){fixture(f->{
        var plan=preview.xem(f.context(),file,new int[]{0,20});var cmd=new Lenh(f.academicId(),bytes,plan.body().previewRevision(),new int[]{0,20});var key=UUID.randomUUID();
        byte[] hash=ChuanBiDuLieuFacade.requestHash(f.base().round(),f.tag(),cmd,bytes);
        var a=service.xacNhan(f.base().round(),f.tag(),key,cmd,hash,file,f.base().base().actor());long audit=db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky",Long.class);
        db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET diem_tb_hoc_bong=7 WHERE sinh_vien_id=?",f.base().student());
        assertThat(service.xacNhan(f.base().round(),f.tag(),key,cmd,hash,file,f.base().base().actor()).replayed()).isTrue();
        assertThat(service.timYeuCau(f.base().round(),key,f.base().base().actor()).preparedInput()).isEqualTo(a.body().preparedInput());
        assertThat(db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky",Long.class)).isEqualTo(audit);assertThat(db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_hoc_phi_sinh_vien_ky",Long.class)).isEqualTo(2);
        assertThatThrownBy(()->service.xacNhan(f.base().round(),f.tag(),key,cmd,new byte[32],file,f.base().base().actor())).hasMessage("IDEMPOTENCY_KEY_REUSED");
        assertThatThrownBy(()->academic.service.receipt(f.base().round(),key,f.base().base().actor())).hasMessage("NOT_FOUND");
    });}
    @Test void absentTuitionBlocksWithoutPartialSnapshotsOrPointer(){fixture(f->{
        assertThatThrownBy(()->confirm(f,null,null,UUID.randomUUID())).isInstanceOf(DuLieuHocPhiFailure.class);
        assertThat(db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_hoc_phi_sinh_vien_ky",Long.class)).isZero();assertThat(db().query.detail(f.base().round()).etag()).isEqualTo(f.tag());
        assertThat(service.hienHanh(f.base().round()).current()).isNull();
    });}
    @Test void semanticDuplicateWithoutFileDoesNotAddMoneyOrManifest(){fixture(f->{
        var first=confirm(f,file,bytes,UUID.randomUUID());var context=contexts.doc(f.base().round(),first.body().roundEtag(),f.academicId());var plan=preview.xem(context,null,new int[]{0,20});
        assertThat(plan.body().canConfirm()).isTrue();var cmd=new Lenh(f.academicId(),null,plan.body().previewRevision(),new int[]{0,20});
        assertThatThrownBy(()->service.xacNhan(f.base().round(),first.body().roundEtag(),UUID.randomUUID(),cmd,ChuanBiDuLieuFacade.requestHash(f.base().round(),first.body().roundEtag(),cmd,null),null,f.base().base().actor())).hasMessage("INPUT_ALREADY_PREPARED");
        assertThat(db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_hoc_phi_sinh_vien_ky",Long.class)).isEqualTo(2);
    });}
    @Test void changedSourceAndPolicyCannotSilentlyReuseAcademicSnapshot(){fixture(f->{
        db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET diem_tb_hoc_bong=8 WHERE sinh_vien_id=?",f.base().student());
        assertThatThrownBy(()->contexts.doc(f.base().round(),f.tag(),f.academicId())).hasMessage("ACADEMIC_SNAPSHOT_STALE");
    });}
    @Test void refreshInvalidatesCurrentPointerAndKeepsHistoricalInput(){fixture(f->{
        var first=confirm(f,file,bytes,UUID.randomUUID());long batch=Long.parseLong(first.body().preparedInput().id());
        var a=academic.service.chup(f.base().round(),first.body().roundEtag(),UUID.randomUUID(),f.base().base().actor()).body();
        assertThat(service.hienHanh(f.base().round()).current()).isNull();assertThat(service.doc(f.base().round(),batch)).isEqualTo(first.body().preparedInput());
        var c=contexts.doc(f.base().round(),a.roundEtag(),Long.parseLong(a.id()));var p=preview.xem(c,null,new int[]{0,20});assertThat(p.body().canConfirm()).isTrue();
        var cmd=new Lenh(Long.parseLong(a.id()),null,p.body().previewRevision(),new int[]{0,20});
        var second=service.xacNhan(f.base().round(),a.roundEtag(),UUID.randomUUID(),cmd,ChuanBiDuLieuFacade.requestHash(f.base().round(),a.roundEtag(),cmd,null),null,f.base().base().actor());
        assertThat(second.body().preparedInput().id()).isNotEqualTo(first.body().preparedInput().id());assertThat(db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_hoc_phi_sinh_vien_ky",Long.class)).isEqualTo(2);
    });}
    @Test void changingOptionsInvalidatesPointerButNoOpKeepsIt(){fixture(f->{
        var first=confirm(f,file,bytes,UUID.randomUUID());var catalog=db().phamVi.catalog(f.base().base().source(),null,null,null,new int[]{0,100});
        long major=Long.parseLong(catalog.items().stream().filter(p->p.programId().equals(""+f.base().program())).findFirst().orElseThrow().nationalMajorId());
        var selection=new pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViValidator.ProgramSelection("groups",List.of(new pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViValidator.ProgramKey(major,f.base().program())));
        var noop=db().writer.capNhat(f.base().round(),new pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoDotXetValidator.UpdateV3(catalog.catalogRevision(),selection,f.base().base().rule(),true,"KHONG_LOC"),first.body().roundEtag(),f.base().base().actor());
        assertThat(noop.etag()).isEqualTo(first.body().roundEtag());assertThat(service.hienHanh(f.base().round()).current().id()).isEqualTo(first.body().preparedInput().id());
        db().writer.capNhat(f.base().round(),new pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoDotXetValidator.UpdateV3(catalog.catalogRevision(),selection,f.base().base().rule(),false,"KHONG_LOC"),noop.etag(),f.base().base().actor());
        assertThat(service.hienHanh(f.base().round()).current()).isNull();assertThat(service.doc(f.base().round(),Long.parseLong(first.body().preparedInput().id()))).isEqualTo(first.body().preparedInput());
    });}
    @Test void oldTagAndChangedGraduationOrPolicyRejectBeforePublishing(){fixture(f->{
        assertThatThrownBy(()->contexts.doc(f.base().round(),"\"old\"",f.academicId())).hasMessage("VERSION_CONFLICT");
        db().jdbc.update("UPDATE dbo.kkht_ho_so_ky SET du_dieu_kien_tot_nghiep=1 WHERE sinh_vien_id=?",f.base().student());
        assertThatThrownBy(()->contexts.doc(f.base().round(),f.tag(),f.academicId())).hasMessage("ACADEMIC_SNAPSHOT_STALE");
    });}
    @Test void tuitionIsAppendOnly(){fixture(f->{confirm(f,file,bytes,UUID.randomUUID());assertThatThrownBy(()->db().jdbc.update("UPDATE dbo.kkht_hoc_phi_sinh_vien_ky SET hoc_phi_da_nop=999")).hasStackTraceContaining("51960");});}
    @Test void cannotPointRoundAtAcademicOnlyComponent(){fixture(f->{assertThatThrownBy(()->db().jdbc.update("UPDATE dbo.kkht_dot_xet SET bo_du_lieu_hien_tai_id=? WHERE id=?",f.academicId(),f.base().round())).hasStackTraceContaining("51960");});}
    @Test void historicalReadersUseFixedMoneyWhileNewConfirmedVersionMakesCurrentStale(){fixture(f->{
        var first=confirm(f,file,bytes,UUID.randomUUID());long id=Long.parseLong(first.body().preparedInput().id());
        appendSyntheticConfirmedVersion(f,new BigDecimal("222.1234567890"));
        assertThat(service.sinhVien(f.base().round(),id,new int[]{0,20}).items().getFirst().paidTuition()).isEqualTo("123.123456789");
        assertThatThrownBy(()->service.hienHanh(f.base().round())).hasMessage("PREPARED_INPUT_STALE");
        var c=contexts.doc(f.base().round(),first.body().roundEtag(),f.academicId());var p=preview.xem(c,null,new int[]{0,20});var cmd=new Lenh(f.academicId(),null,p.body().previewRevision(),new int[]{0,20});
        var second=service.xacNhan(f.base().round(),first.body().roundEtag(),UUID.randomUUID(),cmd,ChuanBiDuLieuFacade.requestHash(f.base().round(),first.body().roundEtag(),cmd,null),null,f.base().base().actor());
        assertThat(service.sinhVien(f.base().round(),Long.parseLong(second.body().preparedInput().id()),new int[]{0,20}).items().getFirst().paidTuition()).isEqualTo("222.123456789");
    });}
    @Test void changedFeeVersionBetweenPreviewAndConfirmationRejectsTheOldRevision(){fixture(f->{
        var first=confirm(f,file,bytes,UUID.randomUUID());var p=preview.xem(contexts.doc(f.base().round(),first.body().roundEtag(),f.academicId()),null,new int[]{0,20});
        var cmd=new Lenh(f.academicId(),null,p.body().previewRevision(),new int[]{0,20});appendSyntheticConfirmedVersion(f,new BigDecimal("222"));
        assertThatThrownBy(()->service.xacNhan(f.base().round(),first.body().roundEtag(),UUID.randomUUID(),cmd,ChuanBiDuLieuFacade.requestHash(f.base().round(),first.body().roundEtag(),cmd,null),null,f.base().base().actor())).hasMessage("PREVIEW_STALE");
    });}
    @Test void auditFaultRollsBackNewManifestSnapshotsAndPointerToExistingHistory(){fixture(f->{
        var first=confirm(f,file,bytes,UUID.randomUUID());appendSyntheticConfirmedVersion(f,new BigDecimal("222"));
        var p=preview.xem(contexts.doc(f.base().round(),first.body().roundEtag(),f.academicId()),null,new int[]{0,20});var cmd=new Lenh(f.academicId(),null,p.body().previewRevision(),new int[]{0,20});
        long batches=db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_lan_dong_bo",Long.class),snapshots=db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_snapshot_sinh_vien",Long.class);
        var audit=org.mockito.Mockito.mock(pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter.class);org.mockito.Mockito.doThrow(new IllegalStateException("SYN-audit-fault")).when(audit).ghi(org.mockito.ArgumentMatchers.any());
        var failing=new LegacyPreparedFixture(db().context.getBean(pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository.class),db().query,db().context.getBean(pbl6.ctsv.hocbong.api.QuyTacApDungAccess.class),academic.wiring.getBean(pbl6.ctsv.hocbong.kkht.snapshot.repository.SnapshotHocVuRepository.class),wiring.getBean(pbl6.ctsv.hocbong.kkht.snapshot.repository.DuLieuChuanBiRepository.class),contexts,preview,legacyFees,audit,db().json,Clock.systemUTC());
        var savepoint=db().jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<java.sql.Savepoint>)c->c.setSavepoint());
        assertThatThrownBy(()->failing.xacNhan(f.base().round(),first.body().roundEtag(),UUID.randomUUID(),cmd,ChuanBiDuLieuFacade.requestHash(f.base().round(),first.body().roundEtag(),cmd,null),null,f.base().base().actor())).hasMessage("SYN-audit-fault");
        db().jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>)c->{c.rollback(savepoint);return null;});db().em.clear();
        assertThat(db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_lan_dong_bo",Long.class)).isEqualTo(batches);assertThat(db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_snapshot_sinh_vien",Long.class)).isEqualTo(snapshots);
        assertThat(db().jdbc.queryForObject("SELECT bo_du_lieu_hien_tai_id FROM dbo.kkht_dot_xet WHERE id=?",Long.class,f.base().round())).isEqualTo(Long.parseLong(first.body().preparedInput().id()));
    });}
    @Test void accessMarksPhysicalJpaTransactionForRollbackWhenAuditFails(){
        long before=db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_hoc_phi_sinh_vien_ky",Long.class);
        fixture(f->{
            var p=preview.xem(f.context(),file,new int[]{0,20});var cmd=new Lenh(f.academicId(),bytes,p.body().previewRevision(),new int[]{0,20});
            var principal=new pbl6.ctsv.auth.AuthAccess.Principal("SYN-HB044-audit-fault",UUID.randomUUID(),0);
            org.mockito.Mockito.when(db().identities.identify(principal,false)).thenReturn(new pbl6.ctsv.foundation.api.FoundationAccess.Identity(f.base().base().actor().userId(),null,principal));
            org.mockito.Mockito.when(db().roles.findActiveGlobalRole(f.base().base().actor().userId(),"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new pbl6.ctsv.foundation.api.FoundationRoleAccess.ActiveRole(f.base().base().actor().roleId())));
            var audit=org.mockito.Mockito.mock(pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter.class);org.mockito.Mockito.doThrow(new IllegalStateException("SYN-access-audit-fault")).when(audit).ghi(org.mockito.ArgumentMatchers.any());
            var failing=new LegacyPreparedFixture(db().context.getBean(pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository.class),db().query,db().context.getBean(pbl6.ctsv.hocbong.api.QuyTacApDungAccess.class),academic.wiring.getBean(pbl6.ctsv.hocbong.kkht.snapshot.repository.SnapshotHocVuRepository.class),wiring.getBean(pbl6.ctsv.hocbong.kkht.snapshot.repository.DuLieuChuanBiRepository.class),contexts,preview,legacyFees,audit,db().json,Clock.systemUTC());
            var actual=org.springframework.orm.jpa.EntityManagerFactoryUtils.getTransactionalEntityManager(db().factory.getObject());assertThat(actual).isNotNull();assertThat(actual.getTransaction().getRollbackOnly()).isFalse();
            assertThatThrownBy(()->db().context.getBean(pbl6.ctsv.hocbong.access.HocBongAccess.class).execute(new pbl6.ctsv.hocbong.access.HocBongAccess.Caller(principal,null),true,actor->failing.xacNhan(f.base().round(),f.tag(),UUID.randomUUID(),cmd,ChuanBiDuLieuFacade.requestHash(f.base().round(),f.tag(),cmd,bytes),file,actor))).hasMessage("SYN-access-audit-fault");
            assertThat(actual.getTransaction().getRollbackOnly()).isTrue();
        });
        assertThat(db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_hoc_phi_sinh_vien_ky",Long.class)).isEqualTo(before);
    }
    @Test void usedRuleContentCannotChangeAtSameId(){
        var before=db().jdbc.queryForMap("SELECT COUNT_BIG(*) AS rows,CHECKSUM_AGG(BINARY_CHECKSUM(*)) AS content FROM dbo.kkht_phien_ban_quy_tac");
        fixture(f->{
        // V34/V45 make this policy immutable at first use; do not disable the trigger to invent a stale source.
        assertThat(db().query.detail(f.base().round()).etag()).isEqualTo(f.tag());
        assertThat(contexts.doc(f.base().round(),f.tag(),f.academicId()).academicId()).isEqualTo(f.academicId());
        assertThatThrownBy(()->db().jdbc.update("UPDATE dbo.kkht_phien_ban_quy_tac SET can_cu=N'SYN changed legal basis' WHERE id=?",f.base().base().rule())).hasStackTraceContaining("51950");
        // THROW in this trigger aborts the fixture transaction; verify persisted content after rollback.
        });
        assertThat(db().jdbc.queryForMap("SELECT COUNT_BIG(*) AS rows,CHECKSUM_AGG(BINARY_CHECKSUM(*)) AS content FROM dbo.kkht_phien_ban_quy_tac")).isEqualTo(before);
    }
    @Test void secondConnectionCannotBypassExistingPolicyRoundFence(){fixture(f->{
        var executor=java.util.concurrent.Executors.newSingleThreadExecutor();
        try{
            var task=executor.submit(()->{try{return db().tx.execute(s->{service.replay(f.base().round(),f.tag(),UUID.randomUUID(),new byte[32],f.base().base().actor());return "unexpected";});}catch(pbl6.ctsv.hocbong.exception.HocBongFailure e){return e.status()+":"+e.code();}});
            assertThat(task.get(12,java.util.concurrent.TimeUnit.SECONDS)).isEqualTo("503:DEPENDENCY_UNAVAILABLE");
        }catch(Exception e){throw new AssertionError(e);}finally{executor.shutdownNow();}
    });}
    @Test void missingJsonOptionsCannotBecomeCurrentPointer(){fixture(f->{
        long original=Long.parseLong(confirm(f,file,bytes,UUID.randomUUID()).body().preparedInput().id());long copy=copyPending(original);copyStudents(original,copy,null);
        db().jdbc.update("UPDATE dbo.hb_lan_dong_bo SET ngu_canh_json=N'{}',trang_thai=N'READY' WHERE id=?",copy);
        assertThatThrownBy(()->db().jdbc.update("UPDATE dbo.kkht_dot_xet SET bo_du_lieu_hien_tai_id=? WHERE id=?",copy,f.base().round())).hasStackTraceContaining("51960");
    });}
    @Test void changingHashLetterCaseDoesNotPassExactAcademicSeal(){fixture(f->{
        long original=Long.parseLong(confirm(f,file,bytes,UUID.randomUUID()).body().preparedInput().id());long copy=copyPending(original);copyStudents(original,copy,null);
        String hash=f.context().sourceRevision();String changed=hash.toLowerCase(Locale.ROOT);if(changed.equals(hash))changed=hash.toUpperCase(Locale.ROOT);assertThat(changed).isNotEqualTo(hash);
        db().jdbc.update("UPDATE dbo.hb_lan_dong_bo SET phien_nguon=? WHERE id=?",changed,copy);
        assertThatThrownBy(()->db().jdbc.update("UPDATE dbo.hb_lan_dong_bo SET trang_thai=N'READY' WHERE id=?",copy)).hasStackTraceContaining("51960");
    });}
    @Test void fullSnapshotCannotReferenceAnotherStudentsTuition(){fixture(f->{
        long original=Long.parseLong(confirm(f,file,bytes,UUID.randomUUID()).body().preparedInput().id());long copy=copyPending(original);
        assertThatThrownBy(()->service.doc(f.base().round(),copy)).hasMessage("NOT_FOUND");
        long wrong=db().jdbc.queryForObject("SELECT hoc_phi_phien_id FROM dbo.kkht_snapshot_sinh_vien WHERE lan_dong_bo_id=? AND sinh_vien_id=?",Long.class,original,f.base().nullStudent());
        assertThatThrownBy(()->copyStudents(original,copy,wrong)).hasStackTraceContaining("fk_kkht_snapshot_tuition_identity");
    });}
    long copyPending(long source){return db().insert("""
        DECLARE @ids TABLE(id bigint);
        INSERT dbo.hb_lan_dong_bo(dot_xet_id,hoc_ky_id,hoc_ky_nguon_id,pham_vi_id,quy_tac_id,phien_ban_dau_vao,loai,trang_thai,phien_thanh_vien,phien_nguon,phien_chuan_bi,ngu_canh_json,quy_tac_json,etag_dot_xet,nguoi_tao_id,ma_yeu_cau,bam_yeu_cau,so_sinh_vien,so_hoc_phan,so_khong_xet,so_hoc_phi,tao_luc,snapshot_hoc_vu_id,nhap_hoc_phi_json)
        OUTPUT INSERTED.id INTO @ids SELECT dot_xet_id,hoc_ky_id,hoc_ky_nguon_id,pham_vi_id,quy_tac_id,phien_ban_dau_vao,loai,N'PREPARING',phien_thanh_vien,phien_nguon,phien_chuan_bi,ngu_canh_json,quy_tac_json,etag_dot_xet,nguoi_tao_id,NEWID(),bam_yeu_cau,so_sinh_vien,so_hoc_phan,so_khong_xet,so_hoc_phi,tao_luc,snapshot_hoc_vu_id,nhap_hoc_phi_json FROM dbo.hb_lan_dong_bo WHERE id=?;
        SELECT id FROM @ids;
        """,source);}
    void copyStudents(long source,long target,Long wrongFee){
        db().jdbc.update("""
            INSERT dbo.kkht_snapshot_sinh_vien(lan_dong_bo_id,ho_so_ky_id,sinh_vien_id,hoc_ky_id,chuong_trinh_dao_tao_id,nganh_quoc_gia_id,mssv,ho_ten,loai_ctdt,diem_tb_hb,drl,du_dieu_kien_tot_nghiep,ly_do_khong_xet,nguon_json,snapshot_hoc_vu_sv_id,hoc_phi_phien_id,hoc_phi_da_nop,nguon_hoc_phi)
            SELECT ?,ho_so_ky_id,sinh_vien_id,hoc_ky_id,chuong_trinh_dao_tao_id,nganh_quoc_gia_id,mssv,ho_ten,loai_ctdt,diem_tb_hb,drl,du_dieu_kien_tot_nghiep,ly_do_khong_xet,nguon_json,snapshot_hoc_vu_sv_id,COALESCE(?,hoc_phi_phien_id),hoc_phi_da_nop,nguon_hoc_phi FROM dbo.kkht_snapshot_sinh_vien WHERE lan_dong_bo_id=?
            """,target,wrongFee,source);
    }
    /** A canonical source-version fixture only, no production finance adapter or network is registered. */
    long appendSyntheticConfirmedVersion(Fixture f,BigDecimal amount){
        var b=new pbl6.ctsv.hocbong.kkht.snapshot.entity.LanDongBoHocBong();var c=f.context().dot();
        b.setDotXetId(f.base().round());b.setHocKyId(Long.parseLong(c.dotXet().hocKy().id()));b.setHocKyNguonId(f.base().base().source());b.setPhamViId(Long.parseLong(c.phamVi().id()));b.setQuyTacId(f.base().base().rule());b.setInputRevision(c.dotXet().inputRevision());
        b.setLoai("HOC_PHI_HE_THONG");b.setTrangThai("PREPARING");b.setPhienThanhVien(c.phamVi().membershipRevision());b.setPhienNguon(f.context().sourceRevision());b.setPhienChuanBi("S".repeat(43));b.setNguCanhJson("{}");b.setQuyTacJson("{}");b.setRoundEtag("\"SYN\"");b.setNguoiTaoId(f.base().base().actor().userId());b.setRequestId(UUID.randomUUID());b.setRequestHash(new byte[32]);b.setSoSinhVien(0);b.setSoHocPhan(0);b.setSoKhongXet(0);b.setSoHocPhi(1);b.setTaoLuc(OffsetDateTime.now(Clock.systemUTC()));db().em.persist(b);
        var fee=new pbl6.ctsv.hocbong.kkht.hocphi.entity.HocPhiSinhVienKy();fee.setSinhVienId(f.base().student());fee.setHocKyId(b.getHocKyId());fee.setPhien(2);fee.setSoTien(amount);fee.setNguon("SYN_CANONICAL_SOURCE");fee.setProfile("synthetic-source-v1");fee.setDigest("Z".repeat(43));fee.setNguonJson("{\"synthetic\":true}");fee.setLanDongBoId(b.getId());fee.setXacNhanBoi(f.base().base().actor().userId());fee.setXacNhanLuc(b.getTaoLuc());db().em.persist(fee);b.setTrangThai("READY");db().em.flush();return fee.getId();
    }
}
