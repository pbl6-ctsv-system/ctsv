package pbl6.ctsv.hocbong.kkht.kiemtra;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.repository.NhomCtdtRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.hoidong.repository.HoiDongRepository;
import pbl6.ctsv.hocbong.kkht.hoidong.service.HoiDongService;
import pbl6.ctsv.hocbong.kkht.kiemtra.entity.KiemTraKetQua;
import pbl6.ctsv.hocbong.kkht.kiemtra.repository.KiemTraRepository;
import pbl6.ctsv.hocbong.kkht.kiemtra.service.KiemTraService;
import pbl6.ctsv.hocbong.kkht.xet.service.KetQuaHoanTatService;
import pbl6.ctsv.hocbong.kkht.xet.service.KetQuaService;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.tailieu.repository.TaiLieuRepository;
import pbl6.ctsv.hocbong.tailieu.service.TaiLieuService;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Read presentation only, ports and SQL explicitly mocked. No granting round.read to PP. */
class KiemTraDisplayTest {
    final KiemTraRepository repo=mock(KiemTraRepository.class);
    final HoiDongRepository revisions=mock(HoiDongRepository.class);
    final FoundationAuthzPort authz=mock(FoundationAuthzPort.class);
    final NhatKyHocBongWriter audit=mock(NhatKyHocBongWriter.class);
    final KiemTraService service=new KiemTraService(repo,revisions,mock(HoiDongService.class),mock(DotXetRepository.class),mock(QuyTacApDungAccess.class),mock(NhomCtdtRepository.class),mock(TaiLieuRepository.class),mock(TaiLieuService.class),mock(KetQuaHoanTatService.class),mock(KetQuaService.class),authz,new ObjectMapper(),audit);
    @Test void ppSeesBusinessLabelsFromSinglePageProjectionWithoutPerRowReadsOrWrites(){
        when(authz.checkManagement(anyLong(),any(),anyString())).thenAnswer(i->"hocbong.kkht.decision.confirm".equals(i.getArgument(2))?FoundationAuthzPort.AuthorizationDecision.allow():FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
        var row=mock(KiemTraKetQua.class);when(row.getId()).thenReturn(71L);when(row.getDotXetId()).thenReturn(900L);when(row.getPhienId()).thenReturn(3L);when(row.getTaiLieuId()).thenReturn(4L);when(row.getPhienVanBanId()).thenReturn(5L);when(row.getTrangThai()).thenReturn("submitted");when(row.getNguoiGuiId()).thenReturn(11L);when(row.getGuiLuc()).thenReturn(OffsetDateTime.parse("2026-12-15T00:00:00Z"));
        var paging=new int[]{0,20};when(repo.danhSach(paging,null)).thenReturn(List.of(new KiemTraRepository.VongDoc(row,1200,new KiemTraRepository.Nhan("2025/2026 - Học kỳ 1 - Đợt 2",2,3))));when(repo.dem(null)).thenReturn(1L);
        var item=service.danhSach(paging,null,new HocBongAccess.Actor(12,null,78L)).items().getFirst();
        assertEquals("1200",item.runId());assertEquals(3,item.display().runNumber());assertEquals(2,item.display().roundNumber());assertEquals("2025/2026 - Học kỳ 1 - Đợt 2",item.display().roundName());verify(repo).danhSach(paging,null);verify(repo).dem(null);verifyNoMoreInteractions(repo);verifyNoInteractions(revisions,audit);
    }
    @Test void deniedReaderCannotLoadLabels(){
        when(authz.checkManagement(anyLong(),any(),anyString())).thenReturn(FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
        assertThrows(HocBongFailure.class,()->service.danhSach(new int[]{0,20},null,new HocBongAccess.Actor(15,null,78L)));verifyNoInteractions(repo,revisions,audit);
    }
}
