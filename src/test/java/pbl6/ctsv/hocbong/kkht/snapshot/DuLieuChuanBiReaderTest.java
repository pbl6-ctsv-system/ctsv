package pbl6.ctsv.hocbong.kkht.snapshot;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import pbl6.ctsv.hocbong.kkht.snapshot.entity.LanDongBoHocBong;
import pbl6.ctsv.hocbong.kkht.snapshot.entity.SnapshotSinhVien;
import pbl6.ctsv.hocbong.kkht.snapshot.repository.DuLieuChuanBiRepository;
import pbl6.ctsv.hocbong.kkht.snapshot.repository.SnapshotHocVuRepository;
import pbl6.ctsv.hocbong.kkht.snapshot.service.ChotDuLieuService;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class DuLieuChuanBiReaderTest {
    @ParameterizedTest
    @ValueSource(strings = {"{\"manifestVersion\":2}", "{\"manifestVersion\":\"1\"}"})
    void everyHistoricalReaderRejectsUnsupportedMetadata(String metadata) {
        var repo = mock(DuLieuChuanBiRepository.class);
        var snapshots = mock(SnapshotHocVuRepository.class);
        var batch = new LanDongBoHocBong();
        batch.setNhapHocPhiJson(metadata);
        when(repo.header(1, 2)).thenReturn(batch);
        var student = new SnapshotSinhVien();
        student.setAcademicSnapshotId(7L);
        when(snapshots.sinhVien(2, 3)).thenReturn(student);
        var reader = new ChotDuLieuService(null, null, null, snapshots, repo, null,
                null, null, null, new ObjectMapper(), Clock.systemUTC());

        assertThatThrownBy(() -> reader.doc(1, 2))
                .isInstanceOf(IllegalStateException.class).hasMessage("Unsupported prepared input version");
        assertThatThrownBy(() -> reader.sinhVien(1, 2, new int[]{0, 20}))
                .isInstanceOf(IllegalStateException.class).hasMessage("Unsupported prepared input version");
        assertThatThrownBy(() -> reader.hocPhan(1, 2, 3, new int[]{0, 20}))
                .isInstanceOf(IllegalStateException.class).hasMessage("Unsupported prepared input version");
        verifyNoInteractions(snapshots);
    }
}
