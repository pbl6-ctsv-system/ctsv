package pbl6.ctsv.hocbong.kkht.dotxet;

import java.util.*;
import org.junit.jupiter.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.kkht.snapshot.dto.DuLieuChuanBiDtos.*;
import pbl6.ctsv.hocbong.kkht.snapshot.service.*;
import static org.assertj.core.api.Assertions.*;

/** Imports V56/V58 history with test-only producers, then tests the actual production receipt/read services. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HsiLegacyReplaySqlIT {
    final ChotDuLieuSqlIT legacy=new ChotDuLieuSqlIT();ChotDuLieuService production;SnapshotHocVuService academic;
    @BeforeAll void setup()throws Exception{legacy.setup();production=legacy.wiring.getBean("chotDuLieuService",ChotDuLieuService.class);academic=legacy.academic.wiring.getBean("snapshotHocVuService",SnapshotHocVuService.class);}
    @AfterAll void close(){legacy.close();}
    @Test void committedTuitionReplayRetainsFileHashActorAndExactStoredForeignKeys(){legacy.fixture(f->{
        UUID key=UUID.randomUUID();var plan=legacy.preview.xem(f.context(),legacy.file,new int[]{0,20});var cmd=new Lenh(f.academicId(),legacy.bytes,plan.body().previewRevision(),new int[]{0,20});
        var hash=ChuanBiDuLieuFacade.requestHash(f.base().round(),f.tag(),cmd,legacy.bytes);var created=legacy.service.xacNhan(f.base().round(),f.tag(),key,cmd,hash,legacy.file,f.base().base().actor());
        long audit=legacy.db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky",Long.class);
        legacy.db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET diem_tb_hoc_bong=1 WHERE sinh_vien_id=?",f.base().student());
        var replay=production.xacNhan(f.base().round(),f.tag(),key,cmd,hash,null,f.base().base().actor());assertThat(replay.replayed()).isTrue();assertThat(replay.body()).isEqualTo(created.body());
        long batch=Long.parseLong(created.body().preparedInput().id());assertThat(production.sinhVien(f.base().round(),batch,new int[]{0,20}).items()).hasSize(2);
        assertThat(production.hocPhan(f.base().round(),batch,f.base().student(),new int[]{0,20}).items()).extracting(h->h.grade()).containsExactly("4.5","8.5");
        assertThatThrownBy(()->production.xacNhan(f.base().round(),f.tag(),key,cmd,new byte[32],null,f.base().base().actor())).hasMessage("IDEMPOTENCY_KEY_REUSED");
        assertThatThrownBy(()->production.xacNhan(f.base().round(),f.tag(),UUID.randomUUID(),cmd,hash,null,f.base().base().actor())).hasMessage("INPUT_PREPARATION_RETIRED");
        assertThatThrownBy(()->production.timYeuCau(f.base().round(),key,new HocBongAccess.Actor(f.base().base().actor().userId()+1,null,f.base().base().actor().roleId()))).hasMessage("NOT_FOUND");
        assertThat(legacy.db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky",Long.class)).isEqualTo(audit);
    });}
    @Test void committedAcademicReplayWorksWithoutLiveSourceOrFreshPublication(){legacy.academic.source.fixture(f->{
        legacy.academic.graduation(f);UUID key=UUID.randomUUID();var first=legacy.academic.service.chup(f.round(),f.tag(),key,f.base().actor());
        legacy.db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET diem_tb_hoc_bong=1 WHERE sinh_vien_id=?",f.student());
        var replay=academic.chup(f.round(),f.tag(),key,f.base().actor());assertThat(replay.replayed()).isTrue();assertThat(replay.body()).isEqualTo(first.body());
        assertThatThrownBy(()->academic.chup(f.round(),first.body().roundEtag(),key,f.base().actor())).hasMessage("IDEMPOTENCY_KEY_REUSED");
        assertThatThrownBy(()->academic.chup(f.round(),f.tag(),UUID.randomUUID(),f.base().actor())).hasMessage("INPUT_PREPARATION_RETIRED");
    });}
    @Test void identicalRequestKeysOnTwoActualOwnersResolveOnlyTheirOwnReceipt(){legacy.academic.source.fixture(f->{
        legacy.academic.graduation(f);UUID key=UUID.randomUUID();
        long second=legacy.db().insert("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)","SYN-HSI56-owner-"+UUID.randomUUID()+"@example.invalid");
        var other=new HocBongAccess.Actor(second,null,f.base().actor().roleId());
        var first=legacy.academic.service.chup(f.round(),f.tag(),key,f.base().actor());
        String otherOriginalTag=legacy.db().query.detail(f.round()).etag();
        var next=legacy.academic.service.chup(f.round(),otherOriginalTag,key,other);
        assertThat(first.body().id()).isNotEqualTo(next.body().id());
        assertThat(academic.receipt(f.round(),key,f.base().actor()).id()).isEqualTo(first.body().id());
        assertThat(academic.receipt(f.round(),key,other).id()).isEqualTo(next.body().id());
        assertThat(academic.chup(f.round(),f.tag(),key,f.base().actor()).body()).isEqualTo(first.body());
        assertThat(academic.chup(f.round(),otherOriginalTag,key,other).body()).isEqualTo(next.body());
        assertThatThrownBy(()->academic.chup(f.round(),otherOriginalTag,key,f.base().actor())).hasMessage("IDEMPOTENCY_KEY_REUSED");
    });}
}
